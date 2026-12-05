package com.specshield.agentgate.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Idempotency key storage. A key belongs to one caller in one tenant: the same key sent by another caller is a
 * different key, so nobody can replay someone else's response. Every method runs in, and commits, its own transaction.
 */
public interface IdempotencyKeys {

    /** INSERT ... ON CONFLICT DO NOTHING. Returns true if this call created the IN_PROGRESS row. */
    boolean insertIfAbsent(UUID tenantId, String caller, String key, String requestHash, Instant now, Instant expires);

    Optional<StoredIdempotencyKey> find(UUID tenantId, String caller, String key);

    /** Stores the response and marks the key COMPLETED. Returns false if the row was not IN_PROGRESS. */
    boolean complete(UUID tenantId, String caller, String key, StoredResponse response);

    /** Deletes the row if it is still IN_PROGRESS, so the client may retry. */
    void deleteInProgress(UUID tenantId, String caller, String key);

    /** Deletes this key if it has expired at {@code now}. */
    void deleteIfExpired(UUID tenantId, String caller, String key, Instant now);

    /** Deletes every expired key, in every tenant (housekeeping). Returns the number deleted. */
    int deleteExpired(Instant now);
}
