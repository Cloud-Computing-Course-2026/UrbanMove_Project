# ADR-13 — Versionado de APIs y contratos abiertos

| Campo | Valor |
| --- | --- |
| Estado | Aceptado el 16 de diciembre de 2026. Implantación y verificación pendientes |
| Alcance | Interfaces HTTP y mensajes entre servicios, funciones y consumidores externos |
| Relacionados | ADR-03, ADR-06, ADR-14, ADR-16, ADR-17 y ADR-19 |

## Contexto

Los servicios evolucionan por separado. Hoy Viajes, Identidad y Flota publican OpenAPI, mientras los eventos usan formatos distintos. Un cambio de campos, de permisos o del resultado de un reintento puede romper un consumidor aunque el productor compile.

## Decisión

Diseñar el contrato antes de implementar cada interfaz o cambio. El propietario mantiene una fuente versionada en su módulo, con ejemplos válidos, inválidos y de reintento. Los índices globales enlazan esas fuentes. Las propuestas existentes fuera del módulo mantienen su ruta hasta una migración explícita que actualice los enlaces y retire la copia anterior.

| Interfaz | Contrato exigido |
| --- | --- |
| HTTP | OpenAPI 3.x. Documentar rutas, versión mayor, permisos, entradas, respuestas, errores, precondiciones, paginación e idempotencia cuando apliquen. En interfaces nuevas usar una ruta con versión mayor, como `/api/v1/fleet`, y errores `application/problem+json`. |
| Mensajería | AsyncAPI para canales, productores, consumidores y garantías. JSON Schema para validar los mensajes. Declarar semántica, orden, duplicados, recuperación, retención y tratamiento de errores por canal. |
| Eventos nuevos | CloudEvents 1.0 con origen estable, identificador inmutable, tipo con versión mayor, instante UTC, asunto, correlación y datos. Incluir referencia al esquema versionado y, para cambios de agregado, su identificador y versión. Distinguir versión del contrato de versión del agregado. |

El par origen e identificador identifica el mismo hecho aunque cambie el transporte. No regenerarlo en reintentos, traducciones ni reprocesos. Los metadatos de RabbitMQ o AWS quedan en adaptadores. El formato del evento no selecciona transporte ni ratifica las garantías propuestas en ADR-03 y ADR-08.

## Compatibilidad y retirada

Aplicar versionado semántico al artefacto publicado. No cambiar en origen el significado de una versión ya distribuida.

| Cambio | Regla |
| --- | --- |
| Parche | Corrección editorial o de ejemplos sin alterar mensajes válidos, comportamiento ni obligaciones. |
| Menor | Operación adicional o campo opcional compatible. Probar que el productor sigue aceptando entradas antiguas y los consumidores anteriores toleran la respuesta o evento nuevo. |
| Mayor | Eliminar o renombrar datos, cambiar tipos, hacer obligatorio un dato antes opcional, restringir acceso o cambiar efectos, errores, estados admitidos o reintentos de forma incompatible. Un valor adicional de enumeración exige verificar consumidores exhaustivos. Ante incompatibilidad, usar otra versión mayor. |

Para una ruptura publicar primero el contrato nuevo y su correspondencia con el anterior. Identificar consumidores, responsable, plazo de migración, indicadores de uso y reversión. Mantener rutas o tipos diferenciados durante la transición, o acordar una ventana de corte documentada cuando la coexistencia sea insegura. Retirar la versión antigua tras verificar la migración y el tratamiento de mensajes retenidos. No habilitar acceso anónimo en AWS para preservar una demo.

## Transición de UrbanMove

- Conservar las cinco operaciones de Flota y el estado vigente al repetir una asignación. Documentar por separado las nuevas escrituras que devuelvan la respuesta original. Comprobar clientes antes de ampliar estados y planificar el corte de autenticación.
- Mantener la representación actual de Viajes y sus eventos durante la migración. Adaptar los formatos de [eventos existentes](../eventos.md#contratos-actuales) en los límites del servicio. Una traducción debe preservar identidad y evitar dobles efectos si conviven versiones.
- En Reservas, distinguir el contrato previsto de la respuesta 501. Definir primero el UUID público y la correspondencia con el identificador local según [ADR-14](ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md).

## Alternativas y consecuencias

Se descartan contratos deducidos exclusivamente del código, esquemas compartidos sin propietario y sobres específicos de un proveedor. El contrato previo permite probar productores y consumidores de forma independiente. Exige mantener ejemplos, adaptadores temporales y un inventario de consumidores.

## Criterios de aceptación

1. En PR y antes de desplegar, validar sintaxis, referencias y ejemplos de OpenAPI, AsyncAPI y JSON Schema frente a la versión publicada de referencia. Para el primer contrato registrar la línea base revisada.
2. Demostrar que el control automático admite una ampliación compatible y bloquea una ruptura introducida deliberadamente bajo la misma versión mayor. Una versión mayor requiere el plan de migración y pruebas de transición.
3. Probar productor y consumidores con ejemplos compartidos, incluidos errores, permisos, reintentos y mensajes antiguos. Verificar los cambios semánticos que una comparación estructural no detecta.
4. Conservar evidencia de revisión, versiones, resultados y retirada. Los contratos actuales se localizan en el [índice HTTP](../contracts/apis/README.md) y la [guía de eventos](../eventos.md).
