import { useCallback, useMemo, type ReactNode } from 'react'
import { InteractionRequiredAuthError, InteractionStatus } from '@azure/msal-browser'
import { useMsal } from '@azure/msal-react'
import { config } from '../config'
import { buildLoginRequest } from './msalConfig'
import { AuthContext, type AuthState } from './AuthContext'

export function EntraAuthProvider({ children }: { children: ReactNode }) {
  const { instance, accounts, inProgress } = useMsal()
  const account = instance.getActiveAccount() ?? accounts[0] ?? null

  const login = useCallback(() => instance.loginRedirect(buildLoginRequest(config)), [instance])

  const logout = useCallback(
    () => instance.logoutRedirect({ account, postLogoutRedirectUri: config.postLogoutRedirectUri }),
    [instance, account],
  )

  const getAccessToken = useCallback(async () => {
    if (!account) throw new Error('No hay una sesión activa.')
    // The access token is requested ONLY for the API scopes, so its audience is the API (BFF),
    // not this SPA. That is what the API Gateway JWT authorizer validates.
    const request = { scopes: config.apiScopes, account }
    try {
      const result = await instance.acquireTokenSilent(request)
      return result.accessToken
    } catch (error) {
      if (error instanceof InteractionRequiredAuthError) {
        await instance.acquireTokenRedirect(request)
      }
      throw error
    }
  }, [instance, account])

  const getIdToken = useCallback(() => account?.idToken ?? null, [account])

  const value = useMemo<AuthState>(
    () => ({
      mode: 'entra',
      isAuthenticated: account !== null,
      inProgress: inProgress !== InteractionStatus.None,
      user: account ? { name: account.name ?? account.username, username: account.username } : null,
      login,
      logout,
      getAccessToken,
      getIdToken,
    }),
    [account, inProgress, login, logout, getAccessToken, getIdToken],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}
