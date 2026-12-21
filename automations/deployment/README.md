# Despliegue

Pone en marcha en un entorno los artefactos ya entregados: Compose en local y Terraform con ECS en AWS. Los recursos se describen en [infrastructure](../../applications/infrastructure); aquí están los pasos que los aplican.

Ejecutar desde la raíz del repositorio:

| Script | Uso |
| --- | --- |
| [InitEnv.java](InitEnv.java) | `java automations/deployment/InitEnv.java` crea `.env` a partir de `.env.example` si no existe |
| [migrate_domains.py](migrate_domains.py) | Traslado de datos de volúmenes anteriores. Seguir la [guía de migración](../../docs/migracion-dominios.md) |

Estado: los dos scripts se conservan sin cambios. Su adaptación a puertos y adaptadores y el despliegue en AWS están pendientes, según el [ADR-25](../../docs/adr/ADR-25-devops-en-arquitectura-hexagonal.md) y el [ADR-06](../../docs/adr/ADR-06-infraestructura-como-codigo-modular.md).
