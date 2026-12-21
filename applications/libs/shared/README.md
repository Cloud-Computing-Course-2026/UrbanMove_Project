# Módulo Compartido (`shared`)

Componentes compartidos previstos para los microservicios Java. ADR-13 exige contratos abiertos y versionados. La unificación debe preservar compatibilidad con los formatos de cada productor. Consultar [eventos](../../../docs/eventos.md).

Responsabilidades previstas

- Formato previo propuesto de eventos de dominio (`event_id`, `timestamp`, `source`, `event_type`, `schema_version`, `correlation_id`).
- Propagación de correlación. Identidad y Viajes usan X-Correlation-ID en HTTP y correlationId en sus mensajes. El mapeo de cada transporte debe respetar el contrato.
- Clases base de excepciones de dominio y respuestas ProblemDetail/JSON estándar.
- **Nota**: No es un microservicio autónomo ni almacena datos operacionales.
