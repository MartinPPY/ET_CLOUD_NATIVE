import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, createHttpApi } from './httpApi'

afterEach(() => vi.unstubAllGlobals())

function mockFetch(body: unknown, status = 200) {
  const fn = vi.fn().mockResolvedValue(new Response(JSON.stringify(body), { status }))
  vi.stubGlobal('fetch', fn)
  return fn
}

describe('createHttpApi', () => {
  it('sends the access token as a Bearer token', async () => {
    const fetchMock = mockFetch([])
    const api = createHttpApi('https://api.example.com', async () => 'access-token')
    await api.listProducts()
    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit]
    expect(url).toBe('https://api.example.com/products')
    expect(new Headers(init.headers).get('Authorization')).toBe('Bearer access-token')
  })

  it('sends the idempotency key on checkout', async () => {
    const fetchMock = mockFetch({ saleId: 's1', status: 'PENDING', createdAt: 'now' }, 202)
    const api = createHttpApi('https://api.example.com', async () => 't')
    await api.createSale({ storeId: 'st', items: [{ productId: 'p', quantity: 1 }] }, 'key-123')
    const [, init] = fetchMock.mock.calls[0] as [string, RequestInit]
    expect(init.method).toBe('POST')
    expect(new Headers(init.headers).get('Idempotency-Key')).toBe('key-123')
  })

  it('asks explicitly for PROCESSED sales and filters the response', async () => {
    const fetchMock = mockFetch([
      { saleId: 'a', status: 'PROCESSED', items: [], total: 1 },
      { saleId: 'b', status: 'PENDING', items: [], total: 1 },
    ])
    const api = createHttpApi('https://api.example.com', async () => 't')
    const sales = await api.listProcessedSales()
    expect(fetchMock.mock.calls[0][0]).toBe('https://api.example.com/sales?status=PROCESSED')
    expect(sales.map((s) => s.saleId)).toEqual(['a'])
  })

  it('sends X-Correlation-Id automatically on requests', async () => {
    const fetchMock = mockFetch([])
    const api = createHttpApi('https://api.example.com', async () => 't')
    await api.listStores()
    const [, init] = fetchMock.mock.calls[0] as [string, RequestInit]
    const correlationId = new Headers(init.headers).get('X-Correlation-Id')
    expect(correlationId).toBeTruthy()
    expect(correlationId).toMatch(/^[0-9a-f-]{36}$/i)
  })

  it('turns a 401 into an ApiError', async () => {
    mockFetch({ message: 'Unauthorized' }, 401)
    const api = createHttpApi('https://api.example.com', async () => 'expired')
    await expect(api.listProducts()).rejects.toBeInstanceOf(ApiError)
  })

  it('surfaces BFF JSON messages for 400 and 404 responses', async () => {
    const api = createHttpApi('https://api.example.com', async () => 't')

    mockFetch({ message: 'Cantidad inválida' }, 400)
    await expect(api.listProducts()).rejects.toMatchObject({
      name: 'ApiError',
      status: 400,
      message: 'Error en la solicitud (400): Cantidad inválida',
    })

    mockFetch({ message: 'Venta no encontrada' }, 404)
    await expect(api.getSaleStatus('missing')).rejects.toMatchObject({
      name: 'ApiError',
      status: 404,
      message: 'Error en la solicitud (404): Venta no encontrada',
    })

    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('not json', { status: 400 })))
    await expect(api.listProducts()).rejects.toMatchObject({
      name: 'ApiError',
      status: 400,
      message: 'Error en la solicitud (400).',
    })
  })

  it('keeps Spanish UX messages for 401, 403, 409, and 5xx responses', async () => {
    const api = createHttpApi('https://api.example.com', async () => 't')
    const cases: Array<[number, string]> = [
      [401, 'Sesión no válida o expirada (401). Vuelve a iniciar sesión.'],
      [403, 'No tienes permisos para esta operación (403).'],
      [409, 'La venta ya fue registrada (409).'],
      [500, 'El servidor no pudo procesar la solicitud (500).'],
      [503, 'El servidor no pudo procesar la solicitud (503).'],
    ]

    for (const [status, expectedMessage] of cases) {
      mockFetch({ message: 'Raw backend message' }, status)
      await expect(api.listProducts()).rejects.toMatchObject({
        name: 'ApiError',
        status,
        message: expectedMessage,
      })
    }
  })

  it('throws ApiError with status 0 when fetch rejects due to network failure', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
    const api = createHttpApi('https://api.example.com', async () => 't')
    await expect(api.listProducts()).rejects.toMatchObject({
      name: 'ApiError',
      status: 0,
      message: 'No se pudo conectar con el servidor. Verifica que el backend esté disponible.',
    })
  })
})
