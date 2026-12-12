# Backend del Proyecto (BFF + MS CRUD)

En esta carpeta están los **dos microservicios en Spring Boot (Java 17)** que forman el backend de la aplicación, cada uno con su propio `Dockerfile`, además del `docker-compose.yml` para levantarlos en local junto con **PostgreSQL**.

## ¿Qué hace cada microservicio?

### 1. `Administrador` — BFF (Backend for Frontend)
Es la puerta de entrada para el frontend. Su idea es entregarle a las vistas exactamente los endpoints y datos que necesitan, sin meter lógica pesada de negocio ni conectarse directo a la base de datos o a Kafka.

- **Qué hace:**
  - Recibe las peticiones del frontend (`GET /stores`, `GET /products`, `POST /sales`, `GET /sales/{saleId}/status` y `GET /sales?status=PROCESSED`).
  - Revisa los permisos del usuario según la acción (**autorización contextual**): pide el permiso `Sales.Read` para leer el catálogo o consultar ventas, y `Sales.Write` para registrar una compra.
  - Soporta tokens JWT de **Microsoft Entra ID** (`APP_AUTH_MODE=entra`), y también tiene un modo local (`APP_AUTH_MODE=dev`) para poder probar los permisos (`401` y `403`) en el computador sin depender de Azure.
  - Reenvía las llamadas al microservicio CRUD pasando cabeceras importantes como `Idempotency-Key` (para no cobrar/registrar dos veces una misma compra si el usuario reintenta) y `X-Correlation-Id` (para seguirle el rastro a la venta).

### 2. `Venta` — Microservicio CRUD + Integración con Kafka
Es el microservicio encargado de manejar los datos en **PostgreSQL** y comunicarse con los topics de **Apache Kafka**.

- **Qué hace:**
  - **Catálogo:** guarda y administra las tiendas (`stores`) y productos (`products`). Al arrancar, carga datos iniciales de prueba si la base está vacía.
  - **Registro de venta con patrón Outbox:** cuando llega una compra (`POST /sales`), no intenta guardar en PostgreSQL y publicar en Kafka al mismo tiempo (para evitar el problema de doble escritura si uno de los dos falla). En vez de eso, dentro de **una sola transacción en PostgreSQL**:
    1. Guarda la venta con estado `PENDING`.
    2. Guarda un evento pendiente en la tabla `outbox_events` apuntando al topic `ventas-raw`.
  - **Publicador a Kafka:** una tarea programada revisa la tabla `outbox_events`, envía los eventos pendientes al topic `ventas-raw` y los marca como publicados (`PUBLISHED`).
  - **Consumidores de Kafka:** escucha los topics `ventas-procesadas` y `ventas-rechazadas`. Cuando llega la respuesta del procesamiento, guarda el resultado final (total calculado o motivo de rechazo) junto con su ID de correlación en PostgreSQL, y recién ahí cambia el estado a `PROCESSED` o `REJECTED`.
  - **Consulta del panel:** el endpoint `GET /sales?status=PROCESSED` filtra explícitamente en base de datos solo las ventas `PROCESSED`, para que nunca se muestren ventas pendientes o rechazadas como si estuvieran listas.

---

## Entorno local con Docker Compose

Siguiendo lo pedido para las pruebas locales, el archivo `docker-compose.yml` levanta **únicamente los dos backends y la base de datos PostgreSQL** (no incluye Apache Kafka; en local la variable `APP_KAFKA_ENABLED` queda en `false` para que el servicio levante sin buscar un broker).

| Servicio | Carpeta / Imagen | Puerto interno | Puerto en tu PC |
|---|---|---|---|
| **BFF** (`et-bff`) | `./Administrador` | `8080` | `http://localhost:8085` |
| **MS CRUD** (`et-ms-crud`) | `./Venta` | `8081` | `http://localhost:8086` |
| **PostgreSQL** (`et-postgres`) | `postgres:16-alpine` | `5432` | `localhost:5434` |

### Cómo levantarlo

Con **Docker Desktop** abierto, entra a la carpeta `backend` y ejecuta:

```powershell
cd backend
docker compose up --build -d
docker compose ps
```

Para bajar los contenedores cuando termines:

```powershell
docker compose down
```

---

## Cómo probar que funciona (PowerShell)

### 1. Ver que ambos microservicios estén arriba
```powershell
Invoke-RestMethod http://localhost:8085/actuator/health
Invoke-RestMethod http://localhost:8086/actuator/health
```

### 2. Probar el catálogo pasando por el BFF
```powershell
$headersLectura = @{
    "Authorization" = "Bearer dev-token"
    "X-Dev-Scopes"  = "Sales.Read"
}

Invoke-RestMethod -Uri "http://localhost:8085/stores" -Headers $headersLectura
Invoke-RestMethod -Uri "http://localhost:8085/products" -Headers $headersLectura
```
*(Si pruebas llamar sin el header `Authorization`, el BFF responde `401`; y si intentas hacer un `POST /sales` solo con `Sales.Read`, responde `403`).*

### 3. Crear una venta (`202 Accepted`) y revisar PostgreSQL
```powershell
$headersEscritura = @{
    "Authorization"   = "Bearer dev-token"
    "X-Dev-Scopes"    = "Sales.Read Sales.Write"
    "Idempotency-Key" = "compra-prueba-01"
}

$venta = Invoke-RestMethod -Method Post -Uri "http://localhost:8085/sales" `
    -Headers $headersEscritura -ContentType "application/json" `
    -Body '{"storeId":"store-scl-01","items":[{"productId":"p-001","quantity":2}]}'

$venta
```

Para comprobar que se guardó tanto la venta `PENDING` como el evento en `outbox_events`:
```powershell
docker exec et-postgres psql -U sales_user -d sales_db -c "SELECT sale_id, store_id, status, idempotency_key FROM sales;"
docker exec et-postgres psql -U sales_user -d sales_db -c "SELECT id, aggregate_id, topic, status FROM outbox_events;"
```

### 4. Consultar estado de la venta y el panel de procesadas
```powershell
# Ver estado de la venta recién creada (sale PENDING)
Invoke-RestMethod -Uri "http://localhost:8085/sales/$($venta.saleId)/status" -Headers $headersLectura

# Consultar el panel (devuelve vacío mientras la venta siga PENDING)
Invoke-RestMethod -Uri "http://localhost:8085/sales?status=PROCESSED" -Headers $headersLectura
```

---

## Correr los tests de cada microservicio

Si quieres ejecutar las pruebas unitarias y de integración con Gradle:

```powershell
cd backend/Venta
.\gradlew.bat test

cd ../Administrador
.\gradlew.bat test
```
