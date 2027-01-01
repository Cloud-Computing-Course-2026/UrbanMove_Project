package com.urbanmove.reservations.application;

import java.util.UUID;

/**
 * Evento de la outbox reclamado por una réplica. El contenido ya está en su formato final y no cambia entre intentos.
 *
 * @param lease    identifica esta reclamación: si caduca y otra réplica lo retoma, tendrá otro
 * @param attempts intentos empezados, contando este
 */
public record PendingEvent(UUID id, UUID correlationId, String routingKey, String payload, UUID lease, int attempts) {
}
