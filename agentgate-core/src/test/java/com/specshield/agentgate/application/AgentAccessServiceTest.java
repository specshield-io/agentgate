package com.specshield.agentgate.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.domain.Actor;
import com.specshield.agentgate.domain.NotPermittedException;
import com.specshield.agentgate.domain.Role;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AgentAccessServiceTest {

    static final UUID TENANT = UUID.randomUUID();
    static final Actor SUPERVISOR = Actor.human(TENANT, UUID.randomUUID(), Role.SUPERVISOR);

    /** A clock the test moves. */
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

    /** Counts reads, so the test sees what the cache saves. */
    static final class InMemoryFlags implements FeatureFlags {
        final Map<UUID, AgentAccess> values = new HashMap<>();
        int reads;

        @Override
        public Optional<AgentAccess> agentAccess(UUID tenantId) {
            reads++;
            return Optional.ofNullable(values.get(tenantId));
        }

        @Override
        public void saveAgentAccess(UUID tenantId, boolean enabled, UUID userId, Instant at) {
            values.put(tenantId, new AgentAccess(enabled, at, userId));
        }
    }

    final TestClock clock = new TestClock();
    final InMemoryFlags flags = new InMemoryFlags();
    final AgentAccessService service = new AgentAccessService(flags, clock);

    @Test
    @DisplayName("enabled by default; the answer is cached for less than one second, then read again")
    void cachedForAtMostOneSecond() {
        assertThat(service.enabled(TENANT)).isTrue();
        assertThat(service.enabled(TENANT)).isTrue();
        assertThat(flags.reads).isEqualTo(1);

        // Another instance switches access off; this one notices within a second.
        flags.saveAgentAccess(TENANT, false, SUPERVISOR.userId(), clock.now);
        clock.now = clock.now.plus(Duration.ofMillis(999));
        assertThat(service.enabled(TENANT)).isTrue();
        clock.now = clock.now.plus(Duration.ofMillis(1));
        assertThat(service.enabled(TENANT)).isFalse();
        assertThat(flags.reads).isEqualTo(2);
    }

    @Test
    @DisplayName("a change on this instance takes effect at once; it records who and when")
    void changeEvictsTheCache() {
        assertThat(service.enabled(TENANT)).isTrue();
        AgentAccess off = service.change(SUPERVISOR, false);
        assertThat(off).isEqualTo(new AgentAccess(false, clock.now, SUPERVISOR.userId()));
        assertThat(service.enabled(TENANT)).isFalse();
        assertThat(service.get(SUPERVISOR).enabled()).isFalse();
        service.change(SUPERVISOR, true);
        assertThat(service.enabled(TENANT)).isTrue();
    }

    @Test
    @DisplayName("staff cannot read it; agents, even for a supervisor, cannot change it")
    void policy() {
        Actor staff = Actor.human(TENANT, UUID.randomUUID(), Role.STAFF);
        Actor agent = Actor.agent(TENANT, SUPERVISOR.userId(), Role.SUPERVISOR, "c", Set.of("tickets:write"));
        assertThatThrownBy(() -> service.get(staff)).isInstanceOf(NotPermittedException.class);
        assertThatThrownBy(() -> service.change(agent, false)).isInstanceOf(NotPermittedException.class);
        assertThat(flags.values).isEmpty();
    }
}
