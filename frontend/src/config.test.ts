import { describe, expect, it } from 'vitest'
import { buildConfig, validateConfig } from './config'

describe('buildConfig', () => {
  it('prefers runtime values over build-time values', () => {
    const config = buildConfig(
      { VITE_AUTH_MODE: 'entra', VITE_ENTRA_CLIENT_ID: 'runtime' },
      { VITE_ENTRA_CLIENT_ID: 'build', VITE_ENTRA_TENANT_ID: 'tenant' },
      'http://localhost:5173',
    )
    expect(config.entraClientId).toBe('runtime')
    expect(config.entraTenantId).toBe('tenant')
    expect(config.redirectUri).toBe('http://localhost:5173/redirect.html')
  })

  it('defaults to mock modes and splits scopes', () => {
    const config = buildConfig({}, { VITE_API_SCOPES: 'api://x/Sales.Read  api://x/Sales.Write' }, 'http://h')
    expect(config.authMode).toBe('mock')
    expect(config.apiMode).toBe('mock')
    expect(config.apiScopes).toEqual(['api://x/Sales.Read', 'api://x/Sales.Write'])
  })

  it('reports missing Entra ID settings', () => {
    const config = buildConfig({ VITE_AUTH_MODE: 'entra' }, {}, 'http://h')
    expect(validateConfig(config)).toHaveLength(3)
  })
})
