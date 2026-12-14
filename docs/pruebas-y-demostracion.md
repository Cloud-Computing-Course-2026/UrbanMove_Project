# Pruebas y demostración

Escenarios de aceptación y verificación derivados del [registro ADR](adr/README.md). Cada ejecución debe indicar revisión, entorno, datos, resultado y evidencia. ADR-01/02/17 fijan dominios, persistencia y marts; los escenarios verifican su implementación. Los demás criterios propuestos conservan el estado indicado en el registro.

| Escenario | Comprobación | ADR |
| --- | --- | --- |
| Usuario y movilidad | Autenticación, reserva exclusiva, viaje, historial y compensaciones | 08, 10, 14 |
| Monedero | Retener, liberar y liquidar una sola vez, incluso con reintentos | 08, 15 |
| Coste del viaje | Conservar tarifa al inicio y calcular con precisión decimal | 20 |
| Mantenimiento e IoT | Cambiar simulador por dispositivo compatible y completar intervención | 11, 14 |
| Analítica | Reprocesar eventos, deduplicar y obtener indicadores reproducibles | 02, 13 |
| Mensajería | Caída del broker, recuperación de outbox, duplicados y cola por consumidor | 03, 08, 09 |
| Portabilidad | Mismos casos en local y AWS con las mismas reglas de negocio | 01, 16, 19 |
| Identidad y seguridad | Dos proveedores OIDC y acceso limitado por servicio | 04, 10, 17 |
| Observabilidad | Misma traza en dos destinos y correlación de mensajes | 05 |
| Recuperación | Restaurar datos y medir RTO/RPO frente a 4 h / 1 h propuestos | 12 |
| Contratos y CI | Detectar cambios incompatibles y promover la misma imagen validada | 07, 13 |
| Descubrimiento | Reemplazar instancia sin modificar consumidores | 18 |

Identidad y Viajes tienen pruebas y workflows propios. Consultar sus README para ejecutarlos. Sus pruebas locales acreditan el alcance que efectivamente ejercitan. Reservas requiere completar lógica para probar sus invariantes. La demo de Viajes simula movilidad local y debe completarse con pruebas de integración remota.

## Entornos de referencia para validar portabilidad

Esta composición es una propuesta de validación. El entorno Compose actual se describe en la [guía de despliegue](despliegue.md).

Entornos de referencia:

- **Local:** Docker Compose, PostgreSQL, RabbitMQ, MinIO, Keycloak, Mosquitto, OpenTelemetry, Prometheus y Grafana.
- **AWS:** ECS Fargate, RDS PostgreSQL, EventBridge + SQS, S3, Cognito, AWS IoT Core, OpenTelemetry, CloudWatch y X-Ray.

Ambos deben ejecutar el mismo código de negocio, con contratos y pruebas de aceptación equivalentes.

## Comprobaciones de portabilidad

Registrar evidencia antes de marcar una comprobación como superada.

- [ ] El dominio no importa SDK AWS.
- [ ] La aplicación no depende de adaptadores concretos.
- [ ] Las imágenes OCI funcionan en diferentes entornos.
- [ ] Los servicios se descubren por nombres lógicos.
- [ ] Las APIs y los eventos tienen contratos abiertos.
- [ ] Las bases de datos pueden exportarse y restaurarse.
- [ ] El Data Lake utiliza formatos abiertos.
- [ ] La autenticación funciona con dos proveedores OIDC.
- [ ] La mensajería es sustituible mediante adaptadores.
- [ ] La observabilidad utiliza OpenTelemetry.
- [ ] Terraform reproduce la infraestructura.
- [ ] Las pruebas de aceptación funcionan en local y AWS.
- [ ] Los microservicios se despliegan independientemente.
- [ ] ArchUnit valida las reglas de dependencia.

## Verificación de la reorganización del 14 de diciembre de 2026

- El reactor de los 13 módulos compila y supera verify con JDK 21. Los 69 ficheros Java y migraciones originales de Identidad/Viajes conservan su contenido.
- Usuarios ejecuta 36 pruebas, con una condicional de RabbitMQ omitida. Alquileres ejecuta 14, con una condicional omitida. Telemetría supera dos pruebas de reintento y conflicto.
- La canalización Python supera ocho pruebas de precisión monetaria, deduplicación, normalización, inmutabilidad, conflictos y fallos parciales.
- Un entorno Docker aislado arranca los 13 dominios y valida registro/login, ciclo de viaje idempotente, persistencia MongoDB y eventos reales hacia RabbitMQ/S3 y los tres marts PostgreSQL.
- La reentrega conserva los agregados y los tres marts comparten generación activa. Las 12 bases PostgreSQL y la denegación de acceso entre roles se comprueban en ejecución.
- Un PostgreSQL desechable verifica que la clonación conserva filas y bases fuente, permite repetir el script y mantiene el aislamiento.

Estas ejecuciones corresponden a datos de prueba. Los volúmenes de la demo existente conservan sus datos y requieren aplicar el procedimiento documentado para migrar una instalación anterior al entorno común.

Durante la integración se corrigieron los scripts Linux con finales LF, la inclusión de scripts de bootstrap en imágenes para soportar Google Drive, los pools JDBC compartiendo PostgreSQL y el esquema fijo del historial Flyway de Analítica tras reiniciar.

La imagen de producción de Analítica se construyó desde POM y fuentes, sin usar target del host. En el consumidor real, un evento con importe inválido se envió a la DLQ y el siguiente evento válido actualizó el mart.
