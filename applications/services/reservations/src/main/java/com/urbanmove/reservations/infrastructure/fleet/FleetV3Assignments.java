package com.urbanmove.reservations.infrastructure.fleet;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbanmove.reservations.application.FleetAnswer;
import com.urbanmove.reservations.application.FleetAnswer.Kind;
import com.urbanmove.reservations.application.FleetAssignments;
import com.urbanmove.reservations.infrastructure.fleet.HttpCalls.NoResponseException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Cliente de Flota v3. Es el único sitio que conoce sus rutas, cabeceras y códigos: una versión nueva de Flota
 * no cambia los casos de uso. La etiqueta de control es su ETag, que se devuelve tal cual en If-Match.
 */
final class FleetV3Assignments implements FleetAssignments {
    private static final Logger LOG = LoggerFactory.getLogger(FleetV3Assignments.class);
    private static final String ASSIGNMENTS = "/api/v3/fleet/assignments/";

    private final HttpCalls http;
    private final ServiceTokens tokens;
    private final ObjectMapper json;
    private final String fleetUrl;

    FleetV3Assignments(HttpCalls http, ServiceTokens tokens, ObjectMapper json, String fleetUrl) {
        this.http = http;
        this.tokens = tokens;
        this.json = json;
        this.fleetUrl = fleetUrl;
        if (fleetUrl.isBlank() || !tokens.isConfigured()) {
            LOG.warn("Faltan FLEET_URL, IDENTITY_URL o las credenciales de Reservas: no se podrá pedir vehículos a Flota");
        }
    }

    @Override
    public FleetAnswer claim(UUID operationId, UUID vehicleId) {
        String body = json.createObjectNode().put("vehicleId", vehicleId.toString()).toString();
        return call("asignar", operationId, "", request -> request.header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)), response -> switch (response.statusCode()) {
                    case 200, 201 -> assignment(response, operationId, vehicleId);
                    case 404 -> FleetAnswer.of(Kind.NOT_FOUND);
                    case 409 -> FleetAnswer.of(Kind.VEHICLE_UNAVAILABLE);
                    default -> otherAnswer(response);
                });
    }

    @Override
    public FleetAnswer find(UUID operationId) {
        return call("consultar", operationId, "", HttpRequest.Builder::GET, response -> switch (response.statusCode()) {
            case 200 -> assignment(response, operationId, null);
            case 404 -> FleetAnswer.of(Kind.NOT_FOUND);
            default -> otherAnswer(response);
        });
    }

    /** 409 (viaje en preparación), 412 y 428 no se arreglan repitiendo: van a revisión, sin liberar a ciegas. */
    @Override
    public FleetAnswer release(UUID operationId, String controlTag, UUID releaseKey) {
        return call("liberar", operationId, "/release", request -> request.header("If-Match", controlTag)
                .header("Idempotency-Key", releaseKey.toString())
                .PUT(HttpRequest.BodyPublishers.noBody()), response -> switch (response.statusCode()) {
                    case 200 -> released(assignment(response, operationId, null));
                    case 404 -> FleetAnswer.of(Kind.NOT_FOUND);
                    default -> otherAnswer(response);
                });
    }

    private FleetAnswer call(String action, UUID operationId, String path, RequestStep prepare, ResponseReader reader) {
        FleetAnswer answer;
        String detail;
        try {
            if (fleetUrl.isBlank()) {
                throw new NoResponseException("falta FLEET_URL");
            }
            HttpRequest.Builder request = prepare.apply(
                    HttpRequest.newBuilder(URI.create(fleetUrl + ASSIGNMENTS + operationId + path)));
            HttpResponse<String> response = sendWithToken(request);
            answer = reader.read(response);
            detail = "HTTP " + response.statusCode();
        } catch (NoResponseException failure) {
            answer = FleetAnswer.of(Kind.NO_ANSWER);
            detail = failure.getMessage();
        }
        if (answer.kind() == Kind.NO_ANSWER || answer.kind() == Kind.UNEXPECTED) {
            LOG.warn("Flota, {} la operación {}: {} ({})", action, operationId, answer.kind(), detail);
        }
        return answer;
    }

    /** Un 401 puede deberse a un token que ya no vale: se pide otro y se repite una sola vez. */
    private HttpResponse<String> sendWithToken(HttpRequest.Builder request) throws NoResponseException {
        String token = tokens.current();
        HttpResponse<String> response = http.send(request.setHeader("Authorization", "Bearer " + token).build());
        if (response.statusCode() != 401) {
            return response;
        }
        tokens.discard(token);
        return http.send(request.setHeader("Authorization", "Bearer " + tokens.current()).build());
    }

    private static FleetAnswer otherAnswer(HttpResponse<String> response) {
        int status = response.statusCode();
        boolean temporary = status == 401 || status == 429 || status >= 500;
        return FleetAnswer.of(temporary ? Kind.NO_ANSWER : Kind.UNEXPECTED);
    }

    private static FleetAnswer released(FleetAnswer answer) {
        return answer.kind() == Kind.RELEASED ? answer : FleetAnswer.of(Kind.UNEXPECTED);
    }

    /** @param vehicleId null si no hace falta comprobarlo */
    private FleetAnswer assignment(HttpResponse<String> response, UUID operationId, UUID vehicleId) {
        try {
            JsonNode body = json.readTree(response.body());
            boolean sameOperation = operationId.toString().equals(body.path("operationId").asText())
                    && (vehicleId == null || vehicleId.toString().equals(body.path("vehicleId").asText()));
            String tag = response.headers().firstValue("ETag").orElse("");
            String status = body.path("status").asText();
            if (sameOperation && status.equals("RELEASED")) {
                return FleetAnswer.of(Kind.RELEASED);
            }
            if (sameOperation && status.equals("ACTIVE") && !tag.isBlank()) {
                return FleetAnswer.assigned(tag);
            }
        } catch (JsonProcessingException malformed) {
            LOG.warn("Flota no devuelve JSON para la operación {}", operationId);
        }
        return FleetAnswer.of(Kind.UNEXPECTED);
    }

    private interface RequestStep {
        HttpRequest.Builder apply(HttpRequest.Builder request);
    }

    private interface ResponseReader {
        FleetAnswer read(HttpResponse<String> response);
    }
}
