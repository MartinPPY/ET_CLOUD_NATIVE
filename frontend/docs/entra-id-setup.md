# Configuración de Microsoft Entra ID

Guía paso a paso para registrar las aplicaciones en Microsoft Entra ID y conectar el frontend con
OpenID Connect + OAuth 2.0 Authorization Code con PKCE.

Se crean **dos registros de aplicación**:

| Registro              | Representa                      | Para qué sirve                                                             |
|-----------------------|---------------------------------|----------------------------------------------------------------------------|
| `et-cloud-native-api` | La API (API Gateway → BFF)      | Expone los scopes `Sales.Read` y `Sales.Write`. Es la *audiencia* del access token. |
| `et-cloud-native-web` | El frontend React (SPA)         | Cliente público. Inicia sesión y pide access tokens para la API. Sin secretos. |

Con esto, el **ID token** (audiencia = SPA) identifica al usuario en el frontend, y el **access token**
(audiencia = API, con `scp`) es el único que viaja a API Gateway.

---

## 0. Requisito: un tenant donde puedas registrar aplicaciones

1. Entra a <https://entra.microsoft.com> con tu cuenta.
2. Ve a **Identity → Applications → App registrations → New registration**.
3. Si te aparece un error de permisos, tu tenant (por ejemplo, el de la universidad) no permite registrar
   aplicaciones. En ese caso crea una cuenta gratuita de Azure con un correo personal
   (<https://azure.microsoft.com/free>). Viene con su propio directorio, en el que eres administrador global.

Anota el **Directory (tenant) ID**, que aparece en **Overview**.

---

## 1. Registrar la API (`et-cloud-native-api`)

1. **App registrations → New registration**
   - Name: `et-cloud-native-api`
   - Supported account types: **Accounts in this organizational directory only (Single tenant)**
   - Redirect URI: déjalo vacío.
   - **Register**.
2. Anota el **Application (client) ID**. Desde aquí lo llamaremos `<API_CLIENT_ID>`.
3. **Expose an API**
   - En *Application ID URI* pulsa **Add** y acepta el valor por defecto `api://<API_CLIENT_ID>`.
   - **Add a scope**:
     | Scope name    | Who can consent  | Admin consent display name | Descripción                  |
     |---------------|------------------|----------------------------|------------------------------|
     | `Sales.Read`  | Admins and users | Leer catálogo y ventas     | Consultar catálogo y ventas procesadas |
     | `Sales.Write` | Admins and users | Registrar ventas           | Confirmar compras            |
     Deja los dos en estado **Enabled**.
4. **Manifest**: busca `requestedAccessTokenVersion` (dentro de `api`) y cámbialo a `2`.
   En el editor antiguo el campo se llama `accessTokenAcceptedVersion`. Guarda.

   > Esto es importante para API Gateway: con tokens v2 el `iss` es
   > `https://login.microsoftonline.com/<TENANT_ID>/v2.0` y el `aud` es `<API_CLIENT_ID>`.
   > Con tokens v1 el issuer es `https://sts.windows.net/<TENANT_ID>/` y el authorizer los rechazaría.

---

## 2. Registrar el frontend (`et-cloud-native-web`)

1. **App registrations → New registration**
   - Name: `et-cloud-native-web`
   - Supported account types: **Single tenant**
   - Redirect URI: plataforma **Single-page application (SPA)**, valor `http://localhost:5173/redirect.html`
   - **Register**.
2. Anota el **Application (client) ID**. Desde aquí lo llamaremos `<WEB_CLIENT_ID>`.
3. **Authentication**
   - En *Single-page application* agrega también la URL desplegada cuando exista:
     `https://<dominio-del-frontend>/redirect.html`
   - *Front-channel logout URL*: opcional.
   - **No** marques *Access tokens* ni *ID tokens* en *Implicit grant and hybrid flows*: usamos code + PKCE.
   - *Allow public client flows*: **No**.
4. **API permissions → Add a permission → My APIs → `et-cloud-native-api` → Delegated permissions**
   - Marca `Sales.Read` y `Sales.Write` → **Add permissions**.
   - Pulsa **Grant admin consent for <tenant>**. Si no lo haces, cada usuario verá la pantalla de consentimiento la
     primera vez.
5. **Certificates & secrets**: no se crea ningún secreto. Una SPA es un cliente público y PKCE reemplaza al secreto.

> **Por qué la plataforma "SPA":** solo con ella Entra ID permite canjear el código por tokens desde el
> navegador (CORS) y exige PKCE. Si registras la URL como "Web", verás el error `AADSTS9002326`.

---

## 3. Configurar el frontend

Copia el ejemplo y complétalo. `.env.local` está en `.gitignore` y no se commitea:

```bash
cd frontend
cp .env.example .env.local
```

```dotenv
VITE_AUTH_MODE=entra
VITE_API_MODE=mock        # cámbialo a "http" cuando el BFF esté disponible
VITE_ENTRA_CLIENT_ID=<WEB_CLIENT_ID>
VITE_ENTRA_TENANT_ID=<TENANT_ID>
VITE_ENTRA_REDIRECT_URI=http://localhost:5173/redirect.html
VITE_ENTRA_POST_LOGOUT_REDIRECT_URI=http://localhost:5173/
VITE_API_SCOPES=api://<API_CLIENT_ID>/Sales.Read api://<API_CLIENT_ID>/Sales.Write
VITE_API_BASE_URL=https://<api-id>.execute-api.us-east-1.amazonaws.com
```

Luego ejecuta `npm run dev`, abre <http://localhost:5173> e inicia sesión con Microsoft.

En la vista **Sesión** puedes comprobar la diferencia entre los dos tokens:

| Claim | ID token          | Access token                             |
|-------|-------------------|------------------------------------------|
| `aud` | `<WEB_CLIENT_ID>` | `<API_CLIENT_ID>`                        |
| `scp` | (no existe)       | `Sales.Read Sales.Write`                 |
| `iss` | `.../<TENANT_ID>/v2.0` | `.../<TENANT_ID>/v2.0`              |

---

## 4. Datos para API Gateway (equipo de infraestructura / BFF)

JWT authorizer del HTTP API:

| Campo           | Valor                                                       |
|-----------------|-------------------------------------------------------------|
| Identity source | `$request.header.Authorization`                             |
| Issuer          | `https://login.microsoftonline.com/<TENANT_ID>/v2.0`        |
| Audience        | `<API_CLIENT_ID>`                                           |

Scopes por ruta (API Gateway valida el claim `scp`; el valor va **sin** el prefijo `api://...`):

| Ruta                          | Scope         |
|-------------------------------|---------------|
| `GET /stores`, `GET /products`| `Sales.Read`  |
| `POST /sales`                 | `Sales.Write` |
| `GET /sales/{id}/status`      | `Sales.Read`  |
| `GET /sales`                  | `Sales.Read`  |

CORS del HTTP API:
- Allow origins: `http://localhost:5173` y `https://<dominio-del-frontend>`
- Allow headers: `authorization, content-type, idempotency-key`
- Allow methods: `GET, POST, OPTIONS`

Para probar un token inválido, llama a la API sin cabecera o con un token alterado. API Gateway debe responder
`401` sin llegar al BFF.

---

## 5. HTTPS en el despliegue

Fuera de `localhost`, Entra ID **solo acepta redirect URIs `https://`**. Además, PKCE usa `crypto.subtle`, que el
navegador solo habilita en contextos seguros. Por eso el frontend desplegado tiene que servirse por HTTPS. Hay dos
opciones:
- CloudFront delante del ALB público, con el certificado `*.cloudfront.net` por defecto.
- ALB con listener HTTPS y un certificado de ACM, que requiere un dominio propio (Route 53).

Esta decisión corresponde a la infraestructura (Terraform). El frontend no necesita cambios: basta con registrar la URL
final en el paso 2.3 y pasarla al contenedor como `VITE_ENTRA_REDIRECT_URI`.

---

## Errores frecuentes

| Error                     | Causa                                                    | Solución                                   |
|---------------------------|----------------------------------------------------------|--------------------------------------------|
| `AADSTS50011`             | La redirect URI no coincide con la registrada            | Debe ser idéntica, incluido `/redirect.html` |
| `AADSTS9002326`           | La URI está registrada como "Web" y no como "SPA"        | Muévela a la plataforma SPA                |
| `AADSTS65001`             | Falta consentimiento para los scopes de la API           | Grant admin consent (paso 2.4)             |
| `AADSTS500011`            | El scope apunta a una API que no existe                  | Revisa `api://<API_CLIENT_ID>` en `VITE_API_SCOPES` |
| `401` de API Gateway      | Issuer/audience no coinciden (token v1) o falta el scope | Paso 1.4 y tabla de la sección 4           |
| Pantalla "Configuración incompleta" | Faltan variables `VITE_ENTRA_*`                | Revisa `.env.local`                        |
