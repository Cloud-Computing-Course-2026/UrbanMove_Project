package com.urbanmove.identity.observability;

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
 * Identificador de correlación por petición (igual que services/rides):
 * - Si llega X-Correlation-ID válido se reutiliza (el flujo viene de otro servicio o de la app); si no, se genera.
 * - Se devuelve en la respuesta, va en todos los logs (MDC) y en los eventos que se escriben durante la petición.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE) // antes que cualquier otro filtro, para que todo lo registrado lo lleve
public class CorrelationFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Correlation-ID";
    public static final String MDC_KEY = "correlationId";
    /** Solo caracteres seguros y longitud acotada: evita inyectar texto arbitrario en logs y cabeceras. */
    private static final String VALID_ID = "[A-Za-z0-9._:-]{1,128}";
    private static final Logger LOG = LoggerFactory.getLogger(CorrelationFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = request.getHeader(HEADER);
        if (id == null || !id.matches(VALID_ID)) {
            id = UUID.randomUUID().toString();
        }
        request.setAttribute(MDC_KEY, id);
        response.setHeader(HEADER, id);
        MDC.put(MDC_KEY, id);
        try {
            chain.doFilter(request, response);
        } finally {
            // Sin cuerpo ni cabeceras: nunca se registran contraseñas ni tokens.
            LOG.atInfo().addKeyValue("method", request.getMethod()).addKeyValue("path", request.getRequestURI())
                    .addKeyValue("status", response.getStatus()).log("http_request");
            MDC.remove(MDC_KEY);
        }
    }
}
