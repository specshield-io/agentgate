package com.specshield.agentgate.auth.config;

import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

/**
 * Two filter chains, as Spring Authorization Server recommends: the protocol endpoints (authorize, token, JWK set,
 * metadata, OIDC) and everything else (login page, health). Declaring them replaces Spring Boot's defaults, which would
 * also protect the health endpoint that compose and the load balancer call.
 *
 * <p>Registered clients, the issuer and the signing key come from Spring Boot's authorization-server auto-configuration
 * ({@code spring.security.oauth2.authorizationserver.*}). Demo personas, consent, resource indicators (RFC 8707),
 * client registration for MCP clients and key rotation arrive with the B3 security work.
 */
@Configuration(proxyBeanMethods = false)
public class AuthServerSecurityConfig {

    @Bean
    @Order(1)
    SecurityFilterChain authorizationServerSecurityFilterChain(HttpSecurity http) throws Exception {
        OAuth2AuthorizationServerConfigurer authorizationServer = new OAuth2AuthorizationServerConfigurer();
        http.securityMatcher(authorizationServer.getEndpointsMatcher())
                .with(authorizationServer, server -> server.oidc(Customizer.withDefaults()))
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                // One explicit entry point. With per-matcher mappings only, Spring Security fell back to the login
                // redirect for API clients too (observed: POST /oauth2/token without credentials answered 302).
                .exceptionHandling(ex -> ex.authenticationEntryPoint(loginForBrowsersElse401()));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth.requestMatchers(
                                "/actuator/health", "/actuator/health/**", "/actuator/info", "/error")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                .formLogin(Customizer.withDefaults());
        return http.build();
    }

    /**
     * No people can sign in yet; the demo personas (requester, staff, supervisor per tenant) arrive with B3. Declaring
     * the bean also stops Spring Boot from generating and logging a default password.
     */
    @Bean
    UserDetailsService userDetailsService() {
        return new InMemoryUserDetailsManager();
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
