# Plan de Implementación y Reparto de Tareas

- **Persona A**: App de usuarios, identidad, perfiles, reservas, viajes y pruebas.
- **Persona B**: App de mantenimiento, inventario, disponibilidad, incidencias, mantenimiento, recolocación y Lambdas.
- **Persona C**: Historial, Data Lake, data marts, analítica operacional y dashboard.

## Dependencias arquitectónicas

El [registro ADR](adr/README.md) guía las siguientes iteraciones. Ejecutar la migración a los 13 dominios y tres marts y preservar aislamiento según ADR-01/02/17. Ratificar contratos (03/13), contratos de asignación de Flota y sagas (08/14), monedero (15) y federación de identidad (10). Completar después adaptadores, seguridad, CI, observabilidad y pruebas de portabilidad (04–07/09/11/12/16/18/19). Mantener tarifa conservada y organización por responsabilidad de Viajes conforme a ADR-20/21. Cada cierre requiere evidencia funcional.
