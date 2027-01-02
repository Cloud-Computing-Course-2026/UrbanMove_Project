package com.urbanmove.history.infrastructure.web;

import com.urbanmove.history.application.GetUserHistory;
import com.urbanmove.history.application.UserHistoryPage;
import com.urbanmove.history.domain.RideDetails;
import com.urbanmove.history.domain.UserHistoryEntry;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** API de solo lectura del historial (ADR-22). Contrato en static/openapi.yaml. */
@RestController
public class HistoryController {
    private static final String BEARER = "Bearer ";

    private final JwtVerifier jwtVerifier;
    private final GetUserHistory getUserHistory;

    public HistoryController(JwtVerifier jwtVerifier, GetUserHistory getUserHistory) {
        this.jwtVerifier = jwtVerifier;
        this.getUserHistory = getUserHistory;
    }

    /**
     * El usuario sale siempre del token: no hay forma de pedir el historial de otro.
     * Los nombres van explícitos porque el padre del reactor no compila con -parameters.
     */
    @GetMapping("/history/me")
    public UserHistoryResponse myHistory(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        UUID userId = jwtVerifier.verify(bearerToken(authorization));
        return UserHistoryResponse.from(getUserHistory.forUser(userId, page, size));
    }

    private static String bearerToken(String authorization) {
        if (authorization == null || !authorization.startsWith(BEARER)) {
            throw new AuthenticationFailedException("Falta el token Bearer");
        }
        return authorization.substring(BEARER.length());
    }

    /** Respuesta JSON. No incluye el userId: es el del propio token. */
    public record UserHistoryResponse(List<Item> items, int page, int size, long totalItems) {
        static UserHistoryResponse from(UserHistoryPage page) {
            return new UserHistoryResponse(page.entries().stream().map(Item::from).toList(), page.page(), page.size(),
                    page.totalEntries());
        }

        public record Item(UUID eventId, String activityType, String referenceId, Instant occurredAt, Ride ride) {
            static Item from(UserHistoryEntry entry) {
                return new Item(entry.eventId(), entry.activityType().name(), entry.referenceId(), entry.occurredAt(),
                        entry.ride() == null ? null : Ride.from(entry.ride()));
            }
        }

        /** El coste es el preliminar que calcula Viajes, no un cobro. */
        public record Ride(UUID vehicleId, String vehicleType, UUID reservationId, UUID originZoneId,
                           UUID destinationZoneId, Long durationSeconds, BigDecimal preliminaryCost, String currency) {
            static Ride from(RideDetails ride) {
                return new Ride(ride.vehicleId(), ride.vehicleType(), ride.reservationId(), ride.originZoneId(),
                        ride.destinationZoneId(), ride.durationSeconds(), ride.preliminaryCost(), ride.currency());
            }
        }
    }
}
