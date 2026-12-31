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
@RequestMapping("/api/v3/fleet")
public class FleetController {
    public record RegisterVehicle(@NotNull VehicleType vehicleType) { }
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
}
