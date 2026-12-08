package com.specshield.agentgate.auth.clients;

import com.specshield.agentgate.auth.config.AuthProperties;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.util.Timeout;

/**
 * Fetches client metadata documents over HTTPS with SSRF limits: https on the default port only, no redirects, no
 * proxy, short timeouts and a size cap.
 *
 * <p>The host name is resolved exactly once, by {@link PublicAddressResolver}: the fetch is refused unless every address
 * is public, and the connection goes only to those checked addresses. A DNS answer that changes between the check and
 * the connection (DNS rebinding) therefore cannot redirect the fetch to an internal address. TLS still verifies the
 * certificate against the host name in the URL.
 */
public class HttpsMetadataFetcher implements MetadataFetcher, AutoCloseable {

    private static final Pattern MAX_AGE = Pattern.compile("max-age=(\\d{1,9})(?!\\d)");

    private final CloseableHttpClient http;
    private final int maxBytes;

    public HttpsMetadataFetcher(AuthProperties.ClientMetadataDocuments settings) {
        this(settings, new PublicAddressResolver());
    }

    HttpsMetadataFetcher(AuthProperties.ClientMetadataDocuments settings, PublicAddressResolver resolver) {
        this.maxBytes = settings.maxBytes();
        Timeout timeout = Timeout.of(settings.timeout());
        this.http = HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setDnsResolver(resolver)
                        .setDefaultConnectionConfig(ConnectionConfig.custom()
                                .setConnectTimeout(timeout)
                                .setSocketTimeout(timeout)
                                .build())
                        .build())
                .setDefaultRequestConfig(
                        RequestConfig.custom().setResponseTimeout(timeout).build())
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .disableAuthCaching()
                .build();
    }

    @Override
    public Fetched fetch(URI url) throws IOException {
        if (!"https".equals(url.getScheme()) || (url.getPort() != -1 && url.getPort() != 443)) {
            throw new IOException("only https on port 443");
        }
        HttpGet request = new HttpGet(url);
        request.setHeader("Accept", "application/json");
        return http.execute(request, response -> {
            if (response.getCode() != 200) {
                throw new IOException("metadata document answered " + response.getCode());
            }
            Header contentType = response.getFirstHeader("Content-Type");
            String type = contentType == null ? "application/json" : contentType.getValue();
            if (!type.toLowerCase(Locale.ROOT).contains("json")) {
                throw new IOException("metadata document is not JSON");
            }
            HttpEntity entity = response.getEntity();
            byte[] bytes;
            try (InputStream body = entity == null ? InputStream.nullInputStream() : entity.getContent()) {
                bytes = body.readNBytes(maxBytes + 1);
            }
            if (bytes.length > maxBytes) {
                throw new IOException("metadata document larger than " + maxBytes + " bytes");
            }
            Header cacheControl = response.getFirstHeader("Cache-Control");
            return new Fetched(bytes, maxAge(cacheControl == null ? "" : cacheControl.getValue()));
        });
    }

    @Override
    public void close() throws IOException {
        http.close();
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
