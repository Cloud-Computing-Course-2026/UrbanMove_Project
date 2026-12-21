package com.urbanmove.profiles.io;

import com.urbanmove.profiles.tasks.ports.ProfileRepository;
import com.urbanmove.profiles.model.ContactMethod;
import com.urbanmove.profiles.model.ProfileDetails;
import com.urbanmove.profiles.model.ProfileStatus;
import com.urbanmove.profiles.model.UserProfile;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** Perfiles en la tabla user_profiles (V1). SQL explícito con JdbcTemplate, como en identity. */
@Repository
public class JdbcProfileRepository implements ProfileRepository {

    private static final String COLUMNS = "user_id, contact_email, display_name, phone, preferred_contact_method, "
            + "preferred_vehicle_type, status, created_at, updated_at, deactivated_at";

    private static final RowMapper<UserProfile> PROFILE_MAPPER = (rs, rowNum) -> new UserProfile(
            rs.getObject("user_id", UUID.class),
            new ProfileDetails(
                    rs.getString("contact_email"),
                    rs.getString("display_name"),
                    rs.getString("phone"),
                    rs.getString("preferred_contact_method") == null ? null
                            : ContactMethod.valueOf(rs.getString("preferred_contact_method")),
                    rs.getString("preferred_vehicle_type")),
            ProfileStatus.valueOf(rs.getString("status")),
            instant(rs, "created_at"),
            instant(rs, "updated_at"),
            instant(rs, "deactivated_at"));

    private final JdbcTemplate jdbc;

    public JdbcProfileRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * La restricción PRIMARY KEY(user_id) decide si el perfil ya existe, también con dos altas simultáneas
     * (sin consultar antes: entre la consulta y el INSERT otra petición podría crearlo).
     * Solo para usar FUERA de una transacción: en PostgreSQL un error dentro de una transacción la invalida
     * entera. (ON CONFLICT DO NOTHING lo evitaría, pero H2 no lo admite y los tests deben pasar en los dos.)
     */
    @Override
    public boolean createIfAbsent(UserProfile profile) {
        try {
            insert(profile);
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    @Override
    public void insert(UserProfile profile) {
        ProfileDetails details = profile.details();
        jdbc.update("INSERT INTO user_profiles (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                profile.userId(), details.contactEmail(), details.displayName(), details.phone(),
                name(details.preferredContactMethod()), details.preferredVehicleType(), profile.status().name(),
                timestamp(profile.createdAt()), timestamp(profile.updatedAt()), timestamp(profile.deactivatedAt()));
    }

    @Override
    public Optional<UserProfile> findById(UUID userId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM user_profiles WHERE user_id = ?", PROFILE_MAPPER, userId)
                .stream()
                .findFirst();
    }

    @Override
    public void updateDetails(UUID userId, ProfileDetails details, Instant updatedAt) {
        jdbc.update("""
                UPDATE user_profiles SET contact_email = ?, display_name = ?, phone = ?, preferred_contact_method = ?,
                       preferred_vehicle_type = ?, updated_at = ?
                WHERE user_id = ?
                """, details.contactEmail(), details.displayName(), details.phone(),
                name(details.preferredContactMethod()), details.preferredVehicleType(), timestamp(updatedAt), userId);
    }

    /** COALESCE decide en la propia BD: si otra petición rellena un campo a la vez, gana su valor y no se pisa. */
    @Override
    public void fillMissingDetails(UUID userId, ProfileDetails details, Instant updatedAt) {
        jdbc.update("""
                UPDATE user_profiles SET contact_email = COALESCE(contact_email, ?),
                       display_name = COALESCE(display_name, ?), phone = COALESCE(phone, ?),
                       preferred_contact_method = COALESCE(preferred_contact_method, ?),
                       preferred_vehicle_type = COALESCE(preferred_vehicle_type, ?), updated_at = ?
                WHERE user_id = ? AND status = 'ACTIVE'
                """, details.contactEmail(), details.displayName(), details.phone(),
                name(details.preferredContactMethod()), details.preferredVehicleType(), timestamp(updatedAt), userId);
    }

    @Override
    public boolean deactivate(UUID userId, Instant deactivatedAt) {
        return jdbc.update("""
                UPDATE user_profiles SET status = 'DEACTIVATED', deactivated_at = ?, updated_at = ?
                WHERE user_id = ? AND status = 'ACTIVE'
                """, timestamp(deactivatedAt), timestamp(deactivatedAt), userId) > 0;
    }

    private static String name(ContactMethod method) {
        return method == null ? null : method.name();
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
