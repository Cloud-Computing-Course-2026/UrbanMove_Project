# Integración

Compila y prueba cada cambio. Responde a la pregunta «¿este commit funciona?» y no guarda artefactos para desplegar.

- Entrada: un commit.
- Salida: resultado e informes de pruebas.

[Fleet CI](../../.github/workflows/fleet-ci.yml) ejecuta el primer control de integración de Flota según [ADR-25](../../docs/adr/ADR-25-devops-en-arquitectura-hexagonal.md). El ensayo de caída de RabbitMQ se ejecuta por separado según el [ADR-24](../../docs/adr/ADR-24-estrategia-de-pruebas.md).

## Compatibilidad de Flota

Desde la raíz del repositorio, con Git y Python 3.12 en un entorno virtual, ejecutar en PowerShell o Bash los mismos controles que en CI.

```sh
python -m pip install -r automations/integration/requirements.txt
python -m unittest discover -s automations/integration/tests -v
python -m automations.integration --base "$(git rev-parse origin/develop)"
```

Usar una referencia actualizada. El comando lee los tres [contratos de Flota](../../applications/services/fleet/src/main/resources/static/) mediante `git show` en el SHA indicado y los compara con los del árbol de trabajo. En una PR, el workflow usa el SHA de la rama de destino y examina el resultado de la integración que prepara GitHub. En un push a develop o main compara con el SHA anterior al push. Un SHA ausente, una revisión inaccesible o un contrato eliminado hacen fallar el control. Para una primera publicación sin referencia hay que revisar la línea base según [ADR-13](../../docs/adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md).

| Comprobación | Ejemplos |
| --- | --- |
| OpenAPI 3.0 | Valida la especificación, las referencias locales y los ejemplos HTTP junto a su esquema. Admite rutas nuevas, parámetros opcionales y campos opcionales en respuestas abiertas. Detecta bajas de operaciones, cambios de tipo, permisos, campos obligatorios y códigos de respuesta. |
| AsyncAPI 2.6 de Flota | Comprueba el canal `{eventType}`, su operación, correlación, tipos y enlace al esquema. Es una comprobación específica del canal publicado. |
| JSON Schema draft-07 | Valida el esquema y los ejemplos de CloudEvents con ambas versiones en ambos sentidos. El esquema v1 está cerrado. Un campo nuevo, incluso opcional, puede romper al consumidor anterior. |

La salida indica el SHA y, ante una ruptura estructural, la ruta afectada. Las reglas conservadoras pueden rechazar otras modificaciones que requieran revisión. Si se necesita una ruptura, conservar v1 durante la transición y acordar el nuevo contrato, consumidores y retirada. Cambiar únicamente la versión mayor falla. La revisión debe comprobar además el incremento de versión adecuado y los cambios semánticos, por ejemplo el resultado de un reintento. Los controles estructurales se complementan con las pruebas Java de productores, consumidores y persistencia.

Los [ensayos](tests/test_fleet_contracts.py) modifican copias en memoria. Una eliminación deliberada de `Vehicle.status` debe producir un diagnóstico de incompatibilidad y añadir `Vehicle.color` opcional debe aceptarse. El trabajo `verify` falla si se incumple cualquiera de esas expectativas. La obligatoriedad de este trabajo para fusionar depende de la protección de la rama.

## Cobertura

JaCoCo genera un informe por módulo al ejecutar sus pruebas. Este comando los resume y separa el núcleo del servicio completo según el [ADR-24](../../docs/adr/ADR-24-estrategia-de-pruebas.md#cobertura-con-jacoco). Desde la raíz, después de `verify`:

```sh
python -m automations.integration.coverage users history
```

Solo usa la biblioteca estándar. «Sin informe» indica que el módulo no tiene pruebas o que no se han ejecutado. El detalle por clase está en `target/site/jacoco/index.html` de cada servicio. [Resultados](../../docs/pruebas-y-demostracion.md#cobertura-de-las-pruebas).

## Entorno de caos

Los dos escenarios usan la API v2 con tokens sintéticos de administrador y Reservas firmados con una clave aleatoria de la ejecución. El SQL de arranque del proyecto crea los roles de PostgreSQL con contraseñas temporales distintas. No se monta el volumen del entorno habitual. Solo el Compose de pruebas habilita métricas HTTP en un puerto dinámico de la interfaz local. Los identificadores de correlación HTTP y AMQP deben coincidir.

## CH-FLT-01

**Hipótesis.** Durante un corte de RabbitMQ, Flota debe confirmar una edición en PostgreSQL y dejar pendiente el evento. Al volver el broker, el publicador debe entregarlo conservando su identificador sin repetir la petición.

Desde la raíz, con Python 3.12 y Docker Compose v2 o posterior sobre un motor local de contenedores Linux, ejecutar lo siguiente. El ensayo solo necesita la biblioteca estándar de Python.

```sh
python -m automations.integration CH-FLT-01 --remove-test-volumes
```

El [adaptador de Compose](adapters/outbound/fleet_chaos.py) crea un proyecto `ch-flt-01-<id>` nuevo con [Flota, PostgreSQL 17 y RabbitMQ 4](adapters/outbound/fleet-chaos.compose.yaml). Genera credenciales temporales por ejecución. Los puertos HTTP usan direcciones locales dinámicas. PostgreSQL usa memoria temporal. El volumen privado del broker se conserva durante el corte. Al salir, incluso tras un fallo de verificación, se solicita retirar los contenedores, la red y la imagen local del proyecto de prueba. Con `--remove-test-volumes` se retira también su volumen al terminar. Sin esa opción se conserva el volumen. El nombre del proyecto se imprime al inicio para poder identificarlo si se interrumpe Docker.

El [caso de uso](application/fleet_chaos.py) muestra cinco fases. El ensayo exige que la alarma de retraso se active durante el corte y se desactive tras la entrega. Contrasta también la correlación HTTP y AMQP. El éxito termina con `CH-FLT-01 OK` y código 0. Un error o un tiempo de espera agotado devuelve un código distinto de cero. Cada espera de salud o entrega tiene un límite de 90 segundos más la duración de la comprobación en curso.

[Workflow de caos](../../.github/workflows/fleet-chaos.yml) para ejecución manual o PR a `main`. Los controles rápidos pueden ejecutarse sin Docker con `python -m unittest discover -s automations/integration/tests -p "test_fleet_chaos.py"` y `python -m unittest discover -s automations/integration/tests -p "test_architecture.py"`. Fleet CI incluye estas pruebas en el descubrimiento habitual. Consultar [criterios y resultados](../../docs/pruebas-y-demostracion.md#ch-flt-01).

## CH-FLT-02

Desde la raíz, usar los requisitos de CH-FLT-01 y una versión de Compose compatible con `!reset` y los nombres estándar de contenedores con guiones.

```sh
python -m automations.integration CH-FLT-02 --remove-test-volumes
```

El [entorno de balanceo](adapters/outbound/fleet-balancing.compose.yaml) retira los puertos de ambas réplicas. Solo NGINX publica el acceso a Flota en `https://localhost` con un puerto dinámico de loopback. El cliente confía en el certificado efímero de esta ejecución, verifica su nombre y rechaza redirecciones. La clave y los registros privados del proxy permanecen en memoria temporal. El cliente comprueba que la sonda de disponibilidad devuelve 404 por la entrada pública.

El [monitor local](adapters/outbound/fleet-nginx.sh) consulta las sondas privadas, valida la configuración cuando cambia el conjunto de destinos y recarga NGINX. El [adaptador](adapters/outbound/nginx.py) consulta los destinos activos y atribuye respuestas mediante el identificador de correlación del servicio. No se usa el orden de envío para identificar al ganador. Véase el [contrato común](../../docs/contracts/balanceo-flota.md).

El [caso de uso](application/replica.py) comprueba el aislamiento de Reservas y la distribución de lecturas. Tras dos asignaciones concurrentes exige un 201 y un 409. Interrumpe el contenedor ganador del proyecto temporal y descarta el cuerpo de la respuesta. Espera la retirada del destino antes de consultar y repetir por la misma dirección. Restaura la réplica incluso ante fallo y vuelve a comprobar ambas mediante lecturas nuevas. La salida muestra las réplicas, las correlaciones y la duración de las lecturas por fase. Debe terminar en `CH-FLT-02 OK`.

El ensayo simula la pérdida de respuesta. No mide indisponibilidad durante la convergencia. La restauración desde copia y el balanceo en AWS se verifican aparte.
