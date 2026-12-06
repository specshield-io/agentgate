package com.specshield.agentgate.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SuspiciousActivityMonitorTest {

    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-06T10:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    final TestClock clock = new TestClock();
    final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    final SuspiciousActivityMonitor monitor = new SuspiciousActivityMonitor(clock, meters);

    double count() {
        return meters.counter(SuspiciousActivityMonitor.METRIC).count();
    }

    @Test
    @DisplayName("AG-G05 three scope or validation errors within a minute increment the suspicious counter once")
    void threeWithinAMinute() {
        monitor.observe("c", ToolError.Kind.INSUFFICIENT_SCOPE);
        monitor.observe("c", ToolError.Kind.NOT_FOUND); // not a signal
        monitor.observe("c", ToolError.Kind.VALIDATION);
        monitor.observe("other", ToolError.Kind.INSUFFICIENT_SCOPE);
        assertThat(count()).isZero();
        clock.now = clock.now.plusSeconds(59);
        monitor.observe("c", ToolError.Kind.INSUFFICIENT_SCOPE);
        assertThat(count()).isEqualTo(1);
        // The window starts again.
        monitor.observe("c", ToolError.Kind.INSUFFICIENT_SCOPE);
        monitor.observe("c", ToolError.Kind.INSUFFICIENT_SCOPE);
        assertThat(count()).isEqualTo(1);
    }

    @Test
    @DisplayName("errors further apart than a minute do not add up; client ids are made printable for the log")
    void spreadOut() {
        for (int i = 0; i < 5; i++) {
            monitor.observe("slow", ToolError.Kind.VALIDATION);
            clock.now = clock.now.plusSeconds(31);
        }
        assertThat(count()).isZero();
        assertThat(SuspiciousActivityMonitor.printable("evil\nINFO fake line\u0007"))
                .isEqualTo("evil?INFO fake line?");
        assertThat(SuspiciousActivityMonitor.printable("x".repeat(300))).hasSize(128);
    }
}
