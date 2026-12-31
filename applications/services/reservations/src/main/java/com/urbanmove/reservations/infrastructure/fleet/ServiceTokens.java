package com.urbanmove.reservations.infrastructure.fleet;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.reservations.infrastructure.fleet.HttpCalls.NoResponseException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

/**
 * Token de Reservas para llamar a Flota (users/docs/contrato-token.md). Se guarda en memoria hasta poco antes de
 * caducar. Ni el token ni el secreto aparecen en mensajes o registros.
 */
final class ServiceTokens {
    private static final Duration RENEWAL_MARGIN = Duration.ofSeconds(60);
    /** Caracteres de un token Bearer (RFC 6750). Otro valor haría que HttpRequest lo mostrara en su error. */
    private static final String TOKEN_FORMAT = "[A-Za-z0-9._~+/=-]+";

    private record CachedToken(String value, Instant renewAt) {
        @Override
        public String toString() {
            return "CachedToken[renewAt=" + renewAt + "]";
        }
    }

    private final HttpCalls http;
    private final ObjectMapper json;
    private final Clock clock;
    private final HttpRequest request;
    private volatile CachedToken cached;

    /** @param identityUrl vacía, igual que las credenciales, si no están configuradas */
    ServiceTokens(HttpCalls http, ObjectMapper json, Clock clock, String identityUrl, String clientId,
                  String clientSecret) {
        this.http = http;
        this.json = json;
        this.clock = clock;
        this.request = identityUrl.isBlank() || clientId.isBlank() || clientSecret.isBlank() ? null
                : tokenRequest(identityUrl, clientId, clientSecret);
    }

    boolean isConfigured() {
        return request != null;
    }

    /** Dos hilos pueden pedirlo a la vez: solo cuesta una petición de más y así ninguno espera al otro. */
    String current() throws NoResponseException {
        CachedToken token = cached;
        if (token == null || !clock.instant().isBefore(token.renewAt())) {
            token = requestToken();
            cached = token;
        }
        return token.value();
    }

    /** Flota lo ha rechazado: el siguiente se pide de nuevo, salvo que otro hilo ya lo haya renovado. */
    void discard(String rejected) {
        CachedToken token = cached;
        if (token != null && token.value().equals(rejected)) {
            cached = null;
        }
    }

    private CachedToken requestToken() throws NoResponseException {
        if (!isConfigured()) {
            throw new NoResponseException("faltan IDENTITY_URL o las credenciales de Reservas");
        }
        HttpResponse<String> response = http.send(request);
        if (response.statusCode() != 200) {
            throw new NoResponseException("Identidad responde " + response.statusCode());
        }
        try {
            JsonNode body = json.readTree(response.body());
            String token = body.path("access_token").asText();
            if (!token.matches(TOKEN_FORMAT) || !body.path("expires_in").canConvertToInt()) {
                throw new NoResponseException("Identidad no devuelve un token válido");
            }
            return new CachedToken(token, clock.instant().plusSeconds(body.path("expires_in").asInt()).minus(RENEWAL_MARGIN));
        } catch (JsonProcessingException malformed) {
            throw new NoResponseException("Identidad no devuelve JSON");
        }
    }

    private static HttpRequest tokenRequest(String identityUrl, String clientId, String clientSecret) {
        String credentials = Base64.getEncoder()
                .encodeToString((clientId + ":" + clientSecret).getBytes(StandardCharsets.UTF_8));
        return HttpRequest.newBuilder(URI.create(identityUrl + "/auth/token"))
                .header("Authorization", "Basic " + credentials)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials")).build();
    }
}
