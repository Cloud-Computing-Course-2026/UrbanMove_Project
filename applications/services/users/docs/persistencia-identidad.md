# Persistencia de Identidad

Nota de implementación revisada el 14 de diciembre de 2026. Las decisiones de referencia se consultan en [ADR-02](../../../../docs/adr/ADR-02-persistencia-poliglota-y-arquitectura-de-datos-portable.md), [ADR-08](../../../../docs/adr/ADR-08-consistencia-y-transacciones-distribuidas.md), [ADR-10](../../../../docs/adr/ADR-10-autenticacion-y-autorizacion-federadas.md) y [ADR-17](../../../../docs/adr/ADR-17-propiedad-y-aislamiento-de-datos.md). ADR-02 y ADR-17 están aceptados. ADR-08 y ADR-10 siguen propuestos.

## Implementación actual

Identidad usa PostgreSQL urbanmove_users en Compose y H2 en modo PostgreSQL para desarrollo local. Flyway aplica las migraciones. JdbcUserRepository implementa UserRepository mediante JdbcTemplate. El modelo conserva identificadores UUID, email, hash BCrypt y roles USER, MAINTENANCE y ADMIN.

La restricción UNIQUE(email) arbitra altas concurrentes y la API traduce el conflicto a HTTP 409. Las sesiones guardan hashes de refresh tokens y permiten rotación y revocación. El [README del servicio](../README.md) describe sus contratos y variables.

El alta y UserRegistered se escriben en la misma transacción mediante outbox. OutboxPublisher envía los eventos a RabbitMQ a través de EventTransport y registra el resultado. Una caída tras el envío puede producir reentrega, por lo que los consumidores deben deduplicar por eventId.

## Consideraciones de evolución

El acceso SQL se concentra en repositorios para permitir adaptar la persistencia. Cambiar de motor exige preservar unicidad de email, transacciones y semántica de consulta. La propuesta de persistencia políglota del ADR-02 permite evaluar cada carga.

La autenticación actual usa JWT propios. Adoptar la federación del ADR-10 requiere migrar cuentas y conservar los identificadores internos y roles. La correspondencia entre credenciales locales y proveedor federado debe acordarse antes de integrar OIDC.

## Verificación

PersistenceTest incluye concurrencia de altas. Las pruebas de outbox verifican registro y recuperación de publicación. La guía del servicio permite ejecutar H2, PostgreSQL y transporte RabbitMQ condicionado por variables. Esta revisión documental inspecciona el código y requiere resultados de ejecución para acreditar cada entorno.
