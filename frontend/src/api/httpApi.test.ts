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

  it('turns a 401 into an ApiError', async () => {
    mockFetch({ message: 'Unauthorized' }, 401)
    const api = createHttpApi('https://api.example.com', async () => 'expired')
    await expect(api.listProducts()).rejects.toBeInstanceOf(ApiError)
  })
})
