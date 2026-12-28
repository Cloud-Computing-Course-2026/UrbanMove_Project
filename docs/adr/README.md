# Registro de decisiones arquitectónicas de UrbanMove

Cada fichero ADR es la fuente de su decisión. El registro reúne 26 decisiones. Están aceptados ADR-01, ADR-02, ADR-06, ADR-13, ADR-14, ADR-16, ADR-17, ADR-20, ADR-21, ADR-22, ADR-23, ADR-24, ADR-25 y ADR-26. ADR-19 está aprobado. Siguen propuestos ADR-03 a ADR-05, ADR-07 a ADR-12, ADR-15 y ADR-18.

Los ADR-20 y ADR-21 conservan decisiones específicas de Viajes adicionales a las decisiones ADR-01 a ADR-19. La reorganización documental se realizó el 14 de diciembre de 2026.

El 15 de diciembre de 2026 se acepta ADR-06 para Docker local y AWS, con ECS Fargate para cargas permanentes y Lambda para las funciones puntuales. Su aceptación fija el diseño de infraestructura; Terraform y los criterios INF-01 a INF-12 siguen pendientes de implementación y verificación. No modifica el estado de los demás ADR.

## Decisiones

| ADR | Título | Estado |
| --- | --- | --- |
| [ADR-01](ADR-01-microservicios-y-contenerizacion-portable.md) | Microservicios y contenerización portable | Aceptado, implementación y verificación pendientes |
| [ADR-02](ADR-02-persistencia-poliglota-y-arquitectura-de-datos-portable.md) | Persistencia políglota y arquitectura de datos portable | Aceptado, implementación y verificación pendientes |
| [ADR-03](ADR-03-comunicacion-mediante-apis-y-eventos.md) | Comunicación mediante APIs y eventos | Propuesto, pendiente de ratificación |
| [ADR-04](ADR-04-minimo-privilegio-y-proteccion-de-datos.md) | Mínimo privilegio y protección de datos | Propuesto, pendiente de ratificación |
| [ADR-05](ADR-05-observabilidad-mediante-estandares-abiertos.md) | Observabilidad mediante estándares abiertos | Propuesto, pendiente de ratificación |
| [ADR-06](ADR-06-infraestructura-como-codigo-modular.md) | Infraestructura como código modular | Aceptado el 15 de diciembre de 2026; implementación y verificación pendientes |
| [ADR-07](ADR-07-integracion-y-despliegue-continuos-portables.md) | Integración y despliegue continuos portables | Propuesto, pendiente de ratificación |
| [ADR-08](ADR-08-consistencia-y-transacciones-distribuidas.md) | Consistencia y transacciones distribuidas | Propuesto, pendiente de ratificación |
| [ADR-09](ADR-09-resiliencia-y-tolerancia-a-fallos.md) | Resiliencia y tolerancia a fallos | Propuesto, pendiente de ratificación |
| [ADR-10](ADR-10-autenticacion-y-autorizacion-federadas.md) | Autenticación y autorización federadas | Propuesto, pendiente de ratificación |
| [ADR-11](ADR-11-integracion-iot-y-simulacion-de-vehiculos.md) | Integración IoT y simulación de vehículos | Propuesto, pendiente de ratificación |
| [ADR-12](ADR-12-alta-disponibilidad-y-recuperacion-ante-desastres.md) | Alta disponibilidad y recuperación ante desastres | Propuesto, pendiente de ratificación |
| [ADR-13](ADR-13-versionado-de-apis-y-contratos-abiertos.md) | Versionado de APIs y contratos abiertos | Aceptado el 16 de diciembre de 2026. Implantación y verificación pendientes |
| [ADR-14](ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md) | Ciclo de vida de reservas y alquileres | Aceptado el 16 de diciembre de 2026. Implantación y verificación pendientes |
| [ADR-15](ADR-15-monedero-con-retencion-y-liquidacion.md) | Monedero con retención y liquidación | Propuesto, pendiente de ratificación |
| [ADR-16](ADR-16-arquitectura-hexagonal.md) | Arquitectura hexagonal | Aceptado el 16 de diciembre de 2026. Implantación y verificación pendientes |
| [ADR-17](ADR-17-propiedad-y-aislamiento-de-datos.md) | Propiedad y aislamiento de datos | Aceptado, implementación y verificación pendientes |
| [ADR-18](ADR-18-descubrimiento-y-comunicacion-interna-portable.md) | Descubrimiento y comunicación interna portable | Propuesto, pendiente de ratificación |
| [ADR-19](ADR-19-independencia-del-proveedor-cloud.md) | Independencia del proveedor cloud | Aprobado |
| [ADR-20](ADR-20-conservar-la-tarifa-al-iniciar-cada-viaje.md) | Conservar la tarifa al iniciar cada viaje | Aceptado, con el alcance del registro original |
| [ADR-21](ADR-21-organizacion-de-viajes-por-responsabilidad.md) | Organización de Viajes por responsabilidad | Aceptado, con el alcance del registro original |
| [ADR-22](ADR-22-historial-como-microservicio-independiente.md) | Historial como microservicio independiente | Aceptado el 20 de diciembre de 2026. Primer incremento implementado, historial de vehículo pendiente |
| [ADR-23](ADR-23-estructura-del-repositorio.md) | Estructura del repositorio por ciclo de vida | Aceptado el 21 de diciembre de 2026. Carpetas migradas, automatización pendiente |
| [ADR-24](ADR-24-estrategia-de-pruebas.md) | Estrategia de pruebas, cobertura y fallos provocados | Aceptado el 21 de diciembre de 2026. CH-FLT-01 y CH-FLT-02 verificados en Docker local. Aplicación parcial |
| [ADR-25](ADR-25-devops-en-arquitectura-hexagonal.md) | Automatización DevOps con puertos y adaptadores | Aceptado el 21 de diciembre de 2026. Primeros controles y ensayo de Flota en integración. Aplicación parcial |
| [ADR-26](ADR-26-gestion-y-estimacion-de-costes-cloud.md) | Gestión y estimación de costes cloud (FinOps) | Aceptado el 28 de diciembre de 2026. Pendientes estimación, automatización y seguimiento del gasto |


## Criterio adoptado

Se adoptan 14 dominios: los 13 del ADR-01 y Historial, separado por el [ADR-22](ADR-22-historial-como-microservicio-independiente.md). Se adoptan también persistencia políglota y tres marts del ADR-02, y propiedad exclusiva de datos del ADR-17. El lago conserva raw/, trusted/ y curated/. Los marts pueden usar almacenamiento relacional o un motor analítico propio de Analítica. El código se organiza en 14 módulos. El inventario previo de 15 carpetas está consolidado en los dominios receptores. La [guía de migración](../migracion-dominios.md) conserva el procedimiento para los almacenes anteriores.

ADR-06 adopta módulos Terraform por destino y configuraciones local, aws-dev y aws-prod. El inventario de recursos, los límites de propiedad y los criterios de aceptación permanecen en su fichero canónico. El [plan de implementación](../plan-implementacion.md) secuencia las entregas y sus dependencias.

El 16 de diciembre de 2026 se aceptan [ADR-13](ADR-13-versionado-de-apis-y-contratos-abiertos.md) para contratos y evolución compatible, [ADR-14](ADR-14-ciclo-de-vida-de-reservas-y-alquileres.md) para exclusión y ciclos de movilidad y [ADR-16](ADR-16-arquitectura-hexagonal.md) para límites de dominio, aplicación y adaptadores. La [evidencia exigida](../pruebas-y-demostracion.md#verificación-de-contratos-estados-y-dependencias) se recogerá por incremento. La aceptación de estas decisiones no ratifica la estrategia de sagas, los permisos concretos ni los contratos de servicio aún propuestos.

El 21 de diciembre de 2026 el equipo acepta [ADR-23](ADR-23-estructura-del-repositorio.md) para la estructura del repositorio, [ADR-24](ADR-24-estrategia-de-pruebas.md) para las pruebas y [ADR-25](ADR-25-devops-en-arquitectura-hexagonal.md) para los scripts de automatización. Los umbrales de cobertura y los scripts se incorporan en entregas posteriores. Su aceptación no ratifica ADR-07 ni ADR-09.

## Mantenimiento

El registro canónico contiene un único fichero por identificador ADR. Las guías y notas técnicas enlazan esa fuente. Las notas específicas de servicios describen la implementación y se mantienen vinculadas a las decisiones comunes.

Asignar el siguiente número libre a cada nueva decisión. Registrar contexto, estado, alternativas, consecuencias y verificación mediante la [plantilla](plantilla.md). Al reemplazar decisiones, enlazar ambos registros y conservar su historia.

## Contexto y guías comunes

- [Principios y catálogo de dominios](../arquitectura.md#principios-generales).
- [Matriz de sustitución tecnológica](../despliegue.md#matriz-de-sustitución-tecnológica).
- [Entornos y comprobaciones de portabilidad](../pruebas-y-demostracion.md#entornos-de-referencia-para-validar-portabilidad).

La tabla de decisiones identifica las propuestas que quedan por ratificar. La adopción del diseño y la evidencia de ejecución se registran por separado.
