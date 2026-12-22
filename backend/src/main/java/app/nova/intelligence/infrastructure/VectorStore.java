package app.nova.intelligence.infrastructure;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** pgvector storage for document chunks and memory embeddings. Every query is scoped by user id. */
@Repository
public class VectorStore {

    private final JdbcTemplate jdbc;

    public VectorStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record NewChunk(UUID id, int ordinal, String content, float[] embedding) {}

    public record ChunkHit(UUID documentId, String filename, int ordinal, String content, double similarity) {}

    public record MemoryHit(UUID id, double similarity) {}

    public record IndexJob(UUID documentId, UUID userId, int attempts) {}

    static String literal(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) sb.append(',');
            if (!Float.isFinite(v[i])) throw new IllegalArgumentException("Embedding contains a non-finite value");
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }

    @Transactional
    public void replaceChunks(UUID userId, UUID documentId, List<NewChunk> chunks, Instant now) {
        // The upload event and the retry pass can index the same new document at once: take turns per document
        // (seed 9, distinct from the pipeline's lock) so the second writer replaces the chunks instead of colliding.
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 9))", rs -> {}, documentId.toString());
        jdbc.update("delete from document_chunk where document_id = ? and user_id = ?", documentId, userId);
        for (NewChunk c : chunks) {
            jdbc.update("insert into document_chunk (id, user_id, document_id, ordinal, content, embedding, created_at) values (?, ?, ?, ?, ?, ?::vector, ?)",
                    c.id(), userId, documentId, c.ordinal(), c.content(), literal(c.embedding()), Timestamp.from(now));
        }
        jdbc.update("""
                insert into document_index (document_id, user_id, status, chunk_count, attempts, last_error, next_attempt_at, updated_at)
                values (?, ?, ?, ?, 0, null, null, ?)
                on conflict (document_id) do update set status = excluded.status, chunk_count = excluded.chunk_count,
                    last_error = null, next_attempt_at = null, updated_at = excluded.updated_at
                """, documentId, userId, chunks.isEmpty() ? "NO_TEXT" : "INDEXED", chunks.size(), Timestamp.from(now));
    }

    /** Nearest chunks by cosine similarity, only from this user's documents. */
    public List<ChunkHit> searchChunks(UUID userId, float[] query, int limit, double minSimilarity) {
        return jdbc.query("""
                select c.document_id, d.filename, c.ordinal, c.content, 1 - (c.embedding <=> ?::vector) as similarity
                from document_chunk c join document d on d.id = c.document_id and d.user_id = c.user_id
                where c.user_id = ?
                order by c.embedding <=> ?::vector
                limit ?
                """, (rs, i) -> new ChunkHit(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getString(4), rs.getDouble(5)),
                literal(query), userId, literal(query), limit).stream().filter(h -> h.similarity() >= minSimilarity).toList();
    }

    public void markPending(UUID userId, UUID documentId, Instant now) {
        jdbc.update("""
                insert into document_index (document_id, user_id, status, updated_at, next_attempt_at) values (?, ?, 'PENDING', ?, ?)
                on conflict (document_id) do nothing
                """, documentId, userId, Timestamp.from(now), Timestamp.from(now));
    }

    public void markFailed(UUID documentId, String error, Instant nextAttempt, Instant now) {
        jdbc.update("""
                update document_index set status = 'FAILED', attempts = attempts + 1, last_error = left(?, 300), next_attempt_at = ?, updated_at = ?
                where document_id = ?
                """, error, nextAttempt == null ? null : Timestamp.from(nextAttempt), Timestamp.from(now), documentId);
    }

    public List<IndexJob> dueJobs(Instant now, int limit) {
        return jdbc.query("""
                select document_id, user_id, attempts from document_index
                where status in ('PENDING', 'FAILED') and next_attempt_at is not null and next_attempt_at <= ?
                order by next_attempt_at limit ?
                """, (rs, i) -> new IndexJob(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3)), Timestamp.from(now), limit);
    }

    /** Queues documents that have text but were never indexed (e.g. uploaded before indexing existed). */
    public int enqueueMissing(Instant now, int limit) {
        return jdbc.update("""
                insert into document_index (document_id, user_id, status, updated_at, next_attempt_at)
                select d.id, d.user_id, 'PENDING', ?, ? from document d
                where d.text_content is not null and not exists (select 1 from document_index i where i.document_id = d.id)
                limit ?
                on conflict (document_id) do nothing
                """, Timestamp.from(now), Timestamp.from(now), limit);
    }

    public String indexStatus(UUID userId, UUID documentId) {
        var list = jdbc.queryForList("select status from document_index where document_id = ? and user_id = ?", String.class, documentId, userId);
        return list.isEmpty() ? null : list.getFirst();
    }

    public void setMemoryEmbedding(UUID userId, UUID memoryId, float[] embedding) {
        jdbc.update("update memory_item set embedding = ?::vector where id = ? and user_id = ?",
                embedding == null ? null : literal(embedding), memoryId, userId);
    }

    public List<MemoryHit> searchMemories(UUID userId, float[] query, int limit) {
        return jdbc.query("""
                select id, 1 - (embedding <=> ?::vector) from memory_item
                where user_id = ? and embedding is not null order by embedding <=> ?::vector limit ?
                """, (rs, i) -> new MemoryHit(rs.getObject(1, UUID.class), rs.getDouble(2)), literal(query), userId, literal(query), limit);
    }
}
