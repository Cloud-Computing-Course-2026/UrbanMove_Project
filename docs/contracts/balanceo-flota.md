# Balanceo de Flota para CH-FLT-02

The v3 client reads assignment control before its first release and retains the
original ETag and idempotency key for all retries, including the late retry after
reassignment. The Docker evidence below predates the v3 cutover. Repeat CH-FLT-02
on the migrated deployment before attributing that evidence to v3.

**Estado** — F08, verificado en Docker local. [Puertos y verificación de tráfico](../../automations/integration/application/balancing.py) con [pruebas de contrato](../../automations/integration/tests/test_balancing.py). El [ensayo](../../automations/integration/application/replica.py) utiliza el [adaptador NGINX](../../automations/integration/adapters/outbound/nginx.py) y el [control de réplicas](../../automations/integration/adapters/outbound/fleet_chaos.py). El adaptador ALB sigue pendiente.

[ADR-06, INF-04](../adr/ADR-06-infraestructura-como-codigo-modular.md) define los destinos y la aceptación. [ADR-16](../adr/ADR-16-arquitectura-hexagonal.md) y [ADR-25](../adr/ADR-25-devops-en-arquitectura-hexagonal.md) sitúan estos puertos en la automatización de integración. El dominio Java de Flota permanece independiente del balanceador.

## Contrato de ejecución

El punto de composición elige los adaptadores al inicio. Recibe el origen HTTPS con DNS lógico y puerto opcional, la confianza TLS del entorno, la identidad de la ejecución aislada y los límites de espera. El futuro aprovisionamiento Terraform entrega referencias de recursos y el origen, nunca claves en las salidas. En la prueba local se podrá usar un entorno temporal.

| Operación | Garantía |
| --- | --- |
| `LoadBalancer.origin` | Un único origen durante toda la prueba. El cliente valida certificado y nombre, sin redirecciones a réplicas. |
| `ready()` | Conjunto de identificadores opacos de destinos aptos. La sonda privada exige HTTP 200 en `/actuator/health/readiness`. Un fallo de observación aborta la prueba. |
| `trace(correlation_id)` | Atribuye una respuesta a un único destino por el `X-Correlation-Id` generado por Flota. Exige evidencia privada del origen y réplica. Si falta o es ambigua tras la espera, falla. |
| `ReplicaControl.interrupt(replica)` | Solo interrumpe el destino ganador después de comprobar pertenencia al entorno de ensayo. Rechaza destinos ajenos o ambiguos. |
| `restore(replica)` | Restablece la capacidad incluso tras un fallo del ensayo. Repetir la acción es seguro. Se admite una identidad nueva. |

El cliente envía altas, asignaciones, consultas, liberaciones e historial por `/api/v3/fleet` sin parámetro de nodo. Mantendrá método, ruta, consulta, cuerpo, autorización, `If-Match`, `Idempotency-Key` y las respuestas con sus códigos, `ETag` y correlación. No se repetirán escrituras automáticamente en el proxy. Solo el cliente podrá repetir la misma operación con la misma identidad. Las rutas administrativas y las sondas permanecerán privadas.

## Adaptadores y equivalencia prevista en AWS

| Responsabilidad | Docker con NGINX | AWS con ALB |
| --- | --- | --- |
| Entrada | Nombre local `localhost` y certificado TLS autofirmado efímero de confianza explícita. Dos destinos de Flota en red privada. | DNS lógico, listener HTTPS y grupo de destinos del servicio. |
| Salud | El monitor comprueba la disponibilidad de cada réplica y actualiza los destinos elegibles con recarga validada. | Comprobación de disponibilidad del grupo y consulta de salud de destinos. |
| Evidencia | Correlación de respuesta y destino final en registro privado del proxy. | Registro privado por tarea con la correlación de respuesta y su identidad, vinculado a la petición del cliente al ALB. Pendiente instrumentar este registro para las lecturas. |
| Fallo | Detener y reincorporar solo el contenedor del proyecto temporal. | Interrumpir una tarea de ensayo y esperar la reposición de capacidad del servicio. |

Los adaptadores traducirán las identidades físicas a identificadores opacos. No se devolverán direcciones internas al cliente ni se registrarán JWT, cuerpos o credenciales. El consumidor de la API nunca elige un proveedor.

## Criterios de aceptación

1. Comprobar aislamiento, TLS y dos destinos aptos. Registrar un vehículo. Acreditar con lecturas nuevas que los dos sirven tráfico por el origen único, sin exigir alternancia exacta.
2. Enviar dos asignaciones concurrentes al mismo origen. Exigir 201 y 409. Identificar al ganador por la correlación del 201, descartar su cuerpo y conservar la clave del cliente. El índice de la petición no identifica a la réplica.
3. Interrumpir al ganador. Esperar que quede únicamente el superviviente y comprobar tráfico real hacia él. Si un reemplazo impide observar esta fase, marcar el ensayo como no demostrado. Recuperar la asignación y comprobar versiones 1 y 2, reintentos, liberación y nueva asignación según la [batería de Flota](../pruebas-y-demostracion.md#ch-flt-02).
4. Restaurar siempre en `finally`. Esperar dos destinos aptos, incluido el superviviente, y probar ambos con lecturas nuevas. La liberación tardía debe dejar intacta la asignación en versión 3 y el historial de cuatro cambios.
5. Cada espera de convergencia admite 90 segundos más la sonda en curso. Cada ventana usa hasta doce lecturas nuevas. Registrar tiempos, resultados HTTP, correlaciones y destinos opacos por fase. `verify_window` contrasta las respuestas con el conjunto esperado y devuelve las correlaciones acumuladas para la fase siguiente. Reutilizar evidencia entre fases, cambiar de origen, omitir una réplica o recibir tráfico de un destino retirado tras la convergencia invalida el resultado.

Las pruebas unitarias verifican las reglas de observación. El [resultado local](../pruebas-y-demostracion.md#ch-flt-02) cubre el proxy aislado. INF-04 requiere además verificar el DNS y TLS de despliegue y el adaptador ALB en AWS.
