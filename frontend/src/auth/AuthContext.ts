import { createContext, useContext } from 'react'

export interface AuthUser {
  name: string
  username: string
}

export interface AuthState {
  mode: 'entra' | 'mock'
  isAuthenticated: boolean
  /** True while MSAL is processing a login/logout/redirect. */
  inProgress: boolean
  user: AuthUser | null
  login: () => Promise<void>
  logout: () => Promise<void>
  /** OAuth 2.0 access token for the API (audience = API app registration). Sent to API Gateway. */
  getAccessToken: () => Promise<string>
  /** OpenID Connect ID token (audience = this SPA). Identifies the user; never sent to the API. */
  getIdToken: () => string | null
}

export const AuthContext = createContext<AuthState | null>(null)

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside an auth provider')
  return ctx
}
