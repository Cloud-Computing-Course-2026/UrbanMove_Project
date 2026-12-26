package com.urbanmove.identity.application;

import com.urbanmove.identity.model.InvalidClientException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Id y secreto de la cabecera "Authorization: Basic base64(id:secreto)". */
record BasicCredentials(String clientId, String clientSecret) {
    private static final String PREFIX = "Basic ";

    /** @throws InvalidClientException si falta la cabecera, no es Basic o está mal formada (401) */
    static BasicCredentials extract(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(PREFIX)) {
            throw new InvalidClientException();
        }
        String decoded = decode(authorizationHeader.substring(PREFIX.length()));
        int separator = decoded.indexOf(':');
        if (separator < 0) {
            throw new InvalidClientException();
        }
        return new BasicCredentials(decoded.substring(0, separator), decoded.substring(separator + 1));
    }

    private static String decode(String encoded) {
        try {
            return new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new InvalidClientException();
        }
    }

    /** Un record escribe todos sus campos: se redefine para que el secreto no acabe en un log. */
    @Override
    public String toString() {
        return "BasicCredentials[clientId=" + clientId + "]";
    }
}
