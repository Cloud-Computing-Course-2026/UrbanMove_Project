package com.urbanmove.reservations.infrastructure.web;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Rutas provisionales: responden 501 hasta implementar la API de openapi.yaml. */
@RestController
@RequestMapping({"/api/v1/reservations", "/reservations"})
public class ReservationController {

    @PostMapping({"", "/{id}/confirm", "/{id}/cancel", "/{id}/expire"})
    public ResponseEntity<Map<String, String>> changeReservation() {
        return notImplemented();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Map<String, String>> getReservation() {
        return notImplemented();
    }

    private static ResponseEntity<Map<String, String>> notImplemented() {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).body(Map.of("message", "Operación no implementada"));
    }
}
