package com.specshield.agentgate.mcp;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.application.Caller;
import com.specshield.agentgate.domain.ActorType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AgentRateLimiterTest {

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
    final AgentRateLimiter limiter = new AgentRateLimiter(new McpProperties(null, null, null), clock);
    final UUID tenant = UUID.randomUUID();
    final UUID user = UUID.randomUUID();

    Caller caller(String client) {
        return new Caller(tenant, user, ActorType.AGENT, client, Set.of("tickets:read"));
    }

    @Test
    @DisplayName("AG-M09 the 31st call in a minute is rate_limited with retry_after; another client is unaffected")
    void callsPerMinute() {
        for (int i = 0; i < 30; i++) {
            limiter.acquire(caller("a"), false);
        }
        clock.now = clock.now.plusSeconds(20);
        assertThatThrownBy(() -> limiter.acquire(caller("a"), false))
                .isInstanceOfSatisfying(
                        ToolError.class,
                        e -> org.assertj.core.api.Assertions.assertThat(e.kind())
                                .isEqualTo(ToolError.Kind.RATE_LIMITED))
                .hasMessageContaining("at most 30 tool calls per minute")
                .hasMessageContaining("retry_after: 41 seconds");
        assertThatCode(() -> limiter.acquire(caller("b"), false)).doesNotThrowAnyException();
        // A new minute refills the bucket.
        clock.now = clock.now.plus(Duration.ofSeconds(40));
        assertThatCode(() -> limiter.acquire(caller("a"), false)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("the 6th write in a minute is rate_limited; reads still pass")
    void writesPerMinute() {
        for (int i = 0; i < 5; i++) {
            limiter.acquire(caller("w"), true);
        }
        assertThatThrownBy(() -> limiter.acquire(caller("w"), true))
                .hasMessageContaining("at most 5 writes per minute");
        assertThatCode(() -> limiter.acquire(caller("w"), false)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("limits must be positive")
    void properties() {
        assertThatThrownBy(() -> new McpProperties(null, 0, 5)).hasMessageContaining("callsPerMinute");
        org.assertj.core.api.Assertions.assertThat(new McpProperties("https://x.invalid/a", 7, 2))
                .satisfies(p -> {
                    org.assertj.core.api.Assertions.assertThat(p.reviewUrlBase())
                            .isEqualTo("https://x.invalid/a/");
                    org.assertj.core.api.Assertions.assertThat(p.callsPerMinute())
                            .isEqualTo(7);
                });
    }
}
