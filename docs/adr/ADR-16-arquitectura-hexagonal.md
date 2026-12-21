# ADR-16 — Arquitectura hexagonal

| Campo | Valor |
| --- | --- |
| Estado | Aceptado el 16 de diciembre de 2026. Adopción incremental y pruebas pendientes |
| Alcance | Servicios Java y separación equivalente en los procesos Python |
| Relacionados | ADR-01, ADR-06, ADR-13, ADR-14, ADR-17, ADR-19, ADR-20 y ADR-21 |

## Contexto

Los servicios deben conservar sus reglas al cambiar de proveedor, transporte o persistencia. Flota ya expone un puerto, pero el adaptador JDBC todavía decide parte de las transiciones. Viajes conserva dependencias de Spring y JPA documentadas en ADR-21. Nombrar paquetes por capas resulta insuficiente para asegurar el aislamiento.

## Decisión

Las dependencias apuntan hacia el interior. El dominio ignora la aplicación y la infraestructura. La aplicación usa el dominio y declara los puertos que necesita. Los adaptadores dependen de esos contratos. El arranque selecciona y conecta las implementaciones por configuración externa.

| Responsabilidad | Contenido y límites |
| --- | --- |
| Dominio | Entidades, valores, invariantes, transiciones, errores y hechos de negocio. Sin Spring, JPA, JDBC, HTTP, AMQP, SDK cloud ni dependencias de otros servicios. |
| Aplicación | Casos de uso, puertos de entrada y salida, autorización de negocio, orden de operaciones y límites de consistencia. Usar tipos propios y abstracciones para reloj, persistencia, identidad, transacciones y eventos cuando hagan falta. Sin dependencias de adaptadores ni marcos de infraestructura. |
| Adaptadores de entrada | HTTP, consumidores, planificadores y funciones. Validar formato e identidad, traducir al caso de uso y convertir resultados y errores al contrato exterior. |
| Adaptadores de salida | Implementar puertos de persistencia, mensajería, servicios remotos y observabilidad. Encapsular SQL, bloqueos, SDK, serialización y detalles de transporte. |
| Arranque | Composición, configuración, seguridad técnica y ciclo de vida. Spring Boot en Java. En Python, inyectar clientes en el límite del proceso y mantener Boto3 fuera de las reglas. |

Los módulos nuevos distinguen dominio, aplicación, infraestructura y composición. Se admiten paquetes equivalentes y una clase de arranque en la raíz. Crear puertos para interacciones necesarias, sin exigir una interfaz por clase. Los contratos públicos de ADR-13 se traducen en el borde. No compartir entidades de persistencia ni acceder a bases ajenas.

El [ADR-25](ADR-25-devops-en-arquitectura-hexagonal.md) aplica esta misma regla de dependencias a los scripts de automatización.

## Transacciones y fallos

El caso de uso define qué efectos deben confirmarse juntos. Un adaptador transaccional o un puerto de unidad de trabajo materializa esa garantía. El dominio decide la validez de la transición y la base protege las restricciones ante concurrencia. Traducir conflictos y fallos transitorios a resultados del puerto. No mantener bloqueos locales mientras se espera una operación remota. Si se usa Outbox, guardar el hecho junto al cambio y publicarlo después. La selección de mecanismos distribuidos de ADR-08 sigue pendiente.

## Migración

1. En Flota, preservar el contrato y las pruebas actuales. El primer incremento separa las decisiones de elegibilidad, transición, repetición y liberación del antiguo adaptador JDBC. Mantener en JDBC las consultas, escrituras condicionales, restricciones y bloqueos. Verificar cada extracción con la [batería de regresión](../pruebas-y-demostracion.md#verificación-de-la-primera-entrega-de-flota).
2. Incorporar las reglas de dependencias desde el primer incremento. Para código heredado registrar las excepciones existentes con alcance, responsable y condición de retirada. Impedir dependencias nuevas en sentido inverso. Una excepción abierta impide declarar completada la migración del módulo.
3. En Viajes conservar los paquetes y responsabilidades de [ADR-21](README.md), la demo y la tarifa de ADR-20. Introducir límites por caso de uso sin exigir una reorganización global. En funciones Python separar el manejador y los adaptadores de la lógica reutilizable en Docker y AWS.

## Alternativas y consecuencias

Se descartan la dependencia directa de proveedores desde casos de uso y una reescritura simultánea de los trece servicios. Los puertos añaden mapeos y pruebas de contrato, a cambio de aislar reglas y permitir sustituir infraestructura sin cambiar el núcleo.

## Criterios de aceptación

- Ejecutar en CI ArchUnit para Java y comprobaciones de importaciones equivalentes en Python. Detectar dependencias prohibidas, ciclos entre capas y referencias del núcleo a tecnología concreta. Verificar que una infracción de prueba hace fallar el control.
- Probar dominio y casos de uso sin contexto Spring, base, broker ni cuenta cloud. Usar dobles de puertos para reloj, errores, repetición y recuperación.
- Ejecutar pruebas de contrato de los adaptadores y comprobar con PostgreSQL real la exclusión y el rollback entre réplicas. Un doble en memoria no acredita concurrencia en la base.
- Conservar evidencia de sustitución de adaptadores y de la [batería de portabilidad](../pruebas-y-demostracion.md#piloto-de-flota) sin cambios en dominio ni aplicación conforme a [ADR-19](ADR-19-independencia-del-proveedor-cloud.md).
