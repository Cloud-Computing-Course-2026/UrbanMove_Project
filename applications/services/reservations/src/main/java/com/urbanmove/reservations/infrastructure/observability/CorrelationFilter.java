package com.urbanmove.reservations.infrastructure.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Identificador de correlación por petición, como Usuarios. Va en la respuesta, en los registros, en la reserva y en
 * sus eventos. Aquí solo se acepta un UUID, porque así lo exige el contrato de los eventos; si no lo es, se genera.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Correlation-ID";
    /** Atributo de la petición, de tipo UUID, y clave en los registros. */
    public static final String CORRELATION_ID = "correlationId";
    private static final String UUID_FORMAT = "[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";
    private static final Logger LOG = LoggerFactory.getLogger(CorrelationFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String received = request.getHeader(HEADER);
        UUID id = received != null && received.matches(UUID_FORMAT) ? UUID.fromString(received) : UUID.randomUUID();
        request.setAttribute(CORRELATION_ID, id);
        response.setHeader(HEADER, id.toString());
        try (var ignored = MDC.putCloseable(CORRELATION_ID, id.toString())) {
            chain.doFilter(request, response);
            // Sin cuerpo, cabeceras ni usuario: nunca se registran tokens ni datos personales.
            LOG.info("http_request method={} path={} status={}", request.getMethod(), request.getRequestURI(),
                    response.getStatus());
        }
    }
}
