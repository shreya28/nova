package app.nova.documents.infrastructure;

import app.nova.documents.domain.Document;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DocumentRepository extends JpaRepository<Document, UUID> {

    Optional<Document> findByIdAndUserId(UUID id, UUID userId);

    Optional<Document> findByUserIdAndSha256(UUID userId, String sha256);

    Page<Document> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    Page<Document> findByUserIdAndDocumentTypeOrderByCreatedAtDesc(UUID userId, String documentType, Pageable pageable);

    /** Full-text search over filename + extracted text, ranked. Returns ids in rank order. */
    @Query(value = """
            select cast(d.id as varchar) as id,
                   ts_headline('english', coalesce(d.text_content, d.filename), q, 'MaxWords=24, MinWords=8, StartSel=«, StopSel=»') as snippet
            from document d, websearch_to_tsquery('english', :query) q
            where d.user_id = :userId and d.search_vector @@ q
            order by ts_rank(d.search_vector, q) desc, d.created_at desc
            limit :limit""", nativeQuery = true)
    List<SearchHit> search(UUID userId, String query, int limit);

    interface SearchHit {
        String getId();
        String getSnippet();
    }
}
