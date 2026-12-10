import { useCallback, useMemo, useState, type ReactNode } from 'react'
import { AuthContext, type AuthState, type AuthUser } from './AuthContext'

const STORAGE_KEY = 'et.mock-auth.user'
const DEMO_USER: AuthUser = { name: 'Usuario de prueba', username: 'demo@example.com' }

function base64Url(value: object): string {
  return btoa(JSON.stringify(value)).replace(/=+$/, '').replace(/\+/g, '-').replace(/\//g, '_')
}

/** Unsigned fake token, only so the session view can show the ID token vs access token difference. */
function fakeJwt(claims: object): string {
  return `${base64Url({ alg: 'none', typ: 'JWT' })}.${base64Url(claims)}.mock-signature`
}

/**
 * Development-only authentication. Lets the UI be built and demoed before the
 * Entra ID app registrations exist. Never use it in a deployed environment.
 */
export function MockAuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<AuthUser | null>(() =>
    sessionStorage.getItem(STORAGE_KEY) ? DEMO_USER : null,
  )

  const login = useCallback(async () => {
    sessionStorage.setItem(STORAGE_KEY, '1')
    setUser(DEMO_USER)
  }, [])

  const logout = useCallback(async () => {
    sessionStorage.removeItem(STORAGE_KEY)
    setUser(null)
  }, [])

  const getAccessToken = useCallback(async () => {
    if (!user) throw new Error('No hay una sesión activa.')
    const now = Math.floor(Date.now() / 1000)
    return fakeJwt({
      aud: 'api://mock-api',
      iss: 'https://login.microsoftonline.com/mock-tenant/v2.0',
      scp: 'Sales.Read Sales.Write',
      name: user.name,
      preferred_username: user.username,
      iat: now,
      exp: now + 3600,
    })
  }, [user])

  const getIdToken = useCallback(() => {
    if (!user) return null
    const now = Math.floor(Date.now() / 1000)
    return fakeJwt({
      aud: 'mock-spa-client-id',
      iss: 'https://login.microsoftonline.com/mock-tenant/v2.0',
      name: user.name,
      preferred_username: user.username,
      iat: now,
      exp: now + 3600,
    })
  }, [user])

  const value = useMemo<AuthState>(
    () => ({
      mode: 'mock',
      isAuthenticated: user !== null,
      inProgress: false,
      user,
      login,
      logout,
      getAccessToken,
      getIdToken,
    }),
    [user, login, logout, getAccessToken, getIdToken],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
