package com.urbanmove.reservations.infrastructure.web;

import com.urbanmove.reservations.application.IdempotencyKeyReusedException;
import com.urbanmove.reservations.application.NoActiveReservationException;
import com.urbanmove.reservations.application.ReservationConflictException;
import com.urbanmove.reservations.application.ReservationNotFoundException;
import com.urbanmove.reservations.application.StaleVersionException;
import com.urbanmove.reservations.domain.CancellationReason;
import com.urbanmove.reservations.domain.TransitionRejectedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Errores en application/problem+json (RFC 9457) con el code estable del contrato. */
@RestControllerAdvice
class ApiErrors extends ResponseEntityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ApiErrors.class);

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unauthorized(AuthenticationFailedException failure) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .body(problem(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", failure.getMessage()).getBody());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> internalTokenRejected(InternalTokenVerifier.RejectedException failure) {
        return problem(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Falta X-Internal-Token o no es correcto");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> invalidRequest(InvalidRequestException failure) {
        return problem(HttpStatus.BAD_REQUEST, "BAD_REQUEST", failure.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notFound(ReservationNotFoundException failure) {
        return problem(HttpStatus.NOT_FOUND, "RESERVATION_NOT_FOUND", "No existe esa reserva");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> noActiveReservation(NoActiveReservationException failure) {
        return problem(HttpStatus.NOT_FOUND, "NO_ACTIVE_RESERVATION", "No tienes ninguna reserva activa");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> rejectedByFleet(RejectedReservationException failure) {
        return failure.reason() == CancellationReason.VEHICLE_NOT_FOUND
                ? problem(HttpStatus.NOT_FOUND, "VEHICLE_NOT_FOUND", "El vehículo no existe") : vehicleUnavailable();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> conflict(ReservationConflictException failure) {
        return switch (failure.conflict()) {
            case VEHICLE_HAS_ACTIVE_RESERVATION -> vehicleUnavailable();
            case USER_HAS_ACTIVE_RESERVATION ->
                    problem(HttpStatus.CONFLICT, "ACTIVE_RESERVATION_EXISTS", "Ya tienes una reserva activa");
            case IDEMPOTENCY_KEY_USED -> keyReused();
        };
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> keyReused(IdempotencyKeyReusedException failure) {
        return keyReused();
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> transitionRejected(TransitionRejectedException failure) {
        String detail = switch (failure.reason()) {
            case RESERVATION_EXPIRED -> "La reserva ha caducado";
            case ASSIGNMENT_PENDING -> "Flota aún no ha asignado el vehículo";
            case NOT_DUE, INVALID_TRANSITION -> "El estado de la reserva no lo permite";
        };
        return problem(HttpStatus.CONFLICT, failure.reason().name(), detail);
    }

    @ExceptionHandler({TransientDataAccessException.class, DataAccessResourceFailureException.class,
            TransactionException.class, StaleVersionException.class})
    ResponseEntity<ProblemDetail> unavailable(RuntimeException failure) {
        LOG.warn("Base de datos no disponible ({})", failure.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header(HttpHeaders.RETRY_AFTER, "1")
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "Repite la misma petición").getBody());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unexpected(Exception failure) {
        LOG.error("Error inesperado", failure);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "Error inesperado");
    }

    /** Errores del propio Spring: cabecera ausente, JSON mal formado, ruta o método desconocidos... */
    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
                                                          WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            problem.setProperty("code", HttpStatus.valueOf(status.value()).name());
        }
        return super.createResponseEntity(body, headers, status, request);
    }

    static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return ResponseEntity.status(status).body(problem);
    }

    private static ResponseEntity<ProblemDetail> vehicleUnavailable() {
        return problem(HttpStatus.CONFLICT, "VEHICLE_UNAVAILABLE", "El vehículo no está disponible");
    }

    private static ResponseEntity<ProblemDetail> keyReused() {
        return problem(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "Esa Idempotency-Key ya se usó con otro vehículo");
    }
}
