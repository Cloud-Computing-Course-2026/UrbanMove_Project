package com.urbanmove.identity.io;

import com.urbanmove.identity.model.UserAlreadyExistsException;
import com.urbanmove.identity.model.UserCredential;

import java.util.Optional;

public interface UserRepository {
    /** @throws UserAlreadyExistsException si el email ya está registrado */
    void save(UserCredential user);
    Optional<UserCredential> findByEmail(String email);
}
