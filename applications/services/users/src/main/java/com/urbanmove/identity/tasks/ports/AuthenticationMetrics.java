package com.urbanmove.identity.tasks.ports;

/** Puerto de las métricas de negocio de los casos de uso; el adaptador decide dónde se publican (ADR-16). */
public interface AuthenticationMetrics {
    /** @param result created o duplicate */
    void registration(String result);

    /** @param result success o failure */
    void login(String result);

    /** @param result success, failure o reuse */
    void tokenRefresh(String result);

    /** @param result success o failure */
    void serviceToken(String result);
}
