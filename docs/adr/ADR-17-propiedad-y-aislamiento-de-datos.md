# ADR-17 — Propiedad y aislamiento de datos

| Campo | Valor |
|---|---|
| **Estado** | Aceptado; implementación y verificación pendientes |
| **Área** | Desarrollo y arquitectura software |
| **Patrón** | Database per Service |
| **Relacionados** | ADR-02, ADR-08, ADR-16, ADR-19 |

### Aceptación

El 14 de diciembre de 2026 se acepta esta decisión por instrucción del usuario de resolver dominios, persistencia y marts dando prioridad al registro ADR. La aceptación fija el diseño y requiere implementar y verificar su migración. Los productos de las tablas de alternativas siguen siendo opciones técnicas.

### Contexto

Compartir tablas entre microservicios crea dependencias estructurales y dificulta la evolución autónoma.

### Decisión

Cada microservicio será propietario exclusivo de sus datos, esquemas, migraciones y reglas de persistencia. Los demás accederán solo mediante APIs o eventos. El aislamiento lógico es obligatorio; una instancia física distinta por servicio, no. En el contexto académico se podrá compartir una instancia PostgreSQL con bases de datos o esquemas aislados y credenciales independientes.

### Justificación

Permite evolucionar esquemas, tecnologías y reglas de persistencia sin cambios directos en dominios ajenos.

### Alternativas consideradas

Acceso cruzado a tablas compartidas y claves foráneas entre dominios.

### Consecuencias

Gestión de referencias externas, consistencia eventual y posibles proyecciones de lectura.

### Criterio de aceptación

Verificar que las credenciales de un servicio no autorizan acceso a datos privados de otro.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
