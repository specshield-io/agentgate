package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.AgentAuditLog;
import com.specshield.agentgate.application.AgentCall;
import java.sql.Timestamp;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Appends to {@code agent_audit} in its own transaction, so a failed tool call is recorded too. */
@Component
@Transactional(propagation = Propagation.REQUIRES_NEW)
class JdbcAgentAuditLog implements AgentAuditLog {

    private final JdbcClient jdbc;

    JdbcAgentAuditLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(AgentCall call) {
        jdbc.sql("""
                        INSERT INTO agent_audit (tenant_id, at, client_id, subject, tool, args_sha256, args_redacted,
                                                 result_status, latency_ms, correlation_id)
                        VALUES (:tenantId, :at, :clientId, :subject, :tool, :sha, CAST(:redacted AS jsonb),
                                :status, :latency, :correlationId)""")
                .param("tenantId", call.tenantId())
                .param("at", Timestamp.from(call.at()))
                .param("clientId", call.clientId())
                .param("subject", call.subject())
                .param("tool", call.tool())
                .param("sha", call.argsSha256())
                .param("redacted", call.argsRedactedJson())
                .param("status", call.resultStatus())
                .param("latency", (int) Math.min(Integer.MAX_VALUE, call.latencyMs()))
                .param("correlationId", call.correlationId())
                .update();
    }
}
