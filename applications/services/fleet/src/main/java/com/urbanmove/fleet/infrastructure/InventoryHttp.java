package com.urbanmove.fleet.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.application.InventoryCommand;
import com.urbanmove.fleet.domain.Fleet.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/${fleet.api-version:v2}/fleet/vehicles/{id}")
public class InventoryHttp {
    private static final Pattern TAG = Pattern.compile("\"([0-9a-f-]{36}):(0|[1-9][0-9]*)\"");
    private final FleetOperations fleet;

    public InventoryHttp(FleetOperations fleet) {
        this.fleet = fleet;
    }

    static ResponseEntity<Vehicle> response(Vehicle vehicle) {
        return response(vehicle, 200);
    }

    private static ResponseEntity<Vehicle> response(Vehicle vehicle, int status) {
        String tag = "\"" + vehicle.id() + ":" + vehicle.version() + "\"";
        return ResponseEntity.status(status).eTag(tag).body(vehicle);
    }

    @PatchMapping
    @Requires("fleet.inventory")
    public ResponseEntity<Vehicle> edit(@PathVariable("id") UUID id, @RequestHeader HttpHeaders headers,
                                         @RequestAttribute("fleetCaller") FleetAccess.Caller caller, @RequestBody JsonNode body) {
        validate(body, Set.of("model", "manufacturer", "purchaseDate"));
        String date = body.path("purchaseDate").textValue();
        try {
            if (date != null && !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw invalid();
            LocalDate purchase = date == null ? null : LocalDate.parse(date);
            if (purchase != null && purchase.getYear() == 0) throw invalid();
            return apply(id, headers, caller, new Edit(body.path("model").textValue(),
                    body.path("manufacturer").textValue(), purchase));
        } catch (DateTimeParseException e) {
            throw invalid();
        }
    }

    @PutMapping("/withdrawals/{workOrderId}")
    @Requires("fleet.maintenance")
    public ResponseEntity<Vehicle> withdraw(@PathVariable("id") UUID id,
            @PathVariable("workOrderId") String order, @RequestHeader HttpHeaders headers,
            @RequestAttribute("fleetCaller") FleetAccess.Caller caller, @RequestBody JsonNode body) {
        validate(body, Set.of("reason"));
        return apply(id, headers, caller, new Withdrawal(uuid(order), body.get("reason").textValue()));
    }

    @PutMapping("/withdrawals/{workOrderId}/return")
    @Requires("fleet.maintenance")
    public ResponseEntity<Vehicle> returnToService(@PathVariable("id") UUID id,
            @PathVariable("workOrderId") String order, @RequestHeader HttpHeaders headers,
            @RequestAttribute("fleetCaller") FleetAccess.Caller caller, @RequestBody(required = false) byte[] body) {
        if (body != null && body.length > 0) throw invalid();
        return apply(id, headers, caller, new ReturnToService(uuid(order)));
    }

    @PutMapping("/retirement")
    @Requires("fleet.inventory")
    public ResponseEntity<Vehicle> retire(@PathVariable("id") UUID id, @RequestHeader HttpHeaders headers,
                                           @RequestAttribute("fleetCaller") FleetAccess.Caller caller, @RequestBody JsonNode body) {
        validate(body, Set.of("reason", "workOrderId"));
        UUID order = body.has("workOrderId") ? uuid(body.get("workOrderId").textValue()) : null;
        return apply(id, headers, caller, new Retirement(body.path("reason").textValue(), order));
    }

    private ResponseEntity<Vehicle> apply(UUID id, HttpHeaders headers, FleetAccess.Caller caller, Change change) {
        if (!headers.containsKey(HttpHeaders.IF_MATCH)) {
            throw new Failure("PRECONDITION_REQUIRED", "If-Match required");
        }
        var tag = TAG.matcher(single(headers, HttpHeaders.IF_MATCH));
        if (!tag.matches()) throw invalid();
        UUID key = uuid(single(headers, "Idempotency-Key"));
        String actor = caller.actor();
        long version;
        try {
            version = Long.parseLong(tag.group(2));
        } catch (NumberFormatException e) {
            throw invalid();
        }
        Vehicle result = fleet.changeInventory(new InventoryCommand(actor, key, id, uuid(tag.group(1)), version, change));
        // Derive the HTTP status from the original receipt, not the current vehicle.
        return response(result, change instanceof Withdrawal && result.pendingWithdrawal() ? 202 : 200);
    }

    private static String single(HttpHeaders headers, String name) {
        var values = headers.get(name);
        if (values == null || values.size() != 1) throw invalid();
        return values.get(0);
    }

    private static UUID uuid(String text) {
        try {
            UUID id = UUID.fromString(text);
            if (!id.toString().equalsIgnoreCase(text)) throw invalid();
            return id;
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static void validate(JsonNode body, Set<String> allowed) {
        if (!body.isObject() || body.isEmpty()) throw invalid();
        body.fields().forEachRemaining(field -> {
            if (!allowed.contains(field.getKey()) || !field.getValue().isTextual()) throw invalid();
        });
    }

    private static Failure invalid() {
        return new Failure("BAD_REQUEST", "Invalid inventory fields or request headers");
    }
}
