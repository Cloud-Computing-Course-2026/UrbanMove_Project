package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.application.FleetOperations;
import com.urbanmove.fleet.domain.Fleet.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.security.Principal;
import java.util.UUID;
import org.springframework.util.MultiValueMap;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/fleet")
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
    public ResponseEntity<Vehicle> register(@PathVariable("id") UUID id, @Valid @RequestBody RegisterVehicle request, Principal principal) {
        var result = fleet.register(id, request.vehicleType(), InventoryHttp.actor(principal));
        return result.created() ? ResponseEntity.created(URI.create("/api/v1/fleet/vehicles/" + id)).body(result.value())
                : ResponseEntity.ok(result.value());
    }

    @GetMapping("/vehicles")
    public CatalogHttp.Response catalog(@RequestParam MultiValueMap<String, String> params) {
        var query = CatalogHttp.parse(params);
        return CatalogHttp.response(query.filters(), fleet.catalog(query));
    }

    @GetMapping("/vehicles/{id}")
    public ResponseEntity<Vehicle> vehicle(@PathVariable("id") UUID id) {
        return InventoryHttp.response(fleet.vehicle(id));
    }

    @PutMapping("/assignments/{operationId}")
    public ResponseEntity<AssignmentResponse> claim(@PathVariable("operationId") UUID operationId, @Valid @RequestBody ClaimVehicle request, Principal principal) {
        var result = fleet.claim(operationId, request.vehicleId(), InventoryHttp.actor(principal));
        var body = AssignmentResponse.from(result.value());
        return result.created() ? ResponseEntity.created(URI.create("/api/v1/fleet/assignments/" + operationId)).body(body)
                : ResponseEntity.ok(body);
    }

    @GetMapping("/assignments/{operationId}")
    public AssignmentResponse assignment(@PathVariable("operationId") UUID operationId) { return AssignmentResponse.from(fleet.assignment(operationId)); }

    @PutMapping("/assignments/{operationId}/release")
    public AssignmentResponse release(@PathVariable("operationId") UUID operationId, Principal principal) {
        return AssignmentResponse.from(fleet.release(operationId, InventoryHttp.actor(principal)));
    }
}
