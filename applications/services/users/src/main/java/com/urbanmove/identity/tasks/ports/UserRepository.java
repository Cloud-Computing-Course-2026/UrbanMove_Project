package com.urbanmove.identity.tasks.ports;

import com.urbanmove.identity.model.UserAlreadyExistsException;
import com.urbanmove.identity.model.UserCredential;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository {
    /** @throws UserAlreadyExistsException si el email ya está registrado */
    void save(UserCredential user);
    Optional<UserCredential> findByEmail(String email);
    Optional<UserCredential> findById(UUID id);
}
