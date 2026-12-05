package com.specshield.agentgate.application;

/** A response kept for replay under an idempotency key. */
public record StoredResponse(int status, byte[] body, String contentType, String location) {

    public StoredResponse {
        body = body == null ? new byte[0] : body.clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }
}
