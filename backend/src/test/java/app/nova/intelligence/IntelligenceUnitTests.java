package app.nova.intelligence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.nova.intelligence.application.Chunker;
import app.nova.intelligence.application.DataClassifier;
import app.nova.intelligence.application.ModelRouter;
import app.nova.intelligence.domain.DataClass;
import app.nova.intelligence.infrastructure.ai.AiConfig;
import app.nova.intelligence.infrastructure.ai.AiProperties;
import app.nova.intelligence.infrastructure.ai.ChatMessage;
import app.nova.intelligence.infrastructure.ai.ChatProvider;
import app.nova.intelligence.infrastructure.ai.OllamaClient;
import app.nova.intelligence.infrastructure.ai.ProviderException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

class IntelligenceUnitTests {

    @ParameterizedTest
    @ValueSource(strings = {
            "How much did I spend on food last month?",
            "Summarise my electricity bill",
            "When is my meeting with the manager?",
            "My PAN is ABCDE1234F, is that valid?",
            "Send it to priya.k@example.com",
            "Call me on 98765 43210",
            "Is ₹45,000 a good rent?",
            "Transfer 2 lakh next week?",
            "remember that I like filter coffee",
            "What do you know about me?",
            "My mother's medicines are running out",
            "Account 123456789012 has a charge",
    })
    void personalMessagesStayOnTheDevice(String message) {
        assertThat(DataClassifier.classify(message).dataClass()).isEqualTo(DataClass.PERSONAL);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "How should I plan a study week before exams?",
            "Explain compound interest simply.",
            "Write a haiku about the monsoon",
            "What is the capital of Australia?",
            "Give me a recipe for dosa batter",
            "Suggest a weekly exercise routine for beginners.",
    })
    void generalMessagesMayUseCloudAi(String message) {
        assertThat(DataClassifier.classify(message).dataClass()).isEqualTo(DataClass.GENERAL);
    }

    @Test
    void chunkerSplitsLongTextWithOverlapAndRespectsLimits() {
        String sentence = "NOVA keeps personal data on the device and answers questions about documents. ";
        String text = sentence.repeat(60);
        List<String> chunks = Chunker.split(text);
        assertThat(chunks.size()).isGreaterThan(3);
        assertThat(chunks).allSatisfy(c -> assertThat(c.length()).isLessThanOrEqualTo(Chunker.TARGET));
        assertThat(chunks.getFirst()).startsWith("NOVA");
        // Overlapping chunks start at a word boundary, never mid-word.
        assertThat(chunks).allSatisfy(c -> assertThat(text).contains(c.substring(0, 20)).satisfiesAnyOf(t -> assertThat(c).startsWith("NOVA"), t -> assertThat(text).contains(" " + c.substring(0, 20))));
        assertThat(Chunker.split(null)).isEmpty();
        assertThat(Chunker.split("   ")).isEmpty();
        assertThat(Chunker.split("x ".repeat(400_000))).hasSize(Chunker.MAX_CHUNKS);
    }

    /** A scripted provider for router tests. */
    static final class Scripted implements ChatProvider {
        final String id;
        final boolean local;
        final List<String> calls = new ArrayList<>();
        RuntimeException fail;

        Scripted(String id, boolean local) { this.id = id; this.local = local; }

        @Override public String id() { return id; }
        @Override public String displayName() { return id; }
        @Override public String model() { return id + "-model"; }
        @Override public boolean isLocal() { return local; }
        @Override public boolean configured() { return true; }
        @Override public String chat(List<ChatMessage> messages, Consumer<String> onText) {
            calls.add(messages.getLast().content());
            if (fail != null) throw fail;
            onText.accept("from " + id);
            return "from " + id;
        }
    }

    private static ModelRouter router(Scripted local, Scripted... cloud) {
        var props = new AiProperties(new AiProperties.Local("http://x", "m", "e", Duration.ofSeconds(1)), List.of(), Map.of(), Duration.ofSeconds(1));
        OllamaClient ollama = new OllamaClient(props, JsonMapper.builder().build()) {
            @Override public String chat(List<ChatMessage> m, Consumer<String> onText) { return local.chat(m, onText); }
        };
        @SuppressWarnings("unchecked")
        ObjectProvider<StringRedisTemplate> noRedis = org.mockito.Mockito.mock(ObjectProvider.class);
        return new ModelRouter(ollama, new AiConfig.CloudProviders(List.of(cloud)), props, noRedis, Clock.systemUTC());
    }

    @Test
    void routerNeverSendsPersonalRequestsToTheCloudEvenWhenTheLocalModelFails() {
        Scripted local = new Scripted("local", true);
        Scripted groq = new Scripted("groq", false);
        local.fail = new ProviderException("down", (Duration) null);
        ModelRouter r = router(local, groq);
        assertThatThrownBy(() -> r.answer(DataClass.PERSONAL, false, List.of(ChatMessage.user("my bill")), t -> {}))
                .isInstanceOf(ModelRouter.AiUnavailableException.class);
        assertThat(groq.calls).isEmpty();
        assertThat(r.chain(DataClass.PERSONAL, false)).extracting(ChatProvider::id).containsExactly("local");
        assertThat(r.chain(DataClass.GENERAL, true)).extracting(ChatProvider::id).containsExactly("local");
    }

    @Test
    void routerFailsOverInOrderAndSkipsAFailedProviderForAWhile() {
        Scripted local = new Scripted("local", true);
        Scripted groq = new Scripted("groq", false);
        Scripted gemini = new Scripted("gemini", false);
        groq.fail = new ProviderException("429", Duration.ofMinutes(5));
        ModelRouter r = router(local, groq, gemini);
        assertThat(r.answer(DataClass.GENERAL, false, List.of(ChatMessage.user("q1")), t -> {}).provider().id()).isEqualTo("gemini");
        assertThat(r.answer(DataClass.GENERAL, false, List.of(ChatMessage.user("q2")), t -> {}).provider().id()).isEqualTo("gemini");
        assertThat(groq.calls).containsExactly("q1"); // skipped during its cooldown
        gemini.fail = new ProviderException("down", (Duration) null);
        assertThat(r.answer(DataClass.GENERAL, false, List.of(ChatMessage.user("q3")), t -> {}).provider().id()).isEqualTo("local");
    }

    @Test
    void providerKeysAreNeverPrinted() {
        var p = new AiProperties.Provider("https://api.example", "sk-secret-value", "m", 10);
        assertThat(p.toString()).doesNotContain("sk-secret-value").contains("key=set");
    }
}
