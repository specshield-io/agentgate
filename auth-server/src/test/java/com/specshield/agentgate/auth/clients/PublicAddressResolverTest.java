package com.specshield.agentgate.auth.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.specshield.agentgate.auth.config.AuthProperties;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PublicAddressResolverTest {

    private static InetAddress ip(String literal) throws UnknownHostException {
        return InetAddress.getByName(literal);
    }

    @Test
    @DisplayName("returns the looked-up addresses when every one is public")
    void publicAddressesPass() throws Exception {
        InetAddress a = ip("93.184.215.14");
        InetAddress b = ip("2606:2800:21f:cb07:6820:80da:af6b:8b2c");
        PublicAddressResolver resolver = new PublicAddressResolver(host -> new InetAddress[] {a, b});
        assertThat(resolver.resolve("client.test")).containsExactly(a, b);
    }

    @Test
    @DisplayName("refuses a host if any one of its addresses is not public")
    void anyPrivateAddressRefuses() {
        PublicAddressResolver resolver =
                new PublicAddressResolver(host -> new InetAddress[] {ip("93.184.215.14"), ip("10.0.0.5")});
        assertThatThrownBy(() -> resolver.resolve("client.test"))
                .isInstanceOf(UnknownHostException.class)
                .hasMessageContaining("public address");
    }

    @Test
    @DisplayName("refuses a host with no addresses, and never does a reverse lookup")
    void emptyAndCanonical() {
        PublicAddressResolver resolver = new PublicAddressResolver(host -> new InetAddress[0]);
        assertThatThrownBy(() -> resolver.resolve("client.test")).isInstanceOf(UnknownHostException.class);
        assertThat(resolver.resolveCanonicalHostname("client.test")).isEqualTo("client.test");
    }

    @Test
    @DisplayName("the fetcher resolves the host once, through the resolver, and refuses before connecting")
    void fetcherUsesTheResolverOnce() throws IOException {
        List<String> lookups = new ArrayList<>();
        PublicAddressResolver resolver = new PublicAddressResolver(host -> {
            lookups.add(host);
            return new InetAddress[] {ip("127.0.0.1")}; // a rebinding answer: internal
        });
        var settings = new AuthProperties.ClientMetadataDocuments(true, null, Duration.ofSeconds(2), 0, 0);
        try (HttpsMetadataFetcher fetcher = new HttpsMetadataFetcher(settings, resolver)) {
            assertThatThrownBy(() -> fetcher.fetch(URI.create("https://client.test/metadata.json")))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("public address");
        }
        assertThat(lookups).containsExactly("client.test");
    }
}
