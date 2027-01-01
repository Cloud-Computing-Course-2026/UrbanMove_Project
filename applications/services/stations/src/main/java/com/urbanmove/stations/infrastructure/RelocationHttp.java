package com.urbanmove.stations.infrastructure;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.urbanmove.stations.application.Relocations;
import com.urbanmove.stations.domain.Relocation.*;
import java.io.IOException;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/stations/relocations/{orderId}")
class RelocationHttp {
    private final Relocations relocations;
    private final ObjectReader reader;

    RelocationHttp(Relocations relocations, ObjectMapper json) {
        this.relocations = relocations;
        this.reader = json.readerFor(JsonNode.class)
                .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @PutMapping(path = "/intents/{intentId}", consumes = "application/json")
    ResponseEntity<Receipt> apply(@PathVariable("orderId") String orderId,
                                  @PathVariable("intentId") String intentId, @RequestBody byte[] body) {
        var result = relocations.apply(uuid(orderId), uuid(intentId), decode(body));
        return ResponseEntity.status(result.created() ? 201 : 200).body(result.receipt());
    }

    @GetMapping("/evidence/{evidenceId}")
    ResponseEntity<Evidence> get(@PathVariable("orderId") String orderId,
                                 @PathVariable("evidenceId") String evidenceId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(relocations.get(uuid(orderId), uuid(evidenceId)));
    }

    private Intent decode(byte[] body) {
        try {
            JsonNode node = reader.readValue(body);
            if (!node.isObject() || !node.path("action").isTextual()) throw new Failure(Fault.MALFORMED);
            Action action = Action.valueOf(node.get("action").textValue());
            boolean prepare = action == Action.PREPARE;
            if (node.size() != (prepare ? 4 : 5)) throw new Failure(Fault.MALFORMED);
            return new Intent(action, uuid(node.path("vehicleId").textValue()),
                    uuid(node.path("originStationId").textValue()), uuid(node.path("destinationStationId").textValue()),
                    prepare ? null : uuid(node.path("preparationId").textValue()));
        } catch (IOException | IllegalArgumentException malformed) {
            throw new Failure(Fault.MALFORMED);
        }
    }

    private static UUID uuid(String text) {
        try {
            if (text == null) throw new Failure(Fault.MALFORMED);
            var id = UUID.fromString(text);
            if (!id.toString().equalsIgnoreCase(text)) throw new Failure(Fault.MALFORMED);
            return id;
        } catch (IllegalArgumentException invalid) {
            throw new Failure(Fault.MALFORMED);
        }
    }

    @ExceptionHandler(RelocationAccess.Denied.class)
    ResponseEntity<ProblemDetail> denied(RelocationAccess.Denied failure) {
        var response = ResponseEntity.status(failure.status);
        if (failure.status == 401) response.header("WWW-Authenticate", "Bearer");
        return response.body(ProblemDetail.forStatus(failure.status));
    }

    @ExceptionHandler(Failure.class)
    ProblemDetail rejected(Failure failure) {
        HttpStatus status = switch (failure.fault) {
            case MALFORMED -> HttpStatus.BAD_REQUEST;
            case MISSING -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case INVALID -> HttpStatus.UNPROCESSABLE_ENTITY;
            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ProblemDetail.forStatus(status);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail malformed() {
        return ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ProblemDetail unavailable() {
        return ProblemDetail.forStatus(HttpStatus.SERVICE_UNAVAILABLE);
    }
}
