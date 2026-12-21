# Lambda: Detección de Mantenimiento (`maintenance_detection`)

Función prevista en la planificación del proyecto. Su alcance funcional requiere implementación y aceptación.
- **Disparador**: Consumo de eventos `VehicleBatteryLow`, incidencias críticas o umbral de usos acumulados.
- **Responsabilidad**: Generar de forma idempotente una orden de mantenimiento hacia `maintenance` para la retirada y recarga/reparación del vehículo.

## Estado y portabilidad

Handler esqueleto. La creación real de órdenes requiere implementación. El [ADR-19](../../../docs/adr/ADR-19-independencia-del-proveedor-cloud.md) exige concentrar Boto3 y los disparadores en adaptadores sustituibles. Consultar [funciones](../../../docs/funciones.md) y [despliegue](../../../docs/despliegue.md) para contratos, variables y diferencias de configuración.

El [modelo híbrido del ADR-06](../../../docs/adr/ADR-06-infraestructura-como-codigo-modular.md#ejecución-híbrida-de-servicios-y-funciones) prevé que una cola propia de RabbitMQ alimente un consumidor local o AWS Lambda mediante Amazon MQ. Faltan la publicación de alertas, el adaptador de entrada y la creación idempotente de órdenes en Mantenimiento.
