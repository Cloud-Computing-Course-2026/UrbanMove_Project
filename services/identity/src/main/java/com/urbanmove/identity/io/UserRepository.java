package com.urbanmove.identity.io;

import com.urbanmove.identity.model.UserCredential;

import java.util.Optional;

public interface UserRepository {
    void save(UserCredential user);
    Optional<UserCredential> findByEmail(String email);
}
