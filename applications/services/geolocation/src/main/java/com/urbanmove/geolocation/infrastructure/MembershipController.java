package com.urbanmove.geolocation.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.urbanmove.geolocation.application.Membership;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
class MembershipController {
    private final FleetAccess access;
    private final Membership membership;

    MembershipController(FleetAccess access, Membership.Store store,
                         @Value("${GEOLOCATION_POSITION_MAX_AGE_SECONDS:120}") String maxAge) {
        this.access = access;
        this.membership = new Membership(store, Clock.systemUTC(), maxAge);
    }

    record Batch(List<UUID> vehicleIds) {}

    @PostMapping(value = "/api/v1/geolocation/zones/{zoneId}/vehicle-membership",
            consumes = MediaType.APPLICATION_JSON_VALUE)
    Batch check(@PathVariable("zoneId") String zoneId, @RequestBody JsonNode body, HttpServletRequest request) {
        var credentials = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        access.requireFleet(credentials.size() == 1 ? credentials.get(0) : null);
        UUID zone = uuid(zoneId);
        JsonNode ids = body.path("vehicleIds");
        if (request.getQueryString() != null || body.size() != 1 || !ids.isArray() || ids.size() > 100) {
            throw invalid();
        }
        var unique = new LinkedHashSet<UUID>();
        for (JsonNode value : ids) {
            if (!unique.add(uuid(value.textValue()))) throw invalid();
        }
        return membership.find(zone, List.copyOf(unique)).map(Batch::new)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown or inactive zone"));
    }

    private static UUID uuid(String text) {
        if (text == null || text.length() != 36) throw invalid();
        try {
            UUID id = UUID.fromString(text);
            if (!id.toString().equalsIgnoreCase(text)) throw invalid();
            return id;
        } catch (IllegalArgumentException ex) {
            throw invalid();
        }
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid zone ID or vehicle batch");
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ProblemDetail> failure(ResponseStatusException ex) {
        var response = ResponseEntity.status(ex.getStatusCode());
        if (ex.getStatusCode().value() == 401) response.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        return response.contentType(MediaType.APPLICATION_PROBLEM_JSON).body(ex.getBody());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> malformed() {
        return failure(invalid());
    }

    @ExceptionHandler({Membership.Unavailable.class, DataAccessException.class, TransactionException.class})
    ResponseEntity<ProblemDetail> unavailable() {
        return failure(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Cannot evaluate zone membership"));
    }
}
