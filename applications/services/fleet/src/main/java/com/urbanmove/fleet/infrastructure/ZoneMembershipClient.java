package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.fleet.application.ZoneMembership;
import com.urbanmove.fleet.domain.Fleet.Failure;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class ZoneMembershipClient implements ZoneMembership {
    private static final long CALL_LIMIT = Duration.ofSeconds(2).toNanos();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1))
            .version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER).build();
    private final ObjectMapper json = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    private final HttpRequest grant;
    private final URI geolocation;
    private volatile Token cached;

    private record Token(String value, long renewAt) {
        @Override public String toString() { return "Fleet service token"; }
    }

    public ZoneMembershipClient(@Value("${FLEET_CLIENT_SECRET:}") String secret,
                                @Value("${FLEET_IDENTITY_URL:http://localhost:8100}") String identityUrl,
                                @Value("${FLEET_GEOLOCATION_URL:http://localhost:8102}") String geolocationUrl) {
        geolocation = URI.create(geolocationUrl);
        String basic = Base64.getEncoder().encodeToString(("fleet:" + secret).getBytes(StandardCharsets.UTF_8));
        grant = secret.isBlank() || identityUrl.isBlank() || geolocationUrl.isBlank() ? null
                : HttpRequest.newBuilder(URI.create(identityUrl).resolve("/auth/token"))
                    .header("Authorization", "Basic " + basic)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials")).build();
    }

    @Override
    public List<UUID> members(UUID zone, List<UUID> candidates, long deadlineNanos) {
        if (grant == null) throw unavailable();
        try {
            Token token = token(deadlineNanos);
            URI uri = geolocation.resolve("/api/v1/geolocation/zones/" + zone + "/vehicle-membership");
            var request = HttpRequest.newBuilder(uri)
                    .header("Authorization", "Bearer " + token.value())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(Map.of("vehicleIds", candidates))))
                    .build();
            var response = send(request, deadlineNanos);
            if (response.statusCode() == 401 && cached == token) cached = null;
            if (response.statusCode() == 404 && mediaType(response, "application/problem+json")) {
                JsonNode problem = json.readTree(response.body());
                if (problem.path("status").isIntegralNumber() && problem.path("status").asLong() == 404
                        && problem.path("detail").isTextual()
                        && problem.path("title").isTextual() && problem.path("type").isTextual()) {
                    throw new Failure("ZONE_NOT_FOUND", "Unknown or inactive zone");
                }
            }
            JsonNode result = success(response);
            JsonNode ids = result.path("vehicleIds");
            if (result.size() != 1 || !ids.isArray() || ids.size() > candidates.size()) throw unavailable();
            List<UUID> matches = new ArrayList<>();
            for (JsonNode node : ids) {
                if (!node.isTextual()) throw unavailable();
                UUID id = UUID.fromString(node.textValue());
                if (!id.toString().equalsIgnoreCase(node.textValue())) throw unavailable();
                matches.add(id);
            }
            return matches;
        } catch (IOException | IllegalArgumentException malformed) {
            throw unavailable();
        }
    }

    private Token token(long deadline) throws IOException {
        Token existing = cached;
        long now = System.nanoTime();
        if (existing != null && existing.renewAt() - now > 0) return existing;
        JsonNode body = success(send(grant, deadline));
        JsonNode ttl = body.path("expires_in");
        String bearer = body.path("access_token").textValue();
        if (!"Bearer".equals(body.path("token_type").textValue())
                || !"geolocation.membership.read".equals(body.path("scope").textValue())
                || bearer == null || !bearer.matches("[A-Za-z0-9._~+/=-]+")
                || !ttl.isIntegralNumber() || !ttl.canConvertToInt() || ttl.intValue() <= 0) throw unavailable();
        Token fresh = new Token(bearer, now + Duration.ofSeconds(ttl.intValue() - 60L).toNanos());
        cached = fresh;
        return fresh;
    }

    private JsonNode success(HttpResponse<byte[]> response) throws IOException {
        if (response.statusCode() != 200 || !mediaType(response, "application/json")) throw unavailable();
        return json.readTree(response.body());
    }

    private static boolean mediaType(HttpResponse<?> response, String expected) {
        String actual = response.headers().firstValue("Content-Type").orElse("");
        return expected.equalsIgnoreCase(actual.split(";", 2)[0].trim());
    }

    // One retry on transient failures only. The deadline covers the complete response body.
    private HttpResponse<byte[]> send(HttpRequest request, long deadline) {
        for (int attempt = 0; attempt < 2; attempt++) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw unavailable();
            var pending = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
            try {
                var response = pending.get(Math.min(remaining, CALL_LIMIT), TimeUnit.NANOSECONDS);
                switch (response.statusCode()) {
                    case 502, 503, 504 -> { }
                    default -> { return response; }
                }
            } catch (TimeoutException timeout) {
                pending.cancel(true);
            } catch (ExecutionException failed) {
                if (!(failed.getCause() instanceof IOException)) throw unavailable();
            } catch (InterruptedException interrupted) {
                pending.cancel(true);
                Thread.currentThread().interrupt();
                throw unavailable();
            }
        }
        throw unavailable();
    }

    private static Failure unavailable() {
        return new Failure("ZONE_UNAVAILABLE", "Zone search unavailable");
    }
}
