/**
 * Contract proposed to the BFF. See docs/bff-contract.md.
 * Amounts are integers in CLP (no decimals).
 */

export type SaleStatus = 'PENDING' | 'PROCESSED' | 'REJECTED'

export interface Product {
  id: string
  sku: string
  name: string
  description: string
  price: number
  stock: number
  imageUrl?: string | null
}

export interface Store {
  id: string
  name: string
}

export interface CreateSaleItem {
  productId: string
  quantity: number
}

export interface CreateSaleRequest {
  storeId: string
  items: CreateSaleItem[]
  /** Optional ISO-8601 UTC timestamp used to simulate late sales (ventas tardías). */
  eventTime?: string
}

/** Response of POST /sales: the sale is only accepted (PENDING), not processed yet. */
export interface CreateSaleResponse {
  saleId: string
  status: SaleStatus
  createdAt: string
}

export interface SaleItem {
  productId: string
  name: string
  quantity: number
  unitPrice: number
}

export interface SaleStatusResponse {
  saleId: string
  status: SaleStatus
  /** Present when status = REJECTED. */
  reason?: string | null
}

export interface ProcessedSale {
  saleId: string
  storeId: string
  status: SaleStatus
  items: SaleItem[]
  /** Final total calculated by the business processor, not by the frontend. */
  total: number
  eventTime: string
  processedAt: string
}

export interface SalesApi {
  listStores(): Promise<Store[]>
  listProducts(): Promise<Product[]>
  /** idempotencyKey must stay the same when the same checkout is retried. */
  createSale(request: CreateSaleRequest, idempotencyKey: string): Promise<CreateSaleResponse>
  getSaleStatus(saleId: string): Promise<SaleStatusResponse>
  listProcessedSales(): Promise<ProcessedSale[]>
}
