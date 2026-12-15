import type {
  CreateSaleRequest,
  CreateSaleResponse,
  ProcessedSale,
  Product,
  SaleStatusResponse,
  SalesApi,
  Store,
} from './types'
import { onlyProcessed } from './salesFilters'

export class ApiError extends Error {
  readonly status: number

  constructor(status: number, message: string) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }
}

function errorMessage(status: number, detail: string | null = null): string {
  if (status === 401) return 'Sesión no válida o expirada (401). Vuelve a iniciar sesión.'
  if (status === 403) return 'No tienes permisos para esta operación (403).'
  if (status === 409) return 'La venta ya fue registrada (409).'
  if (status >= 500) return `El servidor no pudo procesar la solicitud (${status}).`
  if (detail) return `Error en la solicitud (${status}): ${detail}`
  return `Error en la solicitud (${status}).`
}

async function extractErrorDetail(response: Response): Promise<string | null> {
  try {
    const body: unknown = await response.json()
    if (body && typeof body === 'object' && 'message' in body) {
      const { message } = body as { message?: unknown }
      if (typeof message === 'string') {
        const trimmed = message.trim()
        if (trimmed.length > 0) return trimmed
      }
    }
  } catch {
    // Non-JSON or empty error response body; fall back to status message.
  }
  return null
}

/**
 * Talks to API Gateway (HTTP API + JWT authorizer) which forwards to the BFF.
 * Every call carries the Entra ID ACCESS token as a Bearer token.
 */
export function createHttpApi(baseUrl: string, getAccessToken: () => Promise<string>): SalesApi {
  async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
    const token = await getAccessToken()
    const headers = new Headers(init.headers)
    headers.set('Authorization', `Bearer ${token}`)
    headers.set('Accept', 'application/json')
    if (!headers.has('X-Correlation-Id')) headers.set('X-Correlation-Id', crypto.randomUUID())
    if (init.body) headers.set('Content-Type', 'application/json')

    let response: Response
    try {
      response = await fetch(`${baseUrl}${path}`, { ...init, headers })
    } catch (err) {
      if (err instanceof ApiError) throw err
      throw new ApiError(0, 'No se pudo conectar con el servidor. Verifica que el backend esté disponible.')
    }

    if (!response.ok) {
      const detail = await extractErrorDetail(response)
      throw new ApiError(response.status, errorMessage(response.status, detail))
    }
    if (response.status === 204) return undefined as T
    return (await response.json()) as T
  }

  return {
    listStores: () => request<Store[]>('/stores'),
    listProducts: () => request<Product[]>('/products'),
    createSale: (body: CreateSaleRequest, idempotencyKey: string) =>
      request<CreateSaleResponse>('/sales', {
        method: 'POST',
        body: JSON.stringify(body),
        headers: { 'Idempotency-Key': idempotencyKey },
      }),
    getSaleStatus: (saleId: string) =>
      request<SaleStatusResponse>(`/sales/${encodeURIComponent(saleId)}/status`),
    // The filter is explicit in the query AND re-applied here as a safety net.
    listProcessedSales: async () =>
      onlyProcessed(await request<ProcessedSale[]>('/sales?status=PROCESSED')),
  }
}
