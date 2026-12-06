package com.specshield.agentgate.auth.tokens;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.jwk.JWKMatcher;
import com.nimbusds.jose.jwk.JWKSelector;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RotatingJwksTest {

    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-06T10:00:00Z"));
    private final Clock clock = new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };

    @Test
    @DisplayName("rotation signs with a new key and keeps the old one published for the retention period only")
    void rotation() {
        RotatingJwks keys = new RotatingJwks(clock, Duration.ofHours(1));
        String first = keys.currentKeyId();
        assertThat(keys.publishedKeyIds()).containsExactly(first);

        keys.rotate();
        String second = keys.currentKeyId();
        assertThat(second).isNotEqualTo(first);
        assertThat(keys.publishedKeyIds()).containsExactly(first, second);

        now.set(now.get().plus(Duration.ofMinutes(59)));
        keys.prune();
        assertThat(keys.publishedKeyIds()).containsExactly(first, second);

        now.set(now.get().plus(Duration.ofMinutes(1)));
        keys.prune();
        assertThat(keys.publishedKeyIds()).containsExactly(second);

        keys.rotate();
        assertThat(keys.publishedKeyIds()).hasSize(2).doesNotContain(first).contains(second);
    }

    @Test
    @DisplayName("the key source returns public and private RSA 2048 keys for RS256 to the signer, selected by kid")
    void selection() throws Exception {
        RotatingJwks keys = new RotatingJwks(clock, Duration.ofHours(1));
        var matched = keys.get(
                new JWKSelector(
                        new JWKMatcher.Builder().keyID(keys.currentKeyId()).build()),
                null);
        assertThat(matched).hasSize(1);
        assertThat(matched.getFirst().toRSAKey().size()).isEqualTo(2048);
        assertThat(matched.getFirst().getAlgorithm().getName()).isEqualTo("RS256");
        assertThat(matched.getFirst().isPrivate()).isTrue();
    }
}
