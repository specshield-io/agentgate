package com.specshield.agentgate.application;

import java.time.Instant;

public record StoredIdempotencyKey(String requestHash, boolean completed, StoredResponse response, Instant expiresAt) {}
