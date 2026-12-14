# ADR-15 — Monedero con retención y liquidación

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Lógica de negocio |
| **Patrones** | Ledger, Reservation, Idempotency |
| **Relacionados** | ADR-02, ADR-08, ADR-14, ADR-17 |

### Contexto

UrbanMove debe garantizar saldo suficiente y liquidar los alquileres correctamente, incluso con peticiones concurrentes, reintentos y fallos.

### Decisión

Implementar un monedero autónomo responsable de recargas, retenciones, liberaciones, liquidaciones y conciliación. Mantener un registro auditable de movimientos. Representar importes con decimales exactos o unidades monetarias mínimas; no usar coma flotante binaria para cálculos monetarios.

**Ejemplo simplificado:** saldo 25 €, retención 10 €, alquiler final 6 €. Tras reservar quedan 15 € disponibles y 10 € retenidos; al liquidar se cargan 6 €, se liberan los 4 € sobrantes y el saldo final es 19 €. Si el alquiler supera el importe retenido, debe definirse una política explícita para el cargo adicional o el saldo insuficiente.

Los proveedores de pago se integrarán mediante adaptadores sustituibles.

### Justificación

Concentra las reglas económicas en un dominio y evita saldos inconsistentes por actualizaciones desde otros servicios.

### Alternativas consideradas

Modificar directamente el saldo desde Reservas o Alquileres y vincular el dominio a una pasarela específica.

### Consecuencias

Exige controlar concurrencia, conciliaciones, duplicados, fallos y diferencias entre retención y coste real.

### Criterio de aceptación

Procesar varias veces la misma solicitud de liquidación y comprobar que el importe se descuenta una sola vez.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
