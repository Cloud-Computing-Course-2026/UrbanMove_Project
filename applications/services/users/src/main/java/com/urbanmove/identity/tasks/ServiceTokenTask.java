package com.urbanmove.identity.tasks;

import com.urbanmove.identity.model.InvalidClientException;
import com.urbanmove.identity.model.Scope;
import com.urbanmove.identity.model.ServiceClient;
import com.urbanmove.identity.model.ServiceToken;
import com.urbanmove.identity.tasks.ports.AccessTokens;
import com.urbanmove.identity.tasks.ports.AuthenticationMetrics;
import com.urbanmove.identity.tasks.ports.ServiceCredentials;
import java.util.Optional;

/** Emite el token con el que un servicio se identifica ante otro. Se crea en IdentityServiceApplication (ADR-16). */
public class ServiceTokenTask {
    private final ServiceCredentials credentials;
    private final AccessTokens accessTokens;
    private final AuthenticationMetrics metrics;

    public ServiceTokenTask(ServiceCredentials credentials, AccessTokens accessTokens, AuthenticationMetrics metrics) {
        this.credentials = credentials;
        this.accessTokens = accessTokens;
        this.metrics = metrics;
    }

    /** @throws InvalidClientException si el id no existe o el secreto no es el suyo (401) */
    public ServiceToken issue(String clientId, String clientSecret) {
        Optional<ServiceClient> client = credentials.authenticate(clientId, clientSecret);
        if (client.isEmpty()) {
            metrics.serviceToken("failure");
            throw new InvalidClientException();
        }
        metrics.serviceToken("success");
        return new ServiceToken(accessTokens.generateServiceToken(client.get()),
                accessTokens.accessTokenTtl().toSeconds(), Scope.format(client.get().account().scopes()));
    }
}
