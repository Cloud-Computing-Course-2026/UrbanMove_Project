package com.urbanmove.identity.model;

/** Servicio ya autenticado: su id (claim sub) y la cuenta que fija sus permisos. */
public record ServiceClient(String clientId, ServiceAccount account) {}
