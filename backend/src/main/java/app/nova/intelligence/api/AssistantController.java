package app.nova.intelligence.api;

import app.nova.intelligence.application.AiStatusService;
import app.nova.intelligence.application.AssistantService;
import app.nova.intelligence.application.ModelRouter;
import app.nova.intelligence.domain.Conversation;
import app.nova.intelligence.domain.ConversationMessage;
import app.nova.shared.security.CurrentUser;
import app.nova.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/assistant")
public class AssistantController {

    private static final Logger log = LoggerFactory.getLogger(AssistantController.class);
    private static final ExecutorService WORKERS = Executors.newVirtualThreadPerTaskExecutor();

    private final AssistantService assistant;
    private final AiStatusService status;

    public AssistantController(AssistantService assistant, AiStatusService status) {
        this.assistant = assistant;
        this.status = status;
    }

    public record SendRequest(UUID conversationId, @NotBlank @Size(max = AssistantService.MAX_MESSAGE_CHARS) String content, Boolean privateMode) {}

    public record MessageView(UUID id, String role, String content, String dataClass, String provider, String model,
                              List<AssistantService.Source> sources, Instant createdAt) {}

    public record ConversationView(UUID id, String title, String dataClass, Instant createdAt, Instant updatedAt) {
        static ConversationView of(Conversation c) {
            return new ConversationView(c.getId(), c.getTitle(), c.getDataClass().name(), c.getCreatedAt(), c.getUpdatedAt());
        }
    }

    public record ThreadView(ConversationView conversation, List<MessageView> messages) {}

    private MessageView view(ConversationMessage m) {
        return new MessageView(m.getId(), m.getRole().name(), m.getContent(), m.getDataClass() == null ? null : m.getDataClass().name(),
                m.getProvider(), m.getModel(), assistant.sourcesOf(m), m.getCreatedAt());
    }

    /**
     * Sends a message and streams the answer as server-sent events: start, text (repeated), then done or error.
     * Validation problems are returned as normal JSON errors before the stream starts.
     */
    @PostMapping(value = "/messages", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter send(@Valid @RequestBody SendRequest req) {
        var prepared = assistant.prepare(CurrentUser.id(), req.conversationId(), req.content(), Boolean.TRUE.equals(req.privateMode()));
        SseEmitter emitter = new SseEmitter(300_000L);
        WORKERS.submit(() -> {
            try {
                emitter.send(SseEmitter.event().name("start").data(Map.of(
                        "conversationId", prepared.conversationId(),
                        "userMessage", view(prepared.userMessage()),
                        "dataClass", prepared.dataClass().name(),
                        "reason", prepared.reason()), MediaType.APPLICATION_JSON));
                var reply = assistant.answer(prepared, t -> {
                    try {
                        emitter.send(SseEmitter.event().name("text").data(Map.of("t", t), MediaType.APPLICATION_JSON));
                    } catch (IOException e) {
                        throw new ClientGone(e);
                    }
                });
                emitter.send(SseEmitter.event().name("done").data(view(reply.message()), MediaType.APPLICATION_JSON));
                emitter.complete();
            } catch (ModelRouter.AiUnavailableException e) {
                sendError(emitter, e.getMessage());
            } catch (ClientGone e) {
                emitter.complete();
            } catch (IOException e) {
                emitter.complete();
            } catch (RuntimeException e) {
                log.error("Assistant answer failed: {}", e.getClass().getSimpleName(), e);
                sendError(emitter, "Something went wrong while answering. Please try again.");
            }
        });
        return emitter;
    }

    private static void sendError(SseEmitter emitter, String message) {
        try {
            emitter.send(SseEmitter.event().name("error").data(Map.of("message", message), MediaType.APPLICATION_JSON));
            emitter.complete();
        } catch (IOException | IllegalStateException e) {
            emitter.complete();
        }
    }

    private static final class ClientGone extends RuntimeException {
        ClientGone(Throwable cause) { super(cause); }
    }

    @GetMapping("/conversations")
    public PageResponse<ConversationView> conversations(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "30") int size) {
        return PageResponse.of(assistant.list(CurrentUser.id(), PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 100))), ConversationView::of);
    }

    @GetMapping("/conversations/{id}")
    public ThreadView conversation(@PathVariable UUID id) {
        var t = assistant.get(CurrentUser.id(), id);
        return new ThreadView(ConversationView.of(t.conversation()), t.messages().stream().map(this::view).toList());
    }

    @DeleteMapping("/conversations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        assistant.delete(CurrentUser.id(), id);
    }

    @GetMapping("/status")
    public AiStatusService.Status status() {
        return status.status(CurrentUser.id());
    }
}
