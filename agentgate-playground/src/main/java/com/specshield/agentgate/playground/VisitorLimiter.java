package com.specshield.agentgate.playground;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.TimeMeter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.OptionalLong;
import org.springframework.stereotype.Component;

/**
 * Runs per visitor, keyed by client IP: at most {@code runs-per-hour} in an hour and {@code runs-per-day} in a day. In
 * memory, per instance, like the MCP limits (ADR 0006); the daily budget is the global wall.
 */
@Component
class VisitorLimiter {

    private final PlaygroundProperties.Limits limits;
    private final TimeMeter time;
    private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofHours(25))
            .maximumSize(100_000)
            .build();

    VisitorLimiter(PlaygroundProperties properties, Clock clock) {
        this.limits = properties.limits();
        this.time = new ClockTimeMeter(clock);
    }

    /** Takes one run; empty if allowed, otherwise the seconds until the next run is allowed. */
    OptionalLong tryRun(String clientIp) {
        ConsumptionProbe probe = buckets.get(clientIp, k -> newBucket()).tryConsumeAndReturnRemaining(1);
        if (probe.isConsumed()) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(
                Math.max(1, Duration.ofNanos(probe.getNanosToWaitForRefill()).toSeconds() + 1));
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(l ->
                        l.capacity(limits.runsPerHour()).refillIntervally(limits.runsPerHour(), Duration.ofHours(1)))
                .addLimit(
                        l -> l.capacity(limits.runsPerDay()).refillIntervally(limits.runsPerDay(), Duration.ofDays(1)))
                .withCustomTimePrecision(time)
                .build();
    }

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
