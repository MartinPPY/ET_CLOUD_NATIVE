# Frontend

Aplicación React (Vite + TypeScript) con dos vistas protegidas por Microsoft Entra ID:

- **Tienda** (`/shop`): catálogo, carrito y checkout. Tras confirmar, sigue el estado de la venta
  (`PENDING` → `PROCESSED` / `REJECTED`).
- **Ventas procesadas** (`/sales`): panel que muestra **solo** ventas `PROCESSED`, con filtro por tienda y
  auto-actualización.
- **Sesión** (`/session`): muestra los claims del ID token frente a los del access token (`aud`, `scp`, `iss`), como
  evidencia de la autenticación.

## Arquitectura

```
Navegador ──(Auth Code + PKCE)──> Microsoft Entra ID
    │
    └──(Bearer access token)──> API Gateway (JWT authorizer) ──> VPC Link ──> ALB interno ──> BFF
```

- Autenticación con `@azure/msal-browser` / `@azure/msal-react` (OIDC + OAuth 2.0 Authorization Code con PKCE).
  Los tokens se guardan en `sessionStorage`.
- El access token se pide **solo** con los scopes de la API, así que su audiencia es la API y no la SPA. El ID token
  nunca se envía al backend.
- `redirect.html` es la página puente que exige MSAL v5 para recibir la respuesta de Entra ID, tanto en el login como
  en la renovación silenciosa de tokens.
- El frontend nunca lee Kafka ni PostgreSQL: todo pasa por API Gateway → BFF. El contrato está en
  [docs/bff-contract.md](docs/bff-contract.md).

## Modos de ejecución

Dos banderas permiten avanzar sin depender del resto del equipo:

| Variable         | `mock`                                    | Valor real                          |
|------------------|-------------------------------------------|-------------------------------------|
| `VITE_AUTH_MODE` | Usuario de prueba, sin Entra ID           | `entra`: Microsoft Entra ID         |
| `VITE_API_MODE`  | API simulada en el navegador (sessionStorage) | `http`: API Gateway → BFF       |

La API simulada imita el ciclo real: la venta queda `PENDING` y pasa a `PROCESSED` a los 4 s. El
*Producto de prueba inválido* (precio 0) provoca un `REJECTED`. Ninguno de los modos `mock` se debe usar en un
despliegue.

## Desarrollo local

Requisitos: Node 24+.

```bash
cd frontend
npm install
cp .env.example .env.local   # por defecto, ambos modos en mock
npm run dev                  # http://localhost:5173
```

Para usar Entra ID sigue [docs/entra-id-setup.md](docs/entra-id-setup.md).

## Comandos

| Comando              | Qué hace                                  |
|----------------------|-------------------------------------------|
| `npm run dev`        | Servidor de desarrollo                    |
| `npm run build`      | Typecheck + build de producción en `dist/`|
| `npm run lint`       | ESLint                                    |
| `npm test`           | Suite completa (Vitest)                   |
| `npx vitest run src/cart` | Tests de una carpeta o archivo       |

## Docker

La imagen sirve el build con nginx. La configuración se inyecta **al arrancar el contenedor** desde variables de
entorno: `docker/40-runtime-config.sh` genera `/config.js`. Así la misma imagen sirve para local y para Swarm en AWS
sin recompilar.

```bash
docker compose up --build    # http://localhost:5173, usa .env.local si existe
```

Variables del contenedor: las mismas `VITE_*` de `.env.example`. Por defecto, la imagen usa `entra` + `http`. Todas son
públicas: la SPA es un cliente público y no maneja secretos.

- Health check: `GET /healthz` (para Swarm y el target group del ALB).
- Las rutas desconocidas responden `index.html` (React Router).
- Ejemplo de servicio en `stack.yml`:

```yaml
frontend:
  image: <registry>/et-cloud-native/frontend:<tag>
  environment:
    VITE_AUTH_MODE: entra
    VITE_API_MODE: http
    VITE_ENTRA_CLIENT_ID: <WEB_CLIENT_ID>
    VITE_ENTRA_TENANT_ID: <TENANT_ID>
    VITE_ENTRA_REDIRECT_URI: https://<dominio>/redirect.html
    VITE_ENTRA_POST_LOGOUT_REDIRECT_URI: https://<dominio>/
    VITE_API_SCOPES: api://<API_CLIENT_ID>/Sales.Read api://<API_CLIENT_ID>/Sales.Write
    VITE_API_BASE_URL: https://<api-id>.execute-api.us-east-1.amazonaws.com
  ports:
    - target: 80
      published: 80
      mode: ingress
```

> En el despliegue, el frontend debe servirse por **HTTPS**: Entra ID y PKCE lo exigen. Ver la sección 5 de
> [docs/entra-id-setup.md](docs/entra-id-setup.md).

### Producción: `https://et.martin-romero.cl` (ec2-frontend)

El frontend se publica en `ec2-frontend` con el Nginx del host (TLS con Certbot) delante del contenedor:

```
Navegador ─HTTPS─► Nginx host :443 (deploy/frontend/nginx/et-frontend.conf) ─► contenedor 127.0.0.1:8080
```

1. DNS: registro `A` de `et.martin-romero.cl` apuntando a `terraform output -raw frontend_public_ip`.
2. Nginx del host y certificado: seguir el encabezado de `deploy/frontend/nginx/et-frontend.conf`.
3. Contenedor: en `deploy/frontend`, `cp .env.example .env`, completar valores y `docker compose up -d --build`.
4. Entra ID (app SPA): redirect URIs `https://et.martin-romero.cl/redirect.html` y `https://et.martin-romero.cl/`.
5. CORS: `frontend_url = "https://et.martin-romero.cl"` en `terraform.tfvars` (API Gateway) y
   `CORS_ALLOWED_ORIGINS=https://et.martin-romero.cl` en `k8s/config.env` (BFF).

## Estructura

```
src/
  auth/        MSAL (Entra ID), proveedor mock, guardia de rutas, decodificación de JWT
  api/         tipos del contrato, cliente HTTP, API simulada, filtro PROCESSED
  cart/        estado del carrito (reducer + contexto)
  pages/       Tienda, Ventas procesadas, Sesión, Login
  components/  layout, seguimiento de la venta, badges
  config.ts    configuración (runtime > build time)
  redirect.ts  puente de redirect de MSAL v5
```
