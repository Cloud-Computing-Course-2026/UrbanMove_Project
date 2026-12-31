package com.urbanmove.reservations.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanmove.reservations.support.TestTokens;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JwtVerifierTest {
    private final JwtVerifier verifier = new JwtVerifier(TestTokens.SECRET, TestTokens.ISSUER);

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
    void rejectsTokensWithAWrongIssuerAudienceOrSubjectType() {
        TestTokens.withOneWrongClaim(UUID.randomUUID()).forEach((reason, token) ->
                assertThatThrownBy(() -> verifier.verify(token)).as(reason)
                        .isInstanceOf(AuthenticationFailedException.class));
    }

    @Test
    void onlyAcceptsHs256EvenIfTheSignatureIsCorrect() {
        String longSecret = "test-only-".repeat(7); // 70 bytes: también valdría para HS512
        JwtVerifier longKeyVerifier = new JwtVerifier(longSecret, TestTokens.ISSUER);

        assertThatThrownBy(() -> longKeyVerifier.verify(TestTokens.signedWithHs512(UUID.randomUUID(), longSecret)))
                .isInstanceOf(AuthenticationFailedException.class);
    }

    @Test
    void refusesToStartWithoutIssuer() {
        assertThatThrownBy(() -> new JwtVerifier(TestTokens.SECRET, " "))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_ISSUER");
    }

    @Test
    void refusesToStartWithAShortOrMissingSecret() {
        assertThatThrownBy(() -> new JwtVerifier("", TestTokens.ISSUER)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtVerifier("corto", TestTokens.ISSUER)).isInstanceOf(IllegalStateException.class);
    }
}
