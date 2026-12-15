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

## Ejecución local integrada (Frontend + BFF + MS CRUD + PostgreSQL + Apache Kafka + ZooKeeper)

El archivo `docker-compose.yml` en la raíz levanta el stack completo con configuración de producción en local (`VITE_AUTH_MODE=entra`, `VITE_API_MODE=http`, `APP_AUTH_MODE=entra` y `APP_KAFKA_ENABLED=true`), incluyendo **ZooKeeper**, **Apache Kafka** (1 broker, RF=1) y los **dos procesadores Kafka**:

| Servicio | URL / Puerto local | Contenedor | Rol |
|---|---|---|---|
| Frontend (Nginx + React) | `http://localhost:5173` | `et-frontend` | Tienda y panel de ventas procesadas (solo consulta al BFF) |
| BFF (`backend/Administrador`) | `http://localhost:8085` | `et-bff` | Contrato para vistas y autorización Entra ID (`Sales.Read` / `Sales.Write`) |
| MS CRUD (`backend/Venta`) | `http://localhost:8086` | `et-ms-crud` | Catálogo, registro `PENDING` + Outbox (`ventas-raw`), consumidor de resultados |
| MS Procesador 1 (`backend/SaleValidator`) | `http://localhost:8087` | `et-sale-validator` | Etapa 1: valida JSON/schema, `eventTime`, cantidad y precio; enruta a `ventas-validadas` o `ventas-raw-dlq` + `ventas-rechazadas` |
| MS Procesador 2 (`backend/SaleProcessor`) | `http://localhost:8088` | `et-sale-processor` | Etapa 2 (Kafka Streams): deduplica por `eventId`, calcula total final (`ventas-procesadas`) y agrega por tienda/ventana con `eventTime` (`ventas-agregadas`) |
| Apache Kafka | `localhost:9092` (`kafka:29092` interno) | `et-kafka` | Broker de eventos con 6 topics creados por `et-kafka-init` |
| Kafka UI (Kafbat) | `http://localhost:8089` | `et-kafka-ui` | Interfaz web para revisar topics, mensajes y consumer groups (solo `127.0.0.1`) |
| ZooKeeper | `localhost:2181` | `et-zookeeper` | Coordinación del broker Kafka |
| PostgreSQL 16 | `localhost:5434` | `et-postgres` | Persistencia transaccional de catálogo, ventas y tabla `outbox_events` |

1. Copia `.env.example` a `.env` en la raíz (ignorado por Git) y completa los IDs de Microsoft Entra ID (`TENANT_ID`, `WEB_CLIENT_ID`, `API_CLIENT_ID`).
2. Levanta los servicios:
   ```powershell
   docker compose up --build -d
   docker compose ps
   ```
3. Verifica los 6 topics inicializados (`ventas-raw`, `ventas-raw-dlq`, `ventas-validadas`, `ventas-procesadas`, `ventas-rechazadas`, `ventas-agregadas`):
   ```powershell
   docker exec et-kafka kafka-topics --bootstrap-server kafka:29092 --list
   ```
4. Abre `http://localhost:5173`, inicia sesión con Microsoft Entra ID y prueba el flujo completo:
   - Al confirmar una compra válida, `Venta` la guarda como `PENDING` + `outbox_events`, el Outbox la publica en `ventas-raw`, `SaleValidator` la normaliza a `ventas-validadas`, `SaleProcessor` deduplica por `eventId`, calcula el total final (`ventas-procesadas`) y actualiza el agregado de ventana (`ventas-agregadas`), y `Venta` persiste el resultado antes de marcar `PROCESSED`.
   - Al confirmar una compra con `p-999` (precio `0`), `SaleValidator` envía el detalle a `ventas-raw-dlq` y un rechazo correlacionable a `ventas-rechazadas`; la venta queda `REJECTED` y nunca aparece en `/sales?status=PROCESSED`.
