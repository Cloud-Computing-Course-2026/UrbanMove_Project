package com.urbanmove.reservations.application;

/** El evento no consta como publicado. Hay que volver a enviarlo, aunque pueda llegar dos veces. */
public class EventNotPublishedException extends RuntimeException {
    public EventNotPublishedException(String reason) {
        super(reason);
    }

    public EventNotPublishedException(String reason, Throwable cause) {
        super(reason, cause);
    }
}
