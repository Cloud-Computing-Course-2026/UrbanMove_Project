package com.urbanmove.geolocation.infrastructure.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Quién puede llamar y con qué permiso. Lo comprueba CallerAccess antes de leer la petición. */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@interface RequiresPermission {
    String value();

    /** Único servicio que puede llamar. Vacío: solo personas. */
    String service() default "";
}
