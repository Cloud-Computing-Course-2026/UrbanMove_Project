package com.urbanmove.profiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanmove.profiles.model.AuthenticatedUser;
import com.urbanmove.profiles.model.AuthenticationFailedException;
import com.urbanmove.profiles.model.Role;
import com.urbanmove.profiles.io.JwtVerifier;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Paso 2: Perfiles acepta los tokens de Identidad y rechaza cualquier otro. */
class JwtVerifierTest {

    private final JwtVerifier verifier = new JwtVerifier(TestTokens.SECRET, TestTokens.ISSUER);

    @Test
    void acceptsIdentityTokenAndReadsUserIdEmailAndRole() {
        UUID userId = UUID.randomUUID();

        AuthenticatedUser user = verifier.verify(TestTokens.token(userId, "ana@test.local", "USER"));

        assertThat(user.userId()).isEqualTo(userId);
        assertThat(user.email()).isEqualTo("ana@test.local");
        assertThat(user.role()).isEqualTo(Role.USER);
    }

    @Test
    void rejectsExpiredTamperedForeignOrMalformedTokens() {
        UUID userId = UUID.randomUUID();
        String valid = TestTokens.token(userId, "ana@test.local", "USER");
        String tampered = valid.substring(0, valid.length() - 2) + (valid.endsWith("A") ? "BB" : "AA");

        for (String token : new String[] {
                TestTokens.expired(userId),
                TestTokens.signedWithOtherKey(userId),
                tampered,
                TestTokens.withSubject("ana@test.local"), // formato antiguo: email en sub
                TestTokens.token(userId, "ana@test.local", "SUPERUSER"),
                "no-es-un-jwt"}) {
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
    void refusesToStartWithMissingOrShortSecret() {
        assertThatThrownBy(() -> new JwtVerifier("", TestTokens.ISSUER)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtVerifier("demasiado-corto", TestTokens.ISSUER)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void onlyOwnerOrAdminCanAccessAProfile() {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();

        assertThat(new AuthenticatedUser(owner, "a@test.local", Role.USER).canAccessProfileOf(owner)).isTrue();
        assertThat(new AuthenticatedUser(other, "b@test.local", Role.USER).canAccessProfileOf(owner)).isFalse();
        assertThat(new AuthenticatedUser(other, "m@test.local", Role.MAINTENANCE).canAccessProfileOf(owner)).isFalse();
        assertThat(new AuthenticatedUser(other, "admin@test.local", Role.ADMIN).canAccessProfileOf(owner)).isTrue();
    }
}
