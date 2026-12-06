package com.specshield.agentgate.playground;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * The public playground API (no sign-in; Turnstile and limits instead). {@code POST /runs} answers problem+json when a
 * gate refuses, otherwise a {@code text/event-stream} of {@link TraceEvent}s that always ends with {@code done}.
 */
@Tag(name = "Playground")
@RestController
@RequestMapping("/api/v1/playground")
class PlaygroundController {

    private final PlaygroundProperties properties;
    private final PlaygroundService service;

    PlaygroundController(PlaygroundProperties properties, PlaygroundService service) {
        this.properties = properties;
        this.service = service;
    }

    record TaskView(int id, String label, String prompt, String expected) {}

    record PlaygroundInfo(
            boolean enabled,
            boolean resting,
            String model,
            String turnstileSiteKey,
            List<TaskView> tasks,
            int maxTextLength,
            int runsPerHour,
            int runsPerDay,
            String recordedRunUrl,
            String note) {}

    record RunRequest(Integer taskId, String text, String turnstileToken) {}

    @Operation(
            summary = "The playground's tasks, limits and Turnstile site key",
            description = "Public. No authentication needed.")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    PlaygroundInfo info() {
        return new PlaygroundInfo(
                properties.enabled(),
                properties.enabled() && service.resting(),
                properties.model(),
                properties.turnstile().siteKey(),
                CannedTasks.ALL.stream()
                        .map(t -> new TaskView(t.id(), t.label(), t.prompt(), t.expected()))
                        .toList(),
                PlaygroundProperties.MAX_TEXT_LENGTH,
                properties.limits().runsPerHour(),
                properties.limits().runsPerDay(),
                properties.recordedRunUrl().toString(),
                "Synthetic demo data only (tenant demo-public, reset every hour). Never enter real customer data.");
    }

    @Operation(summary = "Run a task with Claude and stream the trace (Server-Sent Events)", description = """
                    Public: a Cloudflare Turnstile token instead of a sign-in. One of `taskId` (1 to 5) or `text` (at                     most 300 characters). Refusals before the stream opens are problem+json: 400 (invalid task,                     `verification-failed`), 429 (`too-many-requests`: 5 runs an hour and 20 a day per visitor, or                     busy; `playground-resting`: the daily budget is spent, until 00:00 UTC) and 503. Otherwise a                     `text/event-stream` of `run`, `text`, `tool_use`, `tool_result`, `fallback`, `refusal` and                     `error` events that always ends with `done` (usage and an estimated cost). Synthetic demo data                     only (tenant demo-public).""")
    @ApiResponse(
            responseCode = "200",
            description = "The run's trace",
            content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE, schema = @Schema(type = "string")))
    @PostMapping(path = "/runs", consumes = MediaType.APPLICATION_JSON_VALUE)
    SseEmitter run(@RequestBody RunRequest body, HttpServletRequest request) {
        PlaygroundService.Admitted admitted =
                service.admit(body.taskId(), body.text(), body.turnstileToken(), request.getRemoteAddr());
        // A little longer than the run's own deadline, which ends the stream with a friendly error first.
        SseEmitter emitter =
                new SseEmitter(properties.timeout().plus(Duration.ofSeconds(15)).toMillis());
        AtomicBoolean gone = new AtomicBoolean();
        emitter.onCompletion(() -> gone.set(true));
        emitter.onTimeout(() -> gone.set(true));
        emitter.onError(e -> gone.set(true));
        Thread.ofVirtual().name("playground-run").start(() -> {
            try {
                service.run(admitted, event -> {
                    if (gone.get()) {
                        return;
                    }
                    try {
                        emitter.send(SseEmitter.event().name(event.event()).data(event, MediaType.APPLICATION_JSON));
                    } catch (IOException | IllegalStateException e) {
                        // The visitor left; the run still finishes and its cost is still booked.
                        gone.set(true);
                    }
                });
                emitter.complete();
            } catch (RuntimeException e) {
                emitter.completeWithError(e);
            }
        });
        return emitter;
    }
}
