package com.urbanmove.fleet.infrastructure;

import com.urbanmove.fleet.domain.Fleet.Failure;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class FleetAccess implements HandlerInterceptor, WebMvcConfigurer {
    record Caller(String actor, Set<String> scopes) {
        boolean allows(String scope) { return scopes.contains(scope); }
    }

    private final JwtParser parser;

    FleetAccess(@Value("${fleet.api-version:v2}") String version,
                @Value("${JWT_ISSUER:}") String issuer, @Value("${JWT_SECRET:}") String secret) {
        if (version.equals("v1") && issuer.equals("urbanmove-local")) {
            parser = null;
            return;
        }
        if (!version.equals("v2") || issuer.isBlank() || secret.isBlank()) {
            throw new IllegalStateException("Fleet v2 requires JWT_ISSUER and JWT_SECRET");
        }
        parser = Jwts.parser().sig().clear().add(Jwts.SIG.HS256).and()
                .verifyWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .requireIssuer(issuer).requireAudience("fleet").build();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method) || method.getBeanType() == FleetSpec.class
                || !method.getBeanType().getPackageName().startsWith("com.urbanmove.fleet")) return true;
        Caller caller;
        if (parser == null) {
            var principal = request.getUserPrincipal();
            caller = new Caller(principal == null ? "local" : "user:" + principal.getName(),
                    Set.of("fleet.inventory"));
        } else {
            try {
                caller = authenticate(request);
            } catch (RuntimeException invalid) {
                response.setHeader("WWW-Authenticate", "Bearer");
                throw new Failure("UNAUTHORIZED", "Valid Fleet access token required");
            }
            var required = method.getMethodAnnotation(Requires.class);
            if (required == null || Arrays.stream(required.value()).noneMatch(caller::allows)) {
                throw new Failure("FORBIDDEN", "Insufficient permission");
            }
        }
        request.setAttribute("fleetCaller", caller);
        return true;
    }

    private Caller authenticate(HttpServletRequest request) {
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.get(0).regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new IllegalArgumentException();
        }
        var claims = parser.parseSignedClaims(headers.get(0).substring(7)).getPayload();
        if (claims.getExpiration() == null) throw new IllegalArgumentException();
        String type = claims.get("subject_type", String.class);
        String id = claims.getSubject();
        Set<String> allowed;
        if ("user".equals(type) && UUID.fromString(id).toString().equals(id)) {
            allowed = Set.of("fleet.read", "fleet.inventory", "fleet.maintenance", "fleet.audit", "fleet.purchase");
        } else if ("service".equals(type) && "reservations".equals(id)) {
            allowed = Set.of("fleet.assign", "fleet.release");
        } else if ("service".equals(type) && "rentals".equals(id)) {
            allowed = Set.of("fleet.release");
        } else {
            throw new IllegalArgumentException();
        }
        String permissions = claims.get("scope", String.class);
        var scopes = Arrays.stream((permissions == null ? "" : permissions).split(" "))
                .filter(allowed::contains).collect(Collectors.toUnmodifiableSet());
        return new Caller(type + ":" + id, scopes);
    }
}
