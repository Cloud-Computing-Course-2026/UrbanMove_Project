package com.urbanmove.profiles.tasks;

import com.urbanmove.profiles.io.ProfileRepository;
import com.urbanmove.profiles.io.events.ProcessedEventRepository;
import com.urbanmove.profiles.io.events.UserRegisteredReader;
import com.urbanmove.profiles.model.ProfileDetails;
import com.urbanmove.profiles.model.UserProfile;
import com.urbanmove.profiles.model.UserRegisteredEvent;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Crea el perfil vacío de cada usuario registrado. Todo en UNA transacción (ACID, Bases de datos p. 12):
 * marcar el evento como procesado y crear el perfil ocurren juntos o no ocurren.
 * - Evento repetido (mismo eventId): no se hace nada. Es la idempotencia que exige la entrega "al menos una vez"
 *   (un mensaje puede llegar más de una vez: AWS Academy Cloud Architecting, módulo 13).
 * - Perfil ya creado con POST /profiles: se respeta, solo se marca el evento.
 * - Carrera con otra entrega simultánea: la clave primaria lanza DuplicateKeyException, la transacción se deshace
 *   y el reintento encuentra el evento ya procesado.
 */
@Service
public class UserRegisteredHandler {
    private final ProcessedEventRepository processedEvents;
    private final ProfileRepository profiles;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public UserRegisteredHandler(ProcessedEventRepository processedEvents, ProfileRepository profiles,
                                 TransactionTemplate transactions, Clock clock) {
        this.processedEvents = processedEvents;
        this.profiles = profiles;
        this.transactions = transactions;
        this.clock = clock;
    }

    /** @return PROCESSED si lo ha aplicado ahora, DUPLICATE si ya se había procesado */
    public Outcome handle(UserRegisteredEvent event) {
        return transactions.execute(status -> {
            if (processedEvents.exists(event.eventId())) {
                return Outcome.DUPLICATE;
            }
            Instant now = clock.instant();
            processedEvents.record(event.eventId(), UserRegisteredReader.TYPE, now);
            if (profiles.findById(event.userId()).isEmpty()) {
                profiles.insert(UserProfile.newProfile(event.userId(), ProfileDetails.empty(), now));
            }
            return Outcome.PROCESSED;
        });
    }

    public enum Outcome {
        PROCESSED,
        DUPLICATE
    }
}
