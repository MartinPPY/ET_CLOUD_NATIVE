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

/**
 * In-browser fake of the BFF, used while the backend is not available (VITE_API_MODE=mock).
 * It mimics the real lifecycle: a sale starts PENDING and becomes PROCESSED (or REJECTED)
 * a few seconds later. It never replaces the real pipeline.
 */

const STORAGE_KEY = 'et.mock-api.sales'
const PROCESSING_DELAY_MS = 4000

const STORES: Store[] = [
  { id: 'store-scl-01', name: 'Santiago Centro' },
  { id: 'store-vap-01', name: 'Valparaíso' },
  { id: 'store-ccp-01', name: 'Concepción' },
]

const PRODUCTS: Product[] = [
  { id: 'p-001', sku: 'KB-MEC-01', name: 'Teclado mecánico', description: 'Switches táctiles, layout ES.', price: 45990, stock: 12 },
  { id: 'p-002', sku: 'MS-ERG-02', name: 'Mouse ergonómico', description: 'Inalámbrico, 6 botones.', price: 19990, stock: 30 },
  { id: 'p-003', sku: 'MN-27-QHD', name: 'Monitor 27" QHD', description: 'Panel IPS 75 Hz.', price: 189990, stock: 5 },
  { id: 'p-004', sku: 'HS-USB-04', name: 'Audífonos USB', description: 'Micrófono con cancelación de ruido.', price: 29990, stock: 18 },
  { id: 'p-005', sku: 'CM-HD-05', name: 'Cámara web HD', description: '1080p, enfoque automático.', price: 34990, stock: 9 },
  { id: 'p-006', sku: 'HUB-C-06', name: 'Hub USB-C 7 en 1', description: 'HDMI, USB 3.0, lector SD.', price: 24990, stock: 0 },
  // Deliberately invalid (price 0): the mock rejects any sale that contains it, like the validator would.
  { id: 'p-999', sku: 'TEST-INVALID', name: 'Producto de prueba inválido', description: 'Precio 0: la venta será rechazada (demo).', price: 0, stock: 99 },
]

interface StoredSale {
  saleId: string
  storeId: string
  items: { productId: string; name: string; quantity: number; unitPrice: number }[]
  createdAt: string
  eventTime: string
  idempotencyKey: string
  rejectReason: string | null
}

function load(): StoredSale[] {
  try {
    return JSON.parse(sessionStorage.getItem(STORAGE_KEY) ?? '[]') as StoredSale[]
  } catch {
    return []
  }
}

function save(sales: StoredSale[]): void {
  sessionStorage.setItem(STORAGE_KEY, JSON.stringify(sales))
}

function statusOf(sale: StoredSale, now: number): SaleStatusResponse {
  const elapsed = now - new Date(sale.createdAt).getTime()
  if (elapsed < PROCESSING_DELAY_MS) return { saleId: sale.saleId, status: 'PENDING' }
  if (sale.rejectReason) return { saleId: sale.saleId, status: 'REJECTED', reason: sale.rejectReason }
  return { saleId: sale.saleId, status: 'PROCESSED' }
}

function delay<T>(value: T, ms = 300): Promise<T> {
  return new Promise((resolve) => setTimeout(() => resolve(value), ms))
}

export function createMockApi(): SalesApi {
  return {
    listStores: () => delay(STORES),
    listProducts: () => delay(PRODUCTS),

    async createSale(request: CreateSaleRequest, idempotencyKey: string): Promise<CreateSaleResponse> {
      const sales = load()
      // Idempotency: the same key returns the same sale instead of creating a new one.
      const existing = sales.find((s) => s.idempotencyKey === idempotencyKey)
      if (existing) return delay({ saleId: existing.saleId, status: 'PENDING', createdAt: existing.createdAt })

      if (request.items.length === 0) throw new Error('El carrito está vacío.')
      const items = request.items.map((item) => {
        const product = PRODUCTS.find((p) => p.id === item.productId)
        if (!product) throw new Error(`Producto desconocido: ${item.productId}`)
        return { productId: product.id, name: product.name, quantity: item.quantity, unitPrice: product.price }
      })
      const invalid = items.find((item) => item.unitPrice <= 0)

      const nowIso = new Date().toISOString()
      const sale: StoredSale = {
        saleId: crypto.randomUUID(),
        storeId: request.storeId,
        items,
        createdAt: nowIso,
        eventTime: request.eventTime ?? nowIso,
        idempotencyKey,
        rejectReason: invalid ? `Precio inválido para ${invalid.name}` : null,
      }
      save([...sales, sale])
      return delay({ saleId: sale.saleId, status: 'PENDING', createdAt: sale.createdAt })
    },

    async getSaleStatus(saleId: string): Promise<SaleStatusResponse> {
      const sale = load().find((s) => s.saleId === saleId)
      if (!sale) throw new Error('Venta no encontrada.')
      return delay(statusOf(sale, Date.now()), 150)
    },

    async listProcessedSales(): Promise<ProcessedSale[]> {
      const now = Date.now()
      const all: ProcessedSale[] = load().map((sale) => {
        const { status } = statusOf(sale, now)
        return {
          saleId: sale.saleId,
          storeId: sale.storeId,
          status,
          items: sale.items,
          total: sale.items.reduce((sum, item) => sum + item.quantity * item.unitPrice, 0),
          eventTime: sale.eventTime ?? sale.createdAt,
          processedAt: new Date(new Date(sale.createdAt).getTime() + PROCESSING_DELAY_MS).toISOString(),
        }
      })
      return delay(onlyProcessed(all).sort((a, b) => b.processedAt.localeCompare(a.processedAt)))
    },
  }
}
