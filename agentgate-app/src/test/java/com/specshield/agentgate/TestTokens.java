package com.specshield.agentgate;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Instant;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Signs test tokens with a throwaway RSA key and publishes the matching JWK set (served by WireMock). */
final class TestTokens {

    static final String ISSUER = "http://test-issuer.invalid";

    private final RSAKey key;
    private final NimbusJwtEncoder encoder;

    TestTokens() {
        try {
            this.key = new RSAKeyGenerator(2048).keyID("test-only-key").generate();
        } catch (com.nimbusds.jose.JOSEException e) {
            throw new IllegalStateException(e);
        }
        this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    String jwkSetJson() {
        return new JWKSet(key.toPublicJWK()).toString();
    }

    String token(String issuer, Instant issuedAt, Instant expiresAt, List<String> scopes) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject("synthetic-agent-client")
                .audience(List.of("agentgate-test"))
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("scope", String.join(" ", scopes))
                .build();
        JwsHeader header =
                JwsHeader.with(SignatureAlgorithm.RS256).keyId(key.getKeyID()).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    /** A token for a user of a tenant, issued to {@code clientId} (claims as described in JwtCallerSource). */
    String userToken(String tenantId, String userId, String clientId, List<String> scopes) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(userId)
                .audience(List.of("agentgate-test"))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("scope", String.join(" ", scopes));
        if (tenantId != null) {
            claims.claim("tenant_id", tenantId);
        }
        if (clientId != null) {
            claims.claim("client_id", clientId);
        }
        JwsHeader header =
                JwsHeader.with(SignatureAlgorithm.RS256).keyId(key.getKeyID()).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    String validToken() {
        Instant now = Instant.now();
        return token(ISSUER, now, now.plusSeconds(600), List.of("tickets:read"));
    }
}
