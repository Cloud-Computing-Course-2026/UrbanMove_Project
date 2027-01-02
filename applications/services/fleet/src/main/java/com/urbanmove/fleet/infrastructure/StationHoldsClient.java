package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.fleet.application.StationHolds;
import com.urbanmove.fleet.domain.Fleet.Failure;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class StationHoldsClient implements StationHolds {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final ObjectMapper json = new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY);
    private final URI stations;
    private final HttpRequest grant;
    private volatile Token cached;

    private record Token(String value, Instant renewAt) {
        @Override public String toString() { return "Station access token"; }
    }

    StationHoldsClient(@Value("${FLEET_RELOCATION_CLIENT_SECRET:}") String secret,
                       @Value("${FLEET_IDENTITY_URL:http://localhost:8100}") String identity,
                       @Value("${FLEET_STATIONS_URL:http://localhost:8101}") String endpoint) {
        stations = URI.create(endpoint);
        String basic = Base64.getEncoder().encodeToString(("fleet_relocation:" + secret).getBytes(StandardCharsets.UTF_8));
        grant = secret.isBlank() || identity.isBlank() || endpoint.isBlank() ? null :
                HttpRequest.newBuilder(URI.create(identity).resolve("/auth/token"))
                        .header("Authorization", "Basic " + basic)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials")).build();
    }

    public void prepare(Hold hold) { exchange(hold, hold.evidenceId(), "PREPARE"); }

    public void abort(Hold hold, UUID abortId) { exchange(hold, abortId, "ABORT_PREPARATION"); }

    public void verify(Hold hold) {
        validate(hold, hold.evidenceId(), "PREPARE", current(hold, hold.evidenceId()));
    }

    public UUID move(Hold hold, UUID intentId, String action) {
        return switch (action) {
            case "AUTHORIZE_DEPARTURE", "STOP_DEPARTURE", "SETTLE_ORIGIN",
                    "SETTLE_DESTINATION", "SETTLE_OBSERVED" -> exchange(hold, intentId, action);
            default -> throw new Failure("INVALID_CONTENT", "Unsupported station movement");
        };
    }

    private UUID exchange(Hold h, UUID intent, String action) {
        boolean prepare = action.equals("PREPARE");
        boolean abort = action.equals("ABORT_PREPARATION");
        var body = json.createObjectNode().put("action", action).put("vehicleId", h.vehicleId().toString())
                .put("originStationId", h.originStationId().toString())
                .put("destinationStationId", h.destinationStationId().toString());
        if (!prepare) body.put("preparationId", h.evidenceId().toString());
        String path = "/api/v1/stations/relocations/" + h.orderId();
        var result = request(path + "/intents/" + intent, body.toString());
        int status = result.statusCode();
        if (status != 200 && status != 201) {
            if (!abort && (status == 409 || status == 422 || (prepare && status == 404))) {
                var problemStatus = read(result, "application/problem+json").path("status");
                if (!problemStatus.isInt() || problemStatus.intValue() != status) throw unavailable();
                String code = status == 409 ? "CONFLICT" : status == 404 ? "NOT_FOUND" : "INVALID_CONTENT";
                throw new Failure(code, "Station action refused");
            }
            throw unavailable();
        }
        JsonNode receipt = read(result, "application/json");
        if (!abort && !receipt.equals(current(h, intent))) throw unavailable();
        return validate(h, intent, action, receipt);
    }

    private JsonNode current(Hold h, UUID intent) {
        var proof = request("/api/v1/stations/relocations/" + h.orderId() + "/evidence/" + intent, null);
        if (proof.statusCode() != 200) throw unavailable();
        var snapshot = read(proof, "application/json");
        if (!snapshot.path("current").isBoolean() || !snapshot.path("current").booleanValue()) throw unavailable();
        return snapshot.path("receipt");
    }

    private UUID validate(Hold h, UUID intent, String action, JsonNode receipt) {
        if (!matches(receipt, "orderId", h.orderId()) || !matches(receipt, "vehicleId", h.vehicleId())
                || !matches(receipt, "originStationId", h.originStationId())
                || !matches(receipt, "destinationStationId", h.destinationStationId())
                || !matches(receipt, "preparationId", h.evidenceId()) || !matches(receipt, "evidenceId", intent)
                || !action.equals(receipt.path("action").textValue())
                || !receipt.path("destinationHeld").isBoolean()) throw unavailable();
        for (String field : new String[]{"stationVersion", "destinationVersion"}) {
            var version = receipt.path(field);
            if (!version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() < 0) throw unavailable();
        }
        try {
            if (Instant.parse(receipt.path("observedAt").asText()).isAfter(
                    Instant.parse(receipt.path("issuedAt").asText()))) throw unavailable();
        } catch (java.time.DateTimeException invalid) {
            throw unavailable();
        }
        boolean origin = matches(receipt, "stationId", h.originStationId());
        boolean destination = matches(receipt, "stationId", h.destinationStationId());
        if (!origin && !destination) throw unavailable();
        if ((action.equals("SETTLE_DESTINATION") && !destination)
                || (action.equals("SETTLE_ORIGIN") && !origin)) {
            throw new Failure("INVALID_CONTENT", "Station evidence contradicts requested endpoint");
        }
        boolean held = switch (action) {
            case "PREPARE", "AUTHORIZE_DEPARTURE" -> true;
            case "STOP_DEPARTURE" -> origin;
            default -> false;
        };
        if (receipt.path("destinationHeld").booleanValue() != held
                || (destination && (held || action.equals("ABORT_PREPARATION")))) throw unavailable();
        return origin ? h.originStationId() : h.destinationStationId();
    }

    private static boolean matches(JsonNode receipt, String field, UUID expected) {
        return expected.toString().equals(receipt.path(field).textValue());
    }

    private HttpResponse<byte[]> request(String path, String body) {
        for (int attempt = 0; attempt < 2; attempt++) {
            Token token = token();
            var builder = HttpRequest.newBuilder(stations.resolve(path)).header("Authorization", "Bearer " + token.value());
            if (body != null) builder.header("Content-Type", "application/json").PUT(HttpRequest.BodyPublishers.ofString(body));
            var response = send(builder.build());
            if (response.statusCode() != 401) return response;
            if (cached == token) cached = null;
        }
        throw unavailable();
    }

    private synchronized Token token() {
        if (grant == null) throw unavailable();
        Instant now = Instant.now();
        if (cached != null && now.isBefore(cached.renewAt())) return cached;
        var response = send(grant);
        if (response.statusCode() != 200) throw unavailable();
        var credentials = read(response, "application/json");
        String bearer = credentials.path("access_token").textValue();
        int ttl = credentials.path("expires_in").asInt();
        if (!"stations.relocation.manage".equals(credentials.path("scope").textValue())
                || !"Bearer".equals(credentials.path("token_type").textValue()) || ttl <= 0
                || bearer == null || !bearer.matches("[A-Za-z0-9._~+/=-]+")) throw unavailable();
        cached = new Token(bearer, now.plusSeconds(ttl - 60L));
        return cached;
    }

    private JsonNode read(HttpResponse<byte[]> response, String media) {
        String actual = response.headers().firstValue("Content-Type").orElse("").split(";", 2)[0];
        if (!media.equalsIgnoreCase(actual.trim())) throw unavailable();
        try {
            return json.readTree(response.body());
        } catch (IOException invalid) {
            throw unavailable();
        }
    }

    private HttpResponse<byte[]> send(HttpRequest request) {
        var pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            return pending.get(3, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (ExecutionException | TimeoutException failed) {
            throw unavailable();
        } finally {
            pending.cancel(true);
        }
    }

    private static Failure unavailable() {
        return new Failure("STATIONS_UNAVAILABLE", "Station outcome unavailable. Retry the same decision");
    }
}
