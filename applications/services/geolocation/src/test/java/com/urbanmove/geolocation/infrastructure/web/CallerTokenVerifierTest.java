package com.urbanmove.geolocation.infrastructure.web;

import static com.urbanmove.geolocation.infrastructure.web.TestTokens.ISSUER;
import static com.urbanmove.geolocation.infrastructure.web.TestTokens.SECRET;
import static com.urbanmove.geolocation.infrastructure.web.TestTokens.USER_SCOPE;
import static com.urbanmove.geolocation.infrastructure.web.TestTokens.person;
import static com.urbanmove.geolocation.infrastructure.web.TestTokens.signed;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CallerTokenVerifierTest {
    private final CallerTokenVerifier verifier = new CallerTokenVerifier(ISSUER, SECRET);

    @Test
    void readsThePermissionsOfAPerson() {
        Caller caller = verifier.verify(TestTokens.user());

        assertThat(caller.can(Caller.READ_ZONES)).isTrue();
        assertThat(caller.can(Caller.MANAGE_ZONES)).isFalse();
        assertThat(verifier.verify(TestTokens.admin()).can(Caller.MANAGE_ZONES)).isTrue();
    }

    /** Un token de servicio es válido. Si puede usar la operación lo decide CallerAccess (ver ZoneApiTest). */
    @Test
    void tellsAServiceFromAPerson() {
        Caller rentals = verifier.verify(TestTokens.rentals());
        Caller user = verifier.verify(TestTokens.user());

        assertThat(rentals.isService(Caller.RENTALS)).isTrue();
        assertThat(rentals.isService("fleet")).isFalse();
        assertThat(rentals.isPerson()).isFalse();
        assertThat(user.isPerson()).isTrue();
        assertThat(user.isService(user.id())).isFalse();
    }

    @Test
    void aTokenWithoutScopeHasNoPermissions() {
        assertThat(verifier.verify(signed(person(null))).permissions()).isEmpty();
    }

    @Test
    void rejectsTokensThatBreakTheContract() {
        Map<String, String> invalid = Map.of(
                "otro emisor", signed(person(USER_SCOPE).issuer("urbanmove-aws")),
                "otra audiencia", signed(person(USER_SCOPE).audience().clear().add("fleet").and()),
                "caducado", signed(person(USER_SCOPE).expiration(new Date(0))),
                "sin caducidad", signed(person(USER_SCOPE).expiration(null)),
                "sin subject_type", signed(person(USER_SCOPE).claim("subject_type", null)),
                "sub que no es un usuario", signed(person(USER_SCOPE).subject("fleet")),
                "subject_type desconocido", signed(person(USER_SCOPE).claim("subject_type", "robot")),
                "otra clave", person(USER_SCOPE).signWith(Jwts.SIG.HS256.key().build()).compact(),
                "otro algoritmo", person(USER_SCOPE).signWith(Keys.hmacShaKeyFor(
                        "test-only-".repeat(7).getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS512).compact(),
                "texto", "no-es-un-token");

        invalid.forEach((name, token) -> assertThatThrownBy(() -> verifier.verify(token)).as(name)
                .isInstanceOf(AuthenticationFailedException.class));
    }
}
