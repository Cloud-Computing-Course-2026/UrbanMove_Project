package com.urbanmove.profiles;

import static org.assertj.core.api.Assertions.assertThat;

import com.urbanmove.profiles.tasks.ports.ProfileRepository;
import com.urbanmove.profiles.io.events.UserRegisteredReader;
import com.urbanmove.profiles.model.ProfileDetails;
import com.urbanmove.profiles.model.UserProfile;
import com.urbanmove.profiles.tasks.UserRegisteredHandler;
import com.urbanmove.profiles.tasks.UserRegisteredHandler.Outcome;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Paso 4: idempotencia del consumidor (sin broker: se llama al caso de uso directamente). */
@SpringBootTest
@ActiveProfiles("test")
class UserRegisteredHandlerTest {

    @Autowired
    private UserRegisteredHandler handler;
    @Autowired
    private UserRegisteredReader reader;
    @Autowired
    private ProfileRepository profiles;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void createsEmptyActiveProfileForTheRegisteredUser() {
        UUID userId = UUID.randomUUID();

        assertThat(handle(UUID.randomUUID(), userId)).isEqualTo(Outcome.PROCESSED);

        UserProfile profile = profiles.findById(userId).orElseThrow();
        assertThat(profile.details()).isEqualTo(ProfileDetails.empty());
        assertThat(profile.isDeactivated()).isFalse();
    }

    @Test
    void sameEventDeliveredTwiceIsAppliedOnce() {
        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        assertThat(handle(eventId, userId)).isEqualTo(Outcome.PROCESSED);
        assertThat(handle(eventId, userId)).isEqualTo(Outcome.DUPLICATE);

        assertThat(count("SELECT COUNT(*) FROM user_profiles WHERE user_id = ?", userId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM processed_events WHERE event_id = ?", eventId)).isEqualTo(1);
    }

    @Test
    void profileCreatedBeforeTheEventArrivesIsKept() {
        UUID userId = UUID.randomUUID();
        ProfileDetails ownDetails = new ProfileDetails("propio@test.local", "Ya existía", null, null, null);
        profiles.insert(UserProfile.newProfile(userId, ownDetails, Instant.now()));

        assertThat(handle(UUID.randomUUID(), userId)).isEqualTo(Outcome.PROCESSED);

        assertThat(profiles.findById(userId).orElseThrow().details()).isEqualTo(ownDetails);
    }

    private Outcome handle(UUID eventId, UUID userId) {
        return handler.handle(reader.read(TestEvents.userRegistered(eventId, userId, "test")));
    }

    private int count(String sql, UUID id) {
        return jdbc.queryForObject(sql, Integer.class, id);
    }
}
