package app.nova.intelligence.application;

import app.nova.documents.application.DocumentService;
import app.nova.documents.domain.Document;
import app.nova.intelligence.infrastructure.VectorStore;
import app.nova.intelligence.infrastructure.ai.OllamaClient;
import app.nova.intelligence.infrastructure.ai.ProviderException;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Makes documents searchable by meaning: splits their text into chunks and embeds them with the LOCAL embedding
 * model (document text never leaves this machine). Failures are retried with backoff.
 */
@Service
public class DocumentIndexer {

    private static final Logger log = LoggerFactory.getLogger(DocumentIndexer.class);
    static final String DOC_PREFIX = "search_document: ";
    private static final int BATCH = 16;

    private final DocumentService documents;
    private final VectorStore store;
    private final OllamaClient local;
    private final Clock clock;

    public DocumentIndexer(DocumentService documents, VectorStore store, OllamaClient local, Clock clock) {
        this.documents = documents;
        this.store = store;
        this.local = local;
        this.clock = clock;
    }

    /** Called when a document is uploaded. */
    public void onUploaded(UUID userId, UUID documentId) {
        try {
            store.markPending(userId, documentId, clock.instant());
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            return; // the document (or the whole account) was deleted before indexing started: nothing to do
        }
        index(userId, documentId, 0);
    }

    void index(UUID userId, UUID documentId, int attempts) {
        Document doc;
        try {
            doc = documents.get(userId, documentId);
        } catch (ApiException e) {
            if (e.status() == HttpStatus.NOT_FOUND) return; // deleted meanwhile; its index row went with it
            throw e;
        }
        List<String> pieces = Chunker.split(doc.getTextContent());
        try {
            List<VectorStore.NewChunk> chunks = new ArrayList<>(pieces.size());
            for (int i = 0; i < pieces.size(); i += BATCH) {
                List<String> batch = pieces.subList(i, Math.min(pieces.size(), i + BATCH));
                List<float[]> vectors = local.embed(batch.stream().map(s -> DOC_PREFIX + s).toList());
                for (int j = 0; j < batch.size(); j++) chunks.add(new VectorStore.NewChunk(Ids.newId(clock), i + j, batch.get(j), vectors.get(j)));
            }
            store.replaceChunks(userId, documentId, chunks, clock.instant());
            log.info("Indexed document {} ({} chunks)", documentId, chunks.size());
        } catch (ProviderException e) {
            Instant next = attempts >= 12 ? null : clock.instant().plus(backoff(attempts));
            store.markFailed(documentId, e.getMessage(), next, clock.instant());
            log.warn("Could not index document {} yet ({}); {}", documentId, e.getMessage(), next == null ? "giving up" : "will retry");
        } catch (RuntimeException e) {
            // Never leave a document stuck in PENDING because of an unexpected error.
            store.markFailed(documentId, e.getClass().getSimpleName(), clock.instant().plus(backoff(attempts)), clock.instant());
            throw e;
        }
    }

    static Duration backoff(int attempts) {
        return Duration.ofMinutes(Math.min(360, 1L << Math.min(attempts, 9)));
    }

    /** Retries failed documents and picks up ones that were never indexed. */
    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "PT60S")
    public void retryDue() {
        Instant now = clock.instant();
        try {
            int queued = store.enqueueMissing(now, 20);
            if (queued > 0) log.info("Queued {} existing documents for indexing", queued);
            for (var job : store.dueJobs(now, 5)) {
                try {
                    index(job.userId(), job.documentId(), job.attempts());
                } catch (RuntimeException e) {
                    log.warn("Indexing document {} failed: {}", job.documentId(), e.getClass().getSimpleName());
                }
            }
        } catch (RuntimeException e) {
            log.warn("Index retry pass failed: {}", e.getClass().getSimpleName());
        }
    }
}
