package com.specshield.agentgate.auth.tokens;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * RS256 signing keys that rotate. New tokens are signed with the newest key (its id goes in the {@code kid} header);
 * the JWK set publishes the newest key and every key retired less than {@code retention} ago, so tokens signed just
 * before a rotation keep validating (retention must exceed the access token lifetime plus resource-server JWK caching).
 *
 * <p>Known limitation (demo): keys live in memory. A restart creates a new key, so earlier access tokens stop
 * validating once resource servers refresh the JWK set, and people sign in again.
 */
public class RotatingJwks implements JWKSource<SecurityContext> {

    private static final Logger log = LoggerFactory.getLogger(RotatingJwks.class);

    private record Key(RSAKey jwk, Instant retiredAt) {}

    private final Clock clock;
    private final Duration retention;
    private final List<Key> keys = new ArrayList<>();

    public RotatingJwks(Clock clock, Duration retention) {
        this.clock = clock;
        this.retention = retention;
        rotate();
    }

    /** Creates a new signing key, retires the current one and drops keys retired longer than the retention ago. */
    public synchronized void rotate() {
        Instant now = clock.instant();
        if (!keys.isEmpty()) {
            Key current = keys.getLast();
            keys.set(keys.size() - 1, new Key(current.jwk(), now));
        }
        keys.removeIf(
                k -> k.retiredAt() != null && !k.retiredAt().plus(retention).isAfter(now));
        keys.add(new Key(generate(now), null));
        log.info("signing key rotated; {} key(s) published", keys.size());
    }

    /** Removes expired retired keys without rotating (called with the rotation schedule). */
    public synchronized void prune() {
        Instant now = clock.instant();
        keys.removeIf(
                k -> k.retiredAt() != null && !k.retiredAt().plus(retention).isAfter(now));
    }

    public synchronized String currentKeyId() {
        return keys.getLast().jwk().getKeyID();
    }

    public synchronized List<String> publishedKeyIds() {
        return keys.stream().map(k -> k.jwk().getKeyID()).toList();
    }

    @Override
    public synchronized List<JWK> get(JWKSelector selector, SecurityContext context) {
        return selector.select(new JWKSet(keys.stream().map(k -> (JWK) k.jwk()).toList()));
    }

    private static RSAKey generate(Instant now) {
        try {
            return new RSAKeyGenerator(2048)
                    .keyID(now.getEpochSecond() + "-"
                            + UUID.randomUUID().toString().substring(0, 8))
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256)
                    .issueTime(java.util.Date.from(now))
                    .generate();
        } catch (JOSEException e) {
            throw new IllegalStateException("cannot generate an RSA key", e);
        }
    }
}
