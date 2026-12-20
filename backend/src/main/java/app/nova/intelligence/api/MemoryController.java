package app.nova.intelligence.api;

import app.nova.intelligence.application.MemoryService;
import app.nova.intelligence.domain.MemoryItem;
import app.nova.shared.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/memory")
public class MemoryController {

    private final MemoryService memory;

    public MemoryController(MemoryService memory) {
        this.memory = memory;
    }

    public record CreateMemory(@NotBlank @Size(max = 500) String content, String category) {}

    public record UpdateMemory(@Size(min = 1, max = 500) String content, String category) {}

    public record MemoryView(UUID id, String content, String category, String source, Instant createdAt, Instant updatedAt) {
        static MemoryView of(MemoryItem m) {
            return new MemoryView(m.getId(), m.getContent(), m.getCategory(), m.getSource(), m.getCreatedAt(), m.getUpdatedAt());
        }
    }

    @GetMapping
    public List<MemoryView> list() {
        return memory.list(CurrentUser.id()).stream().map(MemoryView::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MemoryView create(@Valid @RequestBody CreateMemory req) {
        return MemoryView.of(memory.create(CurrentUser.id(), req.content(), req.category(), "USER"));
    }

    @PatchMapping("/{id}")
    public MemoryView update(@PathVariable UUID id, @Valid @RequestBody UpdateMemory req) {
        return MemoryView.of(memory.update(CurrentUser.id(), id, req.content(), req.category()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        memory.delete(CurrentUser.id(), id);
    }
}
