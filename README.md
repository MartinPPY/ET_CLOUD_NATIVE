# ET_CLOUD_NATIVE
Examen transversal de cloudnative

## Tareas 

son tareas por el momento.

### Andres

Encargado de realizar el BFF y el Microservicio que consumira tanto el front como apache kafka

- El BFF entrega un contrato adecuado a las vistas, coordina llamadas y aplica autorización contextual; no concentra la lógica de procesamiento de ventas.

-  El MS CRUD mantiene catálogo, consulta ventas y persiste estados. Al aceptar una venta, crea    registro PENDING y un evento Outbox en una transacción PostgreSQL; un publicador emite el evento a ventas-raw para evitar la doble escritura DB/Kafka.

- El MS CRUD consume ventas-procesadas y ventas-rechazadas, actualiza el estado y guarda el resultado/correlación en PostgreSQL. La consulta del panel filtra explícitamente status=PROCESSED.

- Crear un docker-compose.yml que tenga los backend y una base de datos postgresql para simular el desarrollo en local

Solo integrar el backend. no incluir apache kafka

- ambos microservicios deben ser con springboot. pero el BFF puede estar hecho en cualquier lenguaje

### Gonzalo

Encargado de realizar el frontend de la aplicación

- Implementar dos aplicaciones o una aplicación con dos vistas: carrito de compras con catálogo y checkout; panel de ventas procesadas.

- Autenticar usuarios con Microsoft Entra ID mediante OpenID Connect y OAuth 2.0 Authorization Code con PKCE.

- utilizar react.

## Ejecución local integrada (Frontend + BFF + MS CRUD + PostgreSQL, sin Kafka)

El archivo `docker-compose.yml` en la raíz levanta el stack completo con configuración de producción en local (`VITE_AUTH_MODE=entra`, `VITE_API_MODE=http`, `APP_AUTH_MODE=entra` y `APP_KAFKA_ENABLED=false`, sin servicio Kafka todavía):

| Servicio | URL local | Contenedor |
|---|---|---|
| Frontend (Nginx + React) | `http://localhost:5173` | `et-frontend` |
| BFF (`backend/Administrador`) | `http://localhost:8085` | `et-bff` |
| MS CRUD (`backend/Venta`) | `http://localhost:8086` | `et-ms-crud` |
| PostgreSQL 16 | `localhost:5434` | `et-postgres` |

1. Copia `.env.example` a `.env` en la raíz (ignorado por Git) y completa los IDs de Microsoft Entra ID (`TENANT_ID`, `WEB_CLIENT_ID`, `API_CLIENT_ID`).
2. Levanta los servicios:
   ```powershell
   docker compose up --build -d
   docker compose ps
   ```
3. Abre `http://localhost:5173`, inicia sesión con Microsoft Entra ID y prueba el catálogo, carrito y checkout:
   - Al confirmar una compra, el MS CRUD persiste la venta como `PENDING` junto con su evento en `outbox_events` (`ventas-raw`).
   - Mientras no exista el servicio de Kafka, la venta permanece en `PENDING` y el panel **Ventas procesadas** (`/sales`) solo consulta y muestra registros `PROCESSED`.
