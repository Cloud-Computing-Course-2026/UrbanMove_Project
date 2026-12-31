package com.urbanmove.reservations.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class InternalTokenVerifierTest {
    private final InternalTokenVerifier verifier = new InternalTokenVerifier("token-correcto");

    @Test
    void acceptsTheConfiguredToken() {
        assertThatCode(() -> verifier.verify("token-correcto")).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "token-correct", "token-correcto2", "TOKEN-CORRECTO", "otro-token-cor"})
    void rejectsAnyOther(String token) {
        assertThatThrownBy(() -> verifier.verify(token)).isInstanceOf(InternalTokenVerifier.RejectedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  "})
    void theServiceDoesNotStartWithoutAToken(String token) {
        assertThatThrownBy(() -> new InternalTokenVerifier(token)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("URBANMOVE_INTERNAL_AUTH_TOKEN");
    }
}
