import { describe, expect, it } from 'vitest'
import type { ProcessedSale, SaleStatus } from './types'
import { onlyProcessed, summarize } from './salesFilters'

const sale = (saleId: string, status: SaleStatus, total: number): ProcessedSale => ({
  saleId,
  storeId: 's1',
  status,
  items: [{ productId: 'p1', name: 'X', quantity: 2, unitPrice: total / 2 }],
  total,
  eventTime: '2026-12-10T10:00:00Z',
  processedAt: '2026-12-10T10:00:05Z',
})

describe('onlyProcessed', () => {
  it('drops PENDING and REJECTED sales even if the backend returns them', () => {
    const result = onlyProcessed([sale('a', 'PROCESSED', 100), sale('b', 'PENDING', 200), sale('c', 'REJECTED', 300)])
    expect(result.map((s) => s.saleId)).toEqual(['a'])
  })
})

describe('summarize', () => {
  it('adds count, amount and units', () => {
    expect(summarize([sale('a', 'PROCESSED', 100), sale('b', 'PROCESSED', 50)])).toEqual({
      count: 2,
      amount: 150,
      units: 4,
    })
  })
})
