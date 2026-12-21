package com.urbanmove.history.application;

import java.util.UUID;

/**
 * Caso de uso: consultar el historial propio, paginado. Recibe el usuario ya autenticado por el adaptador HTTP,
 * así que solo puede pedir sus propias entradas: no hay ningún parámetro para pedir las de otro.
 */
public class GetUserHistory {
    public static final int MAX_PAGE_SIZE = 100;

    private final UserHistoryRepository entries;

    public GetUserHistory(UserHistoryRepository entries) {
        this.entries = entries;
    }

    /** @throws InvalidPageRequestException si la página es negativa o el tamaño no está entre 1 y 100 */
    public UserHistoryPage forUser(UUID userId, int page, int size) {
        if (page < 0) {
            throw new InvalidPageRequestException("page no puede ser negativa");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidPageRequestException("size debe estar entre 1 y " + MAX_PAGE_SIZE);
        }
        int offset = Math.multiplyExact(page, size);
        return new UserHistoryPage(entries.findByUser(userId, offset, size), page, size, entries.countByUser(userId));
    }
}
