import { createRoot } from 'react-dom/client'
import { EventType, PublicClientApplication, type AuthenticationResult } from '@azure/msal-browser'
import { MsalProvider } from '@azure/msal-react'
import { EntraAuthProvider } from './auth/EntraAuthProvider'
import { MockAuthProvider } from './auth/MockAuthProvider'
import { buildMsalConfiguration } from './auth/msalConfig'
import { Providers } from './components/Providers'
import { config, validateConfig } from './config'
import { App } from './App'
import './styles.css'

async function bootstrap() {
  const root = createRoot(document.getElementById('root')!)

  const problems = validateConfig(config)
  if (problems.length > 0) {
    root.render(
      <div className="content">
        <div className="alert">
          <strong>Configuración incompleta</strong>
          <ul>
            {problems.map((p) => (
              <li key={p}>{p}</li>
            ))}
          </ul>
          <p>Revisa frontend/.env.example y frontend/docs/entra-id-setup.md.</p>
        </div>
      </div>,
    )
    return
  }

  if (config.authMode === 'mock') {
    root.render(
      <Providers auth={(children) => <MockAuthProvider>{children}</MockAuthProvider>}>
        <App />
      </Providers>,
    )
    return
  }

  const msal = new PublicClientApplication(buildMsalConfiguration(config))
  await msal.initialize()
  // Completes the Authorization Code + PKCE exchange when coming back from Entra ID.
  const result = await msal.handleRedirectPromise()
  if (result?.account) msal.setActiveAccount(result.account)
  else if (!msal.getActiveAccount() && msal.getAllAccounts().length > 0) {
    msal.setActiveAccount(msal.getAllAccounts()[0])
  }
  msal.addEventCallback((event) => {
    if (event.eventType === EventType.LOGIN_SUCCESS && event.payload) {
      msal.setActiveAccount((event.payload as AuthenticationResult).account)
    }
  })

  root.render(
    <Providers
      auth={(children) => (
        <MsalProvider instance={msal}>
          <EntraAuthProvider>{children}</EntraAuthProvider>
        </MsalProvider>
      )}
    >
      <App />
    </Providers>,
  )
}

void bootstrap()
