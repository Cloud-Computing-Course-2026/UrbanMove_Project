# Excepciones registradas de la ADR-16 en Usuarios

`UsersArchitectureTest` aplica a Usuarios las mismas reglas que Flota. En Identidad y Perfiles, `model` es el dominio y
`tasks` la aplicación. `application` (HTTP), `io`, `viewmodel` y `observability` son adaptadores.

| Regla | Estado |
| --- | --- |
| El dominio solo usa `java.lang`, `java.util` y `java.time` | Se cumple, sin excepciones |
| La aplicación solo usa sus puertos, el dominio y el JDK básico | Quedan 5 infracciones heredadas, congeladas |
| Los paquetes no forman ciclos | Se cumple, sin excepciones |
| Una dependencia de JDBC en el dominio hace fallar la regla | Prueba negativa, como en Flota |

Las infracciones heredadas se guardan con `FreezingArchRule` de ArchUnit en `src/test/resources/archunit_store`. Una
infracción nueva hace fallar el test, y las que se corrigen desaparecen del almacén. Mientras quede alguna, la migración
de Usuarios a la ADR-16 no está completa.

Los repositorios, `EventPublisher`, JWT, BCrypt, el hash de los refresh tokens, las transacciones y las métricas ya
están detrás de puertos en `tasks/ports`, con sus adaptadores en `io` y `observability`.

| Excepción | Alcance | Responsable | Condición de retirada |
| --- | --- | --- | --- |
| Los casos de uso se registran en Spring con `@Service` | `IdentityTask`, `SessionTask`, `ProfileTask`, `UserRegisteredHandler` | Alba | Crear los casos de uso en una clase de configuración del arranque |
| La duración del refresh token llega con `@Value` | `SessionTask` | Alba | Pasar la duración desde la configuración del arranque |
