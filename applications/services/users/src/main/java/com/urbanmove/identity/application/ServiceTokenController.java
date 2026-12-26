package com.urbanmove.identity.application;

import com.urbanmove.identity.model.InvalidRequestException;
import com.urbanmove.identity.tasks.ServiceTokenTask;
import com.urbanmove.identity.viewmodel.ServiceTokenResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tokens para servicios: flujo client credentials de OAuth 2.0. Las personas usan /auth/login. */
@RestController
public class ServiceTokenController {
    private static final String CLIENT_CREDENTIALS = "client_credentials";

    private final ServiceTokenTask serviceTokenTask;

    public ServiceTokenController(ServiceTokenTask serviceTokenTask) {
        this.serviceTokenTask = serviceTokenTask;
    }

    /** 200 con el token · 400 grant_type ausente o distinto · 401 credenciales ausentes o incorrectas. */
    @PostMapping(path = "/auth/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<ServiceTokenResponse> issue(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorizationHeader,
            @RequestParam(value = "grant_type", required = false) String grantType) {
        if (!CLIENT_CREDENTIALS.equals(grantType)) {
            throw new InvalidRequestException("grant_type debe ser " + CLIENT_CREDENTIALS);
        }
        BasicCredentials credentials = BasicCredentials.extract(authorizationHeader);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ServiceTokenResponse.from(
                        serviceTokenTask.issue(credentials.clientId(), credentials.clientSecret())));
    }
}
