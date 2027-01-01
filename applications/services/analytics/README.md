# Analítica

[Proposed F10 demand window API](docs/f10/README.md) is pending implementation.

Módulo Java con base privada urbanmove_analytics. GET /api/v1/analytics/marts enumera mobility, economy y maintenance. GET /api/v1/analytics/marts/{mart} devuelve generación y datos del snapshot activo. Un nombre desconocido devuelve 404 y la ausencia de snapshot devuelve 503.

Flyway crea analytics.mart_snapshots y analytics.active_generation. El consumidor Python activa los tres marts en una transacción, con bloqueo de reconstrucción antes de leer el lago para serializar activaciones concurrentes.

Consultar [analítica](../../../docs/analitica.md) y [despliegue](../../../docs/despliegue.md). El API consulta únicamente su base derivada.
