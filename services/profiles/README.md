# [US-02] Microservicio de Perfiles de Usuario (`profiles`)

- **Puerto de desarrollo**: 8101
- **Base de datos**: `urbanmove_profiles` (PostgreSQL, creada por `infra/init.sql`; `docs/propiedad-datos.md` la llama `profiles_db`)
- **Responsabilidad**: Gestión de datos de contacto del usuario (nombre, correo, teléfono, preferencias de transporte, bajas lógicas).
- **Restricción explícita**: No emite tokens ni valida sesiones; consume el identificador de usuario validado previamente por `identity`.

## Estado
En construcción (rama `feature/us-02-profiles-microservice`, issue #9). Mismo stack y estilo que `services/identity`:
Java 17, Spring Boot 3.5.16, errores ProblemDetail con `correlationId`, cabecera `X-Correlation-ID`,
Actuator (`/actuator/health`, `/actuator/prometheus`) y logs JSON.

## Ejecutar y probar
```bash
./mvnw verify            # Checkstyle + tests
./mvnw spring-boot:run   # API en http://localhost:8101
```
