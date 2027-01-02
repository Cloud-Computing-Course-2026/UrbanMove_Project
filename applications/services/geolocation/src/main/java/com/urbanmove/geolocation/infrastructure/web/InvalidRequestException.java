package com.urbanmove.geolocation.infrastructure.web;

/** La petición no cumple el contrato (400). */
class InvalidRequestException extends RuntimeException {
    InvalidRequestException(String message) {
        super(message);
    }
}
