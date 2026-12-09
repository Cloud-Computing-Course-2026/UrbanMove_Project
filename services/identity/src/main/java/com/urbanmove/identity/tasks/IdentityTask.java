package com.urbanmove.identity.tasks;

import com.urbanmove.identity.io.UserRepository;
import com.urbanmove.identity.io.EventPublisher;
import com.urbanmove.identity.model.AuthenticatedUser;
import com.urbanmove.identity.model.UserAlreadyExistsException;
import com.urbanmove.identity.model.UserCredential;
import com.urbanmove.identity.model.Role;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import java.util.Locale;
import java.util.Optional;

@Service
public class IdentityTask {
    /** Mismo mensaje exista o no el email: así el login no revela qué cuentas existen. */
    public static final String INVALID_CREDENTIALS = "Credenciales inválidas";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtManager jwtManager;
    private final EventPublisher eventPublisher;
    /** Hash con el que se compara cuando el email no existe, para que ambos casos tarden lo mismo (BCrypt es lento a propósito). */
    private final String dummyHash;

    public IdentityTask(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtManager jwtManager, EventPublisher eventPublisher) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtManager = jwtManager;
        this.eventPublisher = eventPublisher;
        this.dummyHash = passwordEncoder.encode("urbanmove-timing-equalizer");
    }

    /** Registro público: el rol no lo elige el cliente, siempre es USER. */
    public void register(String email, String password) {
        save(email, password, Role.USER);
    }

    /** Alta con rol explícito. Solo debe invocarse desde operaciones de administrador. */
    public void createUser(String email, String password, String roleStr) {
        Role role;
        try {
            role = Role.valueOf(roleStr);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IllegalArgumentException("El rol no existe. Los roles permitidos son: USER, MAINTENANCE, ADMIN");
        }
        save(email, password, role);
    }

    /**
     * Crea el administrador inicial si todavía no existe.
     * @return true si lo ha creado, false si ya existía
     */
    public boolean ensureAdmin(String email, String password) {
        if (userRepository.findByEmail(normalizeEmail(email)).isPresent()) {
            return false;
        }
        try {
            save(email, password, Role.ADMIN);
            return true;
        } catch (UserAlreadyExistsException e) {
            // Otra instancia del servicio lo ha creado a la vez: el resultado es el mismo.
            return false;
        }
    }

    /**
     * Sin comprobación previa de "¿existe ya?": entre esa consulta y el INSERT otra petición podría
     * registrar el mismo email. La restricción UNIQUE(email) de la BD es la que decide.
     * @throws UserAlreadyExistsException si el email ya está registrado (la API responde 409)
     */
    private void save(String email, String password, Role role) {
        String normalizedEmail = normalizeEmail(email);
        String hash = passwordEncoder.encode(password);
        UserCredential user = UserCredential.newUser(normalizedEmail, hash, role);
        userRepository.save(user);

        eventPublisher.publishUserRegistered(normalizedEmail, role.name());
    }

    public String login(String email, String password) {
        Optional<UserCredential> optUser = userRepository.findByEmail(normalizeEmail(email));

        // Siempre se ejecuta BCrypt, exista o no el usuario.
        String hash = optUser.map(UserCredential::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(password, hash);

        if (optUser.isEmpty() || !passwordMatches) {
            throw new SecurityException(INVALID_CREDENTIALS);
        }

        return jwtManager.generateToken(optUser.get());
    }

    public AuthenticatedUser verify(String token) {
        return jwtManager.validate(token);
    }

    /** "  Ana@Example.com " y "ana@example.com" son la misma cuenta. */
    static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
