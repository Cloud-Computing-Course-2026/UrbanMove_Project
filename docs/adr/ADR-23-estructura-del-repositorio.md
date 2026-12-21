# ADR-23: Estructura del repositorio por ciclo de vida

- Estado: Aceptado. Carpetas migradas; entrega, despliegue y monitorización pendientes
- Fecha de registro: 2026-12-21, por Alba
- Fecha de aceptación: 2026-12-21, por el equipo (Alba, Néstor y Alejandro)
- Alcance: Todo el monorepo: carpetas raíz, POM, Dockerfile, Compose, workflows y documentación
- Relacionados: concreta la ubicación de la infraestructura del [ADR-06](ADR-06-infraestructura-como-codigo-modular.md) y el flujo del [ADR-07](ADR-07-integracion-y-despliegue-continuos-portables.md); se completa con [ADR-24](ADR-24-estrategia-de-pruebas.md) y [ADR-25](ADR-25-devops-en-arquitectura-hexagonal.md)

## Contexto

El repositorio es un monorepo, como recomienda el enunciado (apartado 10). Hoy conviven en la raíz el código (`services/`, `lambdas/`, `clients/`, `libs/`), la infraestructura (`infra/`), un script suelto (`scripts/InitEnv.java`) y la documentación (`docs/`). Hay cuatro problemas:

- **La automatización no tiene sitio propio.** Los pasos de compilar, probar y construir imágenes están escritos dentro de los cinco ficheros de `.github/workflows/`. Para repetirlos en un equipo hay que copiar comandos del YAML.
- **La entrega está incompleta.** Dos workflows construyen una imagen y la descartan al terminar. Ninguna llega a un registro, así que no hay nada que desplegar.
- **No existe despliegue automatizado.** Compose se arranca a mano y Terraform sigue pendiente (ADR-06).
- **La memoria no se puede generar.** El enunciado (apartado 13) exige un PDF final y `docs/memoria.md` es solo un índice.

El profesor propone separar aplicaciones, automatizaciones y documentos, distinguir las fuentes de lo que se genera y no subir ningún PDF al repositorio.

## Conceptos

El temario presenta el ciclo de vida como una cadena: implementar, probar, empaquetar, desplegar y monitorizar (Automatización del ciclo de vida, p. 33). Cada carpeta corresponde a un tramo de esa cadena.

| Concepto | Qué es | Para qué sirve | En UrbanMove |
| --- | --- | --- | --- |
| Integración continua | Compilar y probar cada cambio al subirlo (p. 34 y 37-47) | Detectar un fallo cuando el cambio aún es pequeño | Lo que hacen `domains.yml`, `identity.yml`, `history.yml`, `fleet-ci.yml` y `rides.yml` |
| Artefacto | Resultado construido y versionado a partir del código | Desplegar exactamente lo que se probó, sin recompilar | La imagen de `history-service` o el PDF de la memoria |
| Entrega continua | Construir y guardar artefactos listos para desplegar (p. 35 y 52-56) | Tener siempre una versión que se pueda poner en marcha | Hoy falta: las imágenes se construyen y se pierden |
| Despliegue | Poner un artefacto en marcha en un entorno. «Entrega no es lo mismo que despliegue» (p. 55) | Que alguien pueda usar el sistema | `docker compose up` en local; ECS con Terraform en AWS |
| Monitorización | Vigilar lo desplegado | Enterarse de un fallo antes que el usuario | Actuator, colas de mensajes fallidos y, en AWS, CloudWatch como en la P11 |
| Registro de imágenes | Almacén de imágenes Docker con etiquetas (P7) | Compartir la misma imagen entre el CI y los entornos | ECR en AWS y GHCR en desarrollo |
| Infraestructura como código | Describir los recursos en ficheros versionados (P4, p. 3) | Reproducir un entorno sin pasos manuales | Compose y los ficheros `init-*` hoy; Terraform según el ADR-06 |

## Decisión

```text
UrbanMove_Project/
├── applications/
│   ├── pom.xml, mvnw, mvnw.cmd, .mvn/
│   ├── services/          14 microservicios Java
│   ├── lambdas/           funciones y consumidores Python
│   ├── clients/           app de usuarios, app de mantenimiento y dashboard
│   ├── libs/              código compartido
│   └── infrastructure/    inicialización de bases, imágenes base y Terraform
├── automations/
│   ├── integration/       compilar y probar
│   ├── delivery/          construir y guardar artefactos
│   ├── deployment/        ponerlos en marcha en un entorno
│   └── monitoring/        vigilar lo desplegado
├── documents/             fuentes LaTeX
├── docs/                  documentación viva en Markdown
├── out/                   generado, ignorado por git
├── distribution/          publicable, ignorado por git
├── .github/workflows/     disparadores
├── docker-compose.yml, compose.rides.yaml, .env.example
└── README.md, AGENTS.md
```

### applications/

Contiene lo que se ejecuta y la descripción de los recursos que necesita. Dentro se conservan los nombres `services/` y `lambdas/` que recomienda el enunciado.

El POM padre y el wrapper de Maven entran también en `applications/`. Así la carpeta es un árbol completo: los módulos siguen encontrando a su padre en `../../pom.xml` y los Dockerfile siguen copiando `services/<servicio>/...`, porque lo que cambia es el directorio de construcción. Se evita reescribir los 14 POM y los Dockerfile de los servicios.

`infra/` pasa a llamarse `infrastructure/`, el nombre que ya fijó el ADR-06 y que usa la P12. Los módulos Terraform se crearán ahí con el árbol del ADR-06.

### automations/

Contiene cómo se construye, entrega, despliega y vigila el sistema. La diferencia con `infrastructure/` es la siguiente: **`infrastructure/` describe qué recursos existen y `automations/` contiene los pasos que los aplican.** Un fichero `.tf` va en `infrastructure/`; el script que ejecuta `terraform plan` y `apply` va en `automations/deployment/`.

| Carpeta | Entrada | Qué hace | Salida | Cuándo |
| --- | --- | --- | --- | --- |
| `integration/` | Un commit | Compila, valida estilo, ejecuta las pruebas del ADR-24, comprueba Compose y compila la memoria | Resultado e informes | En cada push y PR |
| `delivery/` | Un commit que ha superado la integración | Construye las imágenes con el SHA del commit y las sube al registro; genera los PDF y los publica | Imágenes y PDF guardados. No arranca nada | Push a develop y main; PDF al crear una versión |
| `deployment/` | Una imagen ya guardada y un entorno | Arranca Compose, o aplica Terraform y actualiza ECS; espera a que los servicios estén sanos | Entorno en marcha | Local bajo demanda; AWS con aprobación |
| `monitoring/` | Un entorno en marcha | Consulta salud, errores y mensajes en las DLQ, y avisa | Informe y alertas | Tras desplegar y de forma periódica |

Todo paso se ejecuta con un script versionado que funciona igual en un equipo y en GitHub Actions. Si una operación obliga a pulsar un botón en una consola, falta un script. Su organización interna está en el ADR-25.

### Dónde guarda delivery las imágenes

- **GHCR** (GitHub Container Registry) recibe las imágenes de develop y main. Se autentica con el token que GitHub da a cada ejecución y no necesita credenciales de AWS.
- **ECR** recibe la misma imagen cuando se va a desplegar en AWS, como en la P7 y la P12. Se copia sin reconstruirla y se comprueba que el digest coincide.

El digest es la huella del contenido de la imagen: si cambia un byte, cambia. Comparar el digest demuestra que en AWS se ejecuta lo que se probó, como exige el ADR-06. Las credenciales de AWS Academy caducan con cada sesión; con un solo registro en ECR, la entrega fallaría siempre que no hubiera una sesión abierta.

### documents/, out/ y distribution/

| Carpeta | Contenido | Ejemplo | En git |
| --- | --- | --- | --- |
| `documents/` | Solo fuentes LaTeX | `documents/memoria/memoria.tex` y un `.tex` por capítulo | Sí |
| `out/` | Todo lo que genera la compilación, incluidos auxiliares y registros | `out/memoria/memoria.pdf`, `memoria.log` | No |
| `distribution/` | Solo lo que se publica, con nombre y versión | `distribution/urbanmove-memoria-v1.0.0.pdf` | No |

LaTeX es un lenguaje de texto que se compila a PDF. Como la fuente es texto, git muestra qué línea cambió y tres personas pueden trabajar en capítulos distintos. Un PDF es binario: cada versión se guardaría entera y no se podría revisar en una PR.

`out/` y `distribution/` se separan porque la compilación genera ficheros que nadie debe recibir. El script copia a `distribution/` solo lo revisado y lo sube como *asset* de un *release* de GitHub. Un release es una versión del repositorio asociada a una etiqueta (`v1.0.0`) y un asset es un fichero adjunto a ella. El PDF entregado queda ligado al commit exacto del que salió.

`docs/` se mantiene en Markdown con las ADR, la arquitectura, los contratos y las guías, porque se leen en GitHub y cambian con el código. La memoria resume y cita esas fuentes. Las capturas siguen en `docs/evidence/` y la memoria las incluye desde ahí.

### Qué ocurre con lo que ya existe

| Hoy | Destino | Motivo |
| --- | --- | --- |
| `services/`, `lambdas/`, `clients/`, `libs/` | `applications/` | Son la aplicación |
| `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/` | `applications/` | Compilan solo lo que hay dentro |
| Dockerfile de cada servicio | Se mueven con su servicio | Cada servicio es dueño de cómo se empaqueta |
| `infra/*.Dockerfile`, `init.sql`, `init-domains.sh`, `init-mongo.js`, `init-s3.sh` | `applications/infrastructure/` | Definen el entorno: se copian dentro de las imágenes |
| `infra/migrate_domains.py`, `scripts/InitEnv.java` | `automations/deployment/` | Son pasos que se ejecutan para preparar un entorno |
| `docker-compose.yml`, `compose.rides.yaml`, `.env.example` | Raíz, sin moverse | Ver a continuación |
| `.github/workflows/*.yml` | Sin moverse | GitHub solo los lee en esa ruta. Se reducen a disparar scripts (ADR-25) |
| `docs/memoria.md` | `documents/memoria/memoria.tex` | Es el documento que se entrega en PDF |
| Resto de `docs/` | Sin moverse | Documentación viva |

**Compose se queda en la raíz** por tres motivos. El enunciado pide levantar el sistema con un único flujo como `docker compose up`. Compose lee el `.env` del directorio del proyecto. Y `compose.rides.yaml` no fija el nombre de sus volúmenes: Compose les antepone el nombre de la carpeta, de modo que moverlo crearía volúmenes vacíos y la demo de Viajes parecería haber perdido sus datos.

## Rutas que se rompen

| Dónde | Cambio necesario |
| --- | --- |
| `docker-compose.yml` | `context: .` pasa a `./applications` y `./services/users` y `./services/rentals` a `./applications/services/...`. Las líneas `dockerfile: services/...` no cambian; las de `infra/` pasan a `infrastructure/` |
| `compose.rides.yaml` | `./services/rentals` pasa a `./applications/services/rentals` |
| Tres Dockerfile de `infra/` | Sus `COPY infra/...` pasan a `COPY infrastructure/...` |
| POM raíz | Sin cambios en `<modules>`. Se actualiza la descripción |
| POM de los servicios | Sin cambios: `../../pom.xml` sigue siendo válido. Usuarios y Viajes tienen otro padre y no dependen de esa ruta |
| Cinco workflows | Filtros `paths`, `working-directory`, rutas de informes y JAR, caché de Maven y llamada a `mvnw` |
| `.gitignore` | Añadir `/distribution/`, corregir la excepción de `.mvn/wrapper/` y dejar de ignorar `.terraform.lock.hcl`, que debe versionarse |
| `docs/`, `README.md`, ADR y README de servicios | Enlaces relativos: más de 60 apuntan a las carpetas que se mueven, y los README de servicio que enlazan `docs/` suben un nivel más |
| `docs/migracion-dominios.md` | Los comandos `python infra/migrate_domains.py` pasan a `python automations/deployment/migrate_domains.py` |
| `AGENTS.md` | Rutas de `services/` y `lambdas/` |
| Comandos del equipo | `./mvnw` se ejecuta desde `applications/` |
| Tarjetas del kanban | Las que enlazan `blob/develop/services/...`. Cada responsable actualiza las suyas |

## Migración en una sola PR

Se hace en una PR porque un estado intermedio, con parte de los módulos movidos, no compila. La PR mueve y corrige rutas, pero **no cambia comportamiento**: si algo falla, la causa solo puede ser una ruta.

1. **Preparar.** Acordar fecha con el equipo y fusionar o pausar las PR abiertas. Registrar la referencia: pruebas ejecutadas, omitidas y workflows en verde.
2. **Commit 1, mover.** Solo `git mv`, sin editar contenido, para que git reconozca los renombrados y `git log --follow` conserve la historia.
3. **Commit 2, código y configuración.** Compose, Dockerfile de infraestructura, workflows y `.gitignore`.
4. **Commit 3, documentación.** Enlaces, `README.md`, `AGENTS.md` y guías.
5. **Commit 4, carpetas nuevas.** Un README en cada carpeta de `automations/` con su responsabilidad, y el esqueleto de la memoria en `documents/`.
6. **Verificar** los criterios de este ADR y fusionar con commit de fusión, sin *squash*, para conservar el commit de renombrados.
7. **Después.** Cada miembro integra develop en sus ramas con `git merge`. Git sigue los ficheros renombrados y puede marcar como conflicto los ficheros nuevos creados en las rutas antiguas. En cada equipo quedarán carpetas `target/` en las rutas viejas, que se borran tras comprobar que no contienen nada más.

**Reversión:** revertir el commit de fusión. No se tocan bases de datos, volúmenes ni contratos.

## Alternativas

- **Mantener la estructura actual.** Evita la migración, pero la automatización sigue repartida entre los YAML y no distingue entrega de despliegue.
- **Usar `services/` como raíz de aplicaciones.** Mueve menos ficheros. Mezcla microservicios con infraestructura y clientes bajo un nombre que solo describe a los primeros.
- **Mover solo `services/` y dejar el POM en la raíz.** Obliga a cambiar los módulos, el `relativePath` de los 12 que usan el padre común y las rutas de sus Dockerfile, sin ninguna ventaja.
- **Pasar todo `docs/` a LaTeX.** Las ADR dejarían de leerse en GitHub y en las PR, y se romperían sus enlaces.
- **Subir los PDF al repositorio.** Aumenta el tamaño de la historia con binarios que no se pueden revisar y pueden no coincidir con su fuente.
- **Varios repositorios.** El enunciado lo permite si se justifica, pero obligaría a versionar contratos y servicios por separado.

## Consecuencias

- Cada carpeta responde a una pregunta: qué se ejecuta, cómo se automatiza y qué se entrega.
- Lo generado nunca se confunde con la fuente.
- Las rutas son un nivel más largas y todo el equipo cambia de hábitos a la vez.
- La migración afecta a módulos de los tres miembros, por lo que la fecha se acuerda entre todos.
- Compilar la memoria exige LaTeX. El CI usará una imagen Docker con una versión fijada, para que nadie tenga que instalarlo.
- El árbol del ADR-06 se lee desde `applications/infrastructure/`. Sus recursos y criterios INF no cambian.

## Origen de cada elección

| Elección | Origen |
| --- | --- |
| Monorepo con carpetas por servicio, un único flujo de arranque y PDF final | Enunciado, apartados 10 y 13 |
| Separar integración, entrega, despliegue y monitorización | Clase: Automatización del ciclo de vida, p. 33-35 y 52-56 |
| Imagen etiquetada con el SHA, ECR, Terraform y secretos en GitHub Secrets | Clase: P7 y P12 |
| Nombres de carpetas, LaTeX, `out/`, `distribution/` y publicación en un release | Propuesta del profesor |
| POM y wrapper dentro de `applications/`, Compose en la raíz y mantener `docs/` | Sugerencia propia |
| GHCR como registro de desarrollo e imagen Docker de LaTeX | Sugerencia propia: no se ha visto en clase |

## Verificación y seguimiento

La migración de carpetas se hace en la incidencia #52. Quedan pendientes los scripts de `automations/` (ADR-25), la publicación en GHCR y ECR y la generación del PDF. La PR de migración se acepta si:

- `./mvnw -B -ntp clean verify` pasa desde `applications/` con el mismo número de pruebas ejecutadas y omitidas que antes. El 21 de diciembre de 2026 fueron 191 pruebas, 0 fallos y 51 omitidas en local.
- Los cinco workflows pasan, y un cambio en un servicio sigue disparando el suyo.
- `docker compose --profile domains --profile rentals-demo config` es válido, el sistema arranca con los volúmenes anteriores y conserva sus datos.
- No quedan enlaces relativos rotos en ningún Markdown.
- `git log --follow` muestra la historia de un fichero movido.
- `git ls-files` no devuelve ningún PDF ni nada bajo `out/` o `distribution/`.

Revisar la decisión al añadir los módulos Terraform del ADR-06.
