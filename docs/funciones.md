# Procesamiento asíncrono y funciones

Las funciones Python actuales usan handlers compatibles con Lambda. ADR-19 exige aislar SDK y disparadores mediante adaptadores para reutilizar la lógica con otros proveedores. ADR-08 y ADR-09 proponen recuperación persistente e idempotencia. Véase el [registro](adr/README.md).

| Función | Estado observado | Trabajo para el objetivo |
| --- | --- | --- |
| reservation_expiry | Invoca la [operación de caducidad](../applications/services/reservations/README.md#caducidad) de Reservas, implementada e idempotente. El CI de Reservas ejecuta el handler contra el servicio | Programar su ejecución, configurar URL/credencial en el despliegue y propagar los fallos |
| lake_ingestion | Consumidor RabbitMQ operativo; handler compatible con Lambda/SQS que valida Records/body y devuelve fallos parciales | Verificar el consumidor con Amazon MQ; ReportBatchItemFailures solo al seleccionar y desplegar el adaptador SQS alternativo |
| data_marts | Reconstruye y activa tres snapshots deduplicados en PostgreSQL | Completar indicadores avanzados |
| maintenance_detection | Devuelve una respuesta de evaluación | Interpretar telemetría y generar una orden idempotente |
| relocation_proposal | Devuelve una respuesta de evaluación | Consultar demanda y proponer órdenes con reglas ratificadas |

El [modelo híbrido del ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#ejecución-híbrida-de-servicios-y-funciones) mantiene el consumidor continuo de Analítica en Docker y ECS Fargate. Para las tres funciones puntuales, Docker ejecutará las mismas imágenes que AWS Lambda mediante adaptadores locales. El planificador activará la expiración y la recolocación. Mantenimiento recibirá alertas de una cola dedicada. Los disparadores, los contratos pendientes y la recuperación ante fallos se verificarán según la [guía de pruebas](pruebas-y-demostracion.md#pruebas-del-modelo-híbrido).

Configurar buckets y endpoints según la [guía de despliegue](despliegue.md). La normalización acepta type, eventType y event_type y preserva source/eventId. analytics-worker incluye los módulos compartidos de data_marts.
