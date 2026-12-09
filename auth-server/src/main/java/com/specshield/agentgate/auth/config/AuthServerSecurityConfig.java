package com.specshield.agentgate.auth.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import com.specshield.agentgate.auth.clients.AgentGateClientRepository;
import com.specshield.agentgate.auth.clients.ClientMetadataDocuments;
import com.specshield.agentgate.auth.clients.ClientPolicy;
import com.specshield.agentgate.auth.clients.HttpsMetadataFetcher;
import com.specshield.agentgate.auth.clients.MetadataFetcher;
import com.specshield.agentgate.auth.clients.RegistrationRedirectUris;
import com.specshield.agentgate.auth.clients.Scopes;
import com.specshield.agentgate.auth.tokens.AccessTokenCustomizer;
import com.specshield.agentgate.auth.tokens.AuthorizationRequestValidator;
import com.specshield.agentgate.auth.tokens.PublicClientRefreshAuthentication;
import com.specshield.agentgate.auth.tokens.RotatingJwks;
import com.specshield.agentgate.auth.tokens.RotatingRefreshTokenGenerator;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationValidator;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.converter.OAuth2ClientRegistrationRegisteredClientConverter;
import org.springframework.security.oauth2.server.authorization.token.DelegatingOAuth2TokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.JwtGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * The AgentGate authorization server (Spring Authorization Server):
 *
 * <ul>
 *   <li>Authorization code + PKCE (S256) for public clients: the portal and MCP clients. Client credentials for the
 *       playground backend. Tokens are RS256 JWTs signed with rotating keys, 10 minutes; refresh tokens rotate and end
 *       8 hours after sign-in.
 *   <li>RFC 8707 resource indicators: every request names the resource; the token's {@code aud} is that resource.
 *   <li>MCP client registration: OAuth Client ID Metadata Documents (recommended by the MCP 2025-11-25 revision) and
 *       open Dynamic Client Registration at {@code /oauth2/register} (RFC 7591, for clients that do not support
 *       metadata documents yet). Both get consent, PKCE and the MCP resource only.
 *   <li>A consent screen in plain English, and a login page for the six demo personas.
 * </ul>
 *
 * <p>Two filter chains, as Spring Authorization Server recommends: the protocol endpoints, and everything else (login,
 * consent page, health). State (authorizations, consents, dynamic registrations, keys) is in memory: see the README.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AuthProperties.class)
@EnableScheduling
public class AuthServerSecurityConfig {

    /** Pages: own origin only; nothing may frame them. No form-action: the consent form redirects to the client. */
    static final String CONTENT_SECURITY_POLICY =
            "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:;"
                    + " object-src 'none'; base-uri 'self'; frame-ancestors 'none'";

    @Bean
    @Order(1)
    SecurityFilterChain authorizationServerSecurityFilterChain(
            HttpSecurity http, AuthProperties properties, RegisteredClientRepository clients) throws Exception {
        OAuth2AuthorizationServerConfigurer authorizationServer = new OAuth2AuthorizationServerConfigurer();
        http.securityMatcher(authorizationServer.getEndpointsMatcher())
                .with(authorizationServer, server -> {
                    server.oidc(Customizer.withDefaults())
                            .authorizationEndpoint(endpoint -> endpoint.consentPage("/oauth2/consent")
                                    .authenticationProviders(providers -> providers.forEach(provider -> {
                                        if (provider
                                                instanceof OAuth2AuthorizationCodeRequestAuthenticationProvider p) {
                                            p.setAuthenticationValidator(new AuthorizationRequestValidator());
                                        }
                                    })))
                            .clientAuthentication(auth -> auth.authenticationConverters(converters ->
                                            converters.addFirst(new PublicClientRefreshAuthentication.Converter()))
                                    .authenticationProviders(providers -> providers.addFirst(
                                            new PublicClientRefreshAuthentication.Provider(clients))))
                            .authorizationServerMetadataEndpoint(metadata ->
                                    metadata.authorizationServerMetadataCustomizer(builder -> builder.claim(
                                                    "client_id_metadata_document_supported",
                                                    properties
                                                            .clientMetadataDocuments()
                                                            .enabled())
                                            .claim("scopes_supported", List.copyOf(Scopes.DESCRIPTIONS.keySet()))));
                    if (properties.dynamicClients().enabled()) {
                        server.clientRegistrationEndpoint(registration -> registration
                                .openRegistrationAllowed(true)
                                .authenticationProviders(providers -> providers.forEach(provider -> {
                                    if (provider instanceof OAuth2ClientRegistrationAuthenticationProvider p) {
                                        OAuth2ClientRegistrationRegisteredClientConverter defaults =
                                                new OAuth2ClientRegistrationRegisteredClientConverter();
                                        ClientPolicy policy = new ClientPolicy(properties);
                                        p.setRegisteredClientConverter(
                                                registered -> policy.mcpClient(defaults.convert(registered)));
                                        // Spring's default refuses any scope in open registration; RFC 7591 lets
                                        // the server narrow it instead, and the policy keeps only ticket scopes.
                                        p.setAuthenticationValidator(
                                                OAuth2ClientRegistrationAuthenticationValidator
                                                        .DEFAULT_REDIRECT_URI_VALIDATOR
                                                        .andThen(new RegistrationRedirectUris())
                                                        .andThen(
                                                                OAuth2ClientRegistrationAuthenticationValidator
                                                                        .DEFAULT_JWK_SET_URI_VALIDATOR));
                                    }
                                })));
                    }
                })
                .authorizeHttpRequests(auth -> {
                    if (properties.dynamicClients().enabled()) {
                        // Open registration (RFC 7591) needs no initial access token; the client policy still applies.
                        auth.requestMatchers(HttpMethod.POST, "/oauth2/register")
                                .permitAll();
                    }
                    auth.anyRequest().authenticated();
                })
                // One explicit entry point. With per-matcher mappings only, Spring Security fell back to the login
                // redirect for API clients too (observed: POST /oauth2/token without credentials answered 302).
                .exceptionHandling(ex -> ex.authenticationEntryPoint(loginForBrowsersElse401()))
                .cors(cors -> cors.configurationSource(portalCors(properties)))
                .headers(
                        headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY)));
        return http.build();
    }

    /**
     * CORS for the portal (a browser app on another origin): it reads the metadata and calls the token and revocation
     * endpoints with fetch. Only the portal's own origins; no cookies (credentials) are sent cross-origin.
     */
    static CorsConfigurationSource portalCors(AuthProperties properties) {
        CorsConfiguration portal = new CorsConfiguration();
        portal.setAllowedOrigins(properties.portalOrigins());
        portal.setAllowedMethods(List.of("GET", "POST"));
        portal.setAllowedHeaders(List.of("Content-Type", "Accept"));
        portal.setMaxAge(Duration.ofMinutes(10));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        for (String path : List.of(
                "/oauth2/token",
                "/oauth2/revoke",
                "/oauth2/jwks",
                "/.well-known/oauth-authorization-server",
                "/.well-known/openid-configuration")) {
            source.registerCorsConfiguration(path, portal);
        }
        return source;
    }

    @Bean
    @Order(2)
    SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http, AuthProperties properties) throws Exception {
        // CORS here too: a browser's preflight (OPTIONS) is not a protocol endpoint request, so it lands in this chain.
        http.cors(cors -> cors.configurationSource(portalCors(properties)))
                .authorizeHttpRequests(auth -> auth.requestMatchers(
                                "/actuator/health", "/actuator/health/**", "/actuator/info", "/error", "/login")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .formLogin(form -> form.loginPage("/login").permitAll())
                .headers(
                        headers -> headers.contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY)));
        return http.build();
    }

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    RotatingJwks rotatingJwks(Clock clock, AuthProperties properties) {
        return new RotatingJwks(clock, properties.keys().retention());
    }

    @Bean
    JwtDecoder jwtDecoder(RotatingJwks keys) {
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys));
        processor.setJWTClaimsSetVerifier((claims, context) -> {});
        return new NimbusJwtDecoder(processor);
    }

    @Bean
    OAuth2TokenGenerator<?> tokenGenerator(RotatingJwks keys, Clock clock) {
        JwtGenerator jwt = new JwtGenerator(new NimbusJwtEncoder(keys));
        jwt.setJwtCustomizer(new AccessTokenCustomizer(keys));
        return new DelegatingOAuth2TokenGenerator(jwt, new RotatingRefreshTokenGenerator(clock));
    }

    @Bean
    @ConditionalOnMissingBean
    MetadataFetcher metadataFetcher(AuthProperties properties) {
        return new HttpsMetadataFetcher(properties.clientMetadataDocuments());
    }

    @Bean
    RegisteredClientRepository registeredClientRepository(
            ClientPolicy policy, AuthProperties properties, MetadataFetcher fetcher, Clock clock) {
        ClientMetadataDocuments documents = properties.clientMetadataDocuments().enabled()
                ? new ClientMetadataDocuments(fetcher, policy, properties.clientMetadataDocuments(), clock)
                : null;
        return new AgentGateClientRepository(
                policy, properties.playgroundClientSecret(), properties.dynamicClients(), documents);
    }

    @Bean
    OAuth2AuthorizationService authorizationService() {
        return new InMemoryOAuth2AuthorizationService();
    }

    @Bean
    OAuth2AuthorizationConsentService authorizationConsentService() {
        return new InMemoryOAuth2AuthorizationConsentService();
    }

    @Bean
    KeyRotation keyRotation(RotatingJwks keys) {
        return new KeyRotation(keys);
    }

    /** Rotates the signing key on the configured schedule (default daily) and prunes retired keys. */
    public static class KeyRotation {
        private final RotatingJwks keys;

        KeyRotation(RotatingJwks keys) {
            this.keys = keys;
        }

        @Scheduled(
                fixedDelayString = "${agentgate.auth.keys.rotation:PT24H}",
                initialDelayString = "${agentgate.auth.keys.rotation:PT24H}")
        public void rotate() {
            keys.rotate();
        }

        @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT5M")
        public void prune() {
            keys.prune();
        }
    }

    /** Browsers (authorization code flow) go to the login page; API clients get a plain 401. */
    static AuthenticationEntryPoint loginForBrowsersElse401() {
        MediaTypeRequestMatcher browsers = browsers();
        AuthenticationEntryPoint login = new LoginUrlAuthenticationEntryPoint("/login");
        AuthenticationEntryPoint unauthorized = new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);
        return (request, response, e) ->
                (browsers.matches(request) ? login : unauthorized).commence(request, response, e);
    }

    /** Requests that explicitly accept HTML. {@code Accept: *}{@code /*} (curl, SDKs) does not count as a browser. */
    static MediaTypeRequestMatcher browsers() {
        MediaTypeRequestMatcher matcher = new MediaTypeRequestMatcher(MediaType.TEXT_HTML);
        matcher.setIgnoredMediaTypes(Set.of(MediaType.ALL));
        return matcher;
    }
}
