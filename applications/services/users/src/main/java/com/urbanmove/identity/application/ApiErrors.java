package com.urbanmove.identity.application;

import com.urbanmove.identity.model.AuthenticationFailedException;
import com.urbanmove.identity.model.ForbiddenException;
import com.urbanmove.identity.model.InvalidClientException;
import com.urbanmove.identity.model.InvalidRequestException;
import com.urbanmove.identity.model.UserAlreadyExistsException;
import com.urbanmove.identity.observability.CorrelationFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Traduce las excepciones a respuestas JSON ProblemDetail (RFC 9457, application/problem+json), como rides.
 * Todas llevan el correlationId para poder buscar la petición en los logs.
 */
@RestControllerAdvice
public class ApiErrors {
    private static final Logger LOG = LoggerFactory.getLogger(ApiErrors.class);

    /** Errores de validación: se indica qué campo falla y por qué (nunca su valor: podría ser la contraseña). */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail validation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Petición inválida: revisa los campos indicados", request);
        List<FieldProblem> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> new FieldProblem(error.getField(), error.getDefaultMessage()))
                .toList();
        problem.setProperty("errors", errors);
        return problem;
    }

    /** Misma respuesta cuando la validación se hace a mano (AdminController valida tras comprobar el permiso). */
    @ExceptionHandler(ConstraintViolationException.class)
    ProblemDetail constraintViolation(ConstraintViolationException ex, HttpServletRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Petición inválida: revisa los campos indicados", request);
        List<FieldProblem> errors = ex.getConstraintViolations().stream()
                .map(violation -> new FieldProblem(violation.getPropertyPath().toString(), violation.getMessage()))
                .toList();
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail unreadable(HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, "Petición inválida: el cuerpo no es un JSON válido", request);
    }

    @ExceptionHandler(InvalidRequestException.class)
    ProblemDetail invalid(InvalidRequestException ex, HttpServletRequest request) {
        return problem(HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    /** 401 con WWW-Authenticate: Bearer, como indica el estándar HTTP para indicar cómo autenticarse. */
    @ExceptionHandler(AuthenticationFailedException.class)
    ResponseEntity<ProblemDetail> unauthorized(AuthenticationFailedException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                .body(problem(HttpStatus.UNAUTHORIZED, ex.getMessage(), request));
    }

    /** Igual, pero en /auth/token: los servicios se autentican con Basic (id y secreto), no con un token. */
    @ExceptionHandler(InvalidClientException.class)
    ResponseEntity<ProblemDetail> invalidClient(InvalidClientException ex, HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"urbanmove\"")
                .body(problem(HttpStatus.UNAUTHORIZED, ex.getMessage(), request));
    }

    @ExceptionHandler(ForbiddenException.class)
    ProblemDetail forbidden(ForbiddenException ex, HttpServletRequest request) {
        return problem(HttpStatus.FORBIDDEN, ex.getMessage(), request);
    }

    @ExceptionHandler(UserAlreadyExistsException.class)
    ProblemDetail conflict(UserAlreadyExistsException ex, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    /**
     * Cualquier otro fallo. Las excepciones propias de Spring MVC (ruta inexistente 404, método no permitido 405,
     * Content-Type no soportado 415...) ya traen su código HTTP: se respeta y solo se añade el correlationId.
     * El resto es un fallo inesperado: 500 genérico, con el detalle en el log (nunca al cliente).
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> unexpected(Exception ex, HttpServletRequest request) {
        if (ex instanceof ErrorResponse springError) {
            ProblemDetail problem = springError.getBody();
            problem.setProperty("correlationId", request.getAttribute(CorrelationFilter.MDC_KEY));
            return ResponseEntity.status(springError.getStatusCode()).headers(springError.getHeaders()).body(problem);
        }
        LOG.atError().setCause(ex).log("unexpected_error");
        return ResponseEntity.internalServerError()
                .body(problem(HttpStatus.INTERNAL_SERVER_ERROR, "Error interno. Indica el correlationId al reportarlo.", request));
    }

    private ProblemDetail problem(HttpStatus status, String detail, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("correlationId", request.getAttribute(CorrelationFilter.MDC_KEY));
        return problem;
    }

    record FieldProblem(String field, String message) { }
}
