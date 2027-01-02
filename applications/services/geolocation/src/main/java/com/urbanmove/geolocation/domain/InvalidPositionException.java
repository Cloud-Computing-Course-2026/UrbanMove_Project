package com.urbanmove.geolocation.domain;

/** La posición no puede ser cierta. Repetirla daría siempre el mismo error. */
public class InvalidPositionException extends RuntimeException {
    public InvalidPositionException(String message) {
        super(message);
    }
}
