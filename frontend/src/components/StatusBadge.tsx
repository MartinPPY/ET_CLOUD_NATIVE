import type { SaleStatus } from '../api/types'

const LABELS: Record<SaleStatus, string> = {
  PENDING: 'En proceso',
  PROCESSED: 'Procesada',
  REJECTED: 'Rechazada',
}

export function StatusBadge({ status }: { status: SaleStatus }) {
  return <span className={`status status-${status.toLowerCase()}`}>{LABELS[status]}</span>
}
