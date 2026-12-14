# Procesamiento asíncrono y funciones

Las funciones Python actuales usan handlers compatibles con Lambda. ADR-19 exige aislar SDK y disparadores mediante adaptadores para reutilizar la lógica con otros proveedores. ADR-08 y ADR-09 proponen recuperación persistente e idempotencia. Véase el [registro](adr/README.md).

| Función | Estado observado | Trabajo para el objetivo |
| --- | --- | --- |
| reservation_expiry | Invoca un endpoint HTTP interno | Implementar ruta en Reservas, configurar URL/credencial y transición idempotente |
| lake_ingestion | Valida Records/body, conserva raw/trusted y devuelve fallos parciales | Conectar ReportBatchItemFailures al desplegar el disparador SQS |
| data_marts | Reconstruye y activa tres snapshots deduplicados en PostgreSQL | Completar indicadores avanzados |
| maintenance_detection | Devuelve una respuesta de evaluación | Interpretar telemetría y generar una orden idempotente |
| relocation_proposal | Devuelve una respuesta de evaluación | Consultar demanda y proponer órdenes con reglas ratificadas |

EventBridge y Lambda son opciones iniciales de ejecución. Otro planificador o consumidor debe poder invocar los mismos casos de uso. La programación cada minuto requiere despliegue y verificación.

Configurar buckets y endpoints según la [guía de despliegue](despliegue.md). La normalización acepta type, eventType y event_type y preserva source/eventId. analytics-worker incluye los módulos compartidos de data_marts.
