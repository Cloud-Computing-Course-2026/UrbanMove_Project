# ADR-06 — Infraestructura como código modular

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | Infraestructura |
| **Tecnología** | Terraform |
| **Relacionados** | ADR-01, ADR-07, ADR-12, ADR-19 |

### Contexto

La infraestructura debe poder reproducirse, versionarse y sustituirse sin configuraciones manuales no documentadas.

### Decisión

Definir la infraestructura con Terraform, separando módulos específicos por proveedor y configuraciones por entorno. Cada entorno dispondrá de un estado Terraform aislado y protegido.

```text
infrastructure/
├── modules/
│   ├── aws/
│   │   ├── compute/
│   │   ├── networking/
│   │   ├── database/
│   │   ├── messaging/
│   │   └── storage/
│   ├── azure/
│   └── gcp/
├── environments/
│   ├── local/
│   ├── aws-dev/
│   └── aws-prod/
└── contracts/
```

Los módulos expondrán interfaces coherentes siempre que lo permitan las capacidades reales de cada proveedor.

### Justificación

Facilita reproducibilidad, auditoría de cambios y automatización.

### Alternativas consideradas

Aprovisionamiento manual y uso exclusivo de CloudFormation.

### Consecuencias

Cada proveedor requiere código de infraestructura específico: Terraform no transforma automáticamente una infraestructura AWS en Azure.

### Criterio de aceptación

Aprovisionar un entorno desde cero mediante código y sin cambios manuales no documentados.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
