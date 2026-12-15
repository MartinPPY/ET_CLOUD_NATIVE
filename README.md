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

## Pruebas automatizadas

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

---

## Despliegue en AWS Academy (EKS + EC2)

El despliegue completo en AWS Academy está documentado paso a paso en **[`DEPLOY_EKS.md`](DEPLOY_EKS.md)**:

1. **Infraestructura (Terraform)**: crea VPC, RDS PostgreSQL 16, 4 EC2, cluster EKS (`api` y `processing`), ECR, ALB interno y API Gateway con JWT Authorizer.
2. **Configuración de las 4 EC2 (Node.js)**: el orquestador en [`scripts/`](scripts/README.md) despliega `monitoring`, `kafka`, `frontend` y `agent` vía S3 + SSM Run Command e instala Nginx + Certbot automáticamente.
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
