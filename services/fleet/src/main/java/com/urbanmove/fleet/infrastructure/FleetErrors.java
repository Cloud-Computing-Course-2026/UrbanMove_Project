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
        var detail = ProblemDetail.forStatusAndDetail("NOT_FOUND".equals(failure.code()) ? HttpStatus.NOT_FOUND : HttpStatus.CONFLICT,
                failure.getMessage());
        detail.setProperty("code", failure.code());
        return detail;
    }
}
