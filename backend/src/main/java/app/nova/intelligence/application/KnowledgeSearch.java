package app.nova.intelligence.application;

import app.nova.intelligence.domain.MemoryItem;
import app.nova.intelligence.infrastructure.VectorStore;
import app.nova.intelligence.infrastructure.ai.OllamaClient;
import app.nova.intelligence.infrastructure.ai.ProviderException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Searches one user's own documents and memories with the local embedding model (for agents). */
@Service
public class KnowledgeSearch {

    public record Excerpt(UUID documentId, String filename, String text, double similarity) {}

    private final OllamaClient local;
    private final VectorStore store;
    private final MemoryService memories;

    public KnowledgeSearch(OllamaClient local, VectorStore store, MemoryService memories) {
        this.local = local;
        this.store = store;
        this.memories = memories;
    }

    public List<Excerpt> documents(UUID userId, String query, int limit) {
        float[] q = embed(query);
        return store.searchChunks(userId, q, limit, AssistantService.MIN_SIMILARITY).stream()
                .map(h -> new Excerpt(h.documentId(), h.filename(), h.content(), h.similarity())).toList();
    }

    public List<MemoryItem> memories(UUID userId, String query, int limit) {
        return memories.relevant(userId, embed(query), limit);
    }

    private float[] embed(String query) {
        try {
            return local.embed(List.of("search_query: " + query)).getFirst();
        } catch (ProviderException e) {
            throw new LocalModel.Unavailable("The on-device search model isn't running. Start Ollama and try again.");
        }
    }
}
