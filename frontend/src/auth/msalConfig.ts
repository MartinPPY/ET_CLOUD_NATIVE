import {
  BrowserCacheLocation,
  LogLevel,
  type Configuration,
  type RedirectRequest,
} from '@azure/msal-browser'
import type { AppConfig } from '../config'

export function buildMsalConfiguration(config: AppConfig): Configuration {
  return {
    auth: {
      clientId: config.entraClientId,
      // v2.0 endpoint of the tenant: Authorization Code flow with PKCE (MSAL handles the verifier/challenge).
      authority: `https://login.microsoftonline.com/${config.entraTenantId}`,
      redirectUri: config.redirectUri,
      postLogoutRedirectUri: config.postLogoutRedirectUri,
    },
    cache: {
      // sessionStorage: tokens are discarded when the tab is closed.
      cacheLocation: BrowserCacheLocation.SessionStorage,
    },
    system: {
      loggerOptions: {
        logLevel: LogLevel.Warning,
        piiLoggingEnabled: false,
        loggerCallback: (level, message, containsPii) => {
          if (containsPii) return
          if (level === LogLevel.Error) console.error(message)
          else if (level === LogLevel.Warning) console.warn(message)
        },
      },
    },
  }
}

/** Login asks for the OIDC scopes plus consent for the API scopes. */
export function buildLoginRequest(config: AppConfig): RedirectRequest {
  return { scopes: ['openid', 'profile', 'offline_access', ...config.apiScopes] }
}
