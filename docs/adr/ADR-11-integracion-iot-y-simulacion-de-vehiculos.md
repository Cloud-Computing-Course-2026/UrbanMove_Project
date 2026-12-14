# ADR-11 — Integración IoT y simulación de vehículos

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Integración y comunicaciones |
| **Estándar** | MQTT |
| **Patrones** | Adapter, Strategy |
| **Relacionados** | ADR-03, ADR-13, ADR-16, ADR-19 |

### Contexto

UrbanMove empezará con vehículos simulados, pero deberá poder integrar bicicletas y patinetes reales.

### Decisión

Definir contratos comunes de telemetría y comandos, sin acoplarse a fabricante, protocolo particular o proveedor cloud. Se utilizará MQTT como protocolo de referencia y adaptadores para las variantes necesarias.

**Flujo:** simulador Python o vehículo físico → broker MQTT (AWS IoT Core / Mosquitto / EMQX) → microservicio Telemetría e IoT → validación y eventos.

Los mensajes incorporarán identificación del vehículo, marca temporal, versión del esquema y correlación cuando proceda. Los comandos de bloqueo y desbloqueo contemplarán confirmación, caducidad e idempotencia.

### Justificación

Permite desarrollar la lógica de movilidad antes de contar con dispositivos físicos.

### Alternativas consideradas

Integración obligatoria mediante AWS IoT Core y protocolos de fabricante incorporados al dominio.

### Consecuencias

Será necesario crear adaptadores para equipos con protocolos o semánticas diferentes.

### Criterio de aceptación

Sustituir el simulador por un dispositivo compatible sin modificar Reservas, Alquileres ni Monedero.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
