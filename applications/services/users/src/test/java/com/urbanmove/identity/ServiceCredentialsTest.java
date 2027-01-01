package com.urbanmove.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.urbanmove.identity.io.ConfiguredServiceCredentials;
import com.urbanmove.identity.model.ServiceAccount;
import com.urbanmove.identity.model.ServiceClient;
import org.junit.jupiter.api.Test;

/** Configuración de los servicios al arrancar: desactivado sin secreto, y error si la configuración no es segura. */
class ServiceCredentialsTest {
    private static final String SECRET = "test-only-client-secret-0123456789";

    @Test
    void serviceWithoutSecretIsDisabledAndTheOtherStillWorks() {
        var credentials = new ConfiguredServiceCredentials("reservations", "", "rentals", SECRET, "");

        assertThat(credentials.authenticate("fleet", SECRET)).isEmpty();
        assertThat(credentials.authenticate("reservations", "")).isEmpty();
        assertThat(credentials.authenticate("reservations", SECRET)).isEmpty();
        assertThat(credentials.authenticate("rentals", SECRET))
                .contains(new ServiceClient("rentals", ServiceAccount.RENTALS));
    }

    @Test
    void refusesToStartWithInsecureConfiguration() {
        assertRejected("reservations", "corto", "RESERVATIONS_CLIENT_SECRET");
        assertRejected("", SECRET, "RESERVATIONS_CLIENT_ID");
        assertRejected("rentals", SECRET, "deben ser distintos");
    }

    @Test
    void fleetRequiresAnExclusiveIdAndLongSecret() {
        assertRejected("fleet", SECRET, "reserved");
        assertThatThrownBy(() -> new ConfiguredServiceCredentials("reservations", "", "fleet", SECRET, ""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("reserved");
        assertThatThrownBy(() -> new ConfiguredServiceCredentials("reservations", "", "rentals", "", "short"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("FLEET_CLIENT_SECRET");
    }

    private static void assertRejected(String reservationsId, String reservationsSecret, String message) {
        assertThatThrownBy(() -> new ConfiguredServiceCredentials(reservationsId, reservationsSecret, "rentals", SECRET, ""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(message);
    }
}
