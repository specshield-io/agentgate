package com.specshield.agentgate.auth;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.specshield.agentgate.auth.clients.MetadataFetcher;
import io.restassured.RestAssured;
import io.restassured.path.json.JsonPath;
import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;

/** The authorization server end to end over HTTP: metadata, keys, every grant, registration and the pages. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(AuthServerApplicationIT.StubDocuments.class)
@TestPropertySource(
        properties = {
            "spring.security.oauth2.authorizationserver.issuer=" + AuthServerApplicationIT.ISSUER,
            "agentgate.auth.resources.mcp=" + AuthServerApplicationIT.MCP,
            "agentgate.auth.resources.api=" + AuthServerApplicationIT.API,
            "agentgate.auth.portal-redirect-uris=" + AuthServerApplicationIT.PORTAL_CALLBACK,
            "agentgate.auth.demo-password=" + AuthServerApplicationIT.PASSWORD,
            "agentgate.auth.playground-client-secret={noop}" + AuthServerApplicationIT.CLIENT_SECRET
        })
class AuthServerApplicationIT {

    static final String ISSUER = "http://auth.test.invalid";
    static final String MCP = "https://agentgate.test.invalid/mcp";
    static final String API = "https://agentgate.test.invalid/api";
    static final String PORTAL_CALLBACK = "https://agentgate.test.invalid/callback";
    static final String PASSWORD = "test-demo-password";
    static final String CLIENT_SECRET = "test-only-playground-secret-0001";
    static final String CEDAR_STAFF = "f968d35b-b77c-3bf3-b6f7-91cb718d8de3";
    static final String CEDAR = "1e029237-1173-301e-bf5a-f725ba86a08a";
    static final String DOC_URL = "https://client.test.invalid/oauth/metadata.json";
    static final String DOC_REDIRECT = "http://127.0.0.1:47123/callback";

    /** Client metadata documents served from memory instead of the network. */
    @TestConfiguration
    static class StubDocuments {
        static final Map<String, String> DOCS = new ConcurrentHashMap<>();

        @Bean
        @Primary
        MetadataFetcher stubMetadataFetcher() {
            return url -> {
                String body = DOCS.get(url.toString());
                if (body == null) {
                    throw new java.io.IOException("404");
                }
                return new MetadataFetcher.Fetched(body.getBytes(StandardCharsets.UTF_8), Optional.empty());
            };
        }
    }

    @LocalServerPort
    int port;

    OAuthBrowser browser;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        browser = new OAuthBrowser(port);
    }

    @Test
    @DisplayName("the authorization server starts and reports healthy without authentication")
    void contextLoadsAndIsHealthy() {
        given().get("/actuator/health").then().statusCode(200).body("status", equalTo("UP"));
    }

    @Test
    @DisplayName("metadata: issuer, PKCE S256, the three scopes, metadata documents and dynamic registration")
    void metadata() {
        given().get("/.well-known/oauth-authorization-server")
                .then()
                .statusCode(200)
                .body("issuer", equalTo(ISSUER))
                .body("code_challenge_methods_supported", hasItem("S256"))
                .body("jwks_uri", equalTo(ISSUER + "/oauth2/jwks"))
                .body("scopes_supported", contains("tickets:read", "tickets:write", "tickets:assign"))
                .body("scopes_supported", not(hasItem("approvals:decide")))
                .body("client_id_metadata_document_supported", equalTo(true))
                .body("registration_endpoint", equalTo(ISSUER + "/oauth2/register"))
                .body("grant_types_supported", hasItems("authorization_code", "refresh_token", "client_credentials"));
    }

    @Test
    @DisplayName("the JWK set publishes RS256 signing keys and no private parts")
    void jwkSet() {
        given().get("/oauth2/jwks")
                .then()
                .statusCode(200)
                .body("keys[0].kty", equalTo("RSA"))
                .body("keys[0].alg", equalTo("RS256"))
                .body("keys[0].kid", notNullValue())
                .body("keys[0]", not(org.hamcrest.Matchers.hasKey("d")));
    }

    @Test
    @DisplayName("AG-P06 the playground token: aud MCP, read and write without assign, demo-public, at most 10 minutes")
    void playgroundToken() throws Exception {
        String token = given().auth()
                .preemptive()
                .basic("agentgate-playground", CLIENT_SECRET)
                .formParam("grant_type", "client_credentials")
                .formParam("scope", "tickets:read tickets:write")
                .formParam("resource", MCP)
                .post("/oauth2/token")
                .then()
                .statusCode(200)
                .extract()
                .path("access_token");
        JWTClaimsSet claims = verified(token);
        assertThat(claims.getAudience()).containsExactly(MCP);
        assertThat(claims.getStringListClaim("scope")).containsExactlyInAnyOrder("tickets:read", "tickets:write");
        assertThat(claims.getStringClaim("tenant_id")).isEqualTo("28f7ab9d-f3f8-34c1-bf85-9c079c80df82");
        assertThat(claims.getSubject()).isEqualTo("219d4042-b699-3b0c-babb-9694b1c4c78b");
        long lifetime = claims.getExpirationTime().toInstant().getEpochSecond()
                - claims.getIssueTime().toInstant().getEpochSecond();
        assertThat(lifetime).isPositive().isLessThanOrEqualTo(600);

        // Asking for assign, alone or with the others, is refused: the client is not allowed that scope.
        for (String scope : new String[] {"tickets:assign", "tickets:read tickets:write tickets:assign"}) {
            given().auth()
                    .preemptive()
                    .basic("agentgate-playground", CLIENT_SECRET)
                    .formParam("grant_type", "client_credentials")
                    .formParam("scope", scope)
                    .formParam("resource", MCP)
                    .post("/oauth2/token")
                    .then()
                    .statusCode(400)
                    .body("error", equalTo("invalid_scope"));
        }
        // Without a scope parameter the token carries no scope at all (Spring Authorization Server grants none).
        String all = given().auth()
                .preemptive()
                .basic("agentgate-playground", CLIENT_SECRET)
                .formParam("grant_type", "client_credentials")
                .formParam("resource", MCP)
                .post("/oauth2/token")
                .then()
                .statusCode(200)
                .extract()
                .path("access_token");
        assertThat(verified(all).getClaim("scope")).isNull();
    }

    @Test
    @DisplayName("client credentials: the playground gets an MCP-audience token only when it names the MCP resource")
    void clientCredentials() throws Exception {
        String token = given().auth()
                .preemptive()
                .basic("agentgate-playground", CLIENT_SECRET)
                .formParam("grant_type", "client_credentials")
                .formParam("scope", "tickets:read")
                .formParam("resource", MCP)
                .post("/oauth2/token")
                .then()
                .statusCode(200)
                .body("token_type", equalTo("Bearer"))
                .body("scope", equalTo("tickets:read"))
                .body("expires_in", equalTo(599))
                .extract()
                .path("access_token");
        JWTClaimsSet claims = verified(token);
        assertThat(claims.getAudience()).containsExactly(MCP);
        assertThat(claims.getStringClaim("client_id")).isEqualTo("agentgate-playground");
        assertThat(claims.getStringClaim("tenant_id")).isEqualTo("28f7ab9d-f3f8-34c1-bf85-9c079c80df82");

        for (String resource : new String[] {null, API, "https://evil.example/mcp"}) {
            var request = given().auth()
                    .preemptive()
                    .basic("agentgate-playground", CLIENT_SECRET)
                    .formParam("grant_type", "client_credentials")
                    .formParam("scope", "tickets:read");
            if (resource != null) {
                request = request.formParam("resource", resource);
            }
            request.post("/oauth2/token").then().statusCode(400).body("error", equalTo("invalid_target"));
        }
        given().auth()
                .preemptive()
                .basic("agentgate-playground", "wrong-secret")
                .formParam("grant_type", "client_credentials")
                .formParam("resource", MCP)
                .post("/oauth2/token")
                .then()
                .statusCode(401);
        given().auth()
                .preemptive()
                .basic("agentgate-playground", CLIENT_SECRET)
                .formParam("grant_type", "client_credentials")
                .formParam("scope", "approvals:decide")
                .formParam("resource", MCP)
                .post("/oauth2/token")
                .then()
                .statusCode(400)
                .body("error", equalTo("invalid_scope"));
    }

    @Test
    @DisplayName("AG-S08 portal: authorization code + PKCE yields a 10-minute token for the requested audience with"
            + " the persona's user and tenant; the refresh token rotates")
    void portalAuthorizationCodeFlow() throws Exception {
        Tokens tokens =
                authorizationCodeFlow("agentgate-portal", PORTAL_CALLBACK, API, "tickets:read tickets:write", false);

        JWTClaimsSet claims = verified(tokens.accessToken());
        assertThat(claims.getIssuer()).isEqualTo(ISSUER);
        assertThat(claims.getAudience()).containsExactly(API);
        assertThat(claims.getSubject()).isEqualTo(CEDAR_STAFF);
        assertThat(claims.getStringClaim("tenant_id")).isEqualTo(CEDAR);
        assertThat(claims.getStringClaim("client_id")).isEqualTo("agentgate-portal");
        assertThat(claims.getClaim("scope")).asString().contains("tickets:read").contains("tickets:write");
        assertThat(Duration.between(
                        claims.getIssueTime().toInstant(),
                        claims.getExpirationTime().toInstant()))
                .isEqualTo(Duration.ofMinutes(10));
        assertThat(tokens.refreshToken()).isNotBlank();

        // Refresh as a public client: new access token for the same audience, new refresh token, old one dead.
        JsonPath refreshed = refresh("agentgate-portal", tokens.refreshToken(), null, 200);
        assertThat(verified(refreshed.getString("access_token")).getAudience()).containsExactly(API);
        assertThat(refreshed.getString("refresh_token")).isNotEqualTo(tokens.refreshToken());
        refresh("agentgate-portal", tokens.refreshToken(), null, 400);
        // A refresh may not switch the audience.
        assertThat(refresh("agentgate-portal", refreshed.getString("refresh_token"), MCP, 400)
                        .getString("error"))
                .isEqualTo("invalid_target");
    }

    @Test
    @DisplayName("portal OpenID Connect: an ID token for the portal, and sign-out ends the session (persona switch)")
    void portalOpenIdConnectSignOut() throws Exception {
        Tokens tokens = authorizationCodeFlow("agentgate-portal", PORTAL_CALLBACK, API, "openid tickets:read", false);
        assertThat(tokens.idToken()).isNotBlank();
        JWTClaimsSet id = verified(tokens.idToken());
        assertThat(id.getAudience()).containsExactly("agentgate-portal");
        assertThat(verified(tokens.accessToken()).getAudience()).containsExactly(API);

        String signedOut = "https://agentgate.test.invalid/signed-out";
        HttpResponse<String> logout = browser.get("/connect/logout?id_token_hint=" + enc(tokens.idToken())
                + "&client_id=agentgate-portal&post_logout_redirect_uri=" + enc(signedOut));
        assertThat(OAuthBrowser.location(logout)).isEqualTo(signedOut);

        // The session is gone: the next authorization asks for a sign-in again.
        String again = authorizeUrl(
                "agentgate-portal",
                PORTAL_CALLBACK,
                API,
                "openid tickets:read",
                OAuthBrowser.challenge(OAuthBrowser.verifier()),
                "s2");
        assertThat(OAuthBrowser.location(browser.get(again))).endsWith("/login");
    }

    @Test
    @DisplayName("CORS: the portal's origin may call the token endpoint and read the metadata; other origins may not")
    void portalCors() {
        String portal = "https://agentgate.test.invalid";
        given().header("Origin", portal)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "content-type")
                .options("/oauth2/token")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", portal);
        given().header("Origin", portal)
                .get("/.well-known/openid-configuration")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", portal);
        given().header("Origin", "https://evil.test.invalid")
                .header("Access-Control-Request-Method", "POST")
                .options("/oauth2/token")
                .then()
                .statusCode(403);
    }

    @Test
    @DisplayName("AG-S09 dynamic registration refuses redirect URIs that are not https, loopback http or a private-use"
            + " scheme")
    void dynamicRegistrationRedirectPolicy() throws Exception {
        for (String refused : java.util.List.of(
                "http://evil.example/cb", "http://192.168.1.10/cb", "javascript:alert(1)", "https://ok.example/cb#x")) {
            HttpResponse<String> response = browser.postJson("/oauth2/register", """
                    {"client_name":"Redirect policy","redirect_uris":["%s"],"token_endpoint_auth_method":"none"}
                    """.formatted(refused));
            assertThat(response.statusCode()).as(refused).isEqualTo(400);
            assertThat(JsonPath.from(response.body()).getString("error"))
                    .as(refused)
                    .isEqualTo("invalid_redirect_uri");
        }
        for (String accepted : java.util.List.of(
                "https://client.example/cb",
                "http://127.0.0.1:6274/cb",
                "http://localhost:3000/cb",
                "cursor://anysphere.cursor-mcp/oauth/callback")) {
            HttpResponse<String> response = browser.postJson("/oauth2/register", """
                    {"client_name":"Redirect policy","redirect_uris":["%s"],"token_endpoint_auth_method":"none"}
                    """.formatted(accepted));
            assertThat(response.statusCode())
                    .as(accepted + ": " + response.body())
                    .isEqualTo(201);
        }
    }

    @Test
    @DisplayName("AG-S08 dynamic registration: an MCP client registers, the user consents, the token is for /mcp")
    void dynamicClientRegistrationFlow() throws Exception {
        HttpResponse<String> registered = browser.postJson("/oauth2/register", """
                {"client_name":"Test MCP client","redirect_uris":["http://127.0.0.1:47000/callback"],
                 "grant_types":["authorization_code","refresh_token","client_credentials"],
                 "response_types":["code"],"token_endpoint_auth_method":"none",
                 "scope":"tickets:read tickets:write approvals:decide"}
                """);
        assertThat(registered.statusCode()).as(registered.body()).isEqualTo(201);
        JsonPath client = JsonPath.from(registered.body());
        String clientId = client.getString("client_id");
        assertThat(client.getList("grant_types")).containsExactlyInAnyOrder("authorization_code", "refresh_token");
        assertThat(client.getString("scope")).doesNotContain("approvals:decide");

        Tokens tokens = authorizationCodeFlow(clientId, "http://127.0.0.1:47000/callback", MCP, "tickets:read", true);
        JWTClaimsSet claims = verified(tokens.accessToken());
        assertThat(claims.getAudience()).containsExactly(MCP);
        assertThat(claims.getStringClaim("client_id")).isEqualTo(clientId);
        assertThat(claims.getSubject()).isEqualTo(CEDAR_STAFF);
        assertThat(refresh(clientId, tokens.refreshToken(), null, 200).getString("access_token"))
                .isNotBlank();
    }

    @Test
    @DisplayName("AG-S08 client metadata document: an https client id is fetched, validated and used with consent")
    void clientMetadataDocumentFlow() throws Exception {
        StubDocuments.DOCS.put(DOC_URL, """
                {"client_id":"%s","client_name":"Doc MCP client","redirect_uris":["%s"],
                 "grant_types":["authorization_code"],"token_endpoint_auth_method":"none"}
                """.formatted(DOC_URL, DOC_REDIRECT));
        Tokens tokens = authorizationCodeFlow(DOC_URL, DOC_REDIRECT, MCP, "tickets:read tickets:assign", true);
        JWTClaimsSet claims = verified(tokens.accessToken());
        assertThat(claims.getAudience()).containsExactly(MCP);
        assertThat(claims.getStringClaim("client_id")).isEqualTo(DOC_URL);
    }

    @Test
    @DisplayName("a metadata document whose client_id differs from its URL is refused")
    void mismatchedMetadataDocument() {
        String url = "https://client.test.invalid/oauth/mismatch.json";
        StubDocuments.DOCS.put(url, """
                {"client_id":"https://other.test.invalid/x","client_name":"x","redirect_uris":["%s"]}
                """.formatted(DOC_REDIRECT));
        HttpResponse<String> response = browser.get(authorizeUrl(url, DOC_REDIRECT, MCP, "tickets:read", "c", "s"));
        assertThat(response.statusCode()).isEqualTo(400);
    }

    @Test
    @DisplayName("authorization requests without a resource, or for one the client may not use, get invalid_target")
    void authorizationResourceIndicator() {
        browser.signIn("cedar.staff", PASSWORD);
        String challenge = OAuthBrowser.challenge(OAuthBrowser.verifier());
        for (String resource : new String[] {null, MCP, "https://evil.example/api"}) {
            HttpResponse<String> response = browser.get(
                    authorizeUrl("agentgate-portal", PORTAL_CALLBACK, resource, "tickets:read", challenge, "st"));
            String location = OAuthBrowser.location(response);
            assertThat(location).startsWith(PORTAL_CALLBACK);
            assertThat(OAuthBrowser.query(location))
                    .containsEntry("error", "invalid_target")
                    .containsEntry("state", "st");
        }
    }

    @Test
    @DisplayName("the client-credentials playground cannot start an authorization code flow: 400, not 500")
    void playgroundCannotAuthorize() {
        browser.signIn("cedar.staff", PASSWORD);
        HttpResponse<String> response = browser.get(authorizeUrl(
                "agentgate-playground",
                PORTAL_CALLBACK,
                MCP,
                "tickets:read",
                OAuthBrowser.challenge("x".repeat(43)),
                "s"));
        assertThat(response.statusCode()).isEqualTo(400);
    }

    @Test
    @DisplayName("PKCE is required: an authorization request without code_challenge is refused")
    void pkceRequired() {
        browser.signIn("cedar.staff", PASSWORD);
        String url = "/oauth2/authorize?response_type=code&client_id=agentgate-portal&state=s&scope=tickets:read"
                + "&redirect_uri=" + enc(PORTAL_CALLBACK) + "&resource=" + enc(API);
        String location = OAuthBrowser.location(browser.get(url));
        assertThat(OAuthBrowser.query(location)).containsEntry("error", "invalid_request");
    }

    @Test
    @DisplayName("the login page says it is a demo and lists the six personas; a wrong password fails")
    void loginPage() {
        HttpResponse<String> page = browser.get("/login");
        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body())
                .contains("This is a demo by SpecShield Labs")
                .contains("cedar.requester", "cedar.staff", "cedar.supervisor")
                .contains("bluewater.requester", "bluewater.staff", "bluewater.supervisor");
        assertThat(page.headers().firstValue("Content-Security-Policy"))
                .hasValueSatisfying(csp -> assertThat(csp).contains("frame-ancestors 'none'"));
        assertThat(OAuthBrowser.location(browser.signIn("cedar.staff", "wrong")))
                .endsWith("/login?error");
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

    record Tokens(String accessToken, String refreshToken, String idToken) {}

    /** Signs in as cedar.staff, authorizes (consenting if asked) and exchanges the code with the PKCE verifier. */
    private Tokens authorizationCodeFlow(
            String clientId, String redirectUri, String resource, String scope, boolean expectConsent) {
        String verifier = OAuthBrowser.verifier();
        String state = "state-" + System.nanoTime();
        String authorize =
                authorizeUrl(clientId, redirectUri, resource, scope, OAuthBrowser.challenge(verifier), state);

        assertThat(OAuthBrowser.location(browser.get(authorize))).endsWith("/login");
        String afterLogin = OAuthBrowser.location(browser.signIn("cedar.staff", PASSWORD));
        HttpResponse<String> response = browser.get(afterLogin);
        String location = OAuthBrowser.location(response);
        if (expectConsent) {
            assertThat(location).contains("/oauth2/consent");
            HttpResponse<String> consent = browser.get(location);
            assertThat(consent.statusCode()).isEqualTo(200);
            assertThat(consent.body())
                    .contains("See your company&#39;s tickets")
                    .contains("can never approve or close tickets")
                    .contains(URI.create(redirectUri).getHost());
            if (ConsentHost.isLoopback(redirectUri)) {
                assertThat(consent.body()).contains("only returns to your own computer");
            }
            String consentState = OAuthBrowser.query(location).get("state");
            StringBuilder body =
                    new StringBuilder(OAuthBrowser.encode(Map.of("client_id", clientId, "state", consentState)));
            for (String s : scope.split(" ")) {
                body.append("&scope=").append(enc(s));
            }
            body.append("&_csrf=").append(enc(OAuthBrowser.csrf(consent.body())));
            location = OAuthBrowser.location(browser.postRaw("/oauth2/authorize", body.toString()));
        } else {
            assertThat(location).doesNotContain("/oauth2/consent");
        }
        assertThat(location).startsWith(redirectUri);
        Map<String, String> callback = OAuthBrowser.query(location);
        assertThat(callback).containsEntry("state", state).containsKey("code");

        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", callback.get("code"));
        form.put("redirect_uri", redirectUri);
        form.put("client_id", clientId);
        form.put("code_verifier", verifier);
        form.put("resource", resource);
        HttpResponse<String> token = browser.postForm("/oauth2/token", form);
        assertThat(token.statusCode()).as(token.body()).isEqualTo(200);
        JsonPath json = JsonPath.from(token.body());
        return new Tokens(json.getString("access_token"), json.getString("refresh_token"), json.getString("id_token"));
    }

    private JsonPath refresh(String clientId, String refreshToken, String resource, int expectedStatus) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("refresh_token", refreshToken);
        form.put("client_id", clientId);
        if (resource != null) {
            form.put("resource", resource);
        }
        HttpResponse<String> response = browser.postForm("/oauth2/token", form);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expectedStatus);
        return JsonPath.from(response.body());
    }

    static String authorizeUrl(
            String clientId, String redirectUri, String resource, String scope, String challenge, String state) {
        return "/oauth2/authorize?response_type=code&client_id=" + enc(clientId) + "&redirect_uri=" + enc(redirectUri)
                + "&scope=" + enc(scope) + "&state=" + enc(state) + "&code_challenge=" + challenge
                + "&code_challenge_method=S256" + (resource == null ? "" : "&resource=" + enc(resource));
    }

    /** Verifies the RS256 signature against the published JWK set (key chosen by kid) and returns the claims. */
    private JWTClaimsSet verified(String token) throws Exception {
        SignedJWT jwt = SignedJWT.parse(token);
        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.RS256);
        JWKSet keys = JWKSet.parse(given().get("/oauth2/jwks").asString());
        RSAKey key = (RSAKey) keys.getKeyByKeyId(jwt.getHeader().getKeyID());
        assertThat(key).as("signing key published under the token's kid").isNotNull();
        assertThat(jwt.verify(new RSASSAVerifier(key))).isTrue();
        return jwt.getJWTClaimsSet();
    }

    static String enc(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static final class ConsentHost {
        static boolean isLoopback(String uri) {
            String host = URI.create(uri).getHost();
            return "127.0.0.1".equals(host) || "localhost".equals(host);
        }
    }
}
