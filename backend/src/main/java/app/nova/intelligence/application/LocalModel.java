package app.nova.intelligence.application;

import app.nova.intelligence.infrastructure.ai.ChatMessage;
import app.nova.intelligence.infrastructure.ai.OllamaClient;
import app.nova.intelligence.infrastructure.ai.ProviderException;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;

/**
 * The on-device model, for other modules (agents). There is deliberately no way to reach a cloud provider from
 * here: everything that goes through this class stays on this computer.
 */
@Service
public class LocalModel {

    public static class Unavailable extends RuntimeException {
        public Unavailable(String message) { super(message); }
    }

    private final OllamaClient ollama;

    public LocalModel(OllamaClient ollama) {
        this.ollama = ollama;
    }

    public String model() { return ollama.model(); }

    /** Returns JSON text shaped by {@code schema}. The caller must validate it: the model can still be wrong. */
    public String structured(String system, String user, Map<String, Object> schema, int maxTokens) {
        try {
            return ollama.chatStructured(List.of(new ChatMessage("system", system), new ChatMessage("user", user)), schema, maxTokens);
        } catch (ProviderException e) {
            throw new Unavailable(unavailableMessage());
        }
    }

    public String stream(String system, String user, Consumer<String> onText) {
        try {
            return ollama.chat(List.of(new ChatMessage("system", system), new ChatMessage("user", user)), onText);
        } catch (ProviderException e) {
            throw new Unavailable(unavailableMessage());
        }
    }

    private static String unavailableMessage() {
        return "The on-device model isn't running. Start Ollama and try again; agents never use cloud AI.";
    }
}
