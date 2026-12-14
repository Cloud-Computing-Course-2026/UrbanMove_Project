# Arquitectura: vista de contexto (C4, nivel 1)

Diagrama hecho con [Structurizr DSL](https://docs.structurizr.com/dsl) en `workspace.dsl`. Enseña quién usa UrbanMove
(usuario, técnico de mantenimiento y administrador) y con qué sistemas externos habla.

Lo dibujado con línea discontinua (etiqueta `Planificado`) lo pide el enunciado, pero todavía no está en el código: los
vehículos que envían telemetría y el canal de avisos, los dos simulados.

## Verlo en Windows

Con Docker Desktop abierto, desde la raíz del repositorio en PowerShell:

```powershell
docker run -it --rm -p 8080:8080 -v "${PWD}/docs/architecture:/usr/local/structurizr" structurizr/structurizr local
```

Abre <http://localhost:8080> y entra en *Diagrams*. Al guardar `workspace.dsl`, recarga la página. Se para con `Ctrl+C`.

Structurizr crea `.structurizr/` y `workspace.json` al arrancar. Son ficheros generados y no se suben (están en
`.gitignore`).

## Comprobar que no hay errores

```powershell
docker run --rm -v "${PWD}/docs/architecture:/w" structurizr/structurizr validate -workspace /w/workspace.dsl
```
