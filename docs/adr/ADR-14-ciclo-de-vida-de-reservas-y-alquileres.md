# ADR-14 — Ciclo de vida de reservas y alquileres

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Lógica de negocio |
| **Patrones** | State Machine, Saga |
| **Relacionados** | ADR-08, ADR-15, ADR-17 |

### Contexto

Reservar y utilizar un vehículo exige controlar exclusividad, concurrencia, transiciones de estado y fallos.

### Decisión

Representar los ciclos de vida de reservas y alquileres mediante máquinas de estados explícitas dentro del dominio, no ligadas a una plataforma de orquestación.

**Estados simplificados de Reserva:** `Pendiente` → `Confirmada` → `Consumida`, con posibilidades de `Cancelada` y `Caducada` según reglas de transición.

**Estados simplificados de Alquiler:** `Iniciando` → `Activo` → `Finalizando` → `Finalizado`, con posible estado `Fallido` durante el inicio.

La asignación de vehículos tendrá un único propietario autoritativo y control de concurrencia. Las caducidades se representarán como fechas límite persistidas, procesadas mediante mecanismos sustituibles. Los estados son orientativos y requieren especificación formal de excepciones y transiciones.

### Justificación

Hace explícitas las invariantes del negocio y evita implementarlas en herramientas de orquestación propietarias.

### Alternativas consideradas

Estados implícitos y máquinas de estado dependientes exclusivamente de AWS Step Functions.

### Consecuencias

Obliga a definir todas las transiciones válidas, compensaciones y estados terminales.

### Criterio de aceptación

Demostrar en pruebas concurrentes que dos usuarios no pueden reservar con éxito el mismo vehículo simultáneamente.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
