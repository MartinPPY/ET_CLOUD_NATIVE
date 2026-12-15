# Contrato propuesto Frontend ↔ BFF

Esto es lo que el frontend consume hoy, implementado en `src/api/httpApi.ts` con los tipos de `src/api/types.ts`.
Es una **propuesta**: si el BFF expone otra forma, se ajusta en esos dos archivos sin tocar las vistas.

- Base URL: la del HTTP API de API Gateway (`VITE_API_BASE_URL`). El navegador nunca llama directo al BFF, al
  CRUD, a Kafka ni a PostgreSQL.
- Todas las llamadas envían `Authorization: Bearer <access token de Entra ID>`.
- JSON en UTF-8. Los montos son enteros en CLP. Las fechas van en ISO-8601 UTC.

## Endpoints

### `GET /stores` · scope `Sales.Read`
```json
[{ "id": "store-scl-01", "name": "Santiago Centro" }]
```

### `GET /products` · scope `Sales.Read`
```json
[{ "id": "p-001", "sku": "KB-MEC-01", "name": "Teclado mecánico", "description": "…",
   "price": 45990, "stock": 12, "imageUrl": null }]
```

### `POST /sales` · scope `Sales.Write`
Cabecera `Idempotency-Key: <uuid>`. El frontend reutiliza la misma clave si el usuario reintenta la misma compra, así
que el backend puede devolver la venta existente en lugar de crear otra.

Request (`eventTime` es opcional; si se omite, el backend usa la hora actual; sirve para simular ventas tardías):
```json
{ "storeId": "store-scl-01", "items": [{ "productId": "p-001", "quantity": 2 }], "eventTime": "2026-12-10T21:55:00Z" }
```
Respuesta `202 Accepted`. La venta queda **registrada**, no procesada:
```json
{ "saleId": "8f6c…", "status": "PENDING", "createdAt": "2026-12-10T22:00:00Z" }
```
El frontend no envía precios ni el total. El total final lo calcula el procesador de negocio.

### `GET /sales/{saleId}/status` · scope `Sales.Read`
Lo usa la tienda para seguir la compra recién hecha. Consulta cada 2 s mientras siga en `PENDING`.
```json
{ "saleId": "8f6c…", "status": "PENDING | PROCESSED | REJECTED", "reason": "texto si REJECTED" }
```

### `GET /sales?status=PROCESSED` · scope `Sales.Read`
Es la consulta del panel. El filtro va explícito en la query y el frontend vuelve a filtrar `status === "PROCESSED"`
como red de seguridad.
```json
[{
  "saleId": "8f6c…",
  "storeId": "store-scl-01",
  "status": "PROCESSED",
  "items": [{ "productId": "p-001", "name": "Teclado mecánico", "quantity": 2, "unitPrice": 45990 }],
  "total": 91980,
  "eventTime": "2026-12-10T22:00:00Z",
  "processedAt": "2026-12-10T22:00:04Z"
}]
```

## Errores

| Código | Qué muestra el frontend                         |
|--------|-------------------------------------------------|
| 401    | "Sesión no válida o expirada"                   |
| 403    | "No tienes permisos para esta operación"        |
| 409    | "La venta ya fue registrada"                    |
| 5xx    | "El servidor no pudo procesar la solicitud"     |
