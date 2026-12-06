package com.specshield.agentgate.config;

import com.specshield.agentgate.web.ProblemResponses;
import com.specshield.agentgate.web.ProblemTypes;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * DNS-rebinding protection for the MCP endpoint (MCP Streamable HTTP transport: "if the Origin header is present and
 * invalid, servers MUST respond with HTTP 403"). A request without {@code Origin} (MCP clients outside a browser) or
 * with an allowlisted origin passes; any other origin, including {@code null} and several Origin headers, gets 403
 * problem+json before authentication.
 */
final class McpOriginFilter extends OncePerRequestFilter {

    private final Set<String> allowlist;
    private final ProblemResponses problems;

    McpOriginFilter(Set<String> allowlist, ProblemResponses problems) {
        this.allowlist = Set.copyOf(allowlist);
        this.problems = problems;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !(path.equals(SecurityConfig.MCP_ENDPOINT) || path.startsWith(SecurityConfig.MCP_ENDPOINT + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        List<String> origins = Collections.list(request.getHeaders(HttpHeaders.ORIGIN));
        if (origins.isEmpty()
                || (origins.size() == 1
                        && normalise(origins.getFirst())
                                .filter(allowlist::contains)
                                .isPresent())) {
            chain.doFilter(request, response);
            return;
        }
        problems.write(
                request,
                response,
                ProblemResponses.problem(
                        HttpStatus.FORBIDDEN,
                        ProblemTypes.FORBIDDEN,
                        "Forbidden",
                        "Requests to the MCP endpoint from this origin are not allowed.",
                        null));
    }

    /** scheme://host[:port] in lower case, default ports dropped; empty for anything that is not an http(s) origin. */
    static Optional<String> normalise(String origin) {
        try {
            URI uri = new URI(origin.strip());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!(scheme.equals("http") || scheme.equals("https")) || uri.getHost() == null) {
                return Optional.empty();
            }
            int port = uri.getPort();
            boolean defaultPort =
                    port == -1 || (scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443);
            return Optional.of(
                    scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (defaultPort ? "" : ":" + port));
        } catch (java.net.URISyntaxException e) {
            return Optional.empty();
        }
    }
}
