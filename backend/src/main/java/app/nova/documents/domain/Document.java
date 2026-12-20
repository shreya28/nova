package app.nova.documents.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "document")
public class Document {

    public enum Status { UPLOADED, PROCESSED, NEEDS_OCR, FAILED }

    @Id
    private UUID id;
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;
    @Column(nullable = false)
    private String filename;
    @Column(name = "mime_type", nullable = false)
    private String mimeType;
    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;
    @Column(name = "storage_key", nullable = false, updatable = false)
    private String storageKey;
    @Column(nullable = false, length = 64)
    private String sha256;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;
    @Column(name = "document_type")
    private String documentType;
    @Column(name = "type_confidence")
    private Float typeConfidence;
    @Column(name = "text_content")
    private String textContent;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Document() {}

    public Document(UUID id, UUID userId, String filename, String mimeType, long sizeBytes, String storageKey, String sha256, Instant now) {
        this.id = id;
        this.userId = userId;
        this.filename = filename;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.storageKey = storageKey;
        this.sha256 = sha256;
        this.status = Status.UPLOADED;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void processed(String text, String type, float confidence, Status status, Instant now) {
        this.textContent = text;
        this.documentType = type;
        this.typeConfidence = confidence;
        this.status = status;
        this.updatedAt = now;
    }

    public void rename(String filename, Instant now) {
        this.filename = filename;
        this.updatedAt = now;
    }

    public void setDocumentType(String type, Instant now) {
        this.documentType = type;
        this.typeConfidence = 1.0f;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getFilename() { return filename; }
    public String getMimeType() { return mimeType; }
    public long getSizeBytes() { return sizeBytes; }
    public String getStorageKey() { return storageKey; }
    public String getSha256() { return sha256; }
    public Status getStatus() { return status; }
    public String getDocumentType() { return documentType; }
    public Float getTypeConfidence() { return typeConfidence; }
    public String getTextContent() { return textContent; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
