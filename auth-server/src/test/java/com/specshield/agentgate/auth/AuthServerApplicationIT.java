package com.specshield.agentgate.auth;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;

import io.restassured.RestAssured;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

/** Context-loads smoke test for auth-server: it starts, publishes its metadata and keys, and issues tokens. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(
        properties = {
            "spring.security.oauth2.authorizationserver.issuer=http://auth.test.invalid",
            "spring.security.oauth2.authorizationserver.client.playground.registration.client-secret=" + "{noop}"
                    + AuthServerApplicationIT.CLIENT_SECRET
        })
class AuthServerApplicationIT {

    static final String CLIENT_SECRET = "test-only-playground-secret-0001";

    @LocalServerPort
    int port;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
    }

    @Test
    @DisplayName("the authorization server starts and reports healthy without authentication")
    void contextLoadsAndIsHealthy() {
        given().get("/actuator/health").then().statusCode(200).body("status", equalTo("UP"));
    }

    @Test
    @DisplayName("authorization server metadata names the configured issuer and supports PKCE S256")
    void metadata() {
        given().get("/.well-known/oauth-authorization-server")
                .then()
                .statusCode(200)
                .body("issuer", equalTo("http://auth.test.invalid"))
                .body("code_challenge_methods_supported", hasItem("S256"))
                .body("jwks_uri", equalTo("http://auth.test.invalid/oauth2/jwks"));
    }

    @Test
    @DisplayName("the JWK set publishes an RSA signing key and no private parts")
    void jwkSet() {
        given().get("/oauth2/jwks")
                .then()
                .statusCode(200)
                .body("keys[0].kty", equalTo("RSA"))
                .body("keys[0]", not(org.hamcrest.Matchers.hasKey("d")));
    }

    @Test
    @DisplayName("the playground client gets a bearer token with client credentials; a wrong secret gets 401")
    void clientCredentials() {
        given().auth()
                .preemptive()
                .basic("agentgate-playground", CLIENT_SECRET)
                .formParam("grant_type", "client_credentials")
                .formParam("scope", "tickets:read")
                .post("/oauth2/token")
                .then()
                .statusCode(200)
                .body("token_type", equalTo("Bearer"))
                .body("scope", equalTo("tickets:read"))
                .body("access_token", notNullValue());

        given().auth()
                .preemptive()
                .basic("agentgate-playground", "wrong-secret")
                .formParam("grant_type", "client_credentials")
                .post("/oauth2/token")
                .then()
                .statusCode(401);
    }

    @Test
    @DisplayName("other pages need a login; browsers are sent to it; unauthenticated clients cannot get tokens")
    void protectedByDefault() {
        given().redirects().follow(false).get("/somewhere").then().statusCode(302);
        given().redirects()
                .follow(false)
                .accept("text/html")
                .get("/somewhere")
                .then()
                .statusCode(302)
                .header("Location", org.hamcrest.Matchers.endsWith("/login"));
        given().formParam("grant_type", "client_credentials")
                .post("/oauth2/token")
                .then()
                .statusCode(401);
    }
}
