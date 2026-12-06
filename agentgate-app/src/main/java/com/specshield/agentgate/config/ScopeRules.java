package com.specshield.agentgate.config;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Which scope each protected path needs. One table, used both for the access rules ({@link SecurityConfig}) and for the
 * {@code scope} in the 401 and 403 challenges, so the two cannot disagree. First match wins.
 *
 * <p>Deliberately no scope grants an approval decision: only a human supervisor decides (ApprovalService).
 */
final class ScopeRules {

    static final String READ = "tickets:read";
    static final String WRITE = "tickets:write";
    static final String ASSIGN = "tickets:assign";

    record Rule(HttpMethod method, List<String> patterns, String scope) {
        RequestMatcher[] matchers() {
            return patterns.stream()
                    .map(p -> (RequestMatcher)
                            PathPatternRequestMatcher.withDefaults().matcher(method, p))
                    .toArray(RequestMatcher[]::new);
        }

        boolean matches(HttpServletRequest request) {
            for (RequestMatcher m : matchers()) {
                if (m.matches(request)) {
                    return true;
                }
            }
            return false;
        }
    }

    static final List<Rule> RULES = List.of(
            new Rule(HttpMethod.GET, List.of("/api/v1/tickets", "/api/v1/tickets/**"), READ),
            new Rule(
                    HttpMethod.GET,
                    List.of(
                            "/api/v1/approvals",
                            "/api/v1/audit",
                            "/api/v1/audit/**",
                            "/api/v1/agent-activity",
                            "/api/v1/me",
                            "/api/v1/people",
                            "/api/v1/technicians"),
                    READ),
            new Rule(HttpMethod.POST, List.of("/api/v1/tickets/*/assign"), ASSIGN),
            new Rule(
                    HttpMethod.POST,
                    List.of(
                            "/api/v1/tickets",
                            "/api/v1/tickets/*/start",
                            "/api/v1/tickets/*/request-completion",
                            "/api/v1/tickets/*/cancel",
                            "/api/v1/tickets/*/comments"),
                    WRITE),
            // Any MCP request needs at least read access; per-tool scopes are checked by the tools (B4).
            new Rule(null, List.of(SecurityConfig.MCP_ENDPOINT, SecurityConfig.MCP_ENDPOINT + "/**"), READ));

    private ScopeRules() {}

    /** The scope the request needs, if a rule covers it. */
    static Optional<String> requiredScope(HttpServletRequest request) {
        return RULES.stream().filter(r -> r.matches(request)).map(Rule::scope).findFirst();
    }
}
