package com.urbanmove.identity.io;

public interface EventPublisher {
    void publishUserRegistered(String email, String role);
}