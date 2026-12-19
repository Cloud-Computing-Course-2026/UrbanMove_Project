package com.urbanmove.identity.tasks;

import com.urbanmove.identity.tasks.ports.AccessTokens;
import com.urbanmove.identity.tasks.ports.UserRepository;
import com.urbanmove.identity.tasks.ports.EventPublisher;
import com.urbanmove.identity.model.AuthenticatedUser;
import com.urbanmove.identity.model.AuthenticationFailedException;
import com.urbanmove.identity.model.ForbiddenException;
import com.urbanmove.identity.model.InvalidRequestException;
import com.urbanmove.identity.model.UserAlreadyExistsException;
import com.urbanmove.identity.model.UserCredential;
import com.urbanmove.identity.model.Role;
import com.urbanmove.identity.model.Session;
import com.urbanmove.identity.observability.IdentityMetrics;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Locale;
import java.util.Optional;

@Service
public class IdentityTask {
    /** Mismo mensaje exista o no el email: así el login no revela qué cuentas existen. */
    public static final String INVALID_CREDENTIALS = "Credenciales inválidas";
    public static final String INVALID_TOKEN = "Token manipulado o expirado";
    /** BCrypt solo tiene en cuenta los primeros 72 bytes (y Spring Security rechaza contraseñas más largas). */
    static final int BCRYPT_MAX_BYTES = 72;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AccessTokens accessTokens;
    private final SessionTask sessionTask;
    private final EventPublisher eventPublisher;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final IdentityMetrics metrics;
    /** Hash con el que se compara cuando el email no existe, para que ambos casos tarden lo mismo (BCrypt es lento a propósito). */
    private final String dummyHash;

    public IdentityTask(UserRepository userRepository, PasswordEncoder passwordEncoder, AccessTokens accessTokens,
                        SessionTask sessionTask,
                        EventPublisher eventPublisher, TransactionTemplate transactions, Clock clock,
                        IdentityMetrics metrics) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.accessTokens = accessTokens;
        this.sessionTask = sessionTask;
        this.eventPublisher = eventPublisher;
        this.transactions = transactions;
        this.clock = clock;
        this.metrics = metrics;
        this.dummyHash = passwordEncoder.encode("urbanmove-timing-equalizer");
    }

    /** Registro público: el rol no lo elige el cliente, siempre es USER. */
    public UserCredential register(String email, String password) {
        return save(email, password, Role.USER);
    }

    /** Alta con rol explícito. Solo debe invocarse desde operaciones de administrador. */
    public UserCredential createUser(String email, String password, String requestedRole) {
        Role role;
        try {
            role = Role.valueOf(requestedRole);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new InvalidRequestException("El rol no existe. Los roles permitidos son: USER, MAINTENANCE, ADMIN");
        }
        return save(email, password, role);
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
     * Usuario y evento UserRegistered se guardan en UNA transacción (outbox): o los dos o ninguno.
     * Si el INSERT del usuario falla (duplicado), no queda ningún evento huérfano.
     * @throws UserAlreadyExistsException si el email ya está registrado (la API responde 409)
     */
    private UserCredential save(String email, String password, Role role) {
        if (exceedsBcryptLimit(password)) {
            throw new InvalidRequestException("La contraseña no puede superar " + BCRYPT_MAX_BYTES + " bytes");
        }
        String normalizedEmail = normalizeEmail(email);
        String hash = passwordEncoder.encode(password); // BCrypt fuera de la transacción: es lento y no toca la BD
        UserCredential user = UserCredential.newUser(normalizedEmail, hash, role);

        try {
            transactions.executeWithoutResult(status -> {
                userRepository.save(user);
                eventPublisher.publishUserRegistered(user.getId(), role, clock.instant());
            });
        } catch (UserAlreadyExistsException e) {
            metrics.registration("duplicate");
            throw e;
        }
        metrics.registration("created");
        return user;
    }

    /** Comprueba las credenciales y abre una sesión (access token + refresh token). */
    public Session login(String email, String password) {
        if (exceedsBcryptLimit(password)) {
            // Ninguna contraseña guardada puede ser así de larga: son credenciales inválidas, no un error interno.
            metrics.login("failure");
            throw new AuthenticationFailedException(INVALID_CREDENTIALS);
        }
        Optional<UserCredential> optUser = userRepository.findByEmail(normalizeEmail(email));

        // Siempre se ejecuta BCrypt, exista o no el usuario.
        String hash = optUser.map(UserCredential::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(password, hash);

        if (optUser.isEmpty() || !passwordMatches) {
            metrics.login("failure");
            throw new AuthenticationFailedException(INVALID_CREDENTIALS);
        }

        metrics.login("success");
        return sessionTask.start(optUser.get());
    }

    /** @throws AuthenticationFailedException si el token está manipulado, caducado o mal formado (401) */
    public AuthenticatedUser verify(String token) {
        try {
            return accessTokens.validate(token);
        } catch (RuntimeException e) {
            // JwtException (firma, caducidad, formato) o IllegalArgumentException (sub no UUID, rol desconocido).
            throw new AuthenticationFailedException(INVALID_TOKEN);
        }
    }

    /** @throws ForbiddenException si el usuario del token no tiene el rol exigido (403) */
    public AuthenticatedUser requireRole(String token, Role role) {
        AuthenticatedUser user = verify(token);
        if (user.role() != role) {
            throw new ForbiddenException("Operación reservada al rol " + role);
        }
        return user;
    }

    /** "  Ana@Example.com " y "ana@example.com" son la misma cuenta. */
    static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean exceedsBcryptLimit(String password) {
        return password != null && password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES;
    }
}
