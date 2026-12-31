package com.urbanmove.reservations.infrastructure.web;

import com.urbanmove.reservations.application.CancelReservation;
import com.urbanmove.reservations.application.ConfirmReservation;
import com.urbanmove.reservations.application.CreateReservation;
import com.urbanmove.reservations.application.FindReservation;
import com.urbanmove.reservations.domain.CancellationReason;
import com.urbanmove.reservations.domain.Reservation;
import com.urbanmove.reservations.infrastructure.observability.CorrelationFilter;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** API pública. Contrato en static/openapi.yaml. Los nombres van explícitos porque no se compila con -parameters. */
@RestController
@RequestMapping(ReservationController.PATH)
class ReservationController {
    static final String PATH = "/api/v1/reservations";
    /** UUID.fromString admite formas abreviadas, como 1-1-1-1-1, que el contrato no permite. */
    private static final String UUID_FORMAT = "[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";

    record CreateRequest(String vehicleId) {
    }

    private final CreateReservation create;
    private final FindReservation find;
    private final ConfirmReservation confirm;
    private final CancelReservation cancel;

    ReservationController(CreateReservation create, FindReservation find, ConfirmReservation confirm,
                          CancelReservation cancel) {
        this.create = create;
        this.find = find;
        this.confirm = confirm;
        this.cancel = cancel;
    }

    @PostMapping
    ResponseEntity<ReservationResponse> create(AuthenticatedUser user,
                                               @RequestHeader(name = "Idempotency-Key") String idempotencyKey,
                                               @RequestAttribute(CorrelationFilter.CORRELATION_ID) UUID correlationId,
                                               @RequestBody CreateRequest request) {
        CreateReservation.Result result = create.create(user.id(), uuid("vehicleId", request.vehicleId()),
                uuid("Idempotency-Key", idempotencyKey), correlationId);
        Reservation reservation = result.reservation();
        if (result.replayed()) {
            return ResponseEntity.ok(ReservationResponse.from(reservation));
        }
        CancellationReason reason = reservation.cancellationReason();
        if (reason == CancellationReason.VEHICLE_UNAVAILABLE || reason == CancellationReason.VEHICLE_NOT_FOUND) {
            throw new RejectedReservationException(reason);
        }
        // 202: Flota no ha dado una respuesta concluyente. El usuario consulta la reserva para saber cómo acaba.
        return ResponseEntity.status(reservation.holdsVehicle() ? HttpStatus.CREATED : HttpStatus.ACCEPTED)
                .location(URI.create(PATH + "/" + reservation.id()))
                .body(ReservationResponse.from(reservation));
    }

    /** Spring prefiere la ruta literal, así que /active nunca llega a /{id}. */
    @GetMapping("/active")
    ReservationResponse active(AuthenticatedUser user) {
        return ReservationResponse.from(find.active(user.id()));
    }

    @GetMapping("/{id}")
    ReservationResponse get(AuthenticatedUser user, @PathVariable("id") String id) {
        return ReservationResponse.from(find.byId(uuid("id", id), user.id()));
    }

    @PostMapping("/{id}/confirm")
    ReservationResponse confirm(AuthenticatedUser user, @PathVariable("id") String id) {
        return ReservationResponse.from(confirm.confirm(uuid("id", id), user.id()));
    }

    @PostMapping("/{id}/cancel")
    ReservationResponse cancel(AuthenticatedUser user, @PathVariable("id") String id) {
        return ReservationResponse.from(cancel.cancel(uuid("id", id), user.id()));
    }

    private static UUID uuid(String name, String value) {
        if (value == null || !value.matches(UUID_FORMAT)) {
            throw new InvalidRequestException(name + " debe ser un UUID");
        }
        return UUID.fromString(value);
    }
}
