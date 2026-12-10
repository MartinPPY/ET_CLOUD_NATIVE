import { createContext, useContext, useMemo, type ReactNode } from 'react'
import { config } from '../config'
import { useAuth } from '../auth/AuthContext'
import { createHttpApi } from './httpApi'
import { createMockApi } from './mockApi'
import type { SalesApi } from './types'

const ApiContext = createContext<SalesApi | null>(null)

export function ApiProvider({ children }: { children: ReactNode }) {
  const { getAccessToken } = useAuth()
  const api = useMemo(
    () => (config.apiMode === 'http' ? createHttpApi(config.apiBaseUrl, getAccessToken) : createMockApi()),
    [getAccessToken],
  )
  return <ApiContext.Provider value={api}>{children}</ApiContext.Provider>
}

// eslint-disable-next-line react-refresh/only-export-components
export function useApi(): SalesApi {
  const api = useContext(ApiContext)
  if (!api) throw new Error('useApi must be used inside ApiProvider')
  return api
}
