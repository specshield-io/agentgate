package com.specshield.agentgate.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.application.AgentAuditLog;
import com.specshield.agentgate.application.AgentCall;
import com.specshield.agentgate.application.DemoData;
import com.specshield.agentgate.application.FeatureFlags;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class GuardrailTablesIT extends PersistenceTestSupport {

    static final UUID A = DemoData.TENANT_CEDAR;

    @Autowired
    FeatureFlags flags;

    @Autowired
    AgentAuditLog agentAudit;

    @Test
    @DisplayName("the kill switch is absent until a supervisor sets it, then updated in place")
    void featureFlags() {
        assertThat(flags.agentAccess(A)).isEmpty();
        Instant at = Instant.parse("2026-12-06T10:00:00Z");
        flags.saveAgentAccess(A, false, DemoData.supervisor(A), at);
        flags.saveAgentAccess(A, true, DemoData.supervisor(A), at.plusSeconds(5));
        assertThat(flags.agentAccess(A)).hasValueSatisfying(a -> {
            assertThat(a.enabled()).isTrue();
            assertThat(a.updatedAt()).isEqualTo(at.plusSeconds(5));
            assertThat(a.updatedBy()).isEqualTo(DemoData.supervisor(A));
        });
        assertThat(flags.agentAccess(DemoData.TENANT_BLUEWATER)).isEmpty();
    }

    @Test
    @DisplayName("agent_audit stores redacted arguments as JSON and is append-only")
    void agentAuditIsAppendOnly() {
        agentAudit.record(new AgentCall(
                A,
                Instant.parse("2026-12-06T10:00:00Z"),
                "test-client",
                DemoData.staff(A),
                "create_ticket",
                "a".repeat(64),
                "{\"title\":\"[text: 12 chars]\"}",
                "ok",
                12,
                "corr-1"));
        assertThat(jdbc.sql("SELECT args_redacted ->> 'title' FROM agent_audit WHERE tenant_id = ?")
                        .param(A)
                        .query(String.class)
                        .single())
                .isEqualTo("[text: 12 chars]");
        assertThatThrownBy(() ->
                        jdbc.sql("UPDATE agent_audit SET result_status = 'ok'").update())
                .rootCause()
                .hasMessageContaining("agent_audit is append-only: UPDATE is not allowed");
        assertThatThrownBy(() -> jdbc.sql("DELETE FROM agent_audit").update())
                .rootCause()
                .hasMessageContaining("agent_audit is append-only: DELETE is not allowed");
    }
}
