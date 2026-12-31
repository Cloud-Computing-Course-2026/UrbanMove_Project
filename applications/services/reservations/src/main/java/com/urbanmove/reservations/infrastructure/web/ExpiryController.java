package com.urbanmove.reservations.infrastructure.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** Provisional: el endpoint que llamará reservation_expiry responde 501 hasta implementarlo. */
@RestController
class ExpiryController {
    @PostMapping("/api/v1/internal/reservations/expire-timed-out")
    ResponseEntity<ProblemDetail> expireTimedOut() {
        return ApiErrors.problem(HttpStatus.NOT_IMPLEMENTED, "NOT_IMPLEMENTED", "Operación no implementada");
    }
}
