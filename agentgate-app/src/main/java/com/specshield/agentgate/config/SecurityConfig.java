package com.specshield.agentgate.config;

import com.specshield.agentgate.web.ProblemResponses;
import com.specshield.agentgate.web.ProblemTypes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;

/**
 * The only place access rules live (AGENTS.md). Deny by default.
 *
 * <ul>
 *   <li>Public: health and info, {@code GET /api/v1/meta}, the OpenAPI document and Swagger UI, the portal's static
 *       files and the error page.
 *   <li>Bearer JWT from the AgentGate authorization server: everything else under {@code /api/} and the MCP endpoint
 *       {@code /mcp}. Signature, expiry and issuer are validated (Spring Boot resource-server configuration).
 *   <li>Every other path: 403.
 * </ul>
 *
 * <p>Ticket endpoints need a scope: {@code tickets:read} to read, {@code tickets:write} to create, work, comment and
 * cancel, {@code tickets:assign} to assign. Who the caller is comes from {@link JwtCallerSource}.
 *
 * <p>Anonymous or invalid-token requests to a protected path get 401 with {@code WWW-Authenticate: Bearer}; a valid
 * token without the needed scope gets 403 ({@code insufficient_scope}). Both carry a problem+json body. Audience
 * binding (RFC 8707), Protected Resource Metadata (RFC 9728), per-tool scopes and the {@code Origin} check on
 * {@code /mcp} are added with the B3 security work.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    public static final String MCP_ENDPOINT = "/mcp";

    static final String READ = "SCOPE_tickets:read";
    static final String WRITE = "SCOPE_tickets:write";
    static final String ASSIGN = "SCOPE_tickets:assign";

    /** Only this origin may supply scripts, styles, images and API calls; nothing may frame the pages. */
    public static final String CONTENT_SECURITY_POLICY =
            "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline';"
                    + " img-src 'self' data:; font-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'self';"
                    + " form-action 'self'; frame-ancestors 'none'";

    public static final String PERMISSIONS_POLICY = "camera=(), microphone=(), geolocation=(), payment=(), usb=()";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ProblemResponses problems) throws Exception {
        BearerTokenAuthenticationEntryPoint bearerChallenge = new BearerTokenAuthenticationEntryPoint();
        BearerTokenAccessDeniedHandler bearerDenied = new BearerTokenAccessDeniedHandler();

        http.authorizeHttpRequests(auth -> auth.requestMatchers(
                                "/actuator/health",
                                "/actuator/health/**",
                                "/actuator/info",
                                "/api/v1/meta",
                                "/v3/api-docs",
                                "/v3/api-docs/**",
                                "/swagger-ui.html",
                                "/swagger-ui/**",
                                "/error",
                                "/",
                                "/index.html")
                        .permitAll()
                        // Scopes per endpoint. Roles, tenant and HUMAN-only rules are checked by the application
                        // services (TicketPolicy), the same for REST and MCP.
                        .requestMatchers(HttpMethod.GET, "/api/v1/tickets", "/api/v1/tickets/**")
                        .hasAuthority(READ)
                        .requestMatchers(HttpMethod.GET, "/api/v1/approvals", "/api/v1/audit")
                        .hasAuthority(READ)
                        .requestMatchers(HttpMethod.POST, "/api/v1/tickets/*/assign")
                        .hasAuthority(ASSIGN)
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/v1/tickets",
                                "/api/v1/tickets/*/start",
                                "/api/v1/tickets/*/request-completion",
                                "/api/v1/tickets/*/cancel",
                                "/api/v1/tickets/*/comments")
                        .hasAuthority(WRITE)
                        // Deliberately no scope grants a decision: only a HUMAN SUPERVISOR may decide
                        // (ApprovalService).
                        .requestMatchers("/api/**", MCP_ENDPOINT, MCP_ENDPOINT + "/**")
                        .authenticated()
                        .anyRequest()
                        .denyAll())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Bearer tokens in a header, no cookies: CSRF does not apply to the API or the MCP endpoint.
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**", MCP_ENDPOINT, MCP_ENDPOINT + "/**"))
                .oauth2ResourceServer(rs -> rs.jwt(Customizer.withDefaults())
                        .authenticationEntryPoint(
                                (request, response, e) -> unauthorized(bearerChallenge, problems, request, response, e))
                        .accessDeniedHandler(
                                (request, response, e) -> forbidden(bearerDenied, problems, request, response, e)))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(
                                (request, response, e) -> unauthorized(bearerChallenge, problems, request, response, e))
                        .accessDeniedHandler(
                                (request, response, e) -> forbidden(bearerDenied, problems, request, response, e)))
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .headers(headers -> headers
                        // Sent on every response, not only over HTTPS: TLS ends at the proxy in front of us.
                        .httpStrictTransportSecurity(hsts -> hsts.requestMatcher(AnyRequestMatcher.INSTANCE)
                                .includeSubDomains(true)
                                .maxAgeInSeconds(31_536_000))
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
                        .crossOriginOpenerPolicy(coop ->
                                coop.policy(CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy.SAME_ORIGIN))
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy", PERMISSIONS_POLICY))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)));
        return http.build();
    }

    /** Paths where a bearer token can help; anonymous requests elsewhere get 403 rather than a challenge. */
    static boolean tokenProtected(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/api/") || path.equals(MCP_ENDPOINT) || path.startsWith(MCP_ENDPOINT + "/");
    }

    private static void unauthorized(
            BearerTokenAuthenticationEntryPoint challenge,
            ProblemResponses problems,
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException e)
            throws IOException {
        if (!tokenProtected(request)) {
            writeForbidden(problems, request, response);
            return;
        }
        // Sets 401 and an RFC 6750 WWW-Authenticate header (with error="invalid_token" when a token was rejected).
        challenge.commence(request, response, e);
        problems.write(
                request,
                response,
                ProblemResponses.problem(
                        HttpStatus.UNAUTHORIZED,
                        ProblemTypes.UNAUTHORIZED,
                        "Authentication required",
                        "This resource needs a valid bearer token from the AgentGate authorization server.",
                        null));
    }

    private static void forbidden(
            BearerTokenAccessDeniedHandler denied,
            ProblemResponses problems,
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException e)
            throws IOException {
        if (tokenProtected(request)) {
            // Sets 403 and WWW-Authenticate with error="insufficient_scope" for bearer-token requests.
            denied.handle(request, response, e);
        }
        writeForbidden(problems, request, response);
    }

    private static void writeForbidden(
            ProblemResponses problems, HttpServletRequest request, HttpServletResponse response) throws IOException {
        problems.write(
                request,
                response,
                ProblemResponses.problem(
                        HttpStatus.FORBIDDEN,
                        ProblemTypes.FORBIDDEN,
                        "Forbidden",
                        "This resource is not available.",
                        null));
    }
}
