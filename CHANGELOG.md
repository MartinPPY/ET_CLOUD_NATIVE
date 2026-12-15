# Changelog

Todos los cambios relevantes de este proyecto se documentan en este archivo.

El formato se basa en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y el proyecto adopta
[Versionado Semántico](https://semver.org/lang/es/).

## Cómo mantener este archivo

- Registra los cambios en la sección `Unreleased` dentro del mismo PR que los introduce.
- Agrupa las entradas bajo: `Added` (nuevo), `Changed` (modificado), `Deprecated` (obsoleto), `Removed` (eliminado),
  `Fixed` (corregido) y `Security` (seguridad).
- Escribe cada entrada como una línea breve orientada al impacto, no al detalle de implementación.
- Al publicar una versión, mueve `Unreleased` a una sección `## [X.Y.Z] - AAAA-MM-DD` y deja `Unreleased` vacío.
- Los cambios incompatibles (`BREAKING CHANGE`) incrementan la versión mayor y se destacan en `Changed` o `Removed`.

## [Unreleased]

### Added
- Documentación base del repositorio: `AGENTS.md`, `CLAUDE.md`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md` y
  `CHANGELOG.md`.
- Definición de la estrategia de branching Trunk Based Development y de la convención de commits (Conventional Commits).
- Microservicio CRUD (`backend/Venta`) en Spring Boot con catálogo, registro transaccional de ventas `PENDING` + Outbox en PostgreSQL, publicador Kafka a `ventas-raw`, consumidores de `ventas-procesadas` y `ventas-rechazadas`, y filtro explícito `status=PROCESSED`.
- BFF (`backend/Administrador`) en Spring Boot con contrato para vistas, coordinación HTTP al MS CRUD y autorización contextual por scopes (`Sales.Read`, `Sales.Write`).
- `Dockerfile` para ambos servicios backend y `backend/docker-compose.yml` con PostgreSQL para simulación local sin Apache Kafka.
- Frontend React con tienda (catálogo, carrito, checkout y seguimiento de la venta) y panel de ventas procesadas
  que solo muestra ventas `PROCESSED`.
- Inicio de sesión con Microsoft Entra ID (Authorization Code + PKCE) y envío del access token a la API; vista de sesión
  que distingue ID token de access token.
- Modos simulados de autenticación y API para desarrollar el frontend sin depender del backend ni de Entra ID.
- Imagen Docker del frontend (nginx) con configuración en tiempo de ejecución y health check `/healthz`.
- Guía de configuración de Entra ID y propuesta de contrato Frontend ↔ BFF.
- Infraestructura de red en Terraform para AWS Academy: VPC con 2 zonas de disponibilidad, 2 subredes públicas, 2
  privadas y un NAT Gateway.
- Base de datos RDS PostgreSQL 16 privada y tres instancias EC2 (`ec2-zookeeper`, `ec2-broker-2`, `ec2-monitoring`) con
  Debian 13, Docker, Docker Compose y agente SSM, con grupos de seguridad separados para Kafka y monitoreo.
- Orquestación unificada en `docker-compose.yml` raíz y `.env.example` para ejecutar Frontend + BFF + MS CRUD + PostgreSQL en modo producción local con Microsoft Entra ID y sin Kafka (`APP_KAFKA_ENABLED=false`).
- Filtro `CorrelationIdResponseFilter` en el BFF (`backend/Administrador`) para propagar y devolver `X-Correlation-Id` en todas las respuestas, más soporte CORS explícito para `Accept` y pruebas de preflight.
- Servicio local de **Apache Kafka + ZooKeeper** (`confluentinc/cp-zookeeper:7.7.1`, `confluentinc/cp-kafka:7.7.1`, `kafka-init` con 6 topics explícitos) en el `docker-compose.yml` raíz con `APP_KAFKA_ENABLED=true` en `ms-crud`.
- Microservicio **MS Procesador 1 · Validación** (`backend/SaleValidator`) en Spring Boot 4.2 / Java 21 que valida y normaliza `ventas-raw` hacia `ventas-validadas` y enruta inválidos a `ventas-raw-dlq` + `ventas-rechazadas`.
- Microservicio **MS Procesador 2 · Negocio** (`backend/SaleProcessor`) en Spring Boot 4.2 / Java 21 con **Kafka Streams** (estado persistente recuperable) para deduplicación idempotente por `eventId`, cálculo de total final hacia `ventas-procesadas` y agregación por tienda/ventana con `eventTime` hacia `ventas-agregadas`.
- Kafka UI (Kafbat `v1.5.1`) en el `docker-compose.yml` raíz, disponible en `http://localhost:8089` (solo `127.0.0.1`).
- Despliegue de Kafka UI para `ec2-zookeeper` (`deploy/ec2-zookeeper/kafka-ui`), accesible por túnel SSM y con login,
  sin abrir puertos en los grupos de seguridad.
- Cluster **EKS** en Terraform para AWS Academy, sin Auto Mode y destruible por completo con `terraform destroy`, con
  2 nodos: `api` (Administrador + Venta) y `processing` (SaleValidator + SaleProcessor).
- Repositorios **ECR** para las imágenes de los cuatro microservicios.
- **API Gateway** HTTP con **JWT Authorizer** de Microsoft Entra ID que llega por VPC Link a un **ALB interno**
  (`alb-sg`) hacia el BFF; acceso del cluster a RDS (`rds-sg`) y a Kafka.
- Frontend en el bucket privado `et-cloud-native-frontend` servido por **CloudFront** (HTTPS).
- Manifiestos de Kubernetes en `k8s/` y guía `DEPLOY_EKS.md` con los comandos de build, push a ECR, despliegue y
  destrucción.
- **Observabilidad** centralizada en `ec2-monitoring` (`deploy/monitoring`): Prometheus con *remote write*, Loki y
  Grafana publicados en `<api_endpoint>/grafana` (API Gateway → ALB interno) con login de Microsoft Entra ID y
  datasources Prometheus, Loki y CloudWatch.
- Agente de las EC2 (`deploy/agent`) con Alloy (logs de Docker → Loki) y node-exporter, y exporter JMX de Prometheus
  para ZooKeeper (9405) y los brokers Kafka (9404) en `deploy/zookeeper` y `deploy/broker`.
- Agentes de telemetría del cluster EKS (`k8s/monitoring`): DaemonSet de Alloy (kubelet, cAdvisor, pods anotados y
  logs de pods), node-exporter y kube-state-metrics.
- Métricas Prometheus (`/actuator/prometheus`) en los cuatro microservicios con Micrometer, etiquetadas por
  `application` y con histogramas de latencia HTTP.
- Dashboards de Grafana: resumen, cluster EKS, microservicios, Kafka y ZooKeeper, infraestructura EC2, servicios AWS
  (CloudWatch) y logs, generados por `deploy/monitoring/grafana/generate-dashboards.js`.
- Despliegue del frontend en `ec2-frontend` (`deploy/frontend`) servido en `https://et.martin-romero.cl`: Nginx del
  host con TLS de Certbot como proxy inverso al contenedor publicado solo en `127.0.0.1:8080`, con redirect URIs de
  Entra ID y CORS del BFF/API Gateway apuntando al dominio.
- Script de despliegue automático de las EC2 (`scripts/`, Node.js con ES Modules y AWS SDK v3): sube `deploy/` y
  `frontend/` al bucket S3 `actividad-devops` y, por SSM, despliega monitoreo, Kafka (ZooKeeper + Kafka UI, brokers 1 y 2 y topics),
  el frontend y los agentes de telemetría, con Nginx y certificados de Certbot por defecto (`--no-tls` para omitirlos).
- Generador de ventas de prueba (`deploy/broker/generate-sales.py`, Python 3 sin dependencias) que se ejecuta en un
  broker y publica en `ventas-raw` cada 3 segundos ventas válidas, tardías (dentro y fuera del período de gracia) e
  inválidas, para demostrar validación, DLQ, agregación por ventana y eventos fuera de orden.
- El target `kafka` de `scripts/` deja el generador de ventas corriendo en `ec2-broker-1` como servicio de systemd
  (`et-sales-generator`, se reinicia si falla y se reemplaza en cada despliegue); `--no-generator` lo detiene.

### Changed
- Contrato Outbox de `backend/Venta` (`SaleRawEvent` y `OutboxPublisherService`) ampliado de forma compatible hacia atrás con `eventId` y cabecera Kafka `X-Event-Id`.
- Backend (`Administrador` y `Venta`) actualizado de Java 17 a Java 21 (toolchain de Gradle e imágenes Docker).
- Cliente HTTP del frontend (`frontend/src/api/httpApi.ts`) mejorado con envío automático de `X-Correlation-Id`, lectura de detalles de error del BFF (`ApiErrorResponse`) y manejo claro de errores de conexión.
- `ShopPage` reinicia `Idempotency-Key` al modificar el carrito o cambiar de tienda tras un error, preservándola en reintentos del mismo checkout.
- `sg-monitoring` acepta tráfico desde `sg-kafka` solo por TCP en los puertos de envío de telemetría (Loki 3100, OTLP
  4317/4318 y Prometheus remote write 9090), configurables con `monitoring_ingress_ports`.
- Kafka UI de `ec2-zookeeper` (`deploy/zookeeper`) se publica en `<api_endpoint>/kafka-ui` a través de API Gateway y
  del ALB interno, con login OAuth2 de Microsoft Entra ID en lugar de usuario y contraseña; `sg-kafka` solo acepta su
  puerto desde `alb-sg`.
- `sg-monitoring` acepta además la telemetría de los nodos EKS (mismos puertos de `monitoring_ingress_ports`) y el
  puerto de Grafana desde `alb-sg`.
- El ALB responde `403` a `/actuator/prometheus` y `/actuator/metrics` para que las métricas del BFF solo sean
  accesibles dentro del cluster.
- `SalesPage` carga tiendas en paralelo junto a las ventas procesadas para mostrar nombres legibles de tienda manteniendo el filtro estricto `PROCESSED`.
- Documentación actualizada en `DEPLOY_EKS.md` (configuración automatizada de EC2 mediante `scripts/` en Node.js) y `README.md` (guía reproducible, diagrama de arquitectura actualizado y ADR-001 de separación entre `SaleValidator` y `SaleProcessor`).
- Los dos brokers Kafka pasan a subredes privadas, uno por AZ (`ec2-broker-1` en `private-a` y `ec2-broker-2` en
  `private-b`), con un único `deploy/broker` parametrizado por `KAFKA_BROKER_ID`. `ec2-zookeeper` queda en la
  subred pública solo con ZooKeeper y Kafka UI (DNS + EIP), con el nuevo `sg-zookeeper`: el 2181 solo se abre a
  `sg-kafka` y los puertos de métricas solo a `sg-monitoring`. Se actualizan el bootstrap de EKS, Prometheus,
  dashboards y el script de despliegue.
- Los node groups de EKS (`api` y `processing`) admiten scale-out: tamaño configurable por grupo
  (`eks_node_group_max_size`, 2 por defecto), `desired_size` ignorado por Terraform tras el escalado manual y
  `sale-validator` con `topologySpreadConstraints` por nodo. Guía de la demo en `DEPLOY_EKS.md` §7.1.
- `SaleProcessor` usa `processing.guarantee=exactly_once_v2` (configurable con `KAFKA_STREAMS_PROCESSING_GUARANTEE`): el
  store de deduplicación, las salidas y los offsets se confirman en una sola transacción. `Venta` consume con
  `isolation.level=read_committed`.

### Fixed
- El Outbox de `Venta` ya no abandona eventos: reintenta con backoff exponencial (2 s → 5 min, columna
  `next_attempt_at`), sigue reintentando los `FAILED` y cuenta los fallos en `outbox.publish.failures`; antes una
  caída de Kafka de unos 10 s dejaba la venta `PENDING` para siempre.
- Los consumidores Kafka de `Venta` y `SaleValidator` reintentan con backoff exponencial (8 intentos, 1 s → 60 s) sin
  confirmar el offset y, al agotarse o si el payload es inválido, envían el registro original a `ventas-raw-dlq` con
  `sourceTopic` y el motivo (`RETRY_EXHAUSTED`); antes se descartaba tras los reintentos por defecto.
- Las ventas cuyo `eventTime` llega después de la ventana + gracia ya no se descartan en silencio en `ventas-agregadas`:
  se registran en log, en la métrica `sales.late.events.dropped` y en `ventas-raw-dlq` con el motivo
  `LATE_EVENT_BEYOND_GRACE` (la venta sigue `PROCESSED`). Nuevos paneles de confiabilidad en Grafana.
- Loki quedaba `unhealthy` y Grafana no arrancaba: la imagen de Loki 3.x no tiene shell, por lo que se quita su
  healthcheck y Grafana depende de `service_started`; el script de despliegue verifica `/ready` desde el host.

## [0.1.0] - 2026-12-09

### Added
- Commit inicial del repositorio y entrega de tareas iniciales del encargo.

[Unreleased]: https://github.com/MartinPPY/et/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/MartinPPY/et/releases/tag/v0.1.0
