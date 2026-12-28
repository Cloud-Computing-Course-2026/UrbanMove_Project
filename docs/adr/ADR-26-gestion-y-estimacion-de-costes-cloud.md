# ADR-26 · Gestión y estimación de costes cloud (FinOps)

- **Estado** — Aceptado
- **Fecha de registro** — 28 de diciembre de 2026
- **Fecha de aceptación** — 28 de diciembre de 2026
- **Alcance** — Coste del piloto de Flota y del sistema UrbanMove completo, desde el diseño hasta la operación. AWS es el primer destino.
- **Relacionados** — [ADR-06](ADR-06-infraestructura-como-codigo-modular.md), [ADR-16](ADR-16-arquitectura-hexagonal.md), [ADR-25](ADR-25-devops-en-arquitectura-hexagonal.md) y [seguimiento #67](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/67).

## Contexto

ADR-06 exige revisar el presupuesto por configuración antes de desplegar. La arquitectura combina infraestructura, servicios gestionados y funciones. Para decidir si una configuración es viable hay que estimar la factura del proveedor y el trabajo necesario para mantenerla. La tarifa que paga el cliente por alquilar un vehículo pertenece a otro cálculo.

El equipo necesita comparar dos alcances. El primero incluye Flota y los recursos que necesita el piloto. El segundo comprende los [dominios de UrbanMove](../arquitectura.md#catálogo-de-dominios), consumidores, funciones y recursos comunes. No se puede extrapolar el segundo multiplicando el coste del primero por el número de dominios.

## Decisión

Se adopta un proceso común para estimar costes antes del despliegue, revisar los cambios de infraestructura en cada PR y conciliar el gasto observado. La decisión fija los criterios de cálculo y la evidencia exigible. La elección de herramientas, los presupuestos y los umbrales de aviso requieren validación por entorno. Se mantienen las autorizaciones de despliegue del ADR-06.

### Escenarios y entradas

Preparar la primera estimación en E1, incluso antes de disponer de módulos Terraform. Registrar por escenario el alcance, entorno, región, moneda, periodo, revisión del inventario, fecha y fuente de tarifas, horario, redundancia, retención, supuestos y responsable de validarlos. Cada entrada se marcará como medida, estimada o desconocida.

| Entorno | Carga de referencia | Dimensionamiento |
| --- | --- | --- |
| Docker local | Piloto reproducible y pruebas | Registrar duración y recursos locales. Si se calcula el coste local, separar equipo, energía y trabajo. |
| aws-dev | Piloto y desarrollo del sistema completo, en informes separados | Horas activas, arranques de pruebas y recursos que siguen facturando al detener el cómputo. |
| aws-prod | Cuatro escenarios de 100, 1.000, 10.000 y 100.000 usuarios activos diarios | Mantener la redundancia de ADR-06. Dimensionar capacidad y réplicas por picos y pruebas de carga. |

Para cada escenario especificar alquileres por usuario y día, tasa de finalización, peticiones y eventos por operación, vehículos, frecuencia de telemetría, datos por mensaje, reintentos, retención y consultas analíticas. Estimar también picos y crecimiento mensual. La telemetría puede depender del tamaño de la flota incluso sin alquileres. No deducir usuarios únicos mensuales sumando los diarios.

Ejemplo de comprobación con datos ficticios. Con 1.000 usuarios diarios, 0,4 alquileres iniciados por usuario y día, 30 días y 95 % de finalización se obtienen 12.000 inicios y 11.400 alquileres completados. Las operaciones fallidas también generan consumo. Estos valores solo ilustran el cálculo.

### Inventario de partidas

Usar la [selección de ADR-06](ADR-06-infraestructura-como-codigo-modular.md). Registrar recurso, servicio propietario, entorno, unidad facturable, cantidad, tarifa, tramo, importe y cobertura. Revisar como mínimo las siguientes partidas según la configuración.

| Grupo | Magnitudes que deben presupuestarse |
| --- | --- |
| Ejecución y despliegue | ECS Fargate, tareas auxiliares, CPU y memoria por tiempo, EC2, ECR, compilaciones, migraciones y solapamiento de versiones. |
| Datos y continuidad | RDS PostgreSQL, almacenamiento, E/S, Multi-AZ, MongoDB en EC2 con EBS, copias, restauraciones y retención. Contar una sola vez cada instancia compartida. |
| Red | ALB y capacidad consumida, DNS, IPv4, NAT o endpoints según diseño, tráfico entre zonas y salida a Internet. |
| Mensajería y funciones | Amazon MQ para RabbitMQ, almacenamiento y réplicas, Lambda, EventBridge Scheduler, reintentos, DLQ y correo SES. |
| Analítica | S3 por capa y clase, solicitudes y recuperación de objetos, trabajador analítico y tres marts. Evitar duplicar cómputo y RDS ya presupuestados. |
| Operación y seguridad | CloudWatch, X-Ray, ingestión y retención de registros, alarmas, secretos, KMS, soporte y herramientas. Incluir SNS solo si se selecciona para avisos. |
| Trabajo humano | Horas por rol y tarifa acordada para el arranque, mantenimiento, parches, incidencias y recuperación. Declarar aparte cualquier importe sin valorar. |

Distinguir coste fijo, consumo variable y saltos de capacidad. Aplicar las reglas de cada tarifa, incluidos mínimos, tramos y redondeos. Registrar créditos académicos, descuentos, impuestos y cambio de moneda por separado. Mostrar el coste ordinario antes de créditos y el neto aplicable. Si se desconoce una tarifa o cantidad, marcar la partida y el total como incompletos. No sustituirla por cero.

### Informe y conciliación

- **Arranque**. Sumar los gastos únicos de despliegue y el trabajo inicial. No volver a incluirlos en el gasto recurrente.
- **Mes**. Separar consumo del proveedor y costes operativos externos. El total de operación es la suma de ambos. Mostrar el primer mes con y sin arranque.
- **Primer año**. Sumar arranque y doce meses proyectados con la evolución de uso prevista. Multiplicar por doce solo en un escenario constante.
- **Coste unitario**. Dividir el coste mensual recurrente por usuarios activos únicos mensuales y, por separado, por alquileres completados ese mes. Publicar también la variante limitada a la factura cloud. Si el denominador falta o es cero, indicar que la métrica no está disponible.
- **Por microservicio**. Etiquetar entorno, servicio y propietario. Asignar directamente los recursos exclusivos y repartir los compartidos con una magnitud justificable, como bytes transferidos o tiempo de CPU. Mantener el resto como común sin asignar. La suma de imputaciones y resto debe coincidir con el total del mismo periodo y perímetro.
- **Comparación**. Mostrar diferencias absolutas y porcentuales por configuración, recurso y mes, con la misma moneda y precios. Si la base vale cero, indicar el incremento absoluto. Contrastar el efecto de variar tráfico, retención y número de réplicas sin rebajar las garantías del entorno.

### Automatización y control

El modelo de cálculo tendrá entradas y salidas independientes del proveedor. Conforme a ADR-16 y ADR-25, los adaptadores obtendrán el inventario, las tarifas y el consumo observado. El cálculo podrá probarse con datos sintéticos sin credenciales AWS. La selección de herramientas queda sujeta a evaluación de cobertura, coste y tratamiento de datos.

1. **Antes de Terraform**. Contrastar el inventario y los precios unitarios con [AWS Pricing Calculator](https://docs.aws.amazon.com/pricing-calculator/latest/userguide/what-is-pricing-calculator.html) o las tarifas oficiales. Documentar diferencias, datos ausentes y rango de incertidumbre.
2. **En cada PR de infraestructura**. Evaluar [Infracost y sus supuestos de consumo](https://www.infracost.io/docs/features/usage_based_resources/). Comparar base y propuesta a igual carga y tarifas. Cubrir aparte las partidas omitidas. Publicar solo un resumen saneado. No exponer planes, estados, credenciales, identificadores de cuenta o datos privados a terceros sin autorización. La estimación no aplica Terraform.
3. **Antes de aprovisionar**. Acordar presupuesto, responsable, destinatarios y umbrales por entorno. Ante precios ausentes, presupuesto excedido o desviación superior al umbral acordado, requerir revisión explícita y dejar constancia de la resolución. Mantener las autorizaciones de ADR-06.
4. **Durante la operación**. Conciliar mensualmente el gasto con [AWS Cost Explorer](https://docs.aws.amazon.com/cost-management/latest/userguide/ce-what-is.html) o una exportación autorizada, con el mismo periodo, moneda y tratamiento de descuentos. Separar desviaciones de volumen, precio y configuración. Usar [AWS Budgets](https://docs.aws.amazon.com/cost-management/latest/userguide/budgets-managing-costs.html) para avisos de gasto acumulado y previsto cuando estén disponibles. Los avisos pueden demorarse y no garantizan un límite de gasto. El procedimiento exige investigar la causa, avisar al responsable y acordar la corrección antes de modificar recursos.

Si AWS Academy restringe la facturación, registrar la limitación. Una simulación permite comprobar las reglas del cálculo y los avisos, pero la conciliación real seguirá pendiente.

## Alternativas

- **Hoja de cálculo como única fuente**. Útil al inicio. Exige reproducir manualmente los cambios de infraestructura y mantener las tarifas.
- **Solo estimación desde Terraform**. Facilita comparar configuraciones, pero requiere hipótesis adicionales sobre consumo, mantenimiento y servicios sin cobertura.
- **Solo facturación observada**. Permite contrastar lo gastado una vez desplegado. No permite revisar el primer presupuesto antes de crear recursos.

## Consecuencias

El equipo podrá justificar decisiones de dimensionamiento y detectar desviaciones. Tendrá que mantener hipótesis, etiquetas y precios, además de revisar el coste de las herramientas. Los informes distinguirán siempre estimaciones, observaciones y resultados pendientes.

## Verificación y seguimiento

| Entrega | Evidencia para aceptar la implementación |
| --- | --- |
| [FinOps-01 · #68](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/68) | Escenarios reproducibles, comparación con tarifas oficiales, reparto conciliado, sensibilidad y pruebas con consumo nulo y precios desconocidos. |
| [FinOps-02 · #69](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/69) | PR de prueba sin cambios, con aumento, reducción y recurso sin tarifa. Verificar el informe, la revisión de presupuesto y la ausencia de secretos. |
| [FinOps-03 · #70](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/70) | Conciliación de un periodo real y ensayo controlado de avisos y escalado. Documentar de forma separada cualquier verificación bloqueada. |

Revisar el modelo al cambiar región, topología, precios o patrón de uso. A fecha de aceptación siguen pendientes la primera estimación monetaria, la integración del cálculo en CI y la configuración y verificación de alertas de facturación.
