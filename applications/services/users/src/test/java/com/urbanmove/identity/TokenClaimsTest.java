package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.identity.io.JwtManager;
import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.model.UserCredential;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Contrato del token (docs/contrato-token.md). Los valores se escriben a mano para detectar cualquier cambio. */
class TokenClaimsTest {
    private static final String SECRET = "test-only-jwt-secret-not-for-real-use-0123456789";
    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void personTokenCarriesTheWholeContract() throws Exception {
        UserCredential user = UserCredential.newUser("tecnico@test.local", "hash", Role.MAINTENANCE);

        JsonNode expected = new ObjectMapper().readTree("""
                {"iss": "urbanmove-test", "aud": ["users", "history", "fleet", "reservations", "geolocation"],
                 "sub": "%s", "subject_type": "user",
                 "email": "tecnico@test.local", "role": "MAINTENANCE", "scope": "fleet.read fleet.maintenance geolocation.zones.read",
                 "iat": %d, "exp": %d}
                """.formatted(user.getId(), NOW.getEpochSecond(), NOW.getEpochSecond() + 900));

        assertThat(payload(manager("urbanmove-test").generateToken(user))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
            "USER, fleet.read geolocation.zones.read",
            "MAINTENANCE, fleet.read fleet.maintenance geolocation.zones.read",
            "ADMIN, fleet.read fleet.inventory fleet.audit fleet.purchase fleet.relocate "
                    + "geolocation.zones.read geolocation.zones.manage"})
    void eachRoleGetsExactlyItsScopes(Role role, String expectedScope) throws Exception {
        assertThat(scopeOf(role)).isEqualTo(expectedScope);
    }

    @ParameterizedTest
    @EnumSource(Role.class)
    void noPersonCanAssignOrReleaseVehicles(Role role) throws Exception {
        assertThat(scopeOf(role).split(" ")).doesNotContain("fleet.assign", "fleet.release", "fleet.handoff", "fleet.start");
    }

    /** La consulta de vehículos por zona es solo de Flota, también para ADMIN. */
    @ParameterizedTest
    @EnumSource(Role.class)
    void noPersonCanQueryVehicleMembership(Role role) throws Exception {
        assertThat(scopeOf(role).split(" ")).doesNotContain("geolocation.membership.read");
    }

    @Test
    void issuerComesFromTheConfiguration() throws Exception {
        UserCredential user = UserCredential.newUser("aws@test.local", "hash", Role.USER);

        assertThat(payload(manager("urbanmove-aws").generateToken(user)).get("iss").asText()).isEqualTo("urbanmove-aws");
    }

    /** Con 64 bytes o más, jjwt elegiría HS512 si no se fija el algoritmo; el contrato dice HS256. */
    @Test
    void signsWithHs256WhateverTheSecretLength() throws Exception {
        UserCredential user = UserCredential.newUser("clave@test.local", "hash", Role.USER);
        JwtManager longKeyManager = new JwtManager("test-only-".repeat(7), "urbanmove-test", Duration.ofMinutes(15), CLOCK);

        String token = longKeyManager.generateToken(user);

        JsonNode header = new ObjectMapper().readTree(Base64.getUrlDecoder().decode(token.split("\\.")[0]));
        assertThat(header.get("alg").asText()).isEqualTo("HS256");
        assertThat(longKeyManager.validate(token).userId()).isEqualTo(user.getId());
    }

    @Test
    void refusesToStartWithoutIssuer() {
        assertThatThrownBy(() -> manager(" "))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_ISSUER");
    }

    private static String scopeOf(Role role) throws Exception {
        UserCredential user = UserCredential.newUser("rol@test.local", "hash", role);
        return payload(manager("urbanmove-test").generateToken(user)).get("scope").asText();
    }

    private static JwtManager manager(String issuer) {
        return new JwtManager(SECRET, issuer, Duration.ofMinutes(15), CLOCK);
    }

    private static JsonNode payload(String token) throws Exception {
        return new ObjectMapper().readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
    }
}
