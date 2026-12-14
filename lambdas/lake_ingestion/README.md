# Ingesta del lago

El handler valida los sobres actuales de Identidad, Viajes y Reservas. Conserva raw mediante claves de identidad y hash del contenido, y trusted mediante source/eventId. Un identificador con datos incompatibles se rechaza.

El handler Lambda procesa Records/body y devuelve batchItemFailures por registro. Configurar ReportBatchItemFailures en el disparador SQS. La imagen del consumidor incluye pipeline.py, storage.py y postgres.py de data_marts.

worker.py usa una suscripción propia RabbitMQ, confirma tras persistir y activar los marts, y envía mensajes inválidos a una DLQ. Los fallos de infraestructura se reintentan. El contenedor espera a la salud de Analítica.

Consultar [funciones](../../docs/funciones.md) y [despliegue](../../docs/despliegue.md). El SDK permanece en el adaptador S3 y el adaptador local FileStore permite verificar la misma lógica sin AWS.
