# Matriz de trazabilidad del alcance adoptado

ADR-01, ADR-02 y ADR-17 fijan 13 dominios, persistencia según la carga, aislamiento y tres marts. Las evidencias son criterios de cierre y requieren verificación.

| Dominio | Implementación o transición | Evidencia esperada |
| --- | --- | --- |
| Usuarios | users, perfiles e historial personal | Identidad, perfiles, roles e historial propio |
| Flota | fleet y sus operaciones de activos | Catálogo, asignación exclusiva, incorporación y recolocación |
| Estaciones | stations, con migración propia | Catálogo, ocupación y aparcamiento |
| Reservas | reservations | Transiciones, TTL, exclusividad e idempotencia |
| Alquileres | rentals | Viajes, costes y tarifa conservada |
| Monedero | Módulo con esquema inicial | Saldo, retenciones, liquidación y conciliación |
| Tarifas | Módulo con esquema inicial, con snapshot conservado en Alquileres | Versionado y consulta de reglas tarifarias |
| Mantenimiento | maintenance e incidencias | Incidencias, órdenes e intervenciones |
| Telemetría e IoT | telemetry y adaptador MongoDB | Simulación, señales y dispositivos compatibles |
| Geolocalización | geolocation, con migración propia | Consultas espaciales y validación de ubicación |
| Notificaciones | notifications | Entrega y deduplicación |
| Analítica | analytics y consumidor del lago | Tres marts reproducibles, aislamiento y consultas |
| Administración | Módulo con esquema inicial y cliente dashboard | Operaciones autorizadas y auditoría |

## Capacidades comunes

| Capacidad | Evidencia esperada |
| --- | --- |
| Clientes usuarios, mantenimiento y dashboard | Flujos contra contratos funcionales |
| Lago raw/trusted/curated | Trazabilidad, normalización, deduplicación y reproceso |
| Marts Movilidad, Economía y Mantenimiento | Consultas reproducibles sobre datos derivados y almacén privado de Analítica |
| Persistencia políglota | Contratos de consulta y consistencia preservados por cada adaptador |
| Integración REST/eventos | Contratos versionados, correlación y recuperación de fallos |
| Portabilidad | Mismos casos en dos entornos y migración de datos verificable |
| Infraestructura como código | Criterios INF-01 a INF-12 del [ADR-06 aceptado](adr/ADR-06-infraestructura-como-codigo-modular.md); entregas y verificación pendientes según el [plan](plan-implementacion.md#trazabilidad-de-los-criterios-de-infraestructura) |

Los puertos de la demo independiente conservan compatibilidad. El entorno común define 12 bases PostgreSQL y un almacén MongoDB. La [propiedad de datos](propiedad-datos.md) guía su transición. El cierre se acredita conforme a las [pruebas](pruebas-y-demostracion.md) y el estado de cada [ADR](adr/README.md).
