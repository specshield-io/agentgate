package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.AgentAccess;
import com.specshield.agentgate.application.FeatureFlags;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Feature flags by tenant; every statement names tenant_id. */
@Component
class JdbcFeatureFlags implements FeatureFlags {

    static final String AGENT_ACCESS = "agent_access_enabled";

    private final JdbcClient jdbc;

    JdbcFeatureFlags(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<AgentAccess> agentAccess(UUID tenantId) {
        return jdbc.sql("""
                        SELECT enabled, updated_at, updated_by_user_id FROM feature_flags
                        WHERE tenant_id = :tenantId AND flag = :flag""")
                .param("tenantId", tenantId)
                .param("flag", AGENT_ACCESS)
                // A result-set extractor, not a row mapper: (tenant_id, flag) is the primary key, so there is at most
                // one
                // row, and no unused row-number parameter (CodeQL java/unused-parameter also flags `_`).
                .query((ResultSetExtractor<Optional<AgentAccess>>) rs -> rs.next()
                        ? Optional.of(new AgentAccess(
                                rs.getBoolean("enabled"),
                                rs.getTimestamp("updated_at").toInstant(),
                                rs.getObject("updated_by_user_id", UUID.class)))
                        : Optional.empty());
    }

    @Override
    public void saveAgentAccess(UUID tenantId, boolean enabled, UUID userId, Instant at) {
        jdbc.sql("""
                        INSERT INTO feature_flags (tenant_id, flag, enabled, updated_at, updated_by_user_id)
                        VALUES (:tenantId, :flag, :enabled, :at, :userId)
                        ON CONFLICT (tenant_id, flag) DO UPDATE
                        SET enabled = EXCLUDED.enabled, updated_at = EXCLUDED.updated_at,
                            updated_by_user_id = EXCLUDED.updated_by_user_id""")
                .param("tenantId", tenantId)
                .param("flag", AGENT_ACCESS)
                .param("enabled", enabled)
                .param("at", Timestamp.from(at))
                .param("userId", userId)
                .update();
    }
}
