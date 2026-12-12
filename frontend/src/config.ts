export type AuthMode = 'entra' | 'mock'
export type ApiMode = 'http' | 'mock'

export interface AppConfig {
  authMode: AuthMode
  apiMode: ApiMode
  entraClientId: string
  entraTenantId: string
  redirectUri: string
  postLogoutRedirectUri: string
  apiScopes: string[]
  apiBaseUrl: string
}

type RawConfig = Record<string, string | undefined>

/**
 * Builds the app configuration. Values injected at runtime in window.__APP_CONFIG__
 * (container entrypoint) take precedence over build-time VITE_* variables, so the same
 * image can be deployed to any environment.
 */
export function buildConfig(runtime: RawConfig, buildTime: RawConfig, origin: string): AppConfig {
  const read = (key: string): string => (runtime[key] || buildTime[key] || '').trim()

  const authMode: AuthMode = read('VITE_AUTH_MODE') === 'entra' ? 'entra' : 'mock'
  const apiMode: ApiMode = read('VITE_API_MODE') === 'http' ? 'http' : 'mock'

  return {
    authMode,
    apiMode,
    entraClientId: read('VITE_ENTRA_CLIENT_ID'),
    entraTenantId: read('VITE_ENTRA_TENANT_ID'),
    redirectUri: read('VITE_ENTRA_REDIRECT_URI') || `${origin}/redirect.html`,
    postLogoutRedirectUri: read('VITE_ENTRA_POST_LOGOUT_REDIRECT_URI') || `${origin}/`,
    apiScopes: read('VITE_API_SCOPES').split(/\s+/).filter(Boolean),
    apiBaseUrl: read('VITE_API_BASE_URL').replace(/\/+$/, ''),
  }
}

/** Returns the list of problems that prevent the configured modes from working. */
export function validateConfig(config: AppConfig): string[] {
  const problems: string[] = []
  if (config.authMode === 'entra') {
    if (!config.entraClientId) problems.push('VITE_ENTRA_CLIENT_ID no está definido.')
    if (!config.entraTenantId) problems.push('VITE_ENTRA_TENANT_ID no está definido.')
    if (config.apiScopes.length === 0) problems.push('VITE_API_SCOPES no está definido.')
  }
  if (config.apiMode === 'http' && !config.apiBaseUrl) {
    problems.push('VITE_API_BASE_URL no está definido.')
  }
  return problems
}

export const config: AppConfig = buildConfig(
  window.__APP_CONFIG__ ?? {},
  import.meta.env as unknown as RawConfig,
  window.location.origin,
)
