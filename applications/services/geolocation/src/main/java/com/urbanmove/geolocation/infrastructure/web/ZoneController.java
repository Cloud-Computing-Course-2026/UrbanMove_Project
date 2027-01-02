package com.urbanmove.geolocation.infrastructure.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.urbanmove.geolocation.application.ZoneCatalog;
import com.urbanmove.geolocation.domain.Zone;
import com.urbanmove.geolocation.infrastructure.web.ZoneResponse.Zones;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Catálogo de zonas. El contrato está en static/openapi.yaml. */
@RestController
@RequestMapping(ZoneController.PATH)
class ZoneController {
    static final String PATH = "/api/v1/geolocation/zones";

    private final ZoneCatalog catalog;

    ZoneController(ZoneCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    @RequiresPermission(Caller.READ_ZONES)
    Zones list(@RequestAttribute(CallerAccess.CALLER) Caller caller,
               @RequestParam(name = "includeInactive", defaultValue = "false") boolean includeInactive) {
        if (includeInactive && !caller.can(Caller.MANAGE_ZONES)) {
            throw new PermissionDeniedException();
        }
        return new Zones(catalog.list(includeInactive).stream().map(ZoneResponse::from).toList());
    }

    @GetMapping("/{zoneId}")
    @RequiresPermission(Caller.READ_ZONES)
    ZoneResponse get(@RequestAttribute(CallerAccess.CALLER) Caller caller, @PathVariable("zoneId") UUID id) {
        return ZoneResponse.from(catalog.get(id, caller.can(Caller.MANAGE_ZONES)));
    }

    @PostMapping
    @RequiresPermission(Caller.MANAGE_ZONES)
    ResponseEntity<ZoneResponse> create(@RequestBody JsonNode body) {
        ZoneRequest request = ZoneRequest.from(body);
        Zone zone = catalog.create(request.name(), request.parkingAllowed(), request.geofence());
        return ResponseEntity.created(URI.create(PATH + "/" + zone.id())).body(ZoneResponse.from(zone));
    }

    @PutMapping("/{zoneId}")
    @RequiresPermission(Caller.MANAGE_ZONES)
    ZoneResponse edit(@PathVariable("zoneId") UUID id, @RequestBody JsonNode body) {
        ZoneRequest request = ZoneRequest.from(body);
        return ZoneResponse.from(catalog.edit(id, request.name(), request.parkingAllowed(), request.geofence()));
    }

    @PutMapping("/{zoneId}/status")
    @RequiresPermission(Caller.MANAGE_ZONES)
    ZoneResponse changeStatus(@PathVariable("zoneId") UUID id, @RequestBody JsonNode body) {
        return ZoneResponse.from(catalog.changeStatus(id, ZoneRequest.activeFrom(body)));
    }
}
