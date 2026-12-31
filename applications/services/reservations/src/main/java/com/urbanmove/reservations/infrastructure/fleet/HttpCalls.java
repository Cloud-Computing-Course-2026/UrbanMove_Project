package com.urbanmove.reservations.infrastructure.fleet;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Llamadas HTTP con dos límites: conectar y, después, recibir la respuesta entera. No sigue redirecciones. */
final class HttpCalls {
    /** No ha llegado una respuesta completa. No se sabe si el servidor hizo la operación. */
    static final class NoResponseException extends Exception {
        NoResponseException(String reason) {
            super(reason);
        }
    }

    private final HttpClient client;
    private final Duration totalTimeout;

    HttpCalls(Duration connectTimeout, Duration responseTimeout) {
        this.client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(connectTimeout).build();
        this.totalTimeout = connectTimeout.plus(responseTimeout);
    }

    HttpResponse<String> send(HttpRequest request) throws NoResponseException {
        // El límite cubre también el cuerpo: HttpRequest.timeout solo llega hasta las cabeceras.
        CompletableFuture<HttpResponse<String>> response =
                client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        try {
            return response.get(totalTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            response.cancel(true);
            throw new NoResponseException("sin respuesta a tiempo");
        } catch (ExecutionException failure) {
            throw new NoResponseException(failure.getCause().getClass().getSimpleName());
        } catch (InterruptedException interrupted) {
            response.cancel(true);
            Thread.currentThread().interrupt();
            throw new NoResponseException("interrumpida");
        }
    }
}
