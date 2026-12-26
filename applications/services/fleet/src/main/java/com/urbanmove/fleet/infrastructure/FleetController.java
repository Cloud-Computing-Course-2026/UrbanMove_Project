package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.domain.Fleet.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.util.UUID;
import org.springframework.util.MultiValueMap;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/${fleet.api-version:v2}/fleet")
public class FleetController {
    public record RegisterVehicle(@NotNull VehicleType vehicleType) { }
    public record ClaimVehicle(@NotNull UUID vehicleId) { }
    public record AssignmentResponse(UUID operationId, UUID vehicleId, String status, java.time.Instant releasedAt) {
        static AssignmentResponse from(Assignment a) {
            return new AssignmentResponse(a.operationId(), a.vehicleId(), a.status(), a.releasedAt());
        }
    }
    private final FleetOperations fleet;
    public FleetController(FleetOperations fleet) { this.fleet = fleet; }

    @PutMapping("/vehicles/{id}")
    @Requires("fleet.inventory")
    public ResponseEntity<Vehicle> register(@PathVariable("id") UUID id, @Valid @RequestBody RegisterVehicle body, jakarta.servlet.http.HttpServletRequest request, @RequestAttribute("fleetCaller") FleetAccess.Caller caller) {
        var result = fleet.register(id, body.vehicleType(), caller.actor());
        return result.created() ? ResponseEntity.created(URI.create(request.getRequestURI())).body(result.value())
                : ResponseEntity.ok(result.value());
    }

    @GetMapping("/vehicles")
    @Requires("fleet.read")
    public CatalogHttp.Response catalog(@RequestParam MultiValueMap<String, String> params) {
        var query = CatalogHttp.parse(params);
        return CatalogHttp.response(query.filters(), fleet.catalog(query));
    }

    @GetMapping("/vehicles/{id}")
    @Requires("fleet.read")
    public ResponseEntity<Vehicle> vehicle(@PathVariable("id") UUID id,
            @RequestAttribute("fleetCaller") FleetAccess.Caller caller) {
        Vehicle result = fleet.vehicle(id);
        if ("RETIRED".equals(result.status()) && !caller.allows("fleet.inventory")) {
            throw new Failure("FORBIDDEN", "Inventory permission required");
        }
        return InventoryHttp.response(result);
    }

    @PutMapping("/assignments/{operationId}")
    @Requires("fleet.assign")
    public ResponseEntity<AssignmentResponse> claim(@PathVariable("operationId") UUID operationId, @Valid @RequestBody ClaimVehicle input, jakarta.servlet.http.HttpServletRequest request, @RequestAttribute("fleetCaller") FleetAccess.Caller caller) {
        var result = fleet.claim(operationId, input.vehicleId(), caller.actor());
        var body = AssignmentResponse.from(result.value());
        return result.created() ? ResponseEntity.created(URI.create(request.getRequestURI())).body(body)
                : ResponseEntity.ok(body);
    }

    @GetMapping("/assignments/{operationId}")
    @Requires({"fleet.assign", "fleet.release"})
    public AssignmentResponse assignment(@PathVariable("operationId") UUID operationId,
            @RequestAttribute("fleetCaller") FleetAccess.Caller caller) {
        return AssignmentResponse.from(fleet.assignment(operationId, caller.actor()));
    }

    @PutMapping("/assignments/{operationId}/release")
    @Requires("fleet.release")
    public AssignmentResponse release(@PathVariable("operationId") UUID operationId, @RequestAttribute("fleetCaller") FleetAccess.Caller caller) {
        return AssignmentResponse.from(fleet.release(operationId, caller.actor()));
    }
}
