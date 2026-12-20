package com.urbanmove.history.application;

import com.urbanmove.history.domain.UserHistoryEntry;
import java.time.Clock;
import java.time.Instant;

/**
 * Caso de uso: añadir al historial de usuario la entrada que corresponde a un evento.
 * Es idempotente: marcar el evento como procesado y guardar la entrada van en la misma unidad de trabajo,
 * así que una reentrega no duplica nada. Si dos entregas llegan a la vez, la clave primaria de
 * processed_events hace fallar a una de ellas, que se reintenta y entonces sale como DUPLICATE.
 */
public class RecordUserActivity {
    public static final String PROJECTION = "user-history";

    public enum Outcome { RECORDED, DUPLICATE }

    private final UserHistoryRepository entries;
    private final ProcessedEventRepository processedEvents;
    private final UnitOfWork unitOfWork;
    private final Clock clock;

    public RecordUserActivity(UserHistoryRepository entries, ProcessedEventRepository processedEvents,
                              UnitOfWork unitOfWork, Clock clock) {
        this.entries = entries;
        this.processedEvents = processedEvents;
        this.unitOfWork = unitOfWork;
        this.clock = clock;
    }

    public Outcome record(String eventType, UserHistoryEntry entry) {
        return unitOfWork.call(() -> {
            if (processedEvents.exists(entry.eventId(), PROJECTION)) {
                return Outcome.DUPLICATE;
            }
            Instant now = clock.instant();
            processedEvents.record(entry.eventId(), PROJECTION, eventType, now);
            entries.save(entry, now);
            return Outcome.RECORDED;
        });
    }
}
