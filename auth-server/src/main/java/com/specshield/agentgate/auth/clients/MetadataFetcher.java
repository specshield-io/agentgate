package com.specshield.agentgate.auth.clients;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/** Fetches a client metadata document. Production: {@link HttpsMetadataFetcher}. */
public interface MetadataFetcher {

    /** @param maxAge the response's Cache-Control max-age, if any */
    record Fetched(byte[] body, Optional<Duration> maxAge) {}

    Fetched fetch(URI url) throws IOException;
}
