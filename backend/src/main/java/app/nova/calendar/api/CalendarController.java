package app.nova.calendar.api;

import app.nova.calendar.application.CalendarService;
import app.nova.calendar.application.CalendarService.EventFields;
import app.nova.calendar.domain.CalendarEvent;
import app.nova.shared.security.CurrentUser;
import app.nova.shared.web.Versions;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/calendar")
@Tag(name = "Calendar")
public class CalendarController {

    private final CalendarService service;

    public CalendarController(CalendarService service) {
        this.service = service;
    }

    public record CreateEventRequest(@NotBlank @Size(max = 200) String title, @Size(max = 5000) String description,
                                     @Size(max = 300) String location, @NotNull Instant startsAt, @NotNull Instant endsAt, Boolean allDay) {}

    public record UpdateEventRequest(@Size(min = 1, max = 200) String title, @Size(max = 5000) String description,
                                     @Size(max = 300) String location, Instant startsAt, Instant endsAt, Boolean allDay) {}

    public record EventResponse(UUID id, String title, String description, String location, Instant startsAt, Instant endsAt,
                                boolean allDay, String source, long version) {
        static EventResponse from(CalendarEvent e) {
            return new EventResponse(e.getId(), e.getTitle(), e.getDescription(), e.getLocation(), e.getStartsAt(), e.getEndsAt(),
                    e.isAllDay(), e.getSource(), e.getVersion());
        }
    }

    public record ConflictResponse(EventResponse first, EventResponse second, Instant overlapStart, Instant overlapEnd) {}

    public record SlotResponse(Instant start, Instant end, long minutes) {}

    @GetMapping("/events")
    public List<EventResponse> range(@RequestParam Instant from, @RequestParam Instant to) {
        return service.range(CurrentUser.id(), from, to).stream().map(EventResponse::from).toList();
    }

    @PostMapping("/events")
    @ResponseStatus(HttpStatus.CREATED)
    public EventResponse create(@Valid @RequestBody CreateEventRequest r) {
        return EventResponse.from(service.create(CurrentUser.id(),
                new EventFields(r.title(), r.description(), r.location(), r.startsAt(), r.endsAt(), r.allDay())));
    }

    @GetMapping("/events/{id}")
    public ResponseEntity<EventResponse> get(@PathVariable UUID id) {
        CalendarEvent e = service.get(CurrentUser.id(), id);
        return Versions.withEtag(EventResponse.from(e), e.getVersion());
    }

    @PatchMapping("/events/{id}")
    public ResponseEntity<EventResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateEventRequest r,
                                                @RequestHeader(name = "If-Match", required = false) String ifMatch) {
        UUID user = CurrentUser.id();
        Versions.checkIfMatch(ifMatch, service.get(user, id).getVersion());
        CalendarEvent e = service.update(user, id, new EventFields(r.title(), r.description(), r.location(), r.startsAt(), r.endsAt(), r.allDay()));
        return Versions.withEtag(EventResponse.from(e), e.getVersion());
    }

    @DeleteMapping("/events/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(CurrentUser.id(), id);
    }

    @GetMapping("/conflicts")
    public List<ConflictResponse> conflicts(@RequestParam Instant from, @RequestParam Instant to) {
        return service.conflicts(CurrentUser.id(), from, to).stream()
                .map(c -> new ConflictResponse(EventResponse.from(c.first()), EventResponse.from(c.second()), c.overlapStart(), c.overlapEnd()))
                .toList();
    }

    @GetMapping("/availability")
    public List<SlotResponse> availability(@RequestParam Instant from, @RequestParam Instant to,
                                           @RequestParam(defaultValue = "30") int minMinutes,
                                           @RequestParam(defaultValue = "09:00") LocalTime dayStart,
                                           @RequestParam(defaultValue = "18:00") LocalTime dayEnd) {
        return service.availability(CurrentUser.id(), from, to, Math.max(5, minMinutes), dayStart, dayEnd).stream()
                .map(s -> new SlotResponse(s.start(), s.end(), s.minutes())).toList();
    }
}
