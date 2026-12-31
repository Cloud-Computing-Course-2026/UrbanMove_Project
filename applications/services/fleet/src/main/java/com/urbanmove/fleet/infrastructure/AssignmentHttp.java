package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.JsonNode;
import com.urbanmove.fleet.application.Handoffs;
import com.urbanmove.fleet.domain.AssignmentControl;
import com.urbanmove.fleet.domain.AssignmentControl.*;
import com.urbanmove.fleet.domain.Fleet.Failure;
import com.urbanmove.fleet.infrastructure.FleetAccess.Caller;
import java.net.URI;
import java.time.Instant;
import java.util.Collections;
import java.util.UUID;
import java.util.regex.Pattern;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v3/fleet/assignments/{operationId}")
final class AssignmentHttp {
    private static final String HANDOFF = "/handoffs/{handoffId}";
    private static final Pattern TAG = Pattern.compile("^\"assignment-([0-9a-f-]{36})-(0|[1-9][0-9]*)\"$");
    private final Handoffs service;

    AssignmentHttp(Handoffs service) { this.service = service; }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Control(UUID operationId, UUID vehicleId, String status, String holder, long controlVersion,
                   Instant releasedAt, UUID handoffId, Phase handoffPhase) {
        static Control from(AssignmentControl state) {
            var a = state.assignment();
            var receipt = state.latestReceipt();
            return new Control(a.operationId(), a.vehicleId(), a.status(), a.holder(), state.controlVersion(),
                    a.releasedAt(), receipt == null ? null : receipt.binding().handoffId(),
                    receipt == null ? null : receipt.phase());
        }
    }

    record Handoff(UUID operationId, UUID vehicleId, @JsonUnwrapped Binding binding, Phase phase,
                   long controlVersion, Instant recordedAt) { }

    @PutMapping
    @Requires("fleet.assign")
    ResponseEntity<Control> claim(@PathVariable("operationId") UUID op, @RequestBody JsonNode body,
                                  @RequestAttribute("fleetCaller") Caller caller, HttpServletRequest request) {
        var result = service.claim(op, uuid(body.path("vehicleId").textValue()), caller.actor());
        return control(result.value(), result.created() ? ResponseEntity.created(URI.create(request.getRequestURI()))
                : ResponseEntity.ok());
    }

    @GetMapping
    @Requires({"fleet.handoff", "fleet.start", "fleet.release"})
    ResponseEntity<Control> read(@PathVariable("operationId") UUID op, @RequestAttribute("fleetCaller") Caller caller) {
        return control(service.read(op, caller.actor()), ResponseEntity.ok());
    }

    @PutMapping(HANDOFF)
    @Requires("fleet.handoff")
    ResponseEntity<Handoff> prepare(@PathVariable("operationId") UUID op, @PathVariable("handoffId") UUID id,
                                    @RequestAttribute("fleetCaller") Caller caller, @RequestBody JsonNode body,
                                    HttpServletRequest request) {
        if (!body.isObject() || body.size() != 3) throw invalid();
        var binding = new Binding(id, uuid(body.path("reservationId").textValue()),
                uuid(body.path("rideId").textValue()), uuid(body.path("openingOperationId").textValue()));
        var decision = service.prepare(op, caller.actor(), version(request), binding);
        return receipt(decision.receipt(), ResponseEntity.created(URI.create(request.getRequestURI())));
    }

    @GetMapping(HANDOFF)
    @Requires({"fleet.handoff", "fleet.start"})
    ResponseEntity<Handoff> receipt(@PathVariable("operationId") UUID op, @PathVariable("handoffId") UUID id,
                                    @RequestAttribute("fleetCaller") Caller caller) {
        return receipt(service.handoff(op, id, caller.actor()), ResponseEntity.ok());
    }

    @PutMapping(HANDOFF + "/completion")
    @Requires("fleet.start")
    ResponseEntity<Handoff> complete(@PathVariable("operationId") UUID op, @PathVariable("handoffId") UUID id,
                                     @RequestAttribute("fleetCaller") Caller caller, @RequestBody JsonNode body,
                                     HttpServletRequest request) {
        return resolve(op, id, caller, body, request, Outcome.OPENED);
    }

    @PutMapping(HANDOFF + "/abort")
    @Requires("fleet.start")
    ResponseEntity<Handoff> abort(@PathVariable("operationId") UUID op, @PathVariable("handoffId") UUID id,
                                  @RequestAttribute("fleetCaller") Caller caller, @RequestBody JsonNode body,
                                  HttpServletRequest request) {
        return resolve(op, id, caller, body, request, Outcome.NOT_OPENED_FINAL);
    }

    private ResponseEntity<Handoff> resolve(UUID op, UUID id, Caller caller, JsonNode body,
                                             HttpServletRequest request, Outcome outcome) {
        if (body.size() != 2 || !outcome.name().equals(body.path("outcome").textValue())) throw invalid();
        var decision = service.resolve(op, caller.actor(), id, version(request),
                uuid(body.path("openingOperationId").textValue()), outcome);
        return receipt(decision.receipt(), ResponseEntity.ok());
    }

    @PutMapping("/release")
    @Requires("fleet.release")
    ResponseEntity<Control> release(@PathVariable("operationId") UUID op, @RequestAttribute("fleetCaller") Caller caller,
                                    HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        if (body != null) throw invalid();
        var expected = version(request);
        var keys = Collections.list(request.getHeaders("Idempotency-Key"));
        if (keys.size() != 1) throw invalid();
        return control(service.release(op, caller.actor(), expected, uuid(keys.get(0))), ResponseEntity.ok());
    }

    private static Expected version(HttpServletRequest request) {
        var tags = Collections.list(request.getHeaders("If-Match"));
        if (tags.isEmpty()) throw new Failure("PRECONDITION_REQUIRED", "If-Match required");
        var match = TAG.matcher(tags.get(0));
        if (tags.size() != 1 || !match.matches()) throw invalid();
        try {
            return new Expected(uuid(match.group(1)), Long.parseLong(match.group(2)));
        } catch (NumberFormatException overflow) {
            throw invalid();
        }
    }

    static UUID uuid(String value) {
        if (value != null && value.length() == 36) {
            try {
                var parsed = UUID.fromString(value);
                if (parsed.toString().equalsIgnoreCase(value)) return parsed;
            } catch (IllegalArgumentException malformed) {
                throw invalid();
            }
        }
        throw invalid();
    }

    private static Failure invalid() { return new Failure("BAD_REQUEST", "Invalid assignment request"); }

    private static String tag(UUID op, long version) { return "assignment-" + op + "-" + version; }

    private static ResponseEntity<Control> control(AssignmentControl state, ResponseEntity.BodyBuilder response) {
        return response.eTag(tag(state.assignment().operationId(), state.controlVersion())).body(Control.from(state));
    }

    private static ResponseEntity<Handoff> receipt(Receipt r, ResponseEntity.BodyBuilder response) {
        return response.eTag(tag(r.operationId(), r.controlVersion())).body(new Handoff(r.operationId(),
                r.vehicleId(), r.binding(), r.phase(), r.controlVersion(), r.recordedAt()));
    }
}
