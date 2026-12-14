# ADR-19 — Independencia del proveedor cloud

| Campo | Valor |
|---|---|
| **Estado** | **Aprobado** |
| **Área** | Transversal |
| **Principios** | Cloud Agnostic, Loose Coupling, Open Standards |
| **Relacionados** | ADR-01 a ADR-18 |

### Contexto

UrbanMove se desplegará inicialmente en AWS, pero debe evitar dependencia estructural del proveedor y permitir la sustitución de infraestructura y servicios.

### Decisión

Adoptar arquitectura independiente del proveedor cloud basada en estándares abiertos, contenedores portables, contratos explícitos y adaptadores sustituibles.

| Elemento | Restricción arquitectónica |
|---|---|
| Dominio | Sin dependencias de SDK cloud ni frameworks de infraestructura |
| Aplicación | Dependencia de puertos y contratos, no de proveedores |
| Infraestructura | SDK propietarios solo dentro de adaptadores y componentes específicos |
| Contenedores | Imágenes compatibles con OCI |
| Configuración | Exteriorizada respecto al código |
| Datos | Exportables y migrables |
| Comunicaciones | Contratos abiertos |
| Identidad | Estándares interoperables como OIDC |
| Aprovisionamiento | Módulos Terraform por proveedor |
| Observabilidad | Instrumentación abierta e independiente del destino |
| Pruebas | Ejecutables sin cuenta cloud y repetibles en AWS |

**Dirección de dependencias:** infraestructura → puertos de aplicación → dominio. El dominio no conoce las implementaciones de infraestructura.

### Alternativas consideradas

| Alternativa | Valoración |
|---|---|
| Arquitectura AWS nativa | Menos esfuerzo inicial, mayor dependencia |
| Arquitectura cloud agnostic | Mejor portabilidad, más esfuerzo de abstracción; **seleccionada** |
| Multicloud simultánea | Mayor complejidad y coste sin necesidad inicial |

Ser *cloud agnostic* no obliga a operar simultáneamente en varios clouds; significa poder sustituirlos con esfuerzo controlado.

### Justificación

Favorece independencia tecnológica, pruebas locales, negociación futura de costes y preservación del dominio frente a cambios de proveedor.

### Consecuencias

Más trabajo inicial de diseño, adaptadores y pruebas de compatibilidad. La portabilidad no implica equivalencia automática: migrar puede exigir adaptar infraestructura, configurar servicios y transformar datos.

### Criterio de aceptación

Superar las mismas pruebas de aceptación en dos entornos diferentes sin modificar las capas de dominio y aplicación; los cambios se limitarán a adaptadores, configuración, despliegue y migración de datos.

## Documentación relacionada

Aplican los [principios generales](../arquitectura.md#principios-generales). El [índice ADR](README.md) reúne las decisiones y sus estados. Consultar la [matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica) y las [comprobaciones de portabilidad](../pruebas-y-demostracion.md#comprobaciones-de-portabilidad).
