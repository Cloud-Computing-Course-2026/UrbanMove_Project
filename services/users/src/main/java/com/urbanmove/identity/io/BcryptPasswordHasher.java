package com.urbanmove.identity.io;

import com.urbanmove.identity.tasks.ports.PasswordHasher;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Adaptador de PasswordHasher con BCrypt (Spring Security Crypto). */
@Component
public class BcryptPasswordHasher implements PasswordHasher {
    /** BCrypt solo tiene en cuenta los primeros 72 bytes (y Spring Security rechaza contraseñas más largas). */
    static final int BCRYPT_MAX_BYTES = 72;

    private final PasswordEncoder passwordEncoder;

    public BcryptPasswordHasher(PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public String hash(String password) {
        return passwordEncoder.encode(password);
    }

    @Override
    public boolean matches(String password, String hash) {
        return passwordEncoder.matches(password, hash);
    }

    @Override
    public int maxPasswordBytes() {
        return BCRYPT_MAX_BYTES;
    }

    @Override
    public boolean exceedsMaxLength(String password) {
        return password != null && password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES;
    }
}
