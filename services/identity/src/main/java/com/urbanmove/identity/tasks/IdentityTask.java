package com.urbanmove.identity.tasks;

import com.urbanmove.identity.io.UserRepository;
import com.urbanmove.identity.io.EventPublisher;
import com.urbanmove.identity.model.UserCredential;
import com.urbanmove.identity.model.Role;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import java.util.Optional;

@Service
public class IdentityTask {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtManager jwtManager;
    private final EventPublisher eventPublisher;

    public IdentityTask(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtManager jwtManager, EventPublisher eventPublisher) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtManager = jwtManager;
        this.eventPublisher = eventPublisher;
    }

    public void register(String email, String password, String roleStr) {
        if (userRepository.findByEmail(email).isPresent()) {
            throw new IllegalArgumentException("El usuario ya existe");
        }

        Role role;
        try {
            role = Role.valueOf(roleStr);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("El rol no existe. Los roles permitidos son: USER, MAINTENANCE, ADMIN");
        }

        String hash = passwordEncoder.encode(password);
        UserCredential user = new UserCredential(email, hash, role);
        userRepository.save(user);

        eventPublisher.publishUserRegistered(email, role.name());
    }

    public String login(String email, String password) {
        Optional<UserCredential> optUser = userRepository.findByEmail(email);

        if (optUser.isEmpty()) {
            throw new SecurityException("El usuario no existe");
        }

        if (!passwordEncoder.matches(password, optUser.get().getPasswordHash())) {
            throw new SecurityException("La contraseña es incorrecta");
        }

        return jwtManager.generateToken(optUser.get());
    }

    public String verify(String token) {
        return jwtManager.validateTokenAndGetEmail(token);
    }
}