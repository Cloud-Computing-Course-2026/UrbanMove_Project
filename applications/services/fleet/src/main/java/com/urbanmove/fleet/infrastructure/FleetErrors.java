package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.domain.Fleet.Failure;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

@RestControllerAdvice
public class FleetErrors extends ResponseEntityExceptionHandler {
    @ExceptionHandler({TransientDataAccessException.class, CannotGetJdbcConnectionException.class})
    ResponseEntity<ProblemDetail> unavailable(RuntimeException failure) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).header("Retry-After", "1")
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                        "Store temporarily unavailable; retry the same operation identifier"));
    }

    @ExceptionHandler(Failure.class)
    ProblemDetail domain(Failure failure) {
        var status = switch (failure.code()) {
            case "FORBIDDEN" -> HttpStatus.FORBIDDEN;
            case "UNAUTHORIZED" -> HttpStatus.UNAUTHORIZED;
            case "NOT_FOUND", "ZONE_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "STATIONS_UNAVAILABLE", "ZONE_UNAVAILABLE" -> HttpStatus.SERVICE_UNAVAILABLE;
            case "BAD_REQUEST" -> HttpStatus.BAD_REQUEST;
            case "INVALID_CONTENT" -> HttpStatus.UNPROCESSABLE_ENTITY;
            case "STALE_VERSION" -> HttpStatus.PRECONDITION_FAILED;
            case "PRECONDITION_REQUIRED" -> HttpStatus.PRECONDITION_REQUIRED;
            default -> HttpStatus.CONFLICT;
        };
        var detail = ProblemDetail.forStatusAndDetail(status, failure.getMessage());
        detail.setProperty("correlationId", FleetTrace.currentOr(java.util.UUID.randomUUID()));
        detail.setProperty("code", failure.code());
        return detail;
    }
}
