package com.urbanmove.reservations.infrastructure.web;

import com.urbanmove.reservations.application.ExpireReservations;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Operación interna que llama la función reservation_expiry. El cuerpo se ignora. */
@RestController
class ExpiryController {
    private final ExpireReservations expire;
    private final InternalTokenVerifier internalToken;

    ExpiryController(ExpireReservations expire, InternalTokenVerifier internalToken) {
        this.expire = expire;
        this.internalToken = internalToken;
    }

    @PostMapping("/api/v1/internal/reservations/expire-timed-out")
    ExpireReservations.Result expireTimedOut(@RequestHeader(name = "X-Internal-Token", required = false) String token) {
        internalToken.verify(token);
        return expire.expireDue();
    }
}
