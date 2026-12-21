package com.urbanmove.profiles.tasks.ports;

import java.util.function.Supplier;

/**
 * Puerto de unidad de trabajo (ADR-16): lo que se ejecuta dentro se confirma entero o no se confirma.
 * Si el trabajo lanza una excepción, se deshace todo.
 */
public interface UnitOfWork {
    <T> T call(Supplier<T> work);

    void run(Runnable work);
}
