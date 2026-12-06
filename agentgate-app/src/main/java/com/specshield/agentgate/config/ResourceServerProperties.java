package com.specshield.agentgate.config;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where AgentGate is reachable and who may call {@code /mcp} from a browser ({@code agentgate.security.*}).
 *
 * @param publicUrl the URL clients use, without a trailing slash, e.g. https://agentgate.labs.specshield.example. The
 *     two protected resources are {@code publicUrl + /mcp} and {@code publicUrl + /api}; tokens must name one of them
 *     as their audience.
 * @param allowedOrigins browser origins allowed on {@code /mcp} besides the public URL itself (e.g. MCP Inspector)
 */
@ConfigurationProperties("agentgate.security")
public record ResourceServerProperties(String publicUrl, List<String> allowedOrigins) {

    public ResourceServerProperties {
        publicUrl = publicUrl == null || publicUrl.isBlank() ? "http://127.0.0.1:8080" : publicUrl.strip();
        while (publicUrl.endsWith("/")) {
            publicUrl = publicUrl.substring(0, publicUrl.length() - 1);
        }
        allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
    }

    public String mcpResource() {
        return publicUrl + SecurityConfig.MCP_ENDPOINT;
    }

    public String apiResource() {
        return publicUrl + "/api";
    }

    /** RFC 9728 metadata of the MCP resource, the URL the 401 challenge on /mcp points to. */
    public String mcpMetadataUrl() {
        return publicUrl + SecurityConfig.WELL_KNOWN;
    }

    public String apiMetadataUrl() {
        return publicUrl + SecurityConfig.WELL_KNOWN + "/api";
    }

    /** The public URL's origin plus the configured ones, normalised (lower case, no default port, no slash). */
    public Set<String> originAllowlist() {
        Set<String> origins = new LinkedHashSet<>();
        McpOriginFilter.normalise(publicUrl).ifPresent(origins::add);
        allowedOrigins.stream()
                .map(o -> o.strip().toLowerCase(Locale.ROOT))
                .map(McpOriginFilter::normalise)
                .flatMap(java.util.Optional::stream)
                .forEach(origins::add);
        return Set.copyOf(origins);
    }
}
