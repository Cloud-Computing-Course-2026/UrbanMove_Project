package com.urbanmove.history.infrastructure.events;

import com.urbanmove.history.domain.UserHistoryEntry;

/** Un evento ya traducido: su tipo, la entrada que se guardará y el correlationId, que solo sirve para los registros. */
record ReadEvent(String type, UserHistoryEntry entry, String correlationId) {
}
