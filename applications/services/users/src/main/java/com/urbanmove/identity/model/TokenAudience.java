package com.urbanmove.identity.model;

import java.util.List;

/**
 * Servicios para los que vale cada token (claim aud). Es el único sitio donde se define:
 * un servicio nuevo que reciba tokens de personas se añade a FOR_PEOPLE y al contrato del token.
 */
public final class TokenAudience {
    /** Nombre de este servicio, Usuarios: Identidad y Perfiles. */
    public static final String USERS = "users";
    public static final List<String> FOR_PEOPLE = List.of(USERS, "history", "fleet", "reservations", "geolocation");
    public static final List<String> FOR_FLEET = List.of("fleet");
    /** Viajes llama a dos servicios con el mismo token: Flota y Geolocalización. */
    public static final List<String> FOR_RENTALS = List.of("fleet", "geolocation");
    public static final List<String> FOR_GEOLOCATION = List.of("geolocation");

    public static final List<String> FOR_ANALYTICS = List.of("analytics");
    public static final List<String> FOR_STATIONS = List.of("stations");

    private TokenAudience() {
    }
}
