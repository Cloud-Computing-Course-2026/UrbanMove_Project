# ADR-14 — Ciclo de vida de reservas y alquileres

| Campo | Valor |
| --- | --- |
| Estado | Aceptado el 16 de diciembre de 2026. Migración, integración y verificación pendientes |
| Alcance | Flota, Reservas y Viajes. Coordinación con Mantenimiento y límites económicos |
| Relacionados | ADR-01, ADR-08, ADR-13, ADR-15, ADR-16, ADR-17, ADR-19 y ADR-20 |

## Contexto

Una consulta de disponibilidad puede quedar obsoleta. Un fallo de red puede ocultar una asignación o una apertura ya realizada. La caducidad y los reintentos tardíos no deben liberar un vehículo en uso ni impedir su recuperación. Se necesitan estados persistentes y reglas independientes del proveedor.

## Decisión

Cada dominio valida sus transiciones y persiste el resultado local con control de concurrencia. Flota es la única autoridad de asignación. Reservas controla el plazo y la titularidad de la reserva. Viajes controla el uso y su cierre. Mantenimiento determina la intervención técnica. Ningún mensaje, caché ni tabla de otro servicio concede disponibilidad.

Toda orden repetible se vincula a una identidad de operación estable. Serializar decisiones incompatibles por recurso u operación y condicionar las escrituras al estado y versión vigentes. Una repetición equivalente no duplica efectos. Rechazar el uso del mismo identificador para otro vehículo o intención. Rechazar transiciones no enumeradas. Las operaciones externas se reanudan con su identificador tras una caída.

## Flota

El alta parte de `AVAILABLE` en versión 0. Cada cambio efectivo incrementa la versión una sola vez. Una asignación pasa de `ACTIVE` a `RELEASED` y nunca se reactiva. Solo se permite una activa por vehículo. La tabla define el núcleo, incluidos los cambios pendientes de F05.

| Origen | Condición y orden | Resultado |
| --- | --- | --- |
| Disponible | Asignación exclusiva confirmada | `ASSIGNED` con operación activa |
| Disponible | Retirada técnica vigente | `WITHDRAWN` |
| Asignado | Registrar orden de retirada mientras sigue en uso | Sigue `ASSIGNED` con retirada pendiente. Mantener el bloqueo y prohibir un nuevo inicio si aún no se autorizó. |
| Asignado | Liberar la operación vigente por su titular | Cerrar la asignación y dejar `AVAILABLE` o, si hay retirada pendiente, `WITHDRAWN` en una única transacción. |
| Retirado | Confirmar cierre apto de la intervención vigente y autorizar reincorporación | `AVAILABLE` |
| Disponible o retirado | Baja autorizada sin asignación, traslado ni intervención abiertos | `RETIRED` definitivo. Si estaba retirado, comprobar el cierre técnico para baja. |

La transferencia del control de Reservas a Viajes conserva la misma asignación activa. Validar operación, titular y versión para impedir que el titular anterior libere el vehículo. Repetir una liberación antigua devuelve su resultado terminal sin tocar otra asignación. Una orden de taller cerrada nunca afecta a una posterior. Una señal de batería por sí sola no cambia la titularidad.

## Reservas

| Estado | Salidas permitidas |
| --- | --- |
| `PENDING` | `CONFIRMED` tras confirmar la asignación y requisitos aplicables antes del vencimiento. `CANCELLED` si se desiste o falla definitivamente. `EXPIRED` si vence. |
| `CONFIRMED` | `STARTING` si se obtiene el derecho de inicio antes del vencimiento. `CANCELLED` o `EXPIRED` si gana la cancelación o la caducidad. |
| `STARTING` | `CONSUMED` tras apertura confirmada y transferencia de control a Viajes. `CANCELLED` ante fallo definitivo sin uso, con compensación registrada. |
| `CONSUMED`, `CANCELLED`, `EXPIRED` | Terminales. Los efectos pendientes se recuperan sin reabrir la reserva. |

Persistir el vencimiento UTC. Inicio, cancelación y caducidad compiten mediante actualización condicional de la reserva. La condición de inicio es instante de decisión estrictamente anterior al vencimiento. A igualdad gana la caducidad. El planificador puede llegar tarde o repetirse. Una vez en `STARTING` se bloquean cancelación y expiración ordinarias. Recuperar un inicio atascado consultando el resultado de la operación, sin liberación automática por tiempo.

Conservar la exclusión por recurso y por usuario durante `PENDING`, `CONFIRMED` y `STARTING`. Cada reserva persiste su UUID de operación antes de llamar a Flota. Si llega una confirmación tardía tras cancelar o caducar, reconciliar y liberar exclusivamente esa operación. El estado terminal de la reserva no certifica que sus compensaciones ya hayan terminado.

## Viajes

| Estado | Salidas permitidas |
| --- | --- |
| `STARTING` | `IN_PROGRESS` tras apertura confirmada y control de la asignación. `FAILED` solo ante fallo definitivo sin apertura ni uso. |
| `IN_PROGRESS` | `FINISHING` al aceptar la petición de cierre. |
| `FINISHING` | `FINISHED` tras confirmar el cierre físico y registrar el resultado del viaje, importe y efectos pendientes. Un rechazo físico confirmado que mantiene el uso permite volver a `IN_PROGRESS`. |
| `FINISHED`, `FAILED` | Terminales. Los reintentos recuperan el resultado sin duplicar coste, evento ni liberación. |

Con reserva, exigir el derecho de inicio y vincular reserva, viaje y operación. Si se permite inicio directo, Viajes debe adquirir la exclusión antes de abrir. En ambos casos verificar con Flota que el vehículo admite el inicio. Confirmar apertura una sola vez por intención y conservar la tarifa al iniciar según ADR-20. Si la apertura ya se produjo y falla el traspaso, mantener el bloqueo y reconciliar. No declarar un fallo sin uso.

Sin acuse concluyente de apertura o cierre se conserva el estado intermedio, se consulta el estado físico y se escala si no se puede resolver. Registrar el cierre antes de solicitar liberación. La deuda se trata separadamente del cierre físico. El importe de retención, la política de deuda y el mecanismo de saga siguen en ADR-15 y ADR-08, aún propuestos.

## Recuperación y migración

Persistir para cada efecto pendiente la operación, referencias, fase, último resultado y próxima acción. Tras reinicio consultar al propietario, reintentar de forma acotada y enviar los casos irresolubles a conciliación con alerta. No exigir transacciones entre bases ni depender de un orquestador concreto.

- Preservar el identificador numérico interno de Reservas y añadir una correspondencia única y estable con un UUID público para Viajes. Distinguirlo del UUID de operación de Flota. Traducir `BIKE` a `BICYCLE` en el adaptador cuando proceda.
- Auditar duplicados y estados heredados antes de ampliar índices y restricciones. Reconciliar las filas locales de vehículos de Reservas contra Flota por contrato. Retirar su uso como autoridad. Probar migración y reversión con copias, sin recrear almacenes.
- Mantener los contratos y la demo actuales hasta introducir las ampliaciones compatibles o versionadas de ADR-13. Incorporar lectores antes de activar escritores nuevos. Retirar el liberador que siempre escribe disponible antes de habilitar retiradas diferidas.

## Alternativas y consecuencias

Se descartan estados implícitos en un planificador, liberación automática ante respuestas ambiguas y bloqueo compartido por acceso directo a datos ajenos. El modelo exige más estados, conciliación y trazabilidad. A cambio, permite detectar operaciones incompletas sin ceder la exclusión durante un fallo.

## Criterios de aceptación

1. Desde dos réplicas, dos usuarios compiten por un vehículo y solo uno obtiene confirmación. Verificar también un usuario concurrente sobre dos recursos y la ausencia de asignaciones huérfanas al reconciliar.
2. Probar antes, en y después del vencimiento con reloj controlado, cancelación concurrente, repetición del planificador y expiración tardía tras transferencia.
3. Interrumpir cada paso remoto antes y después de confirmar. Recuperar tras reinicio con un solo uso, importe y liberación efectivos. Mantener el bloqueo ante acuses desconocidos y comprobar la conciliación.
4. Cubrir retirada durante asignación, liberación concurrente, órdenes obsoletas, reincorporación y baja definitiva. Verificar ausencia de disponibilidad intermedia.
5. Conservar evidencia de migración, contratos y pruebas con los tres servicios reales. La [demo](../estados.md) y el [piloto local](../pruebas-y-demostracion.md#piloto-de-flota) solo acreditan sus respectivos alcances.
