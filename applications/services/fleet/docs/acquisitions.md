# F09 · Compras por lote

[US-04](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/10) · [F09](https://github.com/Cloud-Computing-Course-2026/UrbanMove_Project/issues/64)

Flota gestiona la adquisición en el puerto 8103 y en su propia base PostgreSQL, según ADR-01 y ADR-02. El [contrato de compra](../src/main/resources/static/openapi.yaml) se incorpora a `/openapi-v3.json`. Identidad concede `fleet.purchase` a ADMIN. Renovar el JWT después de actualizar Identidad. Una credencial anterior sin el permiso devuelve 403 incluso al repetir una compra.

## Registrar y consultar

El cliente genera el UUID del lote antes de enviar `PUT /api/v3/fleet/purchases/{batchId}` y conserva el cuerpo y el identificador para recuperarse de una respuesta perdida. Ejemplo de cuerpo con dos vehículos por un total de 1.250,50 EUR.

```json
{
  "supplier": "Movilidad Insular",
  "currency": "EUR",
  "purchaseDate": "2026-01-15",
  "vehicles": [
    {"vehicleId":"81c513a2-0811-4ad4-b59c-23949375e354","vehicleType":"BICYCLE","model":"Urbana","manufacturer":"Isla","unitCostMinor":75000},
    {"vehicleId":"808baed8-bc25-446c-a7aa-89a6c4314308","vehicleType":"SCOOTER","model":"S1","manufacturer":"Isla","unitCostMinor":50050}
  ]
}
```

El coste se expresa en unidades menores enteras de una moneda ISO 4217 con fracción definida. Para EUR son céntimos. Cada lote admite de 1 a 500 activos distintos y de 1 a 10¹² unidades menores por activo. Proveedor, fabricante y modelo admiten hasta 120 caracteres sin controles. La fecha no puede ser posterior al día UTC actual.

| Resultado | Comportamiento |
| --- | --- |
| 201 | Compra confirmada. `Location` indica la ruta de consulta. La respuesta añade `batchId` y `totalCostMinor` (125050 en el ejemplo). |
| 200 | `GET` en la misma ruta o repetición equivalente del `PUT`. El recibo conserva los datos originales aunque se edite la ficha. El orden de las líneas y los espacios exteriores en los nombres no cambian la identidad. |
| 400 / 422 | Formato inválido o incumplimiento de las reglas del lote. |
| 401 / 403 | Token inválido o permiso insuficiente. |
| 404 | Lote desconocido en consulta. |
| 409 | Lote reutilizado con valores distintos o activo previamente registrado. |
| 503 | Almacén temporalmente no disponible. Reintentar con la misma identidad. |

## Persistencia y eventos

[V8](../src/main/resources/db/migration/V8__fleet_purchases.sql) crea la cabecera y las líneas sin atribuir compras a los activos históricos. El [caso de uso](../src/main/java/com/urbanmove/fleet/application/Purchases.java) serializa por lote y ordena los activos por UUID. PostgreSQL confirma recibo, inventario, historial y Outbox en una transacción. Un conflicto o error revierte el lote completo.

Cada activo empieza en versión 0 y estado `AVAILABLE`. Su único evento inicial es `urbanmove.fleet.VehiclePurchased.v2`. La ruta específica preserva el catálogo cerrado de los ocho tipos v1. Antes de activar la ingesta, los consumidores de compras deben vincular la nueva clave a su propia cola en `fleet.events`. El piloto ya declara este enlace. [AsyncAPI](../src/main/resources/static/purchases.asyncapi.yaml) y [JSON Schema](../src/main/resources/static/purchase.v2.schema.json) definen el contrato.

Analítica puede agrupar por `data.batchId`, igual a `data.operationId` y `correlationid`. Para deduplicar entregas se usa el par `(source,id)` del evento. El lote tiene varios eventos válidos. El proveedor, los importes y el actor quedan fuera de las instantáneas operativas. La integración con Analítica se verifica por separado.

## Pruebas

Seguir la [guía de PostgreSQL y RabbitMQ](../README.md#pruebas-con-postgresql-real). Las pruebas de Flota cubren validación, autorización, recibo inmutable, colisiones concurrentes, reversión al fallar la escritura final, migración y entrega al consumidor piloto. El [contrato de Identidad](../../users/docs/contrato-token.md) especifica los permisos por rol.
