package com.urbanmove.geolocation.infrastructure.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Collections;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Comprueba el token antes de leer los parámetros y el cuerpo: sin permiso no se sabe si la petición era correcta.
 * Solo actúa en los métodos con @RequiresPermission; la consulta de Flota sigue con su propia comprobación.
 */
@Configuration(proxyBeanMethods = false)
class CallerAccess implements HandlerInterceptor, WebMvcConfigurer {
    /** Atributo de la petición con el Caller. */
    static final String CALLER = "geolocation.caller";
    private static final String BEARER = "Bearer ";

    private final CallerTokenVerifier tokens;

    CallerAccess(CallerTokenVerifier tokens) {
        this.tokens = tokens;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        RequiresPermission required = handler instanceof HandlerMethod method
                ? method.getMethodAnnotation(RequiresPermission.class) : null;
        if (required == null) {
            return true;
        }
        Caller caller = tokens.verify(bearerToken(request));
        boolean expected = required.service().isEmpty() ? caller.isPerson() : caller.isService(required.service());
        if (!expected || !caller.can(required.value())) {
            throw new PermissionDeniedException();
        }
        request.setAttribute(CALLER, caller);
        return true;
    }

    private static String bearerToken(HttpServletRequest request) {
        List<String> headers = Collections.list(request.getHeaders(HttpHeaders.AUTHORIZATION));
        if (headers.size() != 1 || !headers.get(0).regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            throw new AuthenticationFailedException();
        }
        return headers.get(0).substring(BEARER.length());
    }
}
