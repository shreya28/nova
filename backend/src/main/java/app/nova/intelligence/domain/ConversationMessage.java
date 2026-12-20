package app.nova.intelligence.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "conversation_message")
public class ConversationMessage {

    public enum Role { USER, ASSISTANT }

    @Id
    private UUID id;
    @Column(name = "conversation_id", nullable = false, updatable = false)
    private UUID conversationId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private Role role;
    @Column(nullable = false, updatable = false)
    private String content;
    @Enumerated(EnumType.STRING)
    @Column(name = "data_class", updatable = false)
    private DataClass dataClass;
    @Column(updatable = false)
    private String provider;
    @Column(updatable = false)
    private String model;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, updatable = false)
    private String sources;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ConversationMessage() {}

    public ConversationMessage(UUID id, UUID conversationId, Role role, String content, DataClass dataClass,
                               String provider, String model, String sourcesJson, Instant now) {
        this.id = id;
        this.conversationId = conversationId;
        this.role = role;
        this.content = content;
        this.dataClass = dataClass;
        this.provider = provider;
        this.model = model;
        this.sources = sourcesJson == null ? "[]" : sourcesJson;
        this.createdAt = now;
    }

    public UUID getId() { return id; }
    public UUID getConversationId() { return conversationId; }
    public Role getRole() { return role; }
    public String getContent() { return content; }
    public DataClass getDataClass() { return dataClass; }
    public String getProvider() { return provider; }
    public String getModel() { return model; }
    public String getSources() { return sources; }
    public Instant getCreatedAt() { return createdAt; }
}
