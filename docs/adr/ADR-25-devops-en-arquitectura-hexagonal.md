# ADR-25: Automatización DevOps con puertos y adaptadores

- Estado: Aceptado. Implementación y verificación pendientes
- Fecha de registro: 2026-12-21, por Alba
- Fecha de aceptación: 2026-12-21, por el equipo (Alba, Néstor y Alejandro)
- Alcance: `automations/` y los workflows de `.github/workflows/`
- Relacionados: aplica a los scripts la regla del [ADR-16](ADR-16-arquitectura-hexagonal.md); concreta el [ADR-07](ADR-07-integracion-y-despliegue-continuos-portables.md); usa la estructura del [ADR-23](ADR-23-estructura-del-repositorio.md); ejecuta las pruebas del [ADR-24](ADR-24-estrategia-de-pruebas.md); respeta [ADR-06](ADR-06-infraestructura-como-codigo-modular.md) y [ADR-19](ADR-19-independencia-del-proveedor-cloud.md)

## Contexto

La automatización actual está en cinco workflows con unas 370 líneas de YAML. Los pasos de preparar Java, arrancar PostgreSQL y subir informes se repiten en varios. `history.yml` incluye además un recorrido completo sobre Compose escrito como comandos dentro del propio YAML.

Eso trae tres problemas:

- **No se puede probar antes de subirlo.** Un error en un paso se descubre haciendo push y esperando.
- **Mezcla decisiones con herramientas.** Qué servicios hay que construir y cómo se llama a Docker están en la misma línea.
- **Depende de GitHub Actions y crecería con AWS.** Sin una separación, cada script acabaría lleno de condiciones del tipo «si es local, si es AWS, si es develop».

Los servicios ya resolvieron un problema parecido con el ADR-16: el dominio no sabe si guarda en PostgreSQL o en memoria. El profesor pide aplicar el mismo criterio a los scripts.

## Conceptos

| Concepto | Qué es | Para qué sirve | Ejemplo en un servicio | Ejemplo en automations/ |
| --- | --- | --- | --- | --- |
| Dominio | Las reglas, sin herramientas | Que la regla se lea y se pruebe sola | Un vehículo asignado no se puede asignar otra vez | Una imagen se etiqueta con el SHA; no se despliega lo que no superó la integración |
| Caso de uso | El orden de los pasos | Contar qué se hace sin decir con qué | `RecordUserActivity` | «Entregar imágenes»: construir, publicar y anotar el digest |
| Puerto | Interfaz que declara lo que el caso de uso necesita | Poder cambiar la herramienta sin tocar el caso de uso | `UserHistoryRepository` | `ImageRegistry`: «publica esta imagen» |
| Adaptador de salida | Implementación de un puerto con una herramienta concreta | Encerrar los detalles en un sitio | El repositorio JDBC | `EcrRegistry` y `GhcrRegistry` |
| Adaptador de entrada | Lo que pone en marcha el caso de uso | Tener varias formas de lanzarlo | `HistoryController` | La línea de comandos |
| Composición | El punto donde se eligen y conectan los adaptadores | Que la elección esté en un solo lugar | `HistoryApplication` | `__main__.py` de cada etapa |
| Código espagueti | Código donde reglas, herramientas y condiciones están entrelazadas | Es lo que se evita: no se puede cambiar una parte sin romper otra | SQL dentro de un controlador | Un script con `if aws` repartidos por todo el fichero |

## Decisión

Los scripts de `automations/` se escriben en Python 3.12 y siguen la regla del ADR-16: las dependencias apuntan hacia dentro.

```text
GitHub Actions ─┐
                ├─> línea de comandos ─> caso de uso ─> puertos <─ adaptadores ─> Maven, Docker, Terraform, AWS
Terminal local ─┘        (inbound)       (application)              (outbound)
```

### Organización

```text
automations/
├── shared/                 reglas y puertos comunes: servicio, revisión, ejecutar un comando
├── integration/
│   ├── domain/             reglas de la etapa
│   ├── application/        casos de uso y puertos
│   ├── adapters/
│   │   ├── inbound/        línea de comandos
│   │   └── outbound/       Maven, unittest, Compose...
│   └── __main__.py         composición
├── delivery/               misma organización
├── deployment/             misma organización
├── monitoring/             misma organización
└── tests/                  pruebas con dobles de los puertos y reglas de dependencias
```

Las carpetas se llaman `inbound` y `outbound` porque `.gitignore` excluye cualquier carpeta llamada `out/`.

| Capa | Puede usar | No puede usar |
| --- | --- | --- |
| `domain` | Python estándar | Las demás capas, `subprocess`, `boto3`, variables de entorno |
| `application` | `domain` y sus propios puertos | Adaptadores, `subprocess`, `boto3`, nombres de herramientas |
| `adapters` | `application`, `domain` y su herramienta | Otros adaptadores; decidir reglas |
| `__main__.py` | Todo | Contener lógica: solo lee configuración y conecta |

Una etapa no importa a otra. Se comunican mediante artefactos: `delivery` publica una imagen con su digest y `deployment` recibe ese digest.

### Puertos y adaptadores por etapa

| Etapa | Puerto | Adaptadores | Qué oculta |
| --- | --- | --- | --- |
| integration | `BuildTool` | Maven wrapper; `unittest` para Python | Cómo se compila y prueba cada lenguaje |
| integration | `ChangeDetector` | Git | Cómo se sabe qué servicios han cambiado |
| integration | `TestEnvironment` | Compose; servicios ya arrancados por el CI | De dónde salen PostgreSQL y RabbitMQ |
| integration y delivery | `DocumentCompiler` | LaTeX en Docker | Cómo un `.tex` pasa a PDF |
| delivery | `ImageBuilder` | Docker Buildx | Cómo se construye una imagen |
| delivery | `ImageRegistry` | GHCR; ECR | Autenticación y dirección del registro |
| delivery | `ReleasePublisher` | Releases de GitHub | Cómo se adjunta un PDF a una versión |
| deployment | `DeploymentTarget` | Compose; Terraform con ECS | Cómo se pone una versión en marcha |
| deployment y monitoring | `HealthProbe` | HTTP sobre Actuator | Cómo se sabe si un servicio está sano |
| monitoring | `MetricSource` | API de gestión de RabbitMQ; CloudWatch con Boto3 | De dónde salen los mensajes en DLQ y los errores |
| monitoring | `AlertSink` | Consola; resumen de GitHub Actions | Dónde se avisa |

Solo se crea un puerto cuando hay una herramienta externa que aislar, como establece el ADR-16. No se crea una interfaz por clase.

### Ejemplo: entregar imágenes

```python
# delivery/application/ports.py
class ImageBuilder(Protocol):
    def build(self, service: Service, revision: Revision) -> BuiltImage: ...


class ImageRegistry(Protocol):
    def publish(self, image: BuiltImage) -> PublishedImage: ...


# delivery/application/deliver_images.py
class DeliverImages:
    def __init__(self, builder: ImageBuilder, registry: ImageRegistry) -> None:
        self._builder = builder
        self._registry = registry

    def run(self, services: list[Service], revision: Revision) -> list[PublishedImage]:
        return [self._deliver(service, revision) for service in services]

    def _deliver(self, service: Service, revision: Revision) -> PublishedImage:
        return self._registry.publish(self._builder.build(service, revision))
```

`Protocol` es la forma de Python de declarar una interfaz. El caso de uso no menciona Docker, GitHub ni AWS. En la P12 estos mismos pasos (obtener la dirección del repositorio, iniciar sesión, construir y subir) estaban en un bloque de Bash dentro del workflow. Pasar de GHCR a ECR consiste en conectar otro adaptador en `__main__.py`.

En una prueba se conecta un registro falso que guarda las imágenes en una lista. Así se comprueba que cada imagen lleva el SHA correcto sin construir ni subir nada.

### Los workflows

Los ficheros de `.github/workflows/` se quedan en su ruta, la única que lee GitHub, y se reducen a tres responsabilidades: cuándo se ejecuta, con qué permisos y secretos, y qué comando llama.

```yaml
- run: python -m automations.integration verify --service history
```

El mismo comando funciona en una terminal. Dentro del YAML no se admiten condiciones de negocio ni bloques largos de comandos.

| Workflow actual | Qué pasa a los scripts |
| --- | --- |
| `domains.yml` | `integration verify --all`, más la validación de Compose |
| `identity.yml`, `history.yml`, `fleet-ci.yml`, `rides.yml` | `integration verify --service ...` con PostgreSQL y RabbitMQ reales |
| Construcción de imágenes de `identity.yml` y `rides.yml` | `delivery images` |
| Recorrido completo del job `compose` de `history.yml` | `deployment up --environment local` y una prueba de humo |

Los nombres de los controles se conservan durante el cambio, porque la protección de rama de la incidencia #16 dependerá de ellos.

### Reglas comunes

- **Idempotencia.** Repetir un script no duplica ni rompe nada, como `terraform apply` sin cambios.
- **Fallo visible.** Si un paso falla, el script termina con código distinto de cero y dice qué paso fue. No se ocultan errores.
- **Secretos.** Se leen de variables de entorno en los adaptadores, nunca como argumentos ni en el código, y no se escriben en los registros. En el CI vienen de GitHub Secrets.
- **AWS con Boto3**, como en la P5 y la P6. Los recursos los crea Terraform, no los scripts.
- **Autorización.** Desplegar en AWS y borrar recursos requiere una aprobación explícita. `deployment` muestra el plan de Terraform antes de aplicarlo, y ningún script borra volúmenes o bases por defecto.
- **Dependencias mínimas.** Biblioteca estándar y Boto3, para que ejecutarlos no exija preparar un entorno complejo.

## Alternativas

- **Mantener los pasos en YAML.** Es lo visto en la P12 y basta para un servicio. Con 14 servicios, dos registros y dos entornos, se repite y no se puede probar en local.
- **Scripts de Bash.** Se han usado en clase y sirven para secuencias cortas. No tienen interfaces, son difíciles de probar y en Windows necesitan WSL o Git Bash.
- **Java, como los servicios.** Permitiría reutilizar ArchUnit, pero habría que compilar la herramienta que compila el proyecto.
- **Makefile.** Es útil como lista de atajos, pero no separa reglas de herramientas y no viene instalado en Windows.
- **Jenkins o AWS CodePipeline.** Cambian quién dispara los pasos, no cómo están organizados. CodePipeline ataría el flujo a AWS, en contra del ADR-19.
- **Una única carpeta de puertos y adaptadores para las cuatro etapas.** Evita repetir nombres, pero `monitoring` acabaría dependiendo de lo que necesita `delivery`.

## Consecuencias

- Los mismos comandos se ejecutan en un equipo y en el CI, como pide el ADR-07.
- Cambiar de registro o de entorno afecta a un adaptador.
- Los scripts pasan a ser código que hay que probar, revisar y mantener.
- Hay más ficheros que en un script único. Para una operación de un solo paso basta un caso de uso pequeño, sin capas vacías.
- El equipo necesita Python 3.12, que ya usa en `lambdas/` y en las prácticas.
- La migración es gradual: un workflow cada vez, y el anterior se retira cuando el nuevo da el mismo resultado.

## Origen de cada elección

| Elección | Origen |
| --- | --- |
| Pipeline visible y reproducible, comandos versionados, sin secretos en los registros | Enunciado, apartado 10 |
| GitHub Actions, imagen con el SHA, ECR, Terraform y GitHub Secrets | Clase: P12 |
| Python y Boto3 para hablar con AWS | Clase: P5 y P6 |
| Un script de Python por etapa, ejecutados en orden | Clase: P8 (`extract`, `load`, `transform`, `datamarts`) |
| Decisión manual antes de desplegar | Clase: Automatización del ciclo de vida, p. 53 |
| Puertos y adaptadores en los scripts de DevOps | Propuesta del profesor, según el ADR-16 del equipo |
| Python en lugar de Bash, los nombres de los puertos y la prueba de importaciones | Sugerencia propia |

## Verificación y seguimiento

Aplicación parcial en [integración](../../automations/integration/README.md). El comparador de contratos y CH-FLT-01 separan las reglas de los adaptadores. Hay pruebas de importaciones y del ensayo con dobles. La decisión se considera aplicada cuando:

- Una prueba lee las importaciones de cada módulo con `ast`, de la biblioteca estándar, y falla si `domain` o `application` usan un adaptador, `subprocess` o `boto3`. Es el equivalente a ArchUnit que el ADR-16 pide para Python.
- Una infracción introducida a propósito hace fallar esa prueba.
- Los casos de uso se prueban con dobles, sin Docker, red ni AWS.
- `integration verify` da el mismo resultado en local y en GitHub Actions para el mismo commit.
- La misma imagen se publica en GHCR y en ECR con el mismo digest, sin cambiar el caso de uso.
- Ningún workflow contiene lógica más allá de disparar, dar permisos y llamar a un script.

El primer incremento es `integration/`, porque sustituye algo que ya funciona y permite comparar resultados. Revisar la decisión después de `delivery/`: si los puertos no han evitado cambios en los casos de uso, se simplifica.
