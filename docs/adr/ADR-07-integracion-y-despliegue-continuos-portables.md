# ADR-07 — Integración y despliegue continuos portables

| Campo | Valor |
|---|---|
| **Estado** | Reformulación propuesta; pendiente de ratificación |
| **Área** | DevOps y operaciones |
| **Herramienta inicial** | GitHub Actions |
| **Relacionados** | ADR-01, ADR-06, ADR-13, ADR-19 |

### Contexto

Los microservicios requieren ciclos de construcción, validación y despliegue independientes y reproducibles.

### Decisión

Adoptar pipelines CI/CD que separen construcción y pruebas del despliegue específico de cada plataforma.

**Flujo:** código fuente Git → compilación y pruebas (Maven / Gradle, JUnit y ArchUnit) → imagen OCI inmutable → registro (ECR / GHCR / Harbor) → despliegue mediante Terraform y configuración del destino.

La misma imagen validada se promoverá entre entornos compatibles. Los scripts de compilación y pruebas podrán ejecutarse fuera de GitHub Actions. Se favorecerá OIDC para la autenticación del pipeline y aprobaciones explícitas para producción.

El [ADR-23](ADR-23-estructura-del-repositorio.md) concreta dónde vive cada etapa y el [ADR-25](ADR-25-devops-en-arquitectura-hexagonal.md), cómo se organizan los scripts. Su aceptación no ratifica este ADR.

### Justificación

Separa el artefacto software de la plataforma que lo construye y ejecuta.

### Alternativas consideradas

Pipelines exclusivamente propietarios de AWS y construcción innecesariamente diferente para cada entorno.

### Consecuencias

Requiere configuraciones de despliegue diferentes por plataforma.

### Criterio de aceptación

Compilar y probar tanto en local como en CI y desplegar la misma imagen en entornos diferentes.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
