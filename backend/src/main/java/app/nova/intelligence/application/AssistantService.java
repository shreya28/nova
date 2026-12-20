package app.nova.intelligence.application;

import app.nova.identity.application.UserService;
import app.nova.intelligence.domain.Conversation;
import app.nova.intelligence.domain.ConversationMessage;
import app.nova.intelligence.domain.ConversationMessage.Role;
import app.nova.intelligence.domain.DataClass;
import app.nova.intelligence.domain.MemoryItem;
import app.nova.intelligence.infrastructure.ConversationRepository;
import app.nova.intelligence.infrastructure.MessageRepository;
import app.nova.intelligence.infrastructure.VectorStore;
import app.nova.intelligence.infrastructure.ai.ChatMessage;
import app.nova.intelligence.infrastructure.ai.OllamaClient;
import app.nova.intelligence.infrastructure.ai.ProviderException;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * The assistant. Each message is classified; PERSONAL conversations get the user's memories and relevant document
 * excerpts and are answered only by the local model. GENERAL ones carry no personal context and may use free cloud AI.
 */
@Service
public class AssistantService {

    public static final int MAX_MESSAGE_CHARS = 4000;
    static final int HISTORY = 12;
    static final int EXCERPTS = 5;
    /** Calibrated on nomic-embed-text v1.5: relevant excerpts scored 0.62–0.81, unrelated ones up to 0.54. */
    static final double MIN_SIMILARITY = 0.58;
    static final int MAX_PER_MINUTE = 20;
    private static final Pattern REMEMBER = Pattern.compile("(?is)^\\s*(?:please\\s+)?remember\\s+(?:that\\s+)?(.{3,500}?)[\\s.!]*$");

    private final ConversationRepository conversations;
    private final MessageRepository messages;
    private final MemoryService memory;
    private final VectorStore store;
    private final OllamaClient local;
    private final ModelRouter router;
    private final UserService users;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final Clock clock;
    private final Map<UUID, Deque<Instant>> recent = new ConcurrentHashMap<>();

    public AssistantService(ConversationRepository conversations, MessageRepository messages, MemoryService memory, VectorStore store,
                            OllamaClient local, ModelRouter router, UserService users, TransactionTemplate tx, JsonMapper json, Clock clock) {
        this.conversations = conversations;
        this.messages = messages;
        this.memory = memory;
        this.store = store;
        this.local = local;
        this.router = router;
        this.users = users;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
    }

    public record Source(UUID documentId, String filename, int chunk, String excerpt) {}

    /** The user's message is saved and classified; the answer is produced by {@link #answer}. */
    public record Prepared(UUID userId, UUID conversationId, ConversationMessage userMessage, DataClass dataClass, String reason,
                           List<ConversationMessage> history, float[] queryEmbedding) {}

    public record Reply(ConversationMessage message, List<Source> sources) {}

    public Prepared prepare(UUID userId, UUID conversationId, String content, boolean privateMode) {
        String text = content == null ? "" : content.strip();
        if (text.isEmpty()) throw ApiException.badRequest("Type a message first.");
        if (text.length() > MAX_MESSAGE_CHARS) throw ApiException.badRequest("Messages can be at most " + MAX_MESSAGE_CHARS + " characters.");
        throttle(userId);
        var keywordVerdict = DataClassifier.classify(text);
        // Keywords can't list every personal topic, so also ask: does this relate to the user's own documents or memories?
        // The check uses the LOCAL embedding model, so the question itself never leaves the machine for it.
        float[] q = embedQuery(text);
        var verdict = keywordVerdict.dataClass() == DataClass.GENERAL && q != null ? relatesToOwnData(userId, q).orElse(keywordVerdict) : keywordVerdict;
        return tx.execute(s -> {
            Instant now = clock.instant();
            Conversation c;
            if (conversationId == null) {
                DataClass initial = privateMode ? DataClass.PERSONAL : verdict.dataClass();
                c = conversations.save(new Conversation(Ids.newId(clock), userId, title(text), initial, now));
            } else {
                c = conversations.findByIdAndUserId(conversationId, userId).orElseThrow(() -> ApiException.notFound("Conversation"));
                if (privateMode) c.escalate(DataClass.PERSONAL);
            }
            c.escalate(verdict.dataClass());
            c.touch(now);
            List<ConversationMessage> all = messages.findByConversationIdOrderByCreatedAtAsc(c.getId());
            List<ConversationMessage> history = all.subList(Math.max(0, all.size() - HISTORY), all.size());
            ConversationMessage um = messages.save(new ConversationMessage(Ids.newId(clock), c.getId(), Role.USER, text, c.getDataClass(), null, null, null, now));
            String reason = c.getDataClass() == DataClass.PERSONAL
                    ? (verdict.dataClass() == DataClass.PERSONAL ? verdict.reason() : privateMode ? "private conversation" : "conversation already uses your data")
                    : verdict.reason();
            return new Prepared(userId, c.getId(), um, c.getDataClass(), reason, List.copyOf(history), q);
        });
    }

    /** Produces the answer, streaming text to onText. Throws ModelRouter.AiUnavailableException if no model can answer. */
    public Reply answer(Prepared p, Consumer<String> onText) {
        String question = p.userMessage().getContent();
        Matcher remember = REMEMBER.matcher(question);
        if (remember.matches() && !question.strip().endsWith("?")) {
            MemoryItem m = memory.create(p.userId(), remember.group(1), "GENERAL", "CHAT");
            String text = "Saved to your memory: \"" + m.getContent() + "\". You can edit or delete it on the Personal Memory page.";
            onText.accept(text);
            return save(p, text, "nova", null, List.of());
        }

        boolean localOnly = users.isAiLocalOnly(p.userId());
        List<Source> sources = List.of();
        List<ChatMessage> prompt = new ArrayList<>();
        String today = "Today is " + LocalDate.now(clock.withZone(zone(p.userId()))) + ".";
        if (p.dataClass() == DataClass.PERSONAL) {
            float[] q = p.queryEmbedding(); // null if the embedding model was unavailable; the chat model will likely say so
            List<MemoryItem> mems = memory.relevant(p.userId(), q, 10);
            List<VectorStore.ChunkHit> hits = q == null ? List.of() : store.searchChunks(p.userId(), q, EXCERPTS, MIN_SIMILARITY);
            sources = hits.stream().map(h -> new Source(h.documentId(), h.filename(), h.ordinal(), excerpt(h.content()))).toList();
            prompt.add(ChatMessage.system(Prompts.PERSONAL + "\n" + today + "\n\n" + Prompts.context(mems, hits)));
        } else {
            prompt.add(ChatMessage.system(Prompts.GENERAL + "\n" + today));
        }
        for (ConversationMessage m : p.history()) {
            prompt.add(m.getRole() == Role.USER ? ChatMessage.user(m.getContent()) : ChatMessage.assistant(m.getContent()));
        }
        prompt.add(ChatMessage.user(question));

        ModelRouter.Answer a = router.answer(p.dataClass(), localOnly, prompt, onText);
        String text = a.text().strip();
        if (text.isEmpty()) text = "I couldn't come up with an answer. Please try rephrasing.";
        return save(p, text, a.provider().id(), a.provider().model(), sources);
    }

    private Reply save(Prepared p, String text, String provider, String model, List<Source> sources) {
        String clipped = text.length() > 20000 ? text.substring(0, 20000) : text;
        ConversationMessage saved = tx.execute(s -> {
            conversations.findByIdAndUserId(p.conversationId(), p.userId()).ifPresent(c -> c.touch(clock.instant()));
            return messages.save(new ConversationMessage(Ids.newId(clock), p.conversationId(), Role.ASSISTANT, clipped, p.dataClass(),
                    provider, model, json.writeValueAsString(sources), clock.instant()));
        });
        return new Reply(saved, sources);
    }

    public Page<Conversation> list(UUID userId, Pageable pageable) {
        return conversations.findByUserIdOrderByUpdatedAtDesc(userId, pageable);
    }

    public record Thread(Conversation conversation, List<ConversationMessage> messages) {}

    public Thread get(UUID userId, UUID id) {
        return tx.execute(s -> {
            Conversation c = conversations.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Conversation"));
            return new Thread(c, messages.findByConversationIdOrderByCreatedAtAsc(id));
        });
    }

    public void delete(UUID userId, UUID id) {
        tx.executeWithoutResult(s -> conversations.delete(
                conversations.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Conversation"))));
    }

    public List<Source> sourcesOf(ConversationMessage m) {
        return List.of(json.readValue(m.getSources(), Source[].class));
    }

    private float[] embedQuery(String text) {
        try {
            return local.embed(List.of("search_query: " + text)).getFirst();
        } catch (ProviderException e) {
            return null;
        }
    }

    private java.util.Optional<DataClassifier.Verdict> relatesToOwnData(UUID userId, float[] q) {
        if (!store.searchChunks(userId, q, 1, MIN_SIMILARITY).isEmpty()) {
            return java.util.Optional.of(new DataClassifier.Verdict(DataClass.PERSONAL, "relates to your documents"));
        }
        if (store.searchMemories(userId, q, 1).stream().anyMatch(h -> h.similarity() >= MIN_SIMILARITY)) {
            return java.util.Optional.of(new DataClassifier.Verdict(DataClass.PERSONAL, "relates to your memory"));
        }
        return java.util.Optional.empty();
    }

    private ZoneId zone(UUID userId) {
        try {
            return ZoneId.of(users.timezoneOf(userId));
        } catch (RuntimeException e) {
            return ZoneId.of("Asia/Kolkata");
        }
    }

    private void throttle(UUID userId) {
        Instant now = clock.instant();
        Deque<Instant> q = recent.computeIfAbsent(userId, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst().isBefore(now.minus(Duration.ofMinutes(1)))) q.pollFirst();
            if (q.size() >= MAX_PER_MINUTE) throw new ApiException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS, "rate-limited", "You're sending messages too quickly. Wait a moment and try again.");
            q.addLast(now);
        }
    }

    static String title(String text) {
        String t = text.replaceAll("\\s+", " ").strip();
        return t.length() <= 60 ? t : t.substring(0, 57).strip() + "…";
    }

    private static String excerpt(String content) {
        String c = content.replaceAll("\\s+", " ").strip();
        return c.length() <= 240 ? c : c.substring(0, 237).strip() + "…";
    }
}
