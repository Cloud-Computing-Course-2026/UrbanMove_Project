package com.urbanmove.reservations.infrastructure.web;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** Obtiene AuthenticatedUser del token Bearer. Es la única forma de saber quién pide: nunca se lee del cuerpo. */
@Component
class AuthenticatedUserResolver implements HandlerMethodArgumentResolver {
    private static final String BEARER = "Bearer ";

    private final JwtVerifier jwtVerifier;

    AuthenticatedUserResolver(JwtVerifier jwtVerifier) {
        this.jwtVerifier = jwtVerifier;
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == AuthenticatedUser.class;
    }

    @Override
    public AuthenticatedUser resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                             NativeWebRequest request, WebDataBinderFactory binders) {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith(BEARER)) {
            throw new AuthenticationFailedException("Falta el token Bearer");
        }
        return new AuthenticatedUser(jwtVerifier.verify(authorization.substring(BEARER.length())));
    }
}
