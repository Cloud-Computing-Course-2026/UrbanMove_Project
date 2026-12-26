package com.urbanmove.profiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * Arranca la aplicación entera con su application.properties real (sin el perfil "test"): sin JWT_SECRET no arranca.
 * Los argumentos tienen prioridad sobre las variables de entorno, así que el test no depende de la máquina.
 */
class StartupWithoutSecretTest {

    @Test
    void doesNotStartWithoutJwtSecret() {
        assertThatThrownBy(() -> start("").close())
                .rootCause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET no definido");
    }

    /** Control: con los mismos argumentos y un secreto válido sí arranca, luego el fallo anterior es por el secreto. */
    @Test
    void startsWithJwtSecret() {
        try (ConfigurableApplicationContext context = start(TestTokens.SECRET)) {
            assertThat(context.isRunning()).isTrue();
        }
    }

    private static ConfigurableApplicationContext start(String jwtSecret) {
        return new SpringApplicationBuilder(ProfilesServiceApplication.class).run(
                "--JWT_SECRET=" + jwtSecret,
                "--JWT_ISSUER=" + TestTokens.ISSUER,
                "--PORT=0",
                "--PROFILES_EVENTS_ENABLED=false",
                "--DB_URL=jdbc:h2:mem:startup;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
                "--DB_USER=sa",
                "--DB_PASSWORD=");
    }
}
