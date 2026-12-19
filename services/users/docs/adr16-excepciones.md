# Excepciones registradas de la ADR-16 en Usuarios

`UsersArchitectureTest` aplica a Usuarios las mismas reglas que Flota. En Identidad y Perfiles, `model` es el dominio y
`tasks` la aplicación. `application` (HTTP), `io`, `viewmodel` y `observability` son adaptadores.

| Regla | Estado |
| --- | --- |
| El dominio solo usa `java.lang`, `java.util` y `java.time` | Se cumple, sin excepciones |
| La aplicación solo usa sus puertos, el dominio y el JDK básico | Infracciones heredadas congeladas |
| Los paquetes no forman ciclos | Infracciones heredadas congeladas |
| Una dependencia de JDBC en el dominio hace fallar la regla | Prueba negativa, como en Flota |

Las infracciones heredadas se guardan con `FreezingArchRule` de ArchUnit en `src/test/resources/archunit_store`. Una
infracción nueva hace fallar el test, y las que se corrigen desaparecen del almacén. Mientras quede alguna, la migración
de Usuarios a la ADR-16 no está completa.

| Excepción | Alcance | Responsable | Condición de retirada |
| --- | --- | --- | --- |
| La aplicación usa las interfaces de repositorio y `EventPublisher` del paquete `io` | `IdentityTask`, `SessionTask`, `ProfileTask`, `UserRegisteredHandler` | Alba | Las interfaces pasan a ser puertos de la aplicación |
| La aplicación firma y verifica JWT con jjwt y `javax.crypto` | `JwtManager`, `JwtVerifier` | Alba | JWT queda detrás de un puerto con su adaptador |
| La aplicación cifra contraseñas con BCrypt de Spring Security | `IdentityTask` | Alba | BCrypt queda detrás de un puerto con su adaptador |
| La aplicación usa `TransactionTemplate` de Spring | `IdentityTask`, `SessionTask`, `UserRegisteredHandler` | Alba | La transacción queda detrás de un puerto de unidad de trabajo |
| La aplicación usa las métricas de `observability` | `IdentityTask`, `SessionTask` | Alba | Las métricas quedan detrás de un puerto |
| La aplicación usa `java.security` y `java.nio.charset` para el hash de los refresh tokens | `SessionTask`, `IdentityTask` | Alba | El hash queda detrás de un puerto |
| Ciclo `io` ↔ `tasks` en Perfiles: el consumidor de eventos llama al caso de uso y este usa los repositorios de `io` | Perfiles | Alba | Desaparece al mover los repositorios a puertos de la aplicación |
