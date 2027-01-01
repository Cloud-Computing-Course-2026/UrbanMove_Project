package com.urbanmove.stations.infrastructure;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
class RelocationAccess implements HandlerInterceptor, WebMvcConfigurer {
    static final class Denied extends RuntimeException {
        final int status;
        Denied(int status) { this.status = status; }
    }

    private final JwtParser parser;

    RelocationAccess(@Value("${stations.jwt.secret:}") String secret,
                     @Value("${stations.jwt.issuer:}") String issuer) {
        // Keep health probes available when no verification key has been provisioned.
        parser = secret.isBlank() || issuer.isBlank() ? null :
                Jwts.parser().sig().clear().add(Jwts.SIG.HS256).and()
                        .verifyWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                        .requireIssuer(issuer).requireAudience("stations").build();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method) || !RelocationHttp.class.isAssignableFrom(method.getBeanType())) {
            return true;
        }
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (parser == null || headers.size() != 1 || !headers.get(0).regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new Denied(401);
        }
        try {
            Claims claims = parser.parseSignedClaims(headers.get(0).substring(7)).getPayload();
            if (claims.getExpiration() == null || !Set.of("stations").equals(claims.getAudience())) {
                throw new Denied(401);
            }
            if (!"service".equals(claims.get("subject_type")) || !"fleet_relocation".equals(claims.getSubject())
                    || !(claims.get("scope") instanceof String scope)
                    || !Arrays.asList(scope.split(" ")).contains("stations.relocation.manage")) {
                throw new Denied(403);
            }
        } catch (JwtException | IllegalArgumentException invalid) {
            throw new Denied(401);
        }
        return true;
    }
}
