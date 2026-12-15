# ET Cloud Native — Sistema de Ventas Event-Driven

Aplicación cloud-native de registro y consulta de ventas desplegable en **local (Docker Compose)** y en **AWS Academy (EKS + EC2 + RDS + API Gateway + Observabilidad)**.

Un cliente arma un carrito y confirma una compra. El sistema registra la solicitud como `PENDING` junto con un evento *Outbox* en PostgreSQL, la procesa de forma asíncrona en **dos etapas sobre Apache Kafka** (`SaleValidator` y `SaleProcessor`) y la marca `PROCESSED` únicamente después de persistir el resultado final. El panel de consultas lee exclusivamente desde el BFF/MS CRUD (`status=PROCESSED`), sin consumir topics ni exponer ventas `PENDING` o `REJECTED` como procesadas.

---

## Arquitectura actualizada

### Vista de despliegue (AWS Academy) y pipeline de eventos

```mermaid
flowchart TB
    User["Navegador / Cliente"]
    Entra["Microsoft Entra ID<br/>OIDC + OAuth2 PKCE / JWT v2.0"]

    User <-->|"Login OIDC / Access Token"| Entra

    subgraph AWS["AWS VPC (10.0.0.0/16 · us-east-1)"]
        subgraph PubA["Subred Pública (public-a)"]
            EC2Front["ec2-frontend<br/>Nginx + Certbot (:443) -> React SPA (:8080)"]
            EC2ZK["ec2-zookeeper<br/>ZooKeeper + Kafka UI (:443) + Alloy"]
            EC2Mon["ec2-monitoring<br/>Prometheus + Loki + Grafana (:443) + Alloy"]
        end

        subgraph Entry["Entrada API"]
            APIGW["API Gateway (HTTP API)<br/>JWT Authorizer Entra ID"]
            ALB["ALB Interno (:80)<br/>VPC Link · Bloquea /actuator/prometheus (403)"]
        end

        subgraph EKS["Cluster Amazon EKS (et-sales-eks)"]
            subgraph NodeApi["Node Group: api (private-a)"]
                BFF["Administrador (BFF)<br/>Spring Boot :8080 / NodePort 30080"]
                CRUD["Venta (MS CRUD + Outbox)<br/>Spring Boot :8081"]
            end
            subgraph NodeProc["Node Group: processing (private-b)"]
                Val["SaleValidator (Etapa 1)<br/>Spring Kafka Stateless :8082"]
                Proc["SaleProcessor (Etapa 2)<br/>Kafka Streams + RocksDB :8083"]
            end
            ObsEKS["Namespace monitoring<br/>Alloy DaemonSet + node-exporter + kube-state-metrics"]
        end

        subgraph PrivA["Subred Privada (private-a)"]
            EC2B1["ec2-broker-1<br/>Kafka Broker 1 + JMX + Alloy"]
        end

        subgraph PrivB["Subred Privada (private-b)"]
            EC2B2["ec2-broker-2<br/>Kafka Broker 2 + JMX + Alloy"]
            RDS[("Amazon RDS PostgreSQL 16<br/>stores · products · sales · outbox_events")]
        end
    end

    User -->|"HTTPS :443"| EC2Front
    User -->|"HTTPS + Bearer JWT"| APIGW
    User -.->|"HTTPS (User/Pass)"| EC2ZK
    User -.->|"HTTPS (User/Pass)"| EC2Mon

    APIGW -->|"VPC Link"| ALB
    ALB -->|"NodePort 30080"| BFF
    BFF -->|"HTTP interno (Sales.Read / Sales.Write)"| CRUD
    CRUD <-->|"JDBC (transacción PENDING + Outbox)"| RDS

    CRUD -->|"1. ventas-raw"| EC2B1
    EC2B1 <-->|"Replicación cluster Kafka (RF=2)"| EC2B2
    EC2B1 & EC2B2 -->|"Metadatos :2181"| EC2ZK
    EC2ZK -.->|"Kafka UI / kafka-init :9092"| EC2B1
    EC2B1 -->|"2. ventas-raw"| Val
    Val -->|"3a. ventas-validadas"| EC2B1
    Val -->|"3b. ventas-raw-dlq / ventas-rechazadas"| EC2B1
    EC2B1 -->|"4. ventas-validadas"| Proc
    Proc -->|"5a. ventas-procesadas / ventas-rechazadas"| EC2B1
    Proc -->|"5b. ventas-agregadas (ventanas eventTime)"| EC2B1
    EC2B1 -->|"6. ventas-procesadas / ventas-rechazadas"| CRUD

    ObsEKS -->|"Remote Write + Logs"| EC2Mon
    EC2ZK -.->|"JMX + Alloy"| EC2Mon
    EC2B1 -.->|"JMX + Alloy"| EC2Mon
    EC2B2 -.->|"JMX + Alloy"| EC2Mon
```

### Stack y estructura del repositorio

| Ruta | Tecnología | Responsabilidad |
|---|---|---|
| [`frontend/`](frontend/) | React 19, Vite 8, TypeScript, MSAL | SPA con tienda/carrito y panel de ventas procesadas (autenticación Entra ID con PKCE) |
| [`backend/Administrador/`](backend/Administrador/) | Spring Boot (Java 21) | BFF: contrato para vistas, validación JWT Entra ID y autorización contextual (`Sales.Read` / `Sales.Write`) |
| [`backend/Venta/`](backend/Venta/) | Spring Boot (Java 21), JPA, PostgreSQL 16 | MS CRUD: catálogo, registro `PENDING` + tabla `outbox_events`, publicador a `ventas-raw` y consumidor de resultados |
| [`backend/SaleValidator/`](backend/SaleValidator/) | Spring Boot, Spring Kafka | Etapa 1: validación de esquema/campos/rangos, normalización y enrutamiento a `ventas-validadas` o `ventas-raw-dlq` + `ventas-rechazadas` |
| [`backend/SaleProcessor/`](backend/SaleProcessor/) | Spring Boot, Kafka Streams, RocksDB | Etapa 2: deduplicación por `eventId`, reglas de negocio, cálculo de total (`ventas-procesadas`) y agregados por ventana (`ventas-agregadas`) |
| [`terraform/`](terraform/) | Terraform ≥ 1.14 (AWS) | IaC: VPC, RDS, 5 EC2, EKS (2 node groups), ECR, ALB y API Gateway ([`terraform/README.md`](terraform/README.md)) |
| [`k8s/`](k8s/) | Kubernetes / Kustomize | Manifiestos de los 4 microservicios y agentes de observabilidad (`k8s/monitoring`) |
| [`deploy/`](deploy/) | Docker Compose, Nginx, Prometheus, Loki, Grafana, Alloy | Stacks de runtime para las 5 EC2 (`zookeeper`, `broker` ×2, `frontend`, `monitoring`, `agent`) |
| [`scripts/`](scripts/) | Node.js ≥ 22.4 (AWS SDK v3) | Despliegue automatizado de las 5 EC2 vía S3 + SSM Run Command + Nginx/Certbot ([`scripts/README.md`](scripts/README.md)) |

---

## Guía reproducible de ejecución local

### Requisitos previos

- **Docker Desktop** (con Docker Compose v2).
- **Java 21** (para ejecutar los tests con `./gradlew test`; los contenedores compilan con su propio `Dockerfile`).
- **Node.js ≥ 22.4** (para tests de `frontend/`, `scripts/` y despliegue de EC2).
- **Microsoft Entra ID**:
  - App registration **API (BFF)** con scopes `Sales.Read` y `Sales.Write` y `"accessTokenAcceptedVersion": 2`.
  - App registration **SPA (Frontend)** con redirect URIs `http://localhost:5173/redirect.html` y `http://localhost:5173/`.
  - *(Opcional sin Azure)*: para pruebas locales sin Entra ID, revisa la opción de modo `dev` en [`backend/README.md`](backend/README.md).

### Opción A — Stack completo integrado (Frontend + BFF + MS CRUD + PostgreSQL + Kafka + 2 Procesadores)

El archivo [`docker-compose.yml`](docker-compose.yml) en la raíz levanta el flujo completo en local con configuración equivalente a producción (`VITE_AUTH_MODE=entra`, `VITE_API_MODE=http`, `APP_AUTH_MODE=entra`, `APP_KAFKA_ENABLED=true`):

| Servicio | URL / Puerto local | Contenedor | Rol |
|---|---|---|---|
| Frontend (Nginx + React) | `http://localhost:5173` | `et-frontend` | Tienda y panel de ventas procesadas (solo consulta al BFF) |
| BFF (`backend/Administrador`) | `http://localhost:8085` | `et-bff` | Contrato para vistas y autorización Entra ID (`Sales.Read` / `Sales.Write`) |
| MS CRUD (`backend/Venta`) | `http://localhost:8086` | `et-ms-crud` | Catálogo, registro `PENDING` + Outbox (`ventas-raw`), consumidor de resultados |
| MS Procesador 1 (`backend/SaleValidator`) | `http://localhost:8087` | `et-sale-validator` | Etapa 1: validación/normalización → `ventas-validadas` o `ventas-raw-dlq` + `ventas-rechazadas` |
| MS Procesador 2 (`backend/SaleProcessor`) | `http://localhost:8088` | `et-sale-processor` | Etapa 2 (Kafka Streams): deduplicación por `eventId`, total final (`ventas-procesadas`) y ventanas (`ventas-agregadas`) |
| Apache Kafka | `localhost:9092` (`kafka:29092` interno) | `et-kafka` | Broker de eventos con 6 topics creados por `et-kafka-init` |
| Kafka UI (Kafbat) | `http://localhost:8089` | `et-kafka-ui` | Interfaz web para revisar topics, mensajes y consumer groups (solo `127.0.0.1`) |
| ZooKeeper | `localhost:2181` | `et-zookeeper` | Coordinación del broker Kafka |
| PostgreSQL 16 | `localhost:5434` | `et-postgres` | Persistencia transaccional de catálogo, ventas y `outbox_events` |

#### Paso a paso

1. **Configura las variables de entorno** copiando [`.env.example`](.env.example) a `.env` (ignorado por Git) y completando `<TENANT_ID>`, `<WEB_CLIENT_ID>` y `<API_CLIENT_ID>`:

   ```powershell
   Copy-Item .env.example .env
   ```

2. **Construye y levanta todos los contenedores**:

   ```powershell
   docker compose up --build -d
   docker compose ps
   ```

3. **Verifica la inicialización de los 6 topics y la salud de los microservicios**:

   ```powershell
   docker exec et-kafka kafka-topics --bootstrap-server kafka:29092 --list
   ```

   Deben aparecer: `ventas-raw`, `ventas-raw-dlq`, `ventas-validadas`, `ventas-procesadas`, `ventas-rechazadas` y `ventas-agregadas`.

   ```powershell
   Invoke-RestMethod http://localhost:8085/actuator/health
   Invoke-RestMethod http://localhost:8086/actuator/health
   Invoke-RestMethod http://localhost:8087/actuator/health
   Invoke-RestMethod http://localhost:8088/actuator/health
   ```

4. **Valida el flujo end-to-end en `http://localhost:5173`** (inicia sesión con Microsoft Entra ID):
   - **Caso exitoso**: arma un carrito con productos válidos y confirma la compra. `Venta` guarda `PENDING` + `outbox_events`, el publicador emite a `ventas-raw`, `SaleValidator` normaliza hacia `ventas-validadas`, `SaleProcessor` deduplica por `eventId`, calcula el total (`ventas-procesadas`) y actualiza la ventana (`ventas-agregadas`), y `Venta` persiste el resultado antes de pasar a `PROCESSED`. La venta aparece en el panel (`/sales?status=PROCESSED`).
   - **Caso rechazado**: confirma una compra con el producto de prueba `p-999` (precio `0`). `SaleValidator` envía el mensaje original a `ventas-raw-dlq` y un evento correlacionable a `ventas-rechazadas`; `Venta` marca la venta como `REJECTED` y **nunca** aparece en `/sales?status=PROCESSED`.
   - Puedes inspeccionar todos los topics y *consumer groups* en `http://localhost:8089` (Kafka UI).

5. **Detener y limpiar volúmenes locales**:

   ```powershell
   docker compose down -v
   ```

### Opción B — Solo backend sin Kafka

Para pruebas rápidas del BFF, MS CRUD y PostgreSQL sin levantar Kafka ni Entra ID (`APP_AUTH_MODE=dev`, `APP_KAFKA_ENABLED=false`), utiliza [`backend/docker-compose.yml`](backend/docker-compose.yml) siguiendo [`backend/README.md`](backend/README.md).

---

## Contrato de eventos, versionado y máquina de estados

### Topics Kafka, claves y configuración

Todos los topics son creados de forma explícita (`AUTO_CREATE_TOPICS=false`) por `kafka-init` con **3 particiones**, **`replication-factor=2`** y **`min.insync.replicas=1`** en AWS (y `RF=1` en Docker Compose local):

| Topic | Productor | Consumidor | Clave (Key) | Propósito |
|---|---|---|---|---|
| `ventas-raw` | `Venta` (`OutboxPublisherService`) | `SaleValidator` | `saleId` | Eventos crudos emitidos desde `outbox_events` tras registrar la venta `PENDING` |
| `ventas-validadas` | `SaleValidator` | `SaleProcessor` | `saleId` | Eventos con esquema, campos y rangos validados y normalizados |
| `ventas-procesadas` | `SaleProcessor` | `Venta` (`SaleResultKafkaConsumer`) | `saleId` | Ventas aprobadas con `lineTotal` y `total` final calculados |
| `ventas-rechazadas` | `SaleValidator`, `SaleProcessor` | `Venta` (`SaleResultKafkaConsumer`) | `saleId` | Rechazos correlacionables por validación (Etapa 1) o reglas de negocio (Etapa 2) |
| `ventas-raw-dlq` | `SaleValidator`, `SaleProcessor`, `Venta` | Inspección / reprocesamiento | `saleId` / `"unknown"` / `storeId` | *Dead Letter Queue*: payloads malformados, fallos de deserialización o eventos tardíos fuera de *grace* |
| `ventas-agregadas` | `SaleProcessor` | Analítica / monitoreo | `storeId` | Agregados por tienda y ventana tumbling de `eventTime` (`PT1M`, `grace=PT15S`) |

### Esquemas JSON de eventos y headers

Headers propagados entre productores y consumidores: `X-Event-Id`, `X-Correlation-Id` y `X-Event-Type`.

- **`SaleRawEvent`** (`ventas-raw`): `eventId`, `saleId`, `correlationId`, `storeId`, `eventTime`, `items[{productId, productName, quantity, unitPrice}]`.
- **`SaleValidatedEvent`** (`ventas-validadas`): mismos campos que `SaleRawEvent` + `validatedAt`.
- **`SaleProcessedEvent`** (`ventas-procesadas`): `eventId`, `saleId`, `correlationId`, `storeId`, `items[{productId, productName, quantity, unitPrice, lineTotal}]`, `total`, `eventTime`, `processedAt`.
- **`SaleRejectedEvent`** (`ventas-rechazadas`): `eventId`, `saleId`, `correlationId`, `reason`, `stage` (`VALIDATOR` / `PROCESSOR`), `rejectedAt`.
- **`SaleRawDlqEvent`** (`ventas-raw-dlq`): `eventId`, `saleId`, `correlationId`, `sourceTopic`, `rawPayload`, `errors[]`, `failedAt`.
- **`SaleAggregatedEvent`** (`ventas-agregadas`): `storeId`, `windowStart`, `windowEnd`, `salesCount`, `totalUnits`, `totalAmount`, `lastEventTime`, `updatedAt`.

### Estrategia de versionado de eventos

- **Versión actual (`v1` implícito)**: los contratos JSON no incluyen actualmente un campo `schemaVersion` ni Schema Registry externo. La evolución aditiva retrocompatible se soporta mediante `@JsonIgnoreProperties(ignoreUnknown = true)` en los consumidores y `@JsonAlias` para compatibilidad de nombres (por ejemplo, `Venta` acepta `reason`/`rejectionReason` y `processedAt`/`rejectedAt` en `SaleRejectedEvent`, e ignora campos analíticos extra de `SaleProcessedEvent`).
- **Política ante cambios *breaking***: cualquier cambio incompatible (renombrar/eliminar campos obligatorios o cambiar tipos) exige introducir versionado explícito (`schemaVersion` / header `X-Schema-Version` o sufijo de topic `-v2`) con despliegue *expand-and-contract* de consumidores antes de migrar productores.

### Estados de venta y tabla de transición (`PENDING → PROCESSED / REJECTED`)

Estados definidos en `SaleStatus`: `PENDING`, `PROCESSED` y `REJECTED`.

| Estado origen | Evento / Trigger | Componente | Estado destino | Persistencia y garantías |
|---|---|---|---|---|
| *(nueva)* | `POST /sales` válido (con `Idempotency-Key`) | `Venta` (`SaleService`) | `PENDING` | Transacción atómica `@Transactional`: guarda `sales(PENDING)` + `outbox_events(PENDING)`. Si el `Idempotency-Key` ya existe, retorna la venta existente sin duplicar. |
| `PENDING` | Publicación periódica de `outbox_events` | `Venta` (`OutboxPublisherService`) | `PENDING` | Publica a `ventas-raw` (clave `saleId`). Ante caída de Kafka aplica backoff exponencial y reintenta hasta publicar (`PUBLISHED`). |
| `PENDING` | Mensaje en `ventas-procesadas` | `Venta` (`SaleResultService`) | `PROCESSED` | **Invariante crítica**: primero persiste `total`, ítems sincronizados, `processedAt` y `resultPayload` (`saveAndFlush`), y **solo después** cambia `status=PROCESSED` con un segundo `saveAndFlush`. |
| `PENDING` | Mensaje en `ventas-rechazadas` (desde `SaleValidator` o `SaleProcessor`) | `Venta` (`SaleResultService`) | `REJECTED` | Persiste `rejectionReason`, `processedAt`, `resultPayload` y marca `status=REJECTED`. |
| `PROCESSED` | Reentrega de `ventas-procesadas` o `ventas-rechazadas` | `Venta` (`SaleResultService`) | `PROCESSED` *(sin cambio)* | Operación idempotente: ignora eventos duplicados o tardíos una vez consolidado el estado `PROCESSED`. |
| `REJECTED` | Reentrega de `ventas-rechazadas` | `Venta` (`SaleResultService`) | `REJECTED` *(sin cambio)* | Operación idempotente: evita sobrescribir el rechazo registrado. |
| *(en pipeline)* | `eventId` duplicado en `ventas-validadas` | `SaleProcessor` (`SaleDeduplicationProcessor`) | *(descartado)* | Deduplicado vía RocksDB (`processed-event-ids-store`) con semántica `exactly_once_v2`; no vuelve a emitir ni agregar. |
| *(en pipeline)* | Evento tardío fuera de `windowSize(1m) + grace(15s)` | `SaleProcessor` (`LateEventObserverProcessor`) | `PROCESSED` *(venta)* / DLQ *(agregado)* | La venta válida sí se emite a `ventas-procesadas`, pero no altera ventanas cerradas y se registra en `ventas-raw-dlq` (`LATE_EVENT_BEYOND_GRACE`). |

> **Regla de exposición del panel de consultas**: `GET /sales?status=PROCESSED` es el único filtro admitido. El BFF (`Administrador`) rechaza cualquier otro estado (`PENDING`, `REJECTED`) con `400 Bad Request` (`InvalidSaleStatusFilterException`) sin consultar al MS CRUD, y además filtra defensivamente la respuesta por `PROCESSED`.

---

## Pruebas automatizadas y evidencia de ejecución

### Comandos de ejecución

```powershell
# Backend (Spring Boot / Gradle)
cd backend/Venta; .\gradlew.bat test
cd ../SaleValidator; .\gradlew.bat test
cd ../SaleProcessor; .\gradlew.bat test
cd ../Administrador; .\gradlew.bat test

# Frontend (Vitest)
cd ../../frontend; npm ci; npm test

# Scripts de despliegue EC2 (node:test)
cd ../scripts; npm ci; npm test

# Infraestructura Terraform (sin credenciales AWS, usa mock provider)
cd ../terraform; terraform fmt -check -recursive; terraform validate; terraform test
```

### Cobertura por categoría requerida

| Categoría | Módulo / Clase de prueba | Escenarios verificados |
|---|---|---|
| **Reglas de validación y negocio** | `SaleValidator`: `SaleValidationServiceTest`<br/>`SaleProcessor`: `SaleBusinessTopologyTest` | Normalización de venta válida sin calcular total; rechazo de precio unitario `<= 0` (`p-999`), cantidad faltante, timestamp futuro fuera de tolerancia y JSON malformado; cálculo de `lineTotal`/`total` y rechazo por exceder límites de negocio. |
| **DLQ** | `SaleValidator`: `SaleRawKafkaConsumerTest`, `DlqRecovererTest`<br/>`Venta`: `DlqRecovererTest`<br/>`SaleProcessor`: `SaleBusinessTopologyTest` | Enrutamiento simultáneo a `ventas-raw-dlq` y `ventas-rechazadas` para payloads inválidos; envoltura `SaleRawDlqEvent` con `sourceTopic` y causa; propagación de fallo de publicación DLQ para reintento; desvío de eventos tardíos fuera de *grace* a `ventas-raw-dlq`. |
| **Idempotencia** | `SaleProcessor`: `SaleBusinessTopologyTest`<br/>`Venta`: `SaleOutboxAndResultIntegrationTest` | Deduplicación de `eventId` repetido en RocksDB sin doble procesamiento ni doble agregación (`deduplicatesDuplicateEventIdWithoutDoubleProcessingOrDoubleAggregation`); idempotencia HTTP por `Idempotency-Key` en `POST /sales`. |
| **Persistencia y Outbox** | `Venta`: `SaleOutboxAndResultIntegrationTest`, `OutboxPublisherServiceTest` | Persistencia atómica de `SaleEntity(PENDING)` + `OutboxEventEntity(PENDING)`; actualización `PENDING → PROCESSED/REJECTED`; backoff exponencial y republicación automática en `outbox_events` tras caída temporal de Kafka. |
| **Caso temporal (*eventTime* / ventanas / *grace*)** | `SaleProcessor`: `SaleBusinessTopologyTest` | Agregación por tienda y ventana de `eventTime` (`aggregatesMultipleSalesByStoreAndEventTimeWindow`), aceptación de evento tardío dentro de *grace* (`lateSaleWithinGraceIsAggregatedNormally`) y desvío a DLQ de evento tardío fuera de `PT1M + PT15S` (`lateSaleBeyondGraceIsProcessedButRoutedToDlqInsteadOfAggregate`). |
| **Auth válida/inválida y lista filtrada** | `Administrador`: `BffEndpointsSecurityAndContractTest`, `EntraSecurityModeTest`<br/>`frontend`: `App.test.tsx`, `httpApi.test.ts`, `salesFilters.test.ts` | `401` sin token; `200` con `Sales.Read`; `403` en `POST /sales` sin `Sales.Write`; `202` con `Sales.Write`; `400` en `GET /sales?status=PENDING` sin llamar a CRUD; filtrado defensivo solo `PROCESSED`. |
| **Infraestructura y despliegue** | `terraform/tests/*.tftest.hcl`<br/>`scripts/test/*.test.js` | Validación de subredes públicas/privadas, route tables, SGs sin SSH, ALB interno + fallback, API Gateway JWT Authorizer, RDS privado, EKS y validadores de despliegue SSM. |

### Evidencia de ejecución local (suite completa)

Ejecución verificada con `./gradlew.bat test --rerun-tasks`, `npm test` y `terraform test` (**91/91 pruebas aprobadas, 0 fallos**):

| Suite | Clases / Archivos | Pruebas | Fallos | Resultado |
|---|---|---:|---:|---|
| `backend/Venta` | `DlqRecovererTest` (2), `OutboxPublisherServiceTest` (5), `SaleOutboxAndResultIntegrationTest` (3), `VentaApplicationTests` (1) | 11 | 0 | `BUILD SUCCESSFUL` |
| `backend/SaleValidator` | `DlqRecovererTest` (2), `SaleRawKafkaConsumerTest` (2), `SaleValidationServiceTest` (5), `SaleValidatorApplicationTests` (1) | 10 | 0 | `BUILD SUCCESSFUL` |
| `backend/SaleProcessor` | `SaleBusinessTopologyTest` (6), `SaleProcessorApplicationTests` (1) | 7 | 0 | `BUILD SUCCESSFUL` |
| `backend/Administrador` | `BffEndpointsSecurityAndContractTest` (13), `EntraSecurityModeTest` (2), `AdministradorApplicationTests` (1) | 16 | 0 | `BUILD SUCCESSFUL` |
| `frontend` (Vitest) | `App.test.tsx`, `httpApi.test.ts`, `cartReducer.test.ts`, `config.test.ts`, `salesFilters.test.ts`, `jwt.test.ts` | 21 | 0 | `6 passed (6)` |
| `scripts` (`node:test`) | `parseCliArgs`, `buildConfig`, `assertNoSwallowedFlags`, `renderEnv`, `generatorCommands` | 18 | 0 | `18 pass, 0 fail` |
| `terraform` | `alb`, `api_gateway`, `compute`, `database`, `eks`, `network`, `security` (`.tftest.hcl`) | 8 | 0 | `8 passed, 0 failed` |

---

## Evidencia operativa (Auth, flujo E2E, lista filtrada, Kafka lag/ISR, escalado y recuperación)

### 1. Autenticación y autorización (válida / inválida)

| Caso | Comando reproducible | Resultado esperado / verificado |
|---|---|---|
| Sin token (API Gateway JWT Authorizer) | `curl.exe -i <api-url>/stores` | `401 Unauthorized` (rechazado en API Gateway antes del VPC Link/ALB). |
| Token Entra ID válido con `Sales.Read` | `curl.exe -i -H "Authorization: Bearer <token-read>" <api-url>/stores` | `200 OK` con catálogo de tiendas desde el BFF. |
| Token Entra ID solo con `Sales.Read` intentando crear venta | `curl.exe -i -X POST -H "Authorization: Bearer <token-read>" <api-url>/sales` | `403 Forbidden` (exige scope `Sales.Write`). |
| Token Entra ID con `Sales.Write` creando venta | `curl.exe -i -X POST -H "Authorization: Bearer <token-write>" -H "Idempotency-Key: <uuid>" -H "Content-Type: application/json" -d '{"storeId":"s-1","items":[{"productId":"p-1","quantity":2}]}' <api-url>/sales` | `202 Accepted` con `{ "saleId": "...", "status": "PENDING" }`. |
| Intento de acceso externo a métricas Prometheus | `curl.exe -i -H "Authorization: Bearer <token>" <api-url>/actuator/prometheus` | `403 Forbidden` (bloqueado por regla fija del ALB interno; sin token responde `401`). |

### 2. Flujo de compra y lista filtrada (`PROCESSED`)

- **Compra válida**: `POST /sales` retorna `202` (`PENDING`); el polling a `GET /sales/{saleId}/status` transita a `PROCESSED` tras completar `ventas-raw → ventas-validadas → ventas-procesadas` y persistir el total en RDS.
- **Compra inválida (`p-999`, precio `0`)**: `POST /sales` retorna `202` (`PENDING`), `SaleValidator` envía a `ventas-raw-dlq` + `ventas-rechazadas` y `GET /sales/{saleId}/status` pasa a `REJECTED`.
- **Lista filtrada**:
  - `GET <api-url>/sales?status=PROCESSED` → `200 OK`, devuelve exclusivamente ventas en estado `PROCESSED` ordenadas por `processedAt DESC`.
  - `GET <api-url>/sales?status=PENDING` o `status=REJECTED` → `400 Bad Request` rechazado en el BFF (`InvalidSaleStatusFilterException`).

### 3. Kafka Lag e ISR (*In-Sync Replicas*)

El cluster Kafka en AWS opera con 2 brokers privados distribuidos en 2 AZs (`ec2-broker-1` en `private-a`, `ec2-broker-2` en `private-b`), 3 particiones por topic, `RF=2`, `min.insync.replicas=1`, `exactly_once_v2` en `SaleProcessor` y `read_committed` en `Venta`.

Verificación por CLI vía AWS SSM en `ec2-broker-1` (también visible en Kafka UI `https://kafka.martin-romero.cl` y Grafana `ET Sales / Kafka y ZooKeeper`):

```bash
# 1. Verificar líderes, réplicas e ISR (Replicas: 1,2 / Isr: 1,2 en cada partición)
sudo docker exec et-kafka kafka-topics --bootstrap-server localhost:9092 --describe --topic ventas-raw
sudo docker exec et-kafka kafka-topics --bootstrap-server localhost:9092 --describe --topic ventas-validadas

# 2. Verificar consumer lag por grupo (LAG = 0 en estado estable)
sudo docker exec et-kafka kafka-consumer-groups --bootstrap-server localhost:9092 --describe --group sales-validator
sudo docker exec et-kafka kafka-consumer-groups --bootstrap-server localhost:9092 --describe --group sales-processor
sudo docker exec et-kafka kafka-consumer-groups --bootstrap-server localhost:9092 --describe --group venta-results
```

### 4. Escalado horizontal y recuperación (Amazon EKS — equivalente a Docker Swarm)

> **Nota de orquestación**: en lugar de Docker Swarm, el proyecto utiliza **Amazon EKS** con 2 Managed Node Groups (`api` y `processing`, `min=1, max=2`), cubriendo de forma equivalente el escalado horizontal, distribución de réplicas y autorrecuperación.

- **Escalado horizontal (scale-out del grupo `processing` y `sale-validator`)**:
  ```bash
  # Agregar 2.º nodo al node group processing
  aws eks update-nodegroup-config --cluster-name et-sales-eks \
    --nodegroup-name et-sales-eks-processing \
    --scaling-config minSize=1,maxSize=2,desiredSize=2

  # Escalar SaleValidator a 2 réplicas (topologySpreadConstraints las reparte entre nodos)
  kubectl -n et-sales scale deploy sale-validator --replicas=2
  kubectl -n et-sales get pods -o wide -l app=sale-validator
  ```
  Con 2 réplicas, Kafka rebalancea las 3 particiones de `ventas-raw` entre ambos miembros del grupo `sales-validator` (máximo efectivo: 3 réplicas = 1 por partición). `sale-processor` permanece en 1 réplica (`strategy: Recreate`) por su store local RocksDB. Detalle completo en [`DEPLOY_EKS.md`](DEPLOY_EKS.md#71-demo-de-scale-out-node-group-processing).
- **Recuperación ante fallos**:
  - **Caída de pod stateless (`administrador`, `venta`, `sale-validator`)**: `startupProbe`, `readinessProbe` y `livenessProbe` sobre `/actuator/health` retiran el pod del servicio y el Deployment de EKS crea un reemplazo automáticamente (`kubectl -n et-sales delete pod -l app=sale-validator`).
  - **Caída de pod stateful (`sale-processor`)**: al reiniciarse sobre `emptyDir`, Kafka Streams reconstruye automáticamente el *state store* RocksDB (`processed-event-ids-store`) desde los *changelog topics* de Kafka con `exactly_once_v2`, preservando la deduplicación sin reprocesar ventas.
  - **Caída de un broker Kafka**: con `RF=2` y `min.insync.replicas=1`, el broker sobreviviente asume liderazgo de particiones y el pipeline continúa procesando; al regresar el broker caído, resincroniza el ISR automáticamente. Si ambos brokers quedan inaccesibles, `OutboxPublisherService` en `Venta` conserva los registros en `outbox_events` con backoff exponencial y los publica al recuperarse Kafka.

---

## Segmentación de red, seguridad, SSM y DNS (AWS VPC)

Configuración declarada en [`terraform/`](terraform/) y validada por `terraform test` (`network.tftest.hcl`, `security.tftest.hcl`, `compute.tftest.hcl`, `alb.tftest.hcl`, `api_gateway.tftest.hcl`, `database.tftest.hcl`, `eks.tftest.hcl`).

### Subredes y zonas de disponibilidad (`et-sales-vpc` · `10.0.0.0/16` · `us-east-1`)

| Subred | CIDR | Tipo | AZ | Recursos alojados |
|---|---|---|---|---|
| `et-sales-public-a` | `10.0.0.0/24` | Pública | AZ 0 (`us-east-1a`) | NAT Gateway (EIP), `ec2-frontend`, `ec2-zookeeper` (Kafka UI), `ec2-monitoring` (Grafana) |
| `et-sales-public-b` | `10.0.1.0/24` | Pública | AZ 1 (`us-east-1b`) | Alta disponibilidad pública / fallback ALB público si `alb_internal=false` |
| `et-sales-private-a` | `10.0.10.0/24` | Privada | AZ 0 (`us-east-1a`) | `ec2-broker-1` (Kafka Broker 1), EKS Node Group `api`, ALB interno, VPC Link, RDS subnet group |
| `et-sales-private-b` | `10.0.11.0/24` | Privada | AZ 1 (`us-east-1b`) | `ec2-broker-2` (Kafka Broker 2), EKS Node Group `processing`, ALB interno, VPC Link, RDS PostgreSQL 16 |

### Route Tables

| Route Table | Subredes asociadas | Destino | Target | Efecto de segmentación |
|---|---|---|---|---|
| `et-sales-public-rt` | `et-sales-public-a`, `et-sales-public-b` | `10.0.0.0/16`<br/>`0.0.0.0/0` | `local`<br/>`et-sales-igw` | Acceso directo a internet solo para puntos de entrada públicos (Nginx/TLS y NAT GW). |
| `et-sales-private-rt` | `et-sales-private-a`, `et-sales-private-b` | `10.0.0.0/16`<br/>`0.0.0.0/0` | `local`<br/>`et-sales-nat` | Sin rutas entrantes desde internet; salida únicamente vía NAT Gateway (descarga de imágenes/paquetes y SSM). |

### Security Groups (sin SSH puerto 22)

Ningún Security Group abre el puerto `22/TCP` y ninguna instancia EC2 utiliza *key pair* SSH.

| Security Group | Adjunto a | Ingress permitido | Egress |
|---|---|---|---|
| `frontend-sg` | `ec2-frontend` | `80/TCP`, `443/TCP` desde `0.0.0.0/0` | `0.0.0.0/0` |
| `monitoring-sg` | `ec2-monitoring` | `80/TCP`, `443/TCP` desde `0.0.0.0/0`; telemetría `3100`, `4317`, `4318`, `9090` solo desde `kafka-sg`, `zookeeper-sg` y `EKS Cluster SG` | `0.0.0.0/0` |
| `kafka-ui-sg` | `ec2-zookeeper` | `80/TCP`, `443/TCP` desde `0.0.0.0/0` (Nginx → Kafka UI `127.0.0.1:8080`) | — |
| `zookeeper-sg` | `ec2-zookeeper` | `2181/TCP` solo desde `kafka-sg`; métricas (`12345`, `9100`, `9405`) solo desde `monitoring-sg` | `0.0.0.0/0` |
| `kafka-sg` | `ec2-broker-1`, `ec2-broker-2` | Todo tráfico desde `kafka-sg` y `monitoring-sg`; `9092/TCP` solo desde `zookeeper-sg` y `EKS Cluster SG` | `0.0.0.0/0` (vía NAT) |
| `rds-sg` | RDS PostgreSQL 16 | `5432/TCP` solo desde subredes privadas (`10.0.10.0/24`, `10.0.11.0/24`) y `EKS Cluster SG` | Restringido |
| `apigw-vpc-link-sg` | API Gateway VPC Link | — | `80/TCP` solo a `10.0.0.0/16` |
| `alb-sg` | ALB interno | `80/TCP` solo desde `apigw-vpc-link-sg` | `0-65535/TCP` a `10.0.0.0/16` |
| `EKS Cluster SG` | Nodos EKS (`api`, `processing`) | `30080/TCP` (BFF NodePort) solo desde `alb-sg` + tráfico interno de cluster | `0.0.0.0/0` (vía NAT) |

### Acceso administrativo (AWS SSM) y DNS / TLS

- **AWS Systems Manager (SSM)**: las 5 EC2 usan `iam_instance_profile = LabInstanceProfile`, IMDSv2 obligatorio (`http_tokens = required`) y `amazon-ssm-agent` instalado/habilitado en `terraform/resources/user_data.sh`. Todo despliegue remoto (`scripts/`) usa S3 prefirmado + SSM Run Command, y el acceso interactivo o *port-forwarding* se realiza sin SSH mediante `aws ssm start-session --target <instance-id>`.
- **DNS y TLS (Nginx + Certbot Let's Encrypt)**:

| Servicio | Dominio / Endpoint | Instancia / Recurso | Exposición |
|---|---|---|---|
| Frontend SPA (React) | `https://et.martin-romero.cl` | `ec2-frontend` (EIP, `:443 → 127.0.0.1:8080`) | Pública con TLS |
| Kafka UI (Kafbat) | `https://kafka.martin-romero.cl` | `ec2-zookeeper` (EIP, `:443 → 127.0.0.1:8080`) | Pública con TLS + login (`LOGIN_FORM`) |
| Grafana | `https://monitoring.martin-romero.cl` | `ec2-monitoring` (EIP, `:443 → 127.0.0.1:3000`) | Pública con TLS + login (Prometheus `9090` y Loki `3100` solo internos) |
| API BFF (HTTP API) | `https://<api-id>.execute-api.us-east-1.amazonaws.com` | API Gateway → VPC Link → ALB interno → EKS (`:30080`) | Pública con TLS + JWT Authorizer Entra ID |

### Comandos AWS CLI para obtener salidas en vivo de red, SG, SSM y DNS

```powershell
# Subredes y AZs de la VPC
$VPC_ID = terraform -chdir=terraform output -raw vpc_id
aws ec2 describe-subnets --filters "Name=vpc-id,Values=$VPC_ID" --query "Subnets[*].{Name:Tags[?Key=='Name']|[0].Value,CIDR:CidrBlock,AZ:AvailabilityZone,Public:MapPublicIpOnLaunch}" --output table

# Route Tables
aws ec2 describe-route-tables --filters "Name=vpc-id,Values=$VPC_ID" --query "RouteTables[*].{Name:Tags[?Key=='Name']|[0].Value,Routes:Routes[*].[DestinationCidrBlock,GatewayId,NatGatewayId]}" --output table

# Security Groups (verificar ausencia de puerto 22)
aws ec2 describe-security-groups --filters "Name=vpc-id,Values=$VPC_ID" --query "SecurityGroups[*].{Group:GroupName,Ingress:IpPermissions[*].[FromPort,ToPort,IpProtocol]}" --output table

# Instancias gestionadas por SSM (Online)
aws ssm describe-instance-information --query "InstanceInformationList[*].{InstanceId:InstanceId,PingStatus:PingStatus,IP:IPAddress,Platform:PlatformName}" --output table

# Resolución DNS de los 3 dominios públicos
Resolve-DnsName et.martin-romero.cl, kafka.martin-romero.cl, monitoring.martin-romero.cl -Type A
```

---

## Despliegue en AWS Academy (EKS + EC2)

El despliegue completo en AWS Academy está documentado paso a paso en **[`DEPLOY_EKS.md`](DEPLOY_EKS.md)**:

1. **Infraestructura (Terraform)**: crea VPC, RDS PostgreSQL 16, 5 EC2 (`ec2-frontend`, `ec2-zookeeper`, `ec2-broker-1`, `ec2-broker-2`, `ec2-monitoring`), cluster EKS (`api` y `processing`), ECR, ALB interno y API Gateway con JWT Authorizer.
2. **Configuración de las 5 EC2 (Node.js)**: el orquestador en [`scripts/`](scripts/README.md) despliega `monitoring`, `kafka`, `frontend` y `agent` vía S3 + SSM Run Command e instala Nginx + Certbot automáticamente.
3. **Microservicios y agentes en EKS**: publicación de imágenes en ECR y despliegue con Kustomize (`k8s/` y `k8s/monitoring/`).

---

## ADR-001: Separación entre MS Validador (`SaleValidator`) y MS de Negocio (`SaleProcessor`)

- **Estado**: Aceptado
- **Fecha**: 2026-04

### Contexto

El flujo de ventas procesa eventos desde `ventas-raw` hasta emitir resultados finales (`ventas-procesadas` / `ventas-rechazadas`) y agregados por tienda y ventana temporal (`ventas-agregadas`). El pipeline debe:
1. Rechazar mensajes malformados o con datos inválidos (JSON roto, campos faltantes, timestamps fuera de rango, precios/cantidades `<= 0`) enviándolos a una DLQ (`ventas-raw-dlq`) sin detener el procesamiento.
2. Garantizar idempotencia por `eventId`, aplicar reglas de negocio (límites de cantidad/monto y cálculo de total final) y mantener agregaciones por ventana basadas en `eventTime` con estado recuperable.

### Decisión

Separar el procesamiento asíncrono en **dos microservicios independientes** conectados mediante el topic intermedio `ventas-validadas`:

1. **`SaleValidator` (Etapa 1 — Stateless, Spring Kafka)**: consume `ventas-raw`, valida estructura/esquema y rangos básicos, normaliza campos y enruta a `ventas-validadas` (válidos) o a `ventas-raw-dlq` + `ventas-rechazadas` (inválidos).
2. **`SaleProcessor` (Etapa 2 — Stateful, Kafka Streams + RocksDB)**: consume exclusivamente `ventas-validadas`, deduplica por `eventId` usando un *state store* persistente (`processed-event-ids-store`), calcula totales/reglas de negocio hacia `ventas-procesadas` (o `ventas-rechazadas`) y calcula agregados por ventana temporal hacia `ventas-agregadas`.

### Justificación

- **Aislamiento entre procesamiento *stateless* y *stateful***: `SaleValidator` no mantiene estado local ni *changelog topics*, por lo que escala y reinicia rápidamente sin rebalanceos costosos de RocksDB. `SaleProcessor` concentra la complejidad con estado (deduplicación y ventanas) sobre un stream ya saneado.
- **Compuerta defensiva ante *poison pills***: errores de deserialización o esquemas corruptos se absorben en la Etapa 1 y se derivan a `ventas-raw-dlq`, evitando que contaminen o bloqueen la topología de Kafka Streams y sus *state stores*.
- **Evolución y reprocesamiento independientes**: los contratos de entrada cambian a un ritmo distinto que las reglas de negocio o ventanas analíticas. Tener `ventas-validadas` permite reprocesar eventos ya validados ante cambios de cálculo o nuevas agregaciones sin volver a leer `ventas-raw`.
- **Observabilidad y responsabilidad única**: métricas de calidad de datos (rechazos de esquema/DLQ) quedan separadas de métricas de negocio (deduplicación, rechazos de reglas, latencia de ventanas).

### Consecuencias (Trade-offs)

- **Positivas**: menor acoplamiento, tolerancia a fallos más limpia en Kafka Streams, escalado diferenciado y pruebas unitarias/topológicas más simples por servicio.
- **Negativas**: un salto adicional de red/serialización en Kafka (`ventas-validadas`), un microservicio extra que construir/desplegar en EKS y mayor configuración de topics. Este costo se mitiga con el despliegue automatizado por Kustomize y la observabilidad unificada en Grafana/Prometheus/Loki.

### Alternativa considerada

- **Unificar validación y lógica de negocio en un único microservicio Kafka Streams** usando `branch()` para separar registros inválidos hacia la DLQ.
- **Motivo de descarte**: acopla el manejo de errores de deserialización y *poison pills* al mismo ciclo de vida de los *state stores* de RocksDB, impide escalar la validación sin provocar rebalanceos de estado en Kafka Streams y dificulta reprocesar únicamente eventos válidos ante cambios de reglas de negocio.
