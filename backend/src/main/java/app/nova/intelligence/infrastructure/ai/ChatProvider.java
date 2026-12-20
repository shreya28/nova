package app.nova.intelligence.infrastructure.ai;

import java.util.List;
import java.util.function.Consumer;

/** A model that can answer a conversation. Implementations must not log prompt or response content. */
public interface ChatProvider {

    /** Stable id: local, groq, gemini, openrouter. */
    String id();

    /** Shown to the user next to each answer. */
    String displayName();

    String model();

    boolean isLocal();

    boolean configured();

    /** Answers, passing text to onText as it arrives (all at once for providers that don't stream). Returns the full text. */
    String chat(List<ChatMessage> messages, Consumer<String> onText);
}
