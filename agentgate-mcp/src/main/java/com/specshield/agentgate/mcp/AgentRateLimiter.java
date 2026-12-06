package com.specshield.agentgate.mcp;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.specshield.agentgate.application.Caller;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.stereotype.Component;

/**
 * Token buckets per agent: one per OAuth client acting for one subject (tenant, user, client). Every tool call takes a
 * token from the calls bucket; write tools also from the writes bucket. Both refill completely once a minute, so the
 * 31st call within a minute is refused whatever the timing. Buckets live in this instance's memory (the demo runs one
 * app instance; several instances would each allow the limit).
 */
@Component
public class AgentRateLimiter {

    private final McpProperties properties;
    private final TimeMeter time;
    private final Cache<String, Buckets> buckets = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(5))
            .maximumSize(100_000)
            .build();

    public AgentRateLimiter(McpProperties properties, Clock clock) {
        this.properties = properties;
        this.time = new ClockTimeMeter(clock);
    }

    /** Takes the tokens or throws {@link ToolError.Kind#RATE_LIMITED} saying when to retry. */
    void acquire(Caller caller, boolean write) {
        Buckets b = buckets.get(caller.tenantId() + "/" + caller.key(), k -> newBuckets());
        refuseUnless(b.calls().tryConsumeAndReturnRemaining(1), properties.callsPerMinute() + " tool calls");
        if (write) {
            refuseUnless(b.writes().tryConsumeAndReturnRemaining(1), properties.writesPerMinute() + " writes");
        }
    }

    private static void refuseUnless(ConsumptionProbe probe, String limit) {
        if (!probe.isConsumed()) {
            long seconds = Math.max(
                    1, Duration.ofNanos(probe.getNanosToWaitForRefill()).toSeconds() + 1);
            throw new ToolError(
                    ToolError.Kind.RATE_LIMITED,
                    "Too many requests: at most " + limit + " per minute for this client and user. retry_after: "
                            + seconds + " seconds.");
        }
    }

    private Buckets newBuckets() {
        return new Buckets(bucket(properties.callsPerMinute()), bucket(properties.writesPerMinute()));
    }

    private Bucket bucket(int perMinute) {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(perMinute).refillIntervally(perMinute, Duration.ofMinutes(1)))
                .withCustomTimePrecision(time)
                .build();
    }

    private record Buckets(Bucket calls, Bucket writes) {}

    /** Bucket4j time from the injected clock (AGENTS.md: no wall-clock reads in production code). */
    private record ClockTimeMeter(Clock clock) implements TimeMeter {
        @Override
        public long currentTimeNanos() {
            Instant now = clock.instant();
            return now.getEpochSecond() * 1_000_000_000L + now.getNano();
        }

        @Override
        public boolean isWallClockBased() {
            return true;
        }
    }
}
