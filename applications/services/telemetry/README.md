# Telemetría e IoT

Módulo Java con MongoDB privado urbanmove_telemetry. MONGODB_HOST/MONGODB_USER/MONGODB_PASSWORD selecciona el adaptador y las credenciales.

POST /api/v1/telemetry/measurements recibe id, vehicleId, observedAt ISO-8601 con zona horaria y batteryPercent entero entre 0 y 100. Un identificador nuevo devuelve 201. El mismo contenido devuelve 200 y un identificador reutilizado con otros datos devuelve 409. GET /api/v1/telemetry/measurements/{id} consulta la medida.

El identificador admite letras, números, punto, guion y guion bajo, hasta 128 caracteres. Las fechas se normalizan a milisegundos para comparar con BSON. El índice MongoDB permite consulta por vehículo y fecha.

El controlador persiste mediciones. La publicación de eventos de batería y los adaptadores MQTT siguen pendientes. Consultar [despliegue](../../../docs/despliegue.md) y [datos](../../../docs/propiedad-datos.md).
