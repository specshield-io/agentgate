package com.specshield.agentgate.auth.clients;

import com.specshield.agentgate.auth.config.AuthProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fetches client metadata documents over HTTPS with SSRF limits: https on the default port only, every resolved
 * address must be public ({@link PublicAddressGuard}), no redirects, short timeouts and a size cap.
 *
 * <p>Known limitation: the address check and the connection resolve the name separately, so a DNS rebinding attacker
 * could still win the race. Timeouts, the size cap, https-only and no redirects bound what that can reach.
 */
public class HttpsMetadataFetcher implements MetadataFetcher {

    private static final Pattern MAX_AGE = Pattern.compile("max-age=(\\d{1,9})(?!\\d)");

    private final HttpClient http;
    private final Duration timeout;
    private final int maxBytes;

    public HttpsMetadataFetcher(AuthProperties.ClientMetadataDocuments settings) {
        this.timeout = settings.timeout();
        this.maxBytes = settings.maxBytes();
        this.http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(timeout)
                .build();
    }

    @Override
    public Fetched fetch(URI url) throws IOException {
        if (!"https".equals(url.getScheme()) || (url.getPort() != -1 && url.getPort() != 443)) {
            throw new IOException("only https on port 443");
        }
        for (InetAddress address : InetAddress.getAllByName(url.getHost())) {
            if (!PublicAddressGuard.isPublic(address)) {
                throw new IOException("metadata host does not resolve to a public address");
            }
        }
        HttpRequest request = HttpRequest.newBuilder(url)
                .timeout(timeout)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<InputStream> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
        try (InputStream body = response.body()) {
            if (response.statusCode() != 200) {
                throw new IOException("metadata document answered " + response.statusCode());
            }
            String type = response.headers().firstValue("Content-Type").orElse("application/json");
            if (!type.toLowerCase(Locale.ROOT).contains("json")) {
                throw new IOException("metadata document is not JSON");
            }
            byte[] bytes = body.readNBytes(maxBytes + 1);
            if (bytes.length > maxBytes) {
                throw new IOException("metadata document larger than " + maxBytes + " bytes");
            }
            return new Fetched(
                    bytes, maxAge(response.headers().firstValue("Cache-Control").orElse("")));
        }
    }

    static Optional<Duration> maxAge(String cacheControl) {
        String value = cacheControl.toLowerCase(Locale.ROOT);
        if (value.contains("no-store") || value.contains("no-cache")) {
            return Optional.of(Duration.ZERO);
        }
        Matcher m = MAX_AGE.matcher(value);
        if (!m.find()) {
            return Optional.empty();
        }
        try {
            // At most 9 digits by the pattern; longer values are ignored (the cache TTL cap applies anyway).
            return Optional.of(Duration.ofSeconds(Integer.parseInt(m.group(1))));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
