package com.urbanmove.geolocation.infrastructure.web;

import com.urbanmove.geolocation.application.ParkingCheckUnavailableException;
import com.urbanmove.geolocation.application.UnusableGeofenceException;
import com.urbanmove.geolocation.application.ZoneNameTakenException;
import com.urbanmove.geolocation.application.ZoneNotFoundException;
import com.urbanmove.geolocation.domain.InvalidZoneException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Errores del catálogo y del aparcamiento en application/problem+json con un code estable, como en Reservas.
 * Limitado a esos dos controladores para no cambiar las respuestas que ya recibe Flota.
 */
@RestControllerAdvice(assignableTypes = {ZoneController.class, ParkingController.class})
class ZoneErrors extends ResponseEntityExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ZoneErrors.class);

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unauthorized(AuthenticationFailedException failure) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .body(problem(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Falta el token Bearer o no es válido"));
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> forbidden(PermissionDeniedException failure) {
        return respond(HttpStatus.FORBIDDEN, "FORBIDDEN", "No tienes permiso para esta operación");
    }

    @ExceptionHandler({InvalidRequestException.class, InvalidZoneException.class})
    ResponseEntity<ProblemDetail> invalid(RuntimeException failure) {
        return respond(HttpStatus.BAD_REQUEST, "BAD_REQUEST", failure.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notFound(ZoneNotFoundException failure) {
        return respond(HttpStatus.NOT_FOUND, "ZONE_NOT_FOUND", "No existe esa zona o no está activa");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> nameTaken(ZoneNameTakenException failure) {
        return respond(HttpStatus.CONFLICT, "ZONE_NAME_TAKEN", "Ya hay una zona con ese nombre");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unusableGeofence(UnusableGeofenceException failure) {
        return respond(HttpStatus.CONFLICT, "UNUSABLE_GEOFENCE", "Corrige la geocerca antes de activar la zona");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> parkingUnavailable(ParkingCheckUnavailableException failure) {
        LOG.error("No se puede comprobar el aparcamiento: {}", failure.getMessage());
        return respond(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "Repite la misma petición");
    }

    @ExceptionHandler({TransientDataAccessException.class, DataAccessResourceFailureException.class})
    ResponseEntity<ProblemDetail> unavailable(RuntimeException failure) {
        LOG.warn("Base de datos no disponible ({})", failure.getClass().getSimpleName());
        return respond(HttpStatus.SERVICE_UNAVAILABLE, "UNAVAILABLE", "Repite la misma petición");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unexpected(Exception failure) {
        LOG.error("Error inesperado", failure);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "Error inesperado");
    }

    /** Errores del propio Spring: JSON mal formado, UUID inválido, tipo de contenido... */
    @Override
    protected ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers, HttpStatusCode status,
                                                          WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            problem.setProperty("code", HttpStatus.valueOf(status.value()).name());
        }
        return super.createResponseEntity(body, headers, status, request);
    }

    private static ResponseEntity<ProblemDetail> respond(HttpStatus status, String code, String detail) {
        return ResponseEntity.status(status).body(problem(status, code, detail));
    }

    private static ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
