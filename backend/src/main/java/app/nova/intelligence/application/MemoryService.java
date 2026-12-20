package app.nova.intelligence.application;

import app.nova.intelligence.domain.MemoryItem;
import app.nova.intelligence.infrastructure.MemoryRepository;
import app.nova.intelligence.infrastructure.VectorStore;
import app.nova.intelligence.infrastructure.ai.OllamaClient;
import app.nova.intelligence.infrastructure.ai.ProviderException;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** User-visible memory. Embedded locally so relevant items can be found; nothing here is sent to cloud AI. */
@Service
public class MemoryService {

    public static final int MAX_ITEMS = 500;
    static final int ALL_IF_AT_MOST = 20;

    private final MemoryRepository memories;
    private final VectorStore store;
    private final OllamaClient local;
    private final Clock clock;

    public MemoryService(MemoryRepository memories, VectorStore store, OllamaClient local, Clock clock) {
        this.memories = memories;
        this.store = store;
        this.local = local;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<MemoryItem> list(UUID userId) {
        return memories.findByUserIdOrderByCreatedAtDesc(userId);
    }

    @Transactional
    public MemoryItem create(UUID userId, String content, String category, String source) {
        String c = clean(content);
        String cat = category == null ? "GENERAL" : category;
        if (!MemoryItem.CATEGORIES.contains(cat)) throw ApiException.badRequest("Unknown memory category.");
        if (memories.countByUserId(userId) >= MAX_ITEMS) throw ApiException.conflict("You have reached " + MAX_ITEMS + " memories. Delete some to add more.");
        MemoryItem m = memories.save(new MemoryItem(Ids.newId(clock), userId, c, cat, source, clock.instant()));
        memories.flush();
        embed(userId, m);
        return m;
    }

    @Transactional
    public MemoryItem update(UUID userId, UUID id, String content, String category) {
        MemoryItem m = memories.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Memory"));
        if (category != null && !MemoryItem.CATEGORIES.contains(category)) throw ApiException.badRequest("Unknown memory category.");
        m.update(content == null ? null : clean(content), category, clock.instant());
        memories.flush();
        if (content != null) embed(userId, m);
        return m;
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        MemoryItem m = memories.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Memory"));
        memories.delete(m);
    }

    /** Memories worth showing the model for this question: all of them when there are few, otherwise the most relevant. */
    @Transactional(readOnly = true)
    public List<MemoryItem> relevant(UUID userId, float[] queryEmbedding, int limit) {
        List<MemoryItem> all = memories.findByUserIdOrderByCreatedAtDesc(userId);
        if (all.size() <= ALL_IF_AT_MOST || queryEmbedding == null) return all.subList(0, Math.min(all.size(), ALL_IF_AT_MOST));
        Map<UUID, MemoryItem> byId = new LinkedHashMap<>();
        all.forEach(m -> byId.put(m.getId(), m));
        List<MemoryItem> out = new ArrayList<>();
        for (var hit : store.searchMemories(userId, queryEmbedding, limit)) {
            MemoryItem m = byId.get(hit.id());
            if (m != null) out.add(m);
        }
        return out;
    }

    private void embed(UUID userId, MemoryItem m) {
        try {
            store.setMemoryEmbedding(userId, m.getId(), local.embed(List.of("search_document: " + m.getContent())).getFirst());
        } catch (ProviderException e) {
            store.setMemoryEmbedding(userId, m.getId(), null); // still usable; just not searchable by meaning until edited
        }
    }

    private static String clean(String content) {
        String c = content == null ? "" : content.strip().replaceAll("\\s+", " ");
        if (c.isEmpty()) throw ApiException.badRequest("A memory can't be empty.");
        if (c.length() > 500) throw ApiException.badRequest("A memory can be at most 500 characters.");
        return c;
    }
}
