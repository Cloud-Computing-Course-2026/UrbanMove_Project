package com.urbanmove.reservations.infrastructure.web;

import java.util.UUID;

/** Usuario del token. Como primer parámetro de un método, el 401 llega antes que cualquier otro error. */
record AuthenticatedUser(UUID id) {
}
