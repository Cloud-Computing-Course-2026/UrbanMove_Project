package com.urbanmove.geolocation.infrastructure.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Permiso que debe llevar el token de la persona. Lo comprueba PersonAccess antes de leer la petición. */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@interface RequiresPermission {
    String value();
}
