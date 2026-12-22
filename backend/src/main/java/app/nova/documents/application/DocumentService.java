package app.nova.documents.application;

import app.nova.documents.domain.Document;
import app.nova.documents.infrastructure.DocumentRepository;
import app.nova.documents.infrastructure.DocumentStorage;
import app.nova.shared.Ids;
import app.nova.shared.error.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import app.nova.shared.events.EventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class DocumentService {

    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);
    public static final long MAX_BYTES = 15L * 1024 * 1024;
    public static final Set<String> TYPES = Set.of("BILL", "INVOICE", "RECEIPT", "BANK_STATEMENT", "CONTRACT", "MEDICAL", "OTHER");

    private final DocumentRepository documents;
    private final DocumentStorage storage;
    private final DocumentAnalyzer analyzer;
    private final Clock clock;
    private final EventPublisher events;

    public DocumentService(DocumentRepository documents, DocumentStorage storage, DocumentAnalyzer analyzer, Clock clock, EventPublisher events) {
        this.events = events;
        this.documents = documents;
        this.storage = storage;
        this.analyzer = analyzer;
        this.clock = clock;
    }

    public record UploadResult(Document document, boolean duplicate) {}

    public record SearchResult(Document document, String snippet) {}

    @Transactional
    public UploadResult upload(UUID userId, String originalName, byte[] content) {
        if (content.length == 0) throw ApiException.badRequest("The file is empty.");
        if (content.length > MAX_BYTES) throw ApiException.badRequest("Files can be at most 15 MB.");
        String filename = sanitize(originalName);
        DocumentAnalyzer.Kind kind = analyzer.detect(content, filename);
        if (kind == null) throw ApiException.badRequest("Only PDF, PNG, JPEG, text and CSV files are supported.");
        String hash = sha256(content);
        var existing = documents.findByUserIdAndSha256(userId, hash);
        if (existing.isPresent()) return new UploadResult(existing.get(), true);

        UUID id = Ids.newId(clock);
        String key = userId + "/" + id;
        storage.write(key, content);
        // If the DB transaction rolls back, don't leave an orphan file behind.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) storage.delete(key);
            }
        });
        Document doc = new Document(id, userId, filename, kind.mime, content.length, key, hash, clock.instant());
        try {
            String text = analyzer.extractText(kind, content);
            var c = analyzer.classify(filename, text);
            Document.Status status = text != null ? Document.Status.PROCESSED : Document.Status.NEEDS_OCR;
            doc.processed(text, c.type(), c.confidence(), status, clock.instant());
        } catch (IOException | RuntimeException e) {
            log.warn("Text extraction failed for document {}: {}", id, e.getClass().getSimpleName());
            var c = analyzer.classify(filename, null);
            doc.processed(null, c.type(), c.confidence(), Document.Status.FAILED, clock.instant());
        }
        Document saved = documents.save(doc);
        events.publish(userId, "document", saved.getId(), "document.uploaded",
                java.util.Map.of("documentType", String.valueOf(saved.getDocumentType()), "status", saved.getStatus().name(), "mimeType", saved.getMimeType()));
        return new UploadResult(saved, false);
    }

    @Transactional(readOnly = true)
    public Document get(UUID userId, UUID id) {
        return documents.findByIdAndUserId(id, userId).orElseThrow(() -> ApiException.notFound("Document"));
    }

    @Transactional(readOnly = true)
    public java.util.Optional<Document> find(UUID userId, UUID id) {
        return documents.findByIdAndUserId(id, userId);
    }

    /** Filenames of the user's documents among {@code ids}; ids that aren't theirs or no longer exist are left out. */
    @Transactional(readOnly = true)
    public Map<UUID, String> filenames(UUID userId, java.util.Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        return documents.findAllById(ids).stream().filter(d -> d.getUserId().equals(userId))
                .collect(Collectors.toMap(Document::getId, Document::getFilename));
    }

    @Transactional(readOnly = true)
    public Page<Document> list(UUID userId, String type, Pageable pageable) {
        return type == null ? documents.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                : documents.findByUserIdAndDocumentTypeOrderByCreatedAtDesc(userId, type, pageable);
    }

    @Transactional(readOnly = true)
    public List<SearchResult> search(UUID userId, String query, int limit) {
        if (query == null || query.isBlank()) return List.of();
        var hits = documents.search(userId, query.trim(), Math.min(limit, 50));
        Map<UUID, Document> byId = documents.findAllById(hits.stream().map(h -> UUID.fromString(h.getId())).toList()).stream()
                .filter(d -> d.getUserId().equals(userId))
                .collect(Collectors.toMap(Document::getId, Function.identity()));
        Map<UUID, SearchResult> ordered = new LinkedHashMap<>();
        for (var h : hits) {
            Document d = byId.get(UUID.fromString(h.getId()));
            if (d != null) ordered.put(d.getId(), new SearchResult(d, h.getSnippet()));
        }
        return List.copyOf(ordered.values());
    }

    public InputStream open(Document d) throws IOException {
        return storage.read(d.getStorageKey());
    }

    @Transactional
    public Document update(UUID userId, UUID id, String filename, String type) {
        Document d = get(userId, id);
        if (filename != null) d.rename(sanitize(filename), clock.instant());
        if (type != null) {
            if (!TYPES.contains(type)) throw ApiException.badRequest("Unknown document type.");
            boolean changed = !type.equals(d.getDocumentType());
            d.setDocumentType(type, clock.instant());
            // Lets the bill pipeline pick up a document the user has just marked as a bill.
            if (changed) events.publish(userId, "document", id, "document.reclassified", Map.of("documentType", type, "status", d.getStatus().name()));
        }
        return d;
    }

    @Transactional
    public void delete(UUID userId, UUID id) {
        Document d = get(userId, id);
        documents.delete(d);
        events.publish(userId, "document", id, "document.deleted");
        String key = d.getStorageKey();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                storage.delete(key);
            }
        });
    }

    /** Erases the user's files from disk after their account deletion commits (rows are already gone via cascade). */
    @org.springframework.transaction.event.TransactionalEventListener
    public void onAccountDeleted(app.nova.shared.events.AccountDeleted event) {
        storage.deleteUserFolder(event.userId());
        log.info("Deleted stored documents for removed account {}", event.userId());
    }

    /** Keeps the visible name only: strips paths and control characters, caps length. */
    static String sanitize(String name) {
        if (name == null || name.isBlank()) return "document";
        String n = name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"<>|*?:]", "_").strip();
        if (n.isEmpty() || n.equals(".") || n.equals("..")) n = "document";
        return n.length() > 255 ? n.substring(n.length() - 255) : n;
    }

    private static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
