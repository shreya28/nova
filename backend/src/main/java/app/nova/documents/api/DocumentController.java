package app.nova.documents.api;

import app.nova.documents.application.DocumentService;
import app.nova.documents.domain.Document;
import app.nova.shared.error.ApiException;
import app.nova.shared.security.CurrentUser;
import app.nova.shared.web.PageResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/documents")
@Tag(name = "Documents")
public class DocumentController {

    private final DocumentService service;

    public DocumentController(DocumentService service) {
        this.service = service;
    }

    public record DocumentResponse(UUID id, String filename, String mimeType, long sizeBytes, String status, String documentType,
                                   Float typeConfidence, boolean hasText, Instant createdAt, Instant updatedAt) {
        static DocumentResponse from(Document d) {
            return new DocumentResponse(d.getId(), d.getFilename(), d.getMimeType(), d.getSizeBytes(), d.getStatus().name(),
                    d.getDocumentType(), d.getTypeConfidence(), d.getTextContent() != null, d.getCreatedAt(), d.getUpdatedAt());
        }
    }

    public record UploadResponse(DocumentResponse document, boolean duplicate) {}

    public record SearchResponse(DocumentResponse document, String snippet) {}

    public record DocumentPatch(@Size(min = 1, max = 255) String filename, @Size(max = 30) String documentType) {}

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UploadResponse> upload(@RequestPart("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) throw ApiException.badRequest("Choose a file to upload.");
        if (file.getSize() > DocumentService.MAX_BYTES) throw ApiException.badRequest("Files can be at most 15 MB.");
        var r = service.upload(CurrentUser.id(), file.getOriginalFilename(), file.getBytes());
        return ResponseEntity.status(r.duplicate() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(new UploadResponse(DocumentResponse.from(r.document()), r.duplicate()));
    }

    @GetMapping
    public PageResponse<DocumentResponse> list(@RequestParam(required = false) String type,
                                               @RequestParam(defaultValue = "0") @Min(0) int page,
                                               @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return PageResponse.of(service.list(CurrentUser.id(), type == null || type.isBlank() ? null : type, PageRequest.of(page, Math.min(size, 200))),
                DocumentResponse::from);
    }

    @GetMapping("/search")
    public List<SearchResponse> search(@RequestParam("q") @Size(max = 200) String q, @RequestParam(defaultValue = "20") int limit) {
        return service.search(CurrentUser.id(), q, Math.max(1, limit)).stream()
                .map(r -> new SearchResponse(DocumentResponse.from(r.document()), r.snippet())).toList();
    }

    @GetMapping("/{id}")
    public DocumentResponse get(@PathVariable UUID id) {
        return DocumentResponse.from(service.get(CurrentUser.id(), id));
    }

    public record DocumentText(String text) {}

    /** Extracted text (for preview), as JSON like every other endpoint. */
    @GetMapping("/{id}/text")
    public DocumentText text(@PathVariable UUID id) {
        String t = service.get(CurrentUser.id(), id).getTextContent();
        return new DocumentText(t == null ? "" : t);
    }

    /** Always served as an attachment with the server-detected type, so uploaded files can't run in NOVA's origin. */
    @GetMapping("/{id}/content")
    public ResponseEntity<InputStreamResource> content(@PathVariable UUID id) throws IOException {
        Document d = service.get(CurrentUser.id(), id);
        InputStream in = service.open(d);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(d.getMimeType()))
                .contentLength(d.getSizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(d.getFilename(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(new InputStreamResource(in));
    }

    @PatchMapping("/{id}")
    public DocumentResponse update(@PathVariable UUID id, @Valid @RequestBody DocumentPatch r) {
        return DocumentResponse.from(service.update(CurrentUser.id(), id, r.filename(), r.documentType()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(CurrentUser.id(), id);
    }
}
