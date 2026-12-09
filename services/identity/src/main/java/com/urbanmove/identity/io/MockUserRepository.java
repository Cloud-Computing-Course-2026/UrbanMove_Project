package com.urbanmove.identity.io;

import com.urbanmove.identity.model.UserCredential;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Repository
public class MockUserRepository implements UserRepository {

    // Simula la tabla de DynamoDB usando la memoria RAM
    private final Map<String, UserCredential> database = new HashMap<>();

    @Override
    public void save(UserCredential user) {
        database.put(user.getEmail(), user);
        System.out.println("Mock DB: Usuario guardado -> " + user.getEmail());
    }

    @Override
    public Optional<UserCredential> findByEmail(String email) {
        System.out.println("Mock DB: Buscando usuario -> " + email);
        return Optional.ofNullable(database.get(email));
    }
}