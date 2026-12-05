package com.specshield.agentgate.persistence;

import com.specshield.agentgate.application.IdempotencyKeys;
import com.specshield.agentgate.application.StoredIdempotencyKey;
import com.specshield.agentgate.application.StoredResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Every statement names tenant_id, caller and key (except the cross-tenant expiry purge); each commits on its own. */
@Component
@Transactional(propagation = Propagation.REQUIRES_NEW)
class JdbcIdempotencyKeys implements IdempotencyKeys {

    private static final String KEY = "tenant_id = :tenantId AND caller = :caller AND idempotency_key = :key";

    private final JdbcClient jdbc;

    JdbcIdempotencyKeys(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertIfAbsent(
            UUID tenantId, String caller, String key, String requestHash, Instant now, Instant expires) {
        return jdbc.sql("""
                        INSERT INTO idempotency_keys
                          (tenant_id, caller, idempotency_key, request_hash, state, created_at, expires_at)
                        VALUES (:tenantId, :caller, :key, :hash, 'IN_PROGRESS', :now, :expires)
                        ON CONFLICT DO NOTHING""")
                        .param("tenantId", tenantId)
                        .param("caller", caller)
                        .param("key", key)
                        .param("hash", requestHash)
                        .param("now", Timestamp.from(now))
                        .param("expires", Timestamp.from(expires))
                        .update()
                == 1;
    }

    @Override
    public Optional<StoredIdempotencyKey> find(UUID tenantId, String caller, String key) {
        return jdbc.sql("""
                        SELECT request_hash, state, response_status, response_body, response_content_type,
                               response_location, expires_at
                        FROM idempotency_keys""" + " WHERE " + KEY)
                .param("tenantId", tenantId)
                .param("caller", caller)
                .param("key", key)
                .query((rs, n) -> {
                    boolean completed = "COMPLETED".equals(rs.getString("state"));
                    StoredResponse response = completed
                            ? new StoredResponse(
                                    rs.getInt("response_status"),
                                    rs.getBytes("response_body"),
                                    rs.getString("response_content_type"),
                                    rs.getString("response_location"))
                            : null;
                    return new StoredIdempotencyKey(
                            rs.getString("request_hash"),
                            completed,
                            response,
                            rs.getTimestamp("expires_at").toInstant());
                })
                .optional();
    }

    @Override
    public boolean complete(UUID tenantId, String caller, String key, StoredResponse response) {
        return jdbc.sql("""
                        UPDATE idempotency_keys SET state = 'COMPLETED', response_status = :status,
                          response_body = :body, response_content_type = :contentType, response_location = :location
                        WHERE state = 'IN_PROGRESS'""" + " AND " + KEY)
                        .param("status", response.status())
                        .param("body", response.body())
                        .param("contentType", response.contentType())
                        .param("location", response.location())
                        .param("tenantId", tenantId)
                        .param("caller", caller)
                        .param("key", key)
                        .update()
                == 1;
    }

    @Override
    public void deleteInProgress(UUID tenantId, String caller, String key) {
        jdbc.sql("DELETE FROM idempotency_keys WHERE state = 'IN_PROGRESS' AND " + KEY)
                .param("tenantId", tenantId)
                .param("caller", caller)
                .param("key", key)
                .update();
    }

    @Override
    public void deleteIfExpired(UUID tenantId, String caller, String key, Instant now) {
        jdbc.sql("DELETE FROM idempotency_keys WHERE expires_at <= :now AND " + KEY)
                .param("now", Timestamp.from(now))
                .param("tenantId", tenantId)
                .param("caller", caller)
                .param("key", key)
                .update();
    }

    @Override
    public int deleteExpired(Instant now) {
        return jdbc.sql("DELETE FROM idempotency_keys WHERE expires_at <= :now")
                .param("now", Timestamp.from(now))
                .update();
    }
}
