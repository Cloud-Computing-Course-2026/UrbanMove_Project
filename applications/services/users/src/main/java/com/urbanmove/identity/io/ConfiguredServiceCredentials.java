package com.urbanmove.identity.io;

import com.urbanmove.identity.model.ServiceAccount;
import com.urbanmove.identity.model.ServiceClient;
import com.urbanmove.identity.tasks.ports.ServiceCredentials;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Ids y secretos de los servicios, leídos de variables de entorno (ver application.properties).
 * No se usa BCrypt, como con las contraseñas: son claves aleatorias largas y no se guardan en la base de datos.
 */
@Component
public class ConfiguredServiceCredentials implements ServiceCredentials {
    private static final Logger LOG = LoggerFactory.getLogger(ConfiguredServiceCredentials.class);
    static final int MIN_SECRET_BYTES = 32;

    private final List<Entry> entries = new ArrayList<>();

    public ConfiguredServiceCredentials(
            @Value("${identity.clients.reservations.id:}") String reservationsId,
            @Value("${identity.clients.reservations.secret:}") String reservationsSecret,
            @Value("${identity.clients.rentals.id:}") String rentalsId,
            @Value("${identity.clients.rentals.secret:}") String rentalsSecret,
            @Value("${identity.clients.fleet.secret:}") String fleetSecret,
            @Value("${identity.clients.relocation-demand.secret:}") String demandSecret,
            @Value("${identity.clients.relocation-proposal.secret:}") String proposalSecret,
            @Value("${identity.clients.fleet-relocation.secret:}") String stationSecret) {
        if (reservationsId.equals(rentalsId)) {
            throw new IllegalStateException("RESERVATIONS_CLIENT_ID y RENTALS_CLIENT_ID deben ser distintos");
        }
        var reserved = List.of("fleet", "relocation_demand", "relocation_proposal", "fleet_relocation");
        if (reserved.contains(reservationsId) || reserved.contains(rentalsId)) {
            throw new IllegalStateException("Client ID reserved for a fixed service account");
        }
        register(ServiceAccount.RESERVATIONS, reservationsId, reservationsSecret);
        register(ServiceAccount.RENTALS, rentalsId, rentalsSecret);
        register(ServiceAccount.FLEET, "fleet", fleetSecret);
        register(ServiceAccount.RELOCATION_DEMAND, "relocation_demand", demandSecret);
        register(ServiceAccount.RELOCATION_PROPOSAL, "relocation_proposal", proposalSecret);
        register(ServiceAccount.FLEET_RELOCATION, "fleet_relocation", stationSecret);
    }

    @Override
    public Optional<ServiceClient> authenticate(String clientId, String clientSecret) {
        byte[] secret = bytes(clientSecret);
        return entries.stream()
                .filter(entry -> entry.client().clientId().equals(clientId))
                // Comparación en tiempo constante: lo que tarda no da pistas sobre cuánto del secreto se ha acertado.
                .filter(entry -> MessageDigest.isEqual(entry.secret(), secret))
                .map(Entry::client)
                .findFirst();
    }

    /** Sin secreto, el servicio queda desactivado; con uno corto o sin id, no se arranca con una configuración insegura. */
    private void register(ServiceAccount account, String clientId, String clientSecret) {
        if (clientSecret.isBlank()) {
            LOG.warn("{}_CLIENT_SECRET no definido: ese servicio no podrá pedir tokens", account);
            return;
        }
        if (clientId.isBlank()) {
            throw new IllegalStateException(account + "_CLIENT_ID está vacío");
        }
        byte[] secret = bytes(clientSecret);
        if (secret.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    account + "_CLIENT_SECRET demasiado corto: se necesitan al menos " + MIN_SECRET_BYTES + " bytes");
        }
        if (account != ServiceAccount.RESERVATIONS && account != ServiceAccount.RENTALS
                && account != ServiceAccount.FLEET
                && entries.stream().anyMatch(entry -> MessageDigest.isEqual(entry.secret(), secret))) {
            throw new IllegalStateException(account + " must have a distinct client secret");
        }
        entries.add(new Entry(new ServiceClient(clientId, account), secret));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private record Entry(ServiceClient client, byte[] secret) {}
}
