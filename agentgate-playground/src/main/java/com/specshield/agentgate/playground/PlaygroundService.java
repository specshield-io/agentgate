package com.specshield.agentgate.playground;

import com.specshield.agentgate.web.ProblemTypes;
import java.math.BigDecimal;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * The gates before a run and the run itself. In order: switched on, a valid task, budget left today, the human check
 * (Turnstile), the visitor's own limits, a free slot, a fresh MCP token. Every refusal happens before the stream opens,
 * as problem+json; once it opens, everything (errors included) is a trace event.
 */
@Service
class PlaygroundService {

    static final String RESTING = "Playground resting until 00:00 UTC; watch the recorded run instead";

    private static final Logger log = LoggerFactory.getLogger(PlaygroundService.class);

    private final PlaygroundProperties properties;
    private final ObjectProvider<PlaygroundAgent> agent;
    private final SpendLedger ledger;
    private final TurnstileVerifier turnstile;
    private final VisitorLimiter limiter;
    private final McpTokens tokens;
    private final Semaphore slots;
    private final ExecutorService calls = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("playground-call-", 0).factory());

    PlaygroundService(
            PlaygroundProperties properties,
            ObjectProvider<PlaygroundAgent> agent,
            SpendLedger ledger,
            TurnstileVerifier turnstile,
            VisitorLimiter limiter,
            McpTokens tokens) {
        this.properties = properties;
        this.agent = agent;
        this.ledger = ledger;
        this.turnstile = turnstile;
        this.limiter = limiter;
        this.tokens = tokens;
        this.slots = new Semaphore(properties.limits().concurrentRuns());
    }

    /** A visitor's request, checked: the prompt sent to Claude and a label for the log and trace. */
    record Task(String prompt, String label) {}

    boolean resting() {
        return ledger.spentToday().compareTo(properties.dailyBudgetUsd()) >= 0;
    }

    /** Runs every gate; returns a started run, or throws {@link PlaygroundException}. */
    Admitted admit(Integer taskId, String text, String turnstileToken, String clientIp) {
        PlaygroundAgent claude = agent.getIfAvailable();
        if (!properties.enabled() || claude == null) {
            throw PlaygroundException.of(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    ProblemTypes.SERVICE_UNAVAILABLE,
                    "Playground off",
                    "The playground is switched off on this server.");
        }
        Task task = task(taskId, text);
        if (resting()) {
            throw PlaygroundException.of(
                    HttpStatus.TOO_MANY_REQUESTS,
                    ProblemTypes.PLAYGROUND_RESTING,
                    "Playground resting",
                    RESTING,
                    Map.of("recordedRunUrl", properties.recordedRunUrl().toString()),
                    ledger.secondsUntilReset());
        }
        switch (turnstile.verify(turnstileToken, clientIp)) {
            case PASSED -> {}
            case FAILED ->
                throw PlaygroundException.of(
                        HttpStatus.BAD_REQUEST,
                        ProblemTypes.VERIFICATION_FAILED,
                        "Verification failed",
                        "The human check is missing, expired or did not pass. Complete it again, then run.");
            case UNAVAILABLE ->
                throw PlaygroundException.of(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        ProblemTypes.SERVICE_UNAVAILABLE,
                        "Verification unavailable",
                        "The human check could not be verified right now. Please try again in a minute.");
        }
        OptionalLong wait = limiter.tryRun(clientIp);
        if (wait.isPresent()) {
            throw PlaygroundException.of(
                    HttpStatus.TOO_MANY_REQUESTS,
                    ProblemTypes.TOO_MANY_REQUESTS,
                    "Too many runs",
                    "Each visitor may run the playground " + properties.limits().runsPerHour() + " times an hour and "
                            + properties.limits().runsPerDay() + " times a day. Try again later.",
                    Map.of(),
                    wait.getAsLong());
        }
        if (!slots.tryAcquire()) {
            throw PlaygroundException.of(
                    HttpStatus.TOO_MANY_REQUESTS,
                    ProblemTypes.TOO_MANY_REQUESTS,
                    "Playground busy",
                    "Other visitors are running tasks right now. Please try again in a minute.",
                    Map.of(),
                    30L);
        }
        try {
            return new Admitted(claude, task, tokens.mint());
        } catch (RuntimeException e) {
            slots.release();
            log.warn("playground could not get an MCP token: {}", e.getMessage());
            throw PlaygroundException.of(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    ProblemTypes.SERVICE_UNAVAILABLE,
                    "Playground unavailable",
                    "The playground could not sign in to AgentGate right now. Please try again in a minute.");
        }
    }

    /** A run that passed every gate and holds a slot until {@link #run} ends. */
    record Admitted(PlaygroundAgent claude, Task task, String mcpToken) {}

    /**
     * Streams the run to the sink and books its estimated cost. The Claude call runs on its own virtual thread; the
     * visitor waits at most {@code timeout}. Past it the sink gets a friendly timeout and the closing {@code done} at
     * once, the open stream is closed, and a call still waiting for headers ends in the background at the SDK's own
     * timeout. Its cost is booked when it ends and the slot is held until then, so the limits stay true.
     */
    void run(Admitted run, Consumer<TraceEvent> sink) {
        long started = System.nanoTime();
        PlaygroundAgent.Control control = new PlaygroundAgent.Control();
        Gate gate = new Gate(sink);
        gate.accept(new TraceEvent.Started(properties.model(), run.task().label()));
        CompletableFuture<Void> call = CompletableFuture.runAsync(
                () -> {
                    try {
                        PlaygroundAgent.Outcome outcome =
                                run.claude().run(run.task().prompt(), run.mcpToken(), gate, control);
                        book(outcome.costUsd());
                        log.info(
                                "playground run: task={} stop={} input={} output={} cost_usd={} ms={}",
                                run.task().label(),
                                outcome.stopReason(),
                                outcome.usage().inputTokens(),
                                outcome.usage().outputTokens(),
                                outcome.costUsd(),
                                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
                    } finally {
                        slots.release();
                    }
                },
                calls);
        try {
            call.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            gate.timeOut(properties.model());
            control.expire();
            log.warn("playground run over its deadline: task={}", run.task().label());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            gate.timeOut(properties.model());
            control.expire();
        } catch (ExecutionException e) {
            log.error("playground run failed: {}", e.getCause().getClass().getSimpleName());
            gate.timeOut(properties.model());
        }
    }

    /**
     * Passes events on until the run's {@code done}, or until the deadline sends its own; never both, and nothing
     * after either.
     */
    static final class Gate implements Consumer<TraceEvent> {
        private final Consumer<TraceEvent> sink;
        private boolean closed;

        Gate(Consumer<TraceEvent> sink) {
            this.sink = sink;
        }

        @Override
        public synchronized void accept(TraceEvent event) {
            if (closed) {
                return;
            }
            if (event instanceof TraceEvent.Done) {
                closed = true;
            }
            sink.accept(event);
        }

        synchronized void timeOut(String model) {
            if (closed) {
                return;
            }
            closed = true;
            sink.accept(new TraceEvent.Failure(PlaygroundAgent.MSG_TIMEOUT, "timeout"));
            sink.accept(new TraceEvent.Done("timeout", model, null, null, true));
        }
    }

    private void book(BigDecimal cost) {
        try {
            ledger.record(cost);
        } catch (RuntimeException e) {
            log.error(
                    "playground spend not recorded ({} USD): {}",
                    cost,
                    e.getClass().getSimpleName());
        }
    }

    static Task task(Integer taskId, String text) {
        boolean hasText = text != null && !text.isBlank();
        if ((taskId == null) == !hasText) {
            throw invalid("Choose one canned task or type your own, not both.");
        }
        if (taskId != null) {
            return CannedTasks.byId(taskId)
                    .map(t -> new Task(t.prompt(), "task-" + t.id()))
                    .orElseThrow(() -> invalid("taskId must be 1 to " + CannedTasks.ALL.size() + "."));
        }
        String clean = java.util.Objects.requireNonNull(text, "text")
                .replaceAll("[\\p{Cc}&&[^\\n\\t]]", "")
                .strip();
        if (clean.isEmpty() || clean.codePointCount(0, clean.length()) > PlaygroundProperties.MAX_TEXT_LENGTH) {
            throw invalid("Your task must be 1 to " + PlaygroundProperties.MAX_TEXT_LENGTH + " characters.");
        }
        return new Task(clean, "custom");
    }

    private static PlaygroundException invalid(String detail) {
        return PlaygroundException.of(HttpStatus.BAD_REQUEST, ProblemTypes.VALIDATION, "Invalid request", detail);
    }
}
