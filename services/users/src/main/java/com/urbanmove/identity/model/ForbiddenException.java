package com.urbanmove.identity.model;

/** Sabemos quién es, pero su rol no le permite la operación. La API responde 403. */
public class ForbiddenException extends RuntimeException {
    public ForbiddenException(String message) {
        super(message);
    }
}
