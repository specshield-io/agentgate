package com.specshield.agentgate.config;

import com.specshield.agentgate.portal.PortalRoutes;
import com.specshield.agentgate.web.ProblemResponses;
import com.specshield.agentgate.web.ProblemTypes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

/**
 * The only place access rules live (AGENTS.md). Deny by default.
 *
 * <ul>
 *   <li>Public: health and info, {@code GET /api/v1/meta}, the OpenAPI document and Swagger UI, the portal's static
 *       files, the error page and the Protected Resource Metadata documents (RFC 9728).
 *   <li>Bearer JWT from the AgentGate authorization server: everything else under {@code /api/} and the MCP endpoint
 *       {@code /mcp}. RS256 signature, expiry, issuer, and an audience of exactly this resource: {@code <public
 *       URL>/mcp} for the MCP endpoint, {@code <public URL>/api} for the REST API (RFC 8707). A token for the other
 *       resource, or any other audience, is rejected: no token passthrough.
 *   <li>Every other path: 403.
 * </ul>
 *
 * <p>Scopes per path come from {@link ScopeRules}. Who the caller is comes from {@link JwtCallerSource}.
 *
 * <p>Anonymous or invalid-token requests to a protected path get 401 with {@code WWW-Authenticate: Bearer
 * resource_metadata="...", scope="..."} (MCP authorization); a valid token without the needed scope gets 403 with
 * {@code error="insufficient_scope"}. Both carry a problem+json body. Browser requests to {@code /mcp} from an origin
 * not on the allowlist get 403 before authentication ({@link McpOriginFilter}).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ResourceServerProperties.class)
public class SecurityConfig {

    public static final String MCP_ENDPOINT = "/mcp";

    /** RFC 9728 Protected Resource Metadata (served by Spring Security, values from {@link #resourceMetadata}). */
    public static final String WELL_KNOWN = "/.well-known/oauth-protected-resource";

    /** Cloudflare Turnstile, the playground's human check (B7): its script and its iframe. */
    public static final String TURNSTILE_ORIGIN = "https://challenges.cloudflare.com";

    /**
     * Only this origin may supply scripts, styles and images, plus Turnstile's script and iframe for the playground;
     * nothing may frame the pages. API calls may go to this origin and to the authorization server (the portal exchanges
     * its authorization code for tokens there).
     */
    public static String contentSecurityPolicy(String issuer) {
        return "default-src 'self'; script-src 'self' " + TURNSTILE_ORIGIN + "; style-src 'self' 'unsafe-inline';"
                + " img-src 'self' data:; font-src 'self'; connect-src 'self' " + origin(issuer) + ";"
                + " frame-src " + TURNSTILE_ORIGIN + "; object-src 'none'; base-uri 'self'; form-action 'self';"
                + " frame-ancestors 'none'";
    }

    /** scheme://host[:port] of a URL, the form CSP source lists use. */
    static String origin(String url) {
        URI uri = URI.create(url);
        return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
    }

    public static final String PERMISSIONS_POLICY = "camera=(), microphone=(), geolocation=(), payment=(), usb=()";

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            ProblemResponses problems,
            ResourceServerProperties properties,
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri)
            throws Exception {
        Challenges challenges = new Challenges(properties, problems);

        http.authorizeHttpRequests(auth -> {
                    auth.requestMatchers(
                                    "/actuator/health",
                                    "/actuator/health/**",
                                    "/actuator/info",
                                    "/api/v1/meta",
                                    // The public playground (B7): Turnstile, per-visitor limits and a daily budget
                                    // instead of a sign-in. It acts only in the synthetic demo-public tenant.
                                    "/api/v1/playground",
                                    "/api/v1/playground/runs",
                                    // The tool hashes, public so MCP clients can verify them (rug-pull protection).
                                    "/mcp-manifest",
                                    "/v3/api-docs",
                                    "/v3/api-docs/**",
                                    "/swagger-ui.html",
                                    "/swagger-ui/**",
                                    "/error",
                                    // The portal: its files and its client-side routes (PortalRoutes).
                                    "/",
                                    "/index.html",
                                    "/assets/**",
                                    "/favicon.svg",
                                    WELL_KNOWN,
                                    WELL_KNOWN + "/**")
                            .permitAll();
                    auth.requestMatchers(HttpMethod.GET, PortalRoutes.ROUTES).permitAll();
                    // Scopes per path. Roles, tenant and HUMAN-only rules are checked by the application services
                    // (TicketPolicy), the same for REST and MCP.
                    for (ScopeRules.Rule rule : ScopeRules.RULES) {
                        auth.requestMatchers(rule.matchers()).hasAuthority("SCOPE_" + rule.scope());
                    }
                    // No scope grants a decision: only a HUMAN SUPERVISOR may decide (ApprovalService).
                    auth.requestMatchers("/api/**").authenticated().anyRequest().denyAll();
                })
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // Bearer tokens in a header, no cookies: CSRF does not apply to the API or the MCP endpoint.
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**", MCP_ENDPOINT, MCP_ENDPOINT + "/**"))
                .cors(cors -> cors.configurationSource(corsConfiguration(properties)))
                // Body size first: nothing below reads more than RequestSizeLimitFilter.MAX_BYTES.
                .addFilterBefore(new RequestSizeLimitFilter(problems), CorsFilter.class)
                .addFilterBefore(new McpOriginFilter(properties.originAllowlist(), problems), CorsFilter.class)
                .oauth2ResourceServer(rs -> rs.authenticationManagerResolver(
                                audienceBoundAuthentication(properties, issuer, jwkSetUri))
                        .protectedResourceMetadata(metadata -> metadata.protectedResourceMetadataCustomizer(
                                builder -> builder.claims(claims -> resourceMetadata(claims, properties, issuer))))
                        .authenticationEntryPoint(challenges)
                        .accessDeniedHandler(challenges))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(challenges).accessDeniedHandler(challenges))
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .headers(headers -> headers
                        // Sent on every response, not only over HTTPS: TLS ends at the proxy in front of us.
                        .httpStrictTransportSecurity(hsts -> hsts.requestMatcher(AnyRequestMatcher.INSTANCE)
                                .includeSubDomains(true)
                                .maxAgeInSeconds(31_536_000))
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .contentSecurityPolicy(csp -> csp.policyDirectives(contentSecurityPolicy(issuer)))
                        .crossOriginOpenerPolicy(coop ->
                                coop.policy(CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy.SAME_ORIGIN))
                        .addHeaderWriter(new StaticHeadersWriter("Permissions-Policy", PERMISSIONS_POLICY))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)));
        return http.build();
    }

    /**
     * Protected Resource Metadata (RFC 9728). Spring Security serves {@value #WELL_KNOWN} and {@value #WELL_KNOWN}/**,
     * with {@code resource} taken from the request path; this replaces every claim with the configured values. {@code
     * /api} describes the REST API; the root (the URL the 401 challenge on /mcp names) and {@code /mcp} (the
     * path-inserted form MCP clients try first) describe the MCP endpoint.
     */
    static void resourceMetadata(Map<String, Object> claims, ResourceServerProperties properties, String issuer) {
        boolean api = String.valueOf(claims.get("resource")).endsWith("/api");
        claims.clear();
        claims.put("resource", api ? properties.apiResource() : properties.mcpResource());
        claims.put("authorization_servers", List.of(issuer));
        claims.put("scopes_supported", List.of(ScopeRules.READ, ScopeRules.WRITE, ScopeRules.ASSIGN));
        claims.put("bearer_methods_supported", List.of("header"));
    }

    /**
     * One JWT decoder per resource: RS256 only, the configured issuer, timestamps (60 s skew) and an audience of exactly
     * that resource. {@code /mcp} uses the MCP resource; everything else the API resource. The signing keys come from
     * the authorization server's JWK set (refetched when a token names an unknown key id, so key rotation works).
     */
    static AuthenticationManagerResolver<HttpServletRequest> audienceBoundAuthentication(
            ResourceServerProperties properties, String issuer, String jwkSetUri) {
        AuthenticationManager mcp = manager(decoder(jwkSetUri, issuer, properties.mcpResource()));
        AuthenticationManager api = manager(decoder(jwkSetUri, issuer, properties.apiResource()));
        return request -> isMcp(request) ? mcp : api;
    }

    static JwtDecoder decoder(String jwkSetUri, String issuer, String audience) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri)
                .jwsAlgorithm(SignatureAlgorithm.RS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer), new AudienceValidator(audience)));
        return decoder;
    }

    private static AuthenticationManager manager(JwtDecoder decoder) {
        return new ProviderManager(new JwtAuthenticationProvider(decoder));
    }

    /**
     * CORS: the metadata documents may be read from any origin; {@code /mcp} accepts the allowlisted origins (browser
     * MCP clients such as MCP Inspector) and lets them read the challenge header.
     */
    static CorsConfigurationSource corsConfiguration(ResourceServerProperties properties) {
        CorsConfiguration metadata = new CorsConfiguration();
        metadata.addAllowedOrigin("*");
        metadata.setAllowedMethods(List.of("GET"));
        metadata.setMaxAge(Duration.ofHours(1));

        CorsConfiguration mcp = new CorsConfiguration();
        mcp.setAllowedOrigins(List.copyOf(properties.originAllowlist()));
        mcp.setAllowedMethods(List.of("GET", "POST", "DELETE"));
        mcp.setAllowedHeaders(List.of(
                "Authorization", "Content-Type", "Accept", "Mcp-Protocol-Version", "Mcp-Session-Id", "Last-Event-ID"));
        mcp.setExposedHeaders(List.of("WWW-Authenticate", "Mcp-Session-Id"));
        mcp.setMaxAge(Duration.ofMinutes(10));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration(WELL_KNOWN, metadata);
        source.registerCorsConfiguration(WELL_KNOWN + "/**", metadata);
        source.registerCorsConfiguration(MCP_ENDPOINT, mcp);
        source.registerCorsConfiguration(MCP_ENDPOINT + "/**", mcp);
        return source;
    }

    static boolean isMcp(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.equals(MCP_ENDPOINT) || path.startsWith(MCP_ENDPOINT + "/");
    }

    /** Paths where a bearer token can help; anonymous requests elsewhere get 403 rather than a challenge. */
    static boolean tokenProtected(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/api/") || path.equals(MCP_ENDPOINT) || path.startsWith(MCP_ENDPOINT + "/");
    }

    /** 401 and 403 responses: a bearer challenge as the MCP authorization spec asks, plus problem+json. */
    static final class Challenges implements AuthenticationEntryPoint, AccessDeniedHandler {

        private final ResourceServerProperties properties;
        private final ProblemResponses problems;

        Challenges(ResourceServerProperties properties, ProblemResponses problems) {
            this.properties = properties;
            this.problems = problems;
        }

        @Override
        public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException e)
                throws IOException {
            if (!tokenProtected(request)) {
                writeForbidden(request, response);
                return;
            }
            // A token was presented and rejected (bad signature, expired, wrong issuer or audience): invalid_token.
            String error = e instanceof OAuth2AuthenticationException ? "invalid_token" : null;
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, challenge(request, error));
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            problems.write(
                    request,
                    response,
                    ProblemResponses.problem(
                            HttpStatus.UNAUTHORIZED,
                            ProblemTypes.UNAUTHORIZED,
                            "Authentication required",
                            "This resource needs a valid bearer token from the AgentGate authorization server,"
                                    + " issued for this resource.",
                            null));
        }

        @Override
        public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException e)
                throws IOException {
            if (tokenProtected(request) && ScopeRules.requiredScope(request).isPresent()) {
                response.setHeader(HttpHeaders.WWW_AUTHENTICATE, challenge(request, "insufficient_scope"));
            }
            writeForbidden(request, response);
        }

        /** {@code Bearer [error="..",] scope="..", resource_metadata=".."} for the resource the path belongs to. */
        String challenge(HttpServletRequest request, String error) {
            StringBuilder header = new StringBuilder("Bearer ");
            if (error != null) {
                header.append("error=\"").append(error).append("\", ");
            }
            String scope = ScopeRules.requiredScope(request).orElse(ScopeRules.READ);
            String metadata = isMcp(request) ? properties.mcpMetadataUrl() : properties.apiMetadataUrl();
            return header.append("resource_metadata=\"")
                    .append(metadata)
                    .append("\", scope=\"")
                    .append(scope)
                    .append('"')
                    .toString();
        }

        private void writeForbidden(HttpServletRequest request, HttpServletResponse response) throws IOException {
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
}
