package app.nova.intelligence.infrastructure;

import app.nova.intelligence.domain.MemoryItem;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemoryRepository extends JpaRepository<MemoryItem, UUID> {
    List<MemoryItem> findByUserIdOrderByCreatedAtDesc(UUID userId);
    Optional<MemoryItem> findByIdAndUserId(UUID id, UUID userId);
    long countByUserId(UUID userId);
}
