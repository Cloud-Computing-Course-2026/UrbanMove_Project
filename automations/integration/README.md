# Integración

Compila y prueba cada cambio. Responde a la pregunta «¿este commit funciona?» y no guarda artefactos para desplegar.

- Entrada: un commit.
- Salida: resultado e informes de pruebas.

[Fleet CI](../../.github/workflows/fleet-ci.yml) ejecuta el primer control de integración de Flota según [ADR-25](../../docs/adr/ADR-25-devops-en-arquitectura-hexagonal.md). El resto de la automatización y los escenarios de fallo del [ADR-24](../../docs/adr/ADR-24-estrategia-de-pruebas.md) siguen pendientes.

## Compatibilidad de Flota

Desde la raíz del repositorio, con Git y Python 3.12 en un entorno virtual, ejecutar en PowerShell o Bash los mismos controles que en CI.

```sh
python -m pip install -r automations/integration/requirements.txt
python -m unittest discover -s automations/integration/tests -v
python -m automations.integration --base "$(git rev-parse origin/develop)"
```

Usar una referencia actualizada. El comando lee los tres [contratos de Flota](../../applications/services/fleet/src/main/resources/static/) mediante `git show` en el SHA indicado y los compara con los del árbol de trabajo. En una PR, el workflow usa el SHA de la rama de destino y examina el resultado de la integración que prepara GitHub. En un push a develop o main compara con el SHA anterior al push. Un SHA ausente, una revisión inaccesible o un contrato eliminado hacen fallar el control. Para una primera publicación sin referencia hay que revisar la línea base según [ADR-13](../../docs/adr/ADR-13-versionado-de-apis-y-contratos-abiertos.md).

| Comprobación | Ejemplos |
| --- | --- |
| OpenAPI 3.0 | Valida la especificación, las referencias locales y los ejemplos HTTP junto a su esquema. Admite rutas nuevas, parámetros opcionales y campos opcionales en respuestas abiertas. Detecta bajas de operaciones, cambios de tipo, permisos, campos obligatorios y códigos de respuesta. |
| AsyncAPI 2.6 de Flota | Comprueba el canal `{eventType}`, su operación, correlación, tipos y enlace al esquema. Es una comprobación específica del canal publicado. |
| JSON Schema draft-07 | Valida el esquema y los ejemplos de CloudEvents con ambas versiones en ambos sentidos. El esquema v1 está cerrado. Un campo nuevo, incluso opcional, puede romper al consumidor anterior. |

La salida indica el SHA y, ante una ruptura estructural, la ruta afectada. Las reglas conservadoras pueden rechazar otras modificaciones que requieran revisión. Si se necesita una ruptura, conservar v1 durante la transición y acordar el nuevo contrato, consumidores y retirada. Cambiar únicamente la versión mayor falla. La revisión debe comprobar además el incremento de versión adecuado y los cambios semánticos, por ejemplo el resultado de un reintento. Los controles estructurales se complementan con las pruebas Java de productores, consumidores y persistencia.

Los [ensayos](tests/test_fleet_contracts.py) modifican copias en memoria. Una eliminación deliberada de `Vehicle.status` debe producir un diagnóstico de incompatibilidad y añadir `Vehicle.color` opcional debe aceptarse. El trabajo `verify` falla si se incumple cualquiera de esas expectativas. La obligatoriedad de este trabajo para fusionar depende de la protección de la rama.
