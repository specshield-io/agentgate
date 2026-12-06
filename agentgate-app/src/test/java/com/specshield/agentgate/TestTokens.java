package com.specshield.agentgate;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Signs test tokens with a throwaway RSA key and publishes the matching JWK set (served by WireMock). */
public final class TestTokens {

    static final String ISSUER = "http://test-issuer.invalid";
    static final String PUBLIC_URL = "https://agentgate.test.invalid";
    static final String MCP = PUBLIC_URL + "/mcp";
    static final String API = PUBLIC_URL + "/api";

    private final RSAKey key;
    private final NimbusJwtEncoder encoder;

    public TestTokens() {
        try {
            this.key = new RSAKeyGenerator(2048).keyID("test-only-key").generate();
        } catch (com.nimbusds.jose.JOSEException e) {
            throw new IllegalStateException(e);
        }
        this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    /** The resource-server settings every app IT uses: issuer, JWK set at {@code jwksBaseUrl}, public URL. */
    public static void register(DynamicPropertyRegistry registry, java.util.function.Supplier<String> jwksBaseUrl) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> jwksBaseUrl.get() + "/oauth2/jwks");
        registry.add("agentgate.security.public-url", () -> PUBLIC_URL);
    }

    public String jwkSetJson() {
        return new JWKSet(key.toPublicJWK()).toString();
    }

    String token(String issuer, Instant issuedAt, Instant expiresAt, List<String> scopes, List<String> audience) {
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("synthetic-agent-client")
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("scope", String.join(" ", scopes));
        if (!audience.isEmpty()) {
            claims.audience(audience);
        }
        return sign(claims.build());
    }

    String token(String issuer, Instant issuedAt, Instant expiresAt, List<String> scopes) {
        return token(issuer, issuedAt, expiresAt, scopes, List.of(MCP));
    }

    /** A token for a user of a tenant, issued to {@code clientId} for the REST API (claims as in JwtCallerSource). */
    String userToken(String tenantId, String userId, String clientId, List<String> scopes) {
        return userToken(tenantId, userId, clientId, scopes, API);
    }

    String userToken(String tenantId, String userId, String clientId, List<String> scopes, String audience) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(userId)
                .audience(List.of(audience))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                // A JSON array, as Spring Authorization Server issues it (the other tokens use the RFC 9068 string
                // form).
                .claim("scope", scopes);
        if (tenantId != null) {
            claims.claim("tenant_id", tenantId);
        }
        if (clientId != null) {
            claims.claim("client_id", clientId);
        }
        return sign(claims.build());
    }

    /** An unexpired tickets:read token for {@code audience}, without a tenant user. */
    String validToken(String audience) {
        Instant now = Instant.now();
        return token(ISSUER, now, now.plusSeconds(600), List.of("tickets:read"), List.of(audience));
    }

    /** The same claims as a valid MCP token, but unsigned ({@code alg: none}). */
    static String unsignedToken() {
        Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
        long now = Instant.now().getEpochSecond();
        String header = b64.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String claims = b64.encodeToString(("{\"iss\":\"" + ISSUER + "\",\"sub\":\"x\",\"aud\":\"" + MCP + "\",\"iat\":"
                        + now + ",\"exp\":" + (now + 600) + ",\"scope\":\"tickets:read\"}")
                .getBytes(StandardCharsets.UTF_8));
        return header + "." + claims + ".";
    }

    private String sign(JwtClaimsSet claims) {
        JwsHeader header =
                JwsHeader.with(SignatureAlgorithm.RS256).keyId(key.getKeyID()).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
