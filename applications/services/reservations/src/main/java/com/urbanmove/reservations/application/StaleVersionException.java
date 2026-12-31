package com.urbanmove.reservations.application;

/** Otro proceso ha cambiado la fila entre la lectura y la escritura. Deshace la unidad de trabajo. */
public class StaleVersionException extends RuntimeException {
}
