package com.urbanmove.identity.io;

import com.urbanmove.identity.tasks.ports.UserRepository;
import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.model.UserAlreadyExistsException;
import com.urbanmove.identity.model.UserCredential;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Repositorio de credenciales sobre la BD propia del servicio (tabla users_auth, creada por Flyway).
 * SQL explícito con JdbcTemplate: se ve exactamente qué consulta se ejecuta.
 */
@Repository
public class JdbcUserRepository implements UserRepository {

    private static final RowMapper<UserCredential> USER_MAPPER = (rs, rowNum) -> new UserCredential(
            rs.getObject("id", UUID.class),
            rs.getString("email"),
            rs.getString("password_hash"),
            Role.valueOf(rs.getString("role")));

    private final JdbcTemplate jdbc;

    public JdbcUserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(UserCredential user) {
        try {
            jdbc.update("INSERT INTO users_auth (id, email, password_hash, role) VALUES (?, ?, ?, ?)",
                    user.getId(), user.getEmail(), user.getPasswordHash(), user.getRole().name());
        } catch (DuplicateKeyException e) {
            // Violación de UNIQUE(email): la BD es quien decide, incluso con dos altas simultáneas.
            throw new UserAlreadyExistsException();
        }
    }

    @Override
    public Optional<UserCredential> findByEmail(String email) {
        return jdbc.query("SELECT id, email, password_hash, role FROM users_auth WHERE email = ?", USER_MAPPER, email)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<UserCredential> findById(UUID id) {
        return jdbc.query("SELECT id, email, password_hash, role FROM users_auth WHERE id = ?", USER_MAPPER, id)
                .stream()
                .findFirst();
    }
}
