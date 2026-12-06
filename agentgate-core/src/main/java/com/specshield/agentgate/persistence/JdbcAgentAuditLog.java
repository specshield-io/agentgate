package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.AgentAuditLog;
import com.specshield.agentgate.application.AgentCall;
import com.specshield.agentgate.application.PageQuery;
import com.specshield.agentgate.application.PageResult;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Appends to {@code agent_audit} in its own transaction, so a failed tool call is recorded too. */
@Component
class JdbcAgentAuditLog implements AgentAuditLog {

    private final JdbcClient jdbc;

    JdbcAgentAuditLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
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

    @Override
    @Transactional(readOnly = true)
    public PageResult<AgentCall> search(UUID tenantId, String clientId, PageQuery page) {
        SqlFilter where = new SqlFilter(tenantId).and("client_id = :clientId", "clientId", clientId);
        long total = jdbc.sql("SELECT count(*) FROM agent_audit" + where.where())
                .params(where.params())
                .query(Long.class)
                .single();
        List<AgentCall> items = total == 0
                ? List.of()
                : jdbc.sql("""
                                SELECT tenant_id, at, client_id, subject, tool, args_sha256, args_redacted::text AS args,
                                       result_status, latency_ms, correlation_id
                                FROM agent_audit""" + where.where() + " ORDER BY id DESC LIMIT :limit OFFSET :offset")
                        .params(where.params())
                        .param("limit", page.size())
                        .param("offset", page.offset())
                        .query((rs, _) -> new AgentCall(
                                rs.getObject("tenant_id", UUID.class),
                                rs.getTimestamp("at").toInstant(),
                                rs.getString("client_id"),
                                rs.getObject("subject", UUID.class),
                                rs.getString("tool"),
                                rs.getString("args_sha256"),
                                rs.getString("args"),
                                rs.getString("result_status"),
                                rs.getLong("latency_ms"),
                                rs.getString("correlation_id")))
                        .list();
        return new PageResult<>(items, page.page(), page.size(), total);
    }
}
