# ADR-04 — Mínimo privilegio y protección de datos

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Seguridad |
| **Principios** | Least Privilege, Defense in Depth |
| **Relacionados** | ADR-10, ADR-17, ADR-19 |

### Contexto

La plataforma manejará datos personales, información económica y ubicaciones de vehículos y usuarios.

### Decisión

Aplicar mínimo privilegio, cifrado en tránsito y en reposo, gestión externa de secretos e identidades diferenciadas para cada servicio. No almacenar credenciales ni secretos en el repositorio ni en las imágenes de contenedor.

### Implementaciones posibles

| Capacidad | AWS | Alternativa |
|---|---|---|
| Permisos | IAM | RBAC de Kubernetes y políticas equivalentes |
| Secretos | Secrets Manager | OpenBao / Vault |
| Gestión de claves | KMS | OpenBao / HSM compatible |
| Cifrado en tránsito | TLS | TLS |
| Identidad de servicios | IAM Roles | Workload Identity / SPIFFE |

### Justificación

La seguridad debe ser una propiedad del diseño y no una dependencia exclusiva del proveedor de infraestructura.

### Alternativas consideradas

Credenciales compartidas, permisos administrativos generalizados y secretos incluidos en código fuente.

### Consecuencias

Requiere políticas diferenciadas, rotación de credenciales y configuraciones de seguridad específicas por entorno.

### Criterio de aceptación

Verificar que un servicio no puede acceder a recursos para los que no tiene autorización.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
