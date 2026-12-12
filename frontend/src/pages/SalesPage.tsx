import { useCallback, useEffect, useState } from 'react'
import { useApi } from '../api/ApiContext'
import { summarize } from '../api/salesFilters'
import { formatDateTime, formatMoney } from '../format'
import { useAsync } from '../hooks'

const AUTO_REFRESH_MS = 10000

/** Panel of PROCESSED sales only. Data comes from the BFF, never from Kafka topics. */
export function SalesPage() {
  const api = useApi()
  const load = useCallback(() => api.listProcessedSales(), [api])
  const sales = useAsync(load)
  const [autoRefresh, setAutoRefresh] = useState(true)
  const [storeFilter, setStoreFilter] = useState('')

  const { reload } = sales
  useEffect(() => {
    if (!autoRefresh) return
    const id = setInterval(reload, AUTO_REFRESH_MS)
    return () => clearInterval(id)
  }, [autoRefresh, reload])

  const all = sales.data ?? []
  const stores = [...new Set(all.map((s) => s.storeId))].sort()
  const visible = storeFilter ? all.filter((s) => s.storeId === storeFilter) : all
  const totals = summarize(visible)

  return (
    <section>
      <div className="section-head">
        <div>
          <h1>Ventas procesadas</h1>
          <p className="muted small">Solo se muestran ventas con estado PROCESSED.</p>
        </div>
        <div className="toolbar">
          <label className="field-inline">
            Tienda
            <select value={storeFilter} onChange={(e) => setStoreFilter(e.target.value)}>
              <option value="">Todas</option>
              {stores.map((id) => (
                <option key={id} value={id}>
                  {id}
                </option>
              ))}
            </select>
          </label>
          <label className="field-inline">
            <input type="checkbox" checked={autoRefresh} onChange={(e) => setAutoRefresh(e.target.checked)} />
            Auto-actualizar
          </label>
          <button className="btn btn-ghost" onClick={reload} disabled={sales.loading}>
            {sales.loading ? 'Actualizando…' : 'Actualizar'}
          </button>
        </div>
      </div>

      <div className="kpis">
        <div className="card kpi">
          <span className="muted small">Ventas</span>
          <strong>{totals.count}</strong>
        </div>
        <div className="card kpi">
          <span className="muted small">Monto total</span>
          <strong>{formatMoney(totals.amount)}</strong>
        </div>
        <div className="card kpi">
          <span className="muted small">Unidades</span>
          <strong>{totals.units}</strong>
        </div>
      </div>

      {sales.error && <div className="alert">No se pudieron cargar las ventas: {sales.error}</div>}

      {!sales.error && sales.data && visible.length === 0 && (
        <p className="muted">Aún no hay ventas procesadas.</p>
      )}

      {visible.length > 0 && (
        <div className="card table-wrap">
          <table>
            <thead>
              <tr>
                <th>ID venta</th>
                <th>Tienda</th>
                <th>Productos</th>
                <th className="num">Total</th>
                <th>Hora del evento</th>
                <th>Procesada</th>
              </tr>
            </thead>
            <tbody>
              {visible.map((sale) => (
                <tr key={sale.saleId}>
                  <td className="mono small" title={sale.saleId}>
                    {sale.saleId.slice(0, 8)}
                  </td>
                  <td>{sale.storeId}</td>
                  <td className="small">
                    {sale.items.map((item) => `${item.quantity}× ${item.name}`).join(', ')}
                  </td>
                  <td className="num">{formatMoney(sale.total)}</td>
                  <td className="small">{formatDateTime(sale.eventTime)}</td>
                  <td className="small">{formatDateTime(sale.processedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
