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

### Changed
- Backend (`Administrador` y `Venta`) actualizado de Java 17 a Java 21 (toolchain de Gradle e imágenes Docker).
- Cliente HTTP del frontend (`frontend/src/api/httpApi.ts`) mejorado con envío automático de `X-Correlation-Id`, lectura de detalles de error del BFF (`ApiErrorResponse`) y manejo claro de errores de conexión.
- `ShopPage` reinicia `Idempotency-Key` al modificar el carrito o cambiar de tienda tras un error, preservándola en reintentos del mismo checkout.
- `SalesPage` carga tiendas en paralelo junto a las ventas procesadas para mostrar nombres legibles de tienda manteniendo el filtro estricto `PROCESSED`.

## [0.1.0] - 2026-12-09

### Added
- Commit inicial del repositorio y entrega de tareas iniciales del encargo.

[Unreleased]: https://github.com/MartinPPY/et/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/MartinPPY/et/releases/tag/v0.1.0
