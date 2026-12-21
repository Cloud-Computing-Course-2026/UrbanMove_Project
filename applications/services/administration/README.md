# Dominio administration

Módulo Maven Java 17 agregado al reactor de 13 dominios. Tiene aplicación Spring Boot, salud Actuator, conexión privada PostgreSQL y migración Flyway en src/main/resources/db/migration.

Se activa en Compose mediante el perfil domains. La aplicación aplica su esquema al iniciar. Las operaciones REST de negocio y la coordinación distribuida requieren implementación adicional.

Consultar [propiedad de datos](../../../docs/propiedad-datos.md), [despliegue](../../../docs/despliegue.md) y el [registro ADR](../../../docs/adr/README.md).
