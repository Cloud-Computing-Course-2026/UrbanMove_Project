-- El historial pasa al servicio Historial (ADR-22). Esta tabla se creó en la V4 y ningún código la usó nunca.
-- La V4 no se edita: Flyway guarda su checksum y ya está aplicada.
DROP TABLE IF EXISTS user_history_events;
