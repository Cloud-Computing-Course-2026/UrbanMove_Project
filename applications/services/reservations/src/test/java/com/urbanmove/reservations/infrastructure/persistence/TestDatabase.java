package com.urbanmove.reservations.infrastructure.persistence;

import org.springframework.test.context.DynamicPropertyRegistry;

/** Base PostgreSQL desechable: las pruebas borran sus tablas. No hay H2 porque no admite los índices parciales. */
final class TestDatabase {
    static final String URL_VARIABLE = "RESERVATIONS_TEST_DB_URL";

    private TestDatabase() {
    }

    static String url() {
        return System.getenv(URL_VARIABLE);
    }

    static String user() {
        return System.getenv("RESERVATIONS_TEST_DB_USER");
    }

    static String password() {
        return System.getenv("RESERVATIONS_TEST_DB_PASSWORD");
    }

    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", TestDatabase::url);
        registry.add("spring.datasource.username", TestDatabase::user);
        registry.add("spring.datasource.password", TestDatabase::password);
    }
}
