package com.specshield.agentgate;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.restassured.RestAssured;
import io.restassured.http.Header;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The resource server against the MCP authorization spec (2025-11-25): challenges, Protected Resource Metadata,
 * audience binding, token validation, scopes, the Origin check and no token passthrough. WireMock stands in for the
 * authorization server's JWK set.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresContainerConfig.class)
class ResourceServerSecurityIT {

    static final TestTokens TOKENS = new TestTokens();
    static final String PRM = TestTokens.PUBLIC_URL + "/.well-known/oauth-protected-resource";
    static final String INITIALIZE = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25",
             "capabilities":{},"clientInfo":{"name":"test","version":"0"}}}""";

    @RegisterExtension
    static WireMockExtension authServer = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestTokens.register(registry, authServer::baseUrl);
    }

    @LocalServerPort
    int port;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        authServer.stubFor(get(urlEqualTo("/oauth2/jwks"))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(TOKENS.jwkSetJson())));
    }

    private static RequestSpecification mcpRequest() {
        return given().contentType("application/json")
                .header("Accept", "application/json, text/event-stream")
                .body(INITIALIZE);
    }

    private static Response initialize(String token, String origin) {
        RequestSpecification request = mcpRequest();
        if (token != null) {
            request = request.auth().oauth2(token);
        }
        if (origin != null) {
            request = request.header(new Header("Origin", origin));
        }
        return request.post("/mcp");
    }

    @Test
    @DisplayName("AG-S10 a body over 64 KB gets 413 on /mcp and /api, even with a valid token")
    void oversizedBodies() {
        String big =
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\",\"pad\":\"" + "x".repeat(70 * 1024) + "\"}";
        given().contentType("application/json")
                .header("Accept", "application/json, text/event-stream")
                .auth()
                .oauth2(TOKENS.validToken(TestTokens.MCP))
                .body(big)
                .post("/mcp")
                .then()
                .statusCode(413)
                .body("type", containsString("payload-too-large"));
        given().contentType("application/json")
                .auth()
                .oauth2(TOKENS.validToken(TestTokens.API))
                .body(big)
                .post("/api/v1/tickets")
                .then()
                .statusCode(413);
    }

    @Test
    @DisplayName("AG-S01 /mcp without a token: 401 with resource_metadata and scope in WWW-Authenticate")
    void noTokenChallenge() {
        initialize(null, null)
                .then()
                .statusCode(401)
                .header("WWW-Authenticate", equalTo("Bearer resource_metadata=\"" + PRM + "\", scope=\"tickets:read\""))
                .contentType("application/problem+json")
                .body("type", equalTo("urn:agentgate:problem:unauthorized"));
        // The REST API names its own metadata document and the scope the path needs.
        given().contentType("application/json")
                .body("{}")
                .post("/api/v1/tickets")
                .then()
                .statusCode(401)
                .header(
                        "WWW-Authenticate",
                        equalTo("Bearer resource_metadata=\"" + PRM + "/api\", scope=\"tickets:write\""));
    }

    @Test
    @DisplayName("AG-S02 Protected Resource Metadata: resource, authorization server, scopes, header bearer only")
    void protectedResourceMetadata() {
        Map<String, Object> expected = Map.of(
                "resource", TestTokens.MCP,
                "authorization_servers", List.of(TestTokens.ISSUER),
                "scopes_supported", List.of("tickets:read", "tickets:write", "tickets:assign"),
                "bearer_methods_supported", List.of("header"));
        for (String path :
                List.of("/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/mcp")) {
            Map<String, Object> document = given().header("Origin", "https://any.example")
                    .get(path)
                    .then()
                    .statusCode(200)
                    .contentType("application/json")
                    .header("Access-Control-Allow-Origin", "*")
                    .extract()
                    .as(Map.class);
            assertThat(document).isEqualTo(expected);
        }
        given().get("/.well-known/oauth-protected-resource/api")
                .then()
                .statusCode(200)
                .body("resource", equalTo(TestTokens.API))
                .body("authorization_servers[0]", equalTo(TestTokens.ISSUER));
    }

    @Test
    @DisplayName("AG-S03 a validly signed token for another audience is 401: no passthrough between resources")
    void audienceBinding() {
        Instant now = Instant.now();
        List<String> read = List.of("tickets:read");
        initialize(TOKENS.validToken(TestTokens.MCP), null).then().statusCode(200);
        for (List<String> audience : List.of(
                List.of(TestTokens.API),
                List.of("https://other.example/mcp"),
                List.of(TestTokens.MCP + "/extra"),
                List.of(TestTokens.MCP, TestTokens.API),
                List.<String>of())) {
            initialize(TOKENS.token(TestTokens.ISSUER, now, now.plusSeconds(600), read, audience), null)
                    .then()
                    .statusCode(401)
                    .header("WWW-Authenticate", containsString("error=\"invalid_token\""))
                    .header("WWW-Authenticate", containsString("resource_metadata=\"" + PRM + "\""));
        }
        // And the other way round: an MCP token cannot call the REST API.
        given().auth()
                .oauth2(TOKENS.validToken(TestTokens.MCP))
                .get("/api/v1/tickets")
                .then()
                .statusCode(401)
                .header("WWW-Authenticate", containsString("invalid_token"));
    }

    @Test
    @DisplayName("AG-S04 expired, wrong issuer, alg none and malformed tokens are 401")
    void invalidTokens() {
        Instant past = Instant.now().minus(Duration.ofHours(2));
        List<String> mcp = List.of(TestTokens.MCP);
        List<String> read = List.of("tickets:read");
        String expired = TOKENS.token(TestTokens.ISSUER, past, past.plusSeconds(600), read, mcp);
        String wrongIssuer = TOKENS.token(
                "https://evil.example", Instant.now(), Instant.now().plusSeconds(600), read, mcp);
        for (String token : List.of(expired, wrongIssuer, TestTokens.unsignedToken(), "not-a-jwt")) {
            initialize(token, null)
                    .then()
                    .statusCode(401)
                    .header("WWW-Authenticate", containsString("error=\"invalid_token\""))
                    .body("type", equalTo("urn:agentgate:problem:unauthorized"));
        }
    }

    @Test
    @DisplayName("AG-S05 a token without tickets:write on a write path: 403 insufficient_scope naming the scope")
    void insufficientScope() {
        String cedarStaff = "f968d35b-b77c-3bf3-b6f7-91cb718d8de3";
        String cedar = "1e029237-1173-301e-bf5a-f725ba86a08a";
        given().auth()
                .oauth2(TOKENS.userToken(cedar, cedarStaff, "some-mcp-client", List.of("tickets:read")))
                .contentType("application/json")
                .body(
                        "{\"title\":\"Leaking tap\",\"description\":\"x\",\"priority\":\"LOW\",\"category\":\"PLUMBING\"}")
                .post("/api/v1/tickets")
                .then()
                .statusCode(403)
                .header("WWW-Authenticate", containsString("error=\"insufficient_scope\""))
                .header("WWW-Authenticate", containsString("scope=\"tickets:write\""))
                .header("WWW-Authenticate", containsString("resource_metadata=\"" + PRM + "/api\""))
                .contentType("application/problem+json");
        // /mcp needs at least tickets:read.
        Instant now = Instant.now();
        initialize(
                        TOKENS.token(
                                TestTokens.ISSUER,
                                now,
                                now.plusSeconds(600),
                                List.of("tickets:write"),
                                List.of(TestTokens.MCP)),
                        null)
                .then()
                .statusCode(403)
                .header("WWW-Authenticate", containsString("error=\"insufficient_scope\""))
                .header("WWW-Authenticate", containsString("scope=\"tickets:read\""));
    }

    @Test
    @DisplayName(
            "AG-S06 /mcp from Origin https://evil.example is 403 even with a valid token; allowlisted origins pass")
    void originCheck() {
        String token = TOKENS.validToken(TestTokens.MCP);
        for (String origin : List.of("https://evil.example", "null", "http://localhost:6274.evil.example")) {
            initialize(token, origin)
                    .then()
                    .statusCode(403)
                    .contentType("application/problem+json")
                    .header("Access-Control-Allow-Origin", org.hamcrest.Matchers.nullValue());
        }
        initialize(null, "https://evil.example").then().statusCode(403);
        // Several Origin headers are refused too.
        mcpRequest()
                .auth()
                .oauth2(token)
                .header("Origin", "http://localhost:6274")
                .header("Origin", "https://evil.example")
                .post("/mcp")
                .then()
                .statusCode(403);

        for (String origin :
                List.of("http://localhost:6274", "http://127.0.0.1:6274", "https://agentgate.test.invalid")) {
            Response r = initialize(token, origin);
            assertThat(r.statusCode()).as(origin + " -> " + r.asString()).isEqualTo(200);
        }
        initialize(token, null).then().statusCode(200);
        // Browser preflight from the Inspector is answered; the challenge header is readable from scripts.
        given().header("Origin", "http://localhost:6274")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type,mcp-protocol-version")
                .options("/mcp")
                .then()
                .statusCode(200)
                .header("Access-Control-Allow-Origin", "http://localhost:6274");
        initialize(null, "http://localhost:6274")
                .then()
                .statusCode(401)
                .header("Access-Control-Expose-Headers", containsString("WWW-Authenticate"));
    }

    @Test
    @DisplayName("AG-S07 an MCP session never forwards the inbound bearer token downstream")
    void noTokenPassthrough() {
        String token = TOKENS.userToken(
                "1e029237-1173-301e-bf5a-f725ba86a08a",
                "f968d35b-b77c-3bf3-b6f7-91cb718d8de3",
                "some-mcp-client",
                List.of("tickets:read", "tickets:write", "tickets:assign"),
                TestTokens.MCP);
        authServer.resetRequests();
        HttpClientStreamableHttpTransport transport = HttpClientStreamableHttpTransport.builder(
                        "http://127.0.0.1:" + port)
                .endpoint("/mcp")
                .requestBuilder(HttpRequest.newBuilder().header("Authorization", "Bearer " + token))
                .build();
        try (McpSyncClient client =
                McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build()) {
            client.initialize();
            client.ping();
            client.listTools();
        }
        List<LoggedRequest> downstream = authServer.findAll(anyRequestedFor(anyUrl()));
        assertThat(downstream).allSatisfy(request -> {
            assertThat(request.containsHeader("Authorization")).isFalse();
            assertThat(request.getBodyAsString()).doesNotContain(token);
            assertThat(request.getUrl()).doesNotContain(token);
        });
    }

    @Test
    @DisplayName("the challenge on other paths stays a plain 403 problem (deny by default)")
    void otherPaths() {
        given().get("/actuator/env")
                .then()
                .statusCode(403)
                .header("WWW-Authenticate", not(containsString("resource_metadata")));
    }
}
