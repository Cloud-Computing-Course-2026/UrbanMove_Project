# ADR (borrador): Persistencia del servicio de Identidad

- Estado: Propuesto (implementado en `services/identity`; número de ADR pendiente de la numeración común del equipo)
- Fecha: 2026-12-09
- Alcance: almacenamiento de credenciales de `services/identity`

## Contexto

Identidad guarda las credenciales de los usuarios: id (UUID), email, hash BCrypt de la contraseña y rol
(USER, MAINTENANCE, ADMIN). El prototipo usaba un repositorio en memoria (se perdía todo al reiniciar) y tenía
preparado un repositorio DynamoDB sin activar, más un script `identity.py` que creaba la tabla.

Requisitos que condicionan la decisión:

- **Email único**, también con altas simultáneas: dos peticiones a la vez con el mismo email deben dar una cuenta y un 409.
- El usuario se identifica por `userId` (UUID, `sub` del JWT), pero el login busca por **email**.
- Base de datos propia por servicio, como el resto del equipo (`infra/init.sql` crea `urbanmove_identity` en PostgreSQL).
- Próximo paso: publicar `UserRegistered` con outbox transaccional (como `services/rides`), lo que exige escribir
  el usuario y el evento **en la misma transacción**.

## Alternativas

1. **PostgreSQL `urbanmove_identity` + Flyway, acceso con `JdbcTemplate`** (elegida).
2. **PostgreSQL + JPA/Hibernate** (como `services/rides`).
3. **Amazon DynamoDB** (tabla con clave de partición; vista en la Práctica 6). **Descartada.**

## Decisión

PostgreSQL `urbanmove_identity` con migraciones Flyway (`db/migration/V1__users_auth.sql`), tabla `users_auth`
(nombre de `docs/propiedad-datos.md`) con `id UUID PRIMARY KEY`, `UNIQUE (email)` y `CHECK` de roles.
El acceso usa `JdbcTemplate` con SQL explícito detrás de la interfaz `UserRepository`, de modo que la lógica
(`IdentityTask`) no depende de la base de datos. La violación de `UNIQUE(email)` se traduce a
`UserAlreadyExistsException` y la API responde 409. H2 en modo PostgreSQL para el IDE y los tests;
los mismos tests pasan contra PostgreSQL 16 real con `TEST_DB_URL`.

### Por qué no DynamoDB

- **Unicidad**: en DynamoDB la única unicidad garantizada es la de la clave primaria (P6, apartado 2.2: dos
  elementos con el mismo `product_id` conviven porque la clave es `product_name`). Si la clave es `userId`, el email
  no queda protegido; un índice secundario global (P6, apartado 6) **no** impone unicidad. Habría que escribir un segundo
  elemento "email → userId" con `TransactWriteItems` y condiciones, más complejo que un `UNIQUE` en SQL.
- **Clave elegida en el prototipo**: usaba `email` como clave de partición (`attribute_not_exists(email)`). Eso sí
  da unicidad, pero cambiar el email obligaría a borrar y recrear el elemento, y en P6 (apartado 1.2) se recuerda que
  cambiar la clave primaria requiere crear otra tabla y migrar los datos.
- **Sobrescrituras silenciosas**: `PutItem` sin condición sobrescribe el elemento existente (P6, apartado 2.3);
  cualquier escritura que olvide la condición pisa una cuenta.
- **Outbox**: el patrón outbox de `services/rides` (ADR-0004 de su rama) se apoya en una transacción relacional
  usuario + evento. En DynamoDB requeriría transacciones de varios elementos o DynamoDB Streams, otra arquitectura.
- **Coherencia del equipo**: todos los servicios usan PostgreSQL por servicio, `docker compose` local y
  LocalStack solo con `s3,sqs`. DynamoDB añadiría otro motor, otro emulador y otro script de infraestructura
  (`identity.py` creaba recursos a mano, contra la regla de usar Terraform).

### Por qué JdbcTemplate y no JPA

Una sola tabla con dos consultas (`INSERT` y `SELECT ... WHERE email = ?`): el SQL explícito se lee y se defiende
línea a línea, permite mantener `UserCredential` inmutable (campos `final`, sin constructor vacío ni anotaciones de
JPA) y el outbox de la mejora siguiente también usa `JdbcTemplate` (como en `services/rides`). Si el modelo crece,
migrar a JPA solo afecta a la implementación de `UserRepository`.

## Consecuencias

- (+) Email único garantizado por la BD, incluso con altas concurrentes (probado con 8 hilos en `PersistenceTest`).
- (+) Esquema versionado y reproducible; mismo motor y patrón que el resto de servicios.
- (+) Base para el outbox transaccional de `UserRegistered`.
- (−) Escala vertical o con réplicas de lectura, no de forma elástica como DynamoDB. Para Identidad (escrituras
  solo en registro y lecturas por email indexadas) no es el cuello de botella previsto.
- (−) H2 no es PostgreSQL: los tests deben ejecutarse también contra PostgreSQL real (`TEST_DB_URL`) en CI.

## Revisar si

- El volumen de logins exigiera escalar lecturas más allá de réplicas de PostgreSQL.
- El equipo migrara el bus a SNS/SQS y se planteara un despliegue 100 % serverless (entonces DynamoDB + Streams
  volvería a ser candidata).
