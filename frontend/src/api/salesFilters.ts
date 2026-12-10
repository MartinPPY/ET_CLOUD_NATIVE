import type { ProcessedSale } from './types'

/** The panel must never show PENDING or REJECTED sales, even if the backend returned them. */
export function onlyProcessed(sales: ProcessedSale[]): ProcessedSale[] {
  return sales.filter((sale) => sale.status === 'PROCESSED')
}

export function summarize(sales: ProcessedSale[]): { count: number; amount: number; units: number } {
  return sales.reduce(
    (acc, sale) => ({
      count: acc.count + 1,
      amount: acc.amount + sale.total,
      units: acc.units + sale.items.reduce((n, item) => n + item.quantity, 0),
    }),
    { count: 0, amount: 0, units: 0 },
  )
}
