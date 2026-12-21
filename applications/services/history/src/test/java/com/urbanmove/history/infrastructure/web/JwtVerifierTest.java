package com.urbanmove.history.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class JwtVerifierTest {
    private final JwtVerifier verifier = new JwtVerifier(TestTokens.SECRET);

    @Test
    void returnsTheUserOfAValidToken() {
        UUID userId = UUID.randomUUID();

        assertThat(verifier.verify(TestTokens.validFor(userId))).isEqualTo(userId);
    }

    @Test
    void rejectsTamperedExpiredAndMalformedTokens() {
        UUID userId = UUID.randomUUID();
        String valid = TestTokens.validFor(userId);
        for (String token : new String[] {
                valid.substring(0, valid.length() - 2) + "xx",
                TestTokens.expiredFor(userId),
                TestTokens.signedWithAnotherKey(userId),
                TestTokens.withSubject("no-es-uuid"),
                "no.es.jwt"}) {
            assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(AuthenticationFailedException.class);
        }
    }

    @Test
    void refusesToStartWithAShortOrMissingSecret() {
        assertThatThrownBy(() -> new JwtVerifier("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtVerifier("corto")).isInstanceOf(IllegalStateException.class);
    }
}
