package com.urbanmove.reservations.application;

import java.util.function.Supplier;

/** Puerto de unidad de trabajo: lo que se ejecuta dentro se confirma entero o se deshace entero. */
public interface UnitOfWork {
    <T> T call(Supplier<T> work);
}
