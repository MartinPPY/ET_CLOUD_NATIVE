import '@testing-library/jest-dom/vitest'
import { afterEach } from 'vitest'
import { cleanup } from '@testing-library/react'

// Keep tests deterministic regardless of local .env settings (e.g. VITE_API_MODE=http).
window.__APP_CONFIG__ = {
  ...window.__APP_CONFIG__,
  VITE_API_MODE: 'mock',
  VITE_AUTH_MODE: 'mock',
}

afterEach(() => {
  cleanup()
  sessionStorage.clear()
})
