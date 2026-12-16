# Criterios de evaluación recogidos en la planificación previa

Las ponderaciones y mínimos siguientes proceden de la documentación previa. Deben contrastarse con el enunciado antes de considerarlos oficiales. El criterio técnico adoptado se actualiza a 13 dominios y tres marts conforme a ADR-01/02. Las ponderaciones requieren verificación contra la evaluación académica. Véase el [registro ADR](adr/README.md).

El [modelo híbrido del ADR-06](adr/ADR-06-infraestructura-como-codigo-modular.md#ejecución-híbrida-de-servicios-y-funciones) incorpora tres funciones AWS Lambda. El [plan](plan-implementacion.md) mantiene en E1 la comprobación de los mínimos oficiales. Las [pruebas de integración](pruebas-y-demostracion.md#pruebas-del-modelo-híbrido) están pendientes y servirán para documentar los disparadores y los resultados de cada función.

- **Arquitectura (16%)**: Separación clara entre apps, 13 dominios con servicios autónomos, datos propios y contratos.
- **Implementación (16%)**: Servicios funcionales, APIs consistentes, 9 estados y persistencia.
- **Eventos y Serverless (12%)**: 13 eventos con `correlation_id`, Lambdas integradas.
- **Capa Analítica (14%)**: Data Lake (raw, trusted, curated), tres marts de Movilidad, Economía y Mantenimiento y recolocación por demanda.
- **Tolerancia a Fallos (10%)**: Reintentos, colas, idempotencia y escenarios de fallo probados.
- **Escalabilidad (9%)**: Escalado horizontal y particionado.
- **DevOps / Despliegue (10%)**: CI/CD, Docker, scripts reproducibles.
- **Observabilidad (6%)**: Logs correlacionados, métricas y dashboard.
- **Documentación y Defensa (7%)**: Memoria técnica y defensa individual.
