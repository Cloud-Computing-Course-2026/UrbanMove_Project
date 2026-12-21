# App de Usuarios (URBANMOVE)

Interfaz prevista para autenticación, mapa de recursos, reservas temporales e inicio de viajes. El plazo de reserva requiere configuración y aceptación de las reglas del dominio.

La integración HTTP se definirá mediante OpenAPI y endpoints configurables. API Gateway es una opción de despliegue. El controlador actual de Reservas responde 501.

## Diseño e integración

Responsabilidad prevista. El [registro ADR](../../../docs/adr/README.md) propone OIDC/PKCE, contratos OpenAPI y configuración de endpoints por entorno. La integración con reservas, viajes, monedero y analítica requiere servicios funcionales y pruebas. Consultar la [arquitectura](../../../docs/arquitectura.md) para el estado actual.
