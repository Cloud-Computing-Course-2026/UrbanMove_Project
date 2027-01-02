package com.urbanmove.geolocation.infrastructure.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.urbanmove.geolocation.application.ParkingCheck;
import com.urbanmove.geolocation.domain.ParkingDecision;
import java.util.UUID;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Comprobación de aparcamiento para Viajes. «No se puede» es un 200 con allowed=false; un fallo nunca es un 200. */
@RestController
class ParkingController {
    static final String PATH = "/api/v1/geolocation/parking-checks";

    private final ParkingCheck parking;

    ParkingController(ParkingCheck parking) {
        this.parking = parking;
    }

    record ParkingResponse(boolean allowed, UUID zoneId, ParkingDecision.Refusal reason) {
    }

    @PostMapping(PATH)
    @RequiresPermission(value = Caller.CHECK_PARKING, service = Caller.RENTALS)
    ParkingResponse check(@RequestBody JsonNode body) {
        ParkingRequest request = ParkingRequest.from(body);
        ParkingDecision decision = request.zoneId() != null
                ? parking.inZone(request.zoneId())
                : parking.atPoint(request.longitude(), request.latitude());
        return new ParkingResponse(decision.allowed(), decision.zoneId(), decision.refusal());
    }
}
