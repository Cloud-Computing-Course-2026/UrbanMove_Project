# Documentación de UrbanMove

Revisión documental del 16 de diciembre de 2026. El [registro ADR](adr/README.md) distingue decisiones vigentes y propuestas. El [plan](plan-implementacion.md) separa las entregas pendientes de los resultados verificados.

## Dónde consultar cada cosa

| Documento | Contenido |
| --- | --- |
| [README raíz](../README.md) | Entrada al proyecto y arranque con Compose |
| [Flota](../applications/services/fleet/README.md#criterios-de-cierre-de-flota) | [Especificación de fase 1](../applications/services/fleet/docs/especificacion.md), criterios de cierre, [primer piloto de portabilidad](plan-implementacion.md#piloto-de-flota) y [pruebas](pruebas-y-demostracion.md#piloto-de-flota) |
| [Estaciones, segundo piloto](../applications/services/stations/README.md) | Estado y contrato propuesto, [entregas](plan-implementacion.md#piloto-de-estaciones) y [pruebas](pruebas-y-demostracion.md#piloto-de-estaciones) |
| [README de Identidad](../applications/services/users/README.md) | API, persistencia, sesiones y operación de Identidad |
| [Persistencia de Identidad](../applications/services/users/docs/persistencia-identidad.md) | Detalle técnico vinculado a los ADR comunes |
| [README de Viajes](../applications/services/rentals/README.md) | Ejecución, API, ejemplos, pruebas y operación |
| [Cierre de la primera iteración](../applications/services/rentals/docs/iteracion-1.md) | Alcance entregado, verificaciones observadas y pendientes |
| [Migración de dominios](migracion-dominios.md) | Rutas canónicas, clonación conservadora y verificación de datos |
| [Arquitectura global](arquitectura.md) | Contexto del monorepo y entorno común |
| [Arquitectura de Viajes](../applications/services/rentals/docs/arquitectura.md) | Componentes, datos, flujos, límites y pendientes de la demo |
| [Registro ADR](adr/README.md) | Decisiones, motivación, alternativas y consecuencias |
| [ADR-06 aceptado](adr/ADR-06-infraestructura-como-codigo-modular.md) | Recursos Docker/AWS, módulos Terraform, estados, seguridad y criterios de aceptación; implementación pendiente |
| [Plan de implementación](plan-implementacion.md) | Entregas, dependencias, coordinación y evidencia de cierre |
| [OpenAPI](../applications/services/rentals/src/main/resources/static/openapi.yaml) | Contrato HTTP de Viajes |
| [Esquema de eventos](../applications/services/rentals/docs/events.schema.json) | Contrato de RideStarted y RideFinished |

## Documentar de forma incremental

En cada cambio, revisar qué comportamiento, contrato o decisión cambia y actualizar únicamente los documentos afectados en la misma revisión del código.

| Cambio | Documentación que se debe revisar |
| --- | --- |
| Endpoints, validación o respuestas | OpenAPI y README del servicio |
| Eventos o compatibilidad entre servicios | Esquema de eventos, consumidores afectados y ADR si cambia la estrategia |
| Persistencia, transacciones, integración o tecnología | Migraciones/configuración, arquitectura y ADR |
| Ejecución, variables o despliegue | README del servicio y Compose/CI correspondientes |
| Restricción resuelta o nueva limitación | Arquitectura y ADR afectado |

Los contratos permanecen junto al servicio. La documentación global enlaza esas fuentes para evitar mantener copias divergentes. Un ADR registra una decisión significativa; una corrección pequeña o una nueva ruta compatible no requieren automáticamente otro ADR.

## Comprobaciones de una revisión

- Los enlaces relativos y los comandos corresponden a archivos y configuración existentes.
- Lo implementado está separado de las propuestas y de los servicios simulados.
- Cada decisión arquitectónica nueva incluye contexto, alternativas, consecuencias y estado.
- Se indica qué validaciones se han ejecutado; disponer de una prueba o un workflow no equivale a haberlo ejecutado con éxito.

La revisión inicial se realizó leyendo código, configuración, migraciones, contratos y pruebas. No acredita por sí sola una ejecución del sistema ni del pipeline.

## Referencia de diseño

El [registro ADR](adr/README.md) distingue decisiones y propuestas. Desde el 16 de diciembre de 2026 rigen [ADR-13](adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md) para contratos, [ADR-14](adr/ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md) para movilidad y [ADR-16](adr/ADR-16-arquitectura-hexagonal.md) para arquitectura hexagonal. Consultar el [plan](plan-implementacion.md) y las [pruebas](pruebas-y-demostracion.md#verificación-de-contratos-estados-y-dependencias) para separar el diseño aceptado de los resultados verificados.
