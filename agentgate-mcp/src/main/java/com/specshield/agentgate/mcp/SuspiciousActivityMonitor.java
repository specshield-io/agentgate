package com.specshield.agentgate.mcp;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The anomaly signal: an OAuth client that gets {@value #THRESHOLD} {@code insufficient_scope} or {@code validation}
 * errors within one minute is probing (or confused). Each time that happens: a WARN log line and one increment of
 * {@code agentgate.agent.suspicious} ({@code agentgate_agent_suspicious_total} in Prometheus). The window then starts
 * again.
 */
@Component
public class SuspiciousActivityMonitor {

    static final int THRESHOLD = 3;
    static final Duration WINDOW = Duration.ofMinutes(1);
    public static final String METRIC = "agentgate.agent.suspicious";

    private static final Logger log = LoggerFactory.getLogger(SuspiciousActivityMonitor.class);
    private static final Set<ToolError.Kind> SIGNALS =
            Set.of(ToolError.Kind.INSUFFICIENT_SCOPE, ToolError.Kind.VALIDATION);

    private final Clock clock;
    private final Counter counter;
    private final Cache<String, Deque<Instant>> recent = Caffeine.newBuilder()
            .expireAfterAccess(WINDOW.multipliedBy(2))
            .maximumSize(100_000)
            .build();

    public SuspiciousActivityMonitor(Clock clock, MeterRegistry meters) {
        this.clock = clock;
        this.counter = Counter.builder(METRIC)
                .description("OAuth clients with " + THRESHOLD + " scope or validation errors within a minute")
                .register(meters);
    }

    void observe(String clientId, ToolError.Kind kind) {
        if (!SIGNALS.contains(kind)) {
            return;
        }
        Instant now = clock.instant();
        Deque<Instant> times = recent.get(clientId, k -> new ArrayDeque<>());
        int count;
        synchronized (times) {
            while (!times.isEmpty() && !times.peekFirst().isAfter(now.minus(WINDOW))) {
                times.pollFirst();
            }
            times.addLast(now);
            count = times.size();
            if (count >= THRESHOLD) {
                times.clear();
            }
        }
        if (count >= THRESHOLD) {
            counter.increment();
            log.warn(
                    "Suspicious agent activity: client {} had {} scope or validation errors within {} s",
                    printable(clientId),
                    count,
                    WINDOW.toSeconds());
        }
    }

    /** Client ids come from registration requests: never let one forge a log line. */
    static String printable(String value) {
        String clean = value.replaceAll("[^\\x20-\\x7E]", "?");
        return clean.length() > 128 ? clean.substring(0, 128) : clean;
    }
}
