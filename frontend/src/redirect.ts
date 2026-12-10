import { broadcastResponseToMainFrame } from '@azure/msal-browser/redirect-bridge'

broadcastResponseToMainFrame().catch((error: unknown) => {
  console.error('Could not process the Entra ID redirect response', error)
  window.location.replace('/')
})
