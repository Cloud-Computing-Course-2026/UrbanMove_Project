package com.urbanmove.reservations.infrastructure.persistence;

import com.urbanmove.reservations.support.TestTokens;
import org.springframework.test.context.DynamicPropertyRegistry;

/** Base PostgreSQL desechable: las pruebas borran sus tablas. No hay H2 porque no admite los índices parciales. */
public final class TestDatabase {
    public static final String URL_VARIABLE = "RESERVATIONS_TEST_DB_URL";

    private TestDatabase() {
    }

    public static String url() {
        return System.getenv(URL_VARIABLE);
    }

    public static String user() {
        return System.getenv("RESERVATIONS_TEST_DB_USER");
    }

    public static String password() {
        return System.getenv("RESERVATIONS_TEST_DB_PASSWORD");
    }

    public static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", TestDatabase::url);
        registry.add("spring.datasource.username", TestDatabase::user);
        registry.add("spring.datasource.password", TestDatabase::password);
        registry.add("urbanmove.jwt.secret", () -> TestTokens.SECRET);
        registry.add("urbanmove.jwt.issuer", () -> TestTokens.ISSUER);
        registry.add("urbanmove.internal-auth-token", () -> TestTokens.INTERNAL);
        registry.add("management.server.port", () -> 0); // Varios contextos de prueba no chocan.
        // Cada prueba los ejecuta cuando le conviene.
        registry.add("reservations.reconciler.enabled", () -> false);
        registry.add("reservations.events.enabled", () -> false);
    }
}
