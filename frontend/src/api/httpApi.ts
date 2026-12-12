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

function errorMessage(status: number): string {
  if (status === 401) return 'Sesión no válida o expirada (401). Vuelve a iniciar sesión.'
  if (status === 403) return 'No tienes permisos para esta operación (403).'
  if (status === 409) return 'La venta ya fue registrada (409).'
  if (status >= 500) return `El servidor no pudo procesar la solicitud (${status}).`
  return `Error en la solicitud (${status}).`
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
    if (init.body) headers.set('Content-Type', 'application/json')

    const response = await fetch(`${baseUrl}${path}`, { ...init, headers })
    if (!response.ok) throw new ApiError(response.status, errorMessage(response.status))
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
