import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { useApi } from '../api/ApiContext'
import type { SaleStatusResponse } from '../api/types'
import { errorText } from '../hooks'
import { StatusBadge } from './StatusBadge'

const POLL_INTERVAL_MS = 2000
const MAX_ATTEMPTS = 60

/** Follows a sale after checkout until the pipeline finishes it (PROCESSED or REJECTED). */
export function OrderTracker({ saleId, onClose }: { saleId: string; onClose: () => void }) {
  const api = useApi()
  const [state, setState] = useState<SaleStatusResponse>({ saleId, status: 'PENDING' })
  const [error, setError] = useState<string | null>(null)
  const [timedOut, setTimedOut] = useState(false)

  useEffect(() => {
    let attempts = 0
    let timer: ReturnType<typeof setTimeout> | undefined
    let cancelled = false

    const poll = async () => {
      attempts += 1
      try {
        const result = await api.getSaleStatus(saleId)
        if (cancelled) return
        setState(result)
        setError(null)
        if (result.status !== 'PENDING') return
      } catch (err) {
        if (cancelled) return
        setError(errorText(err))
      }
      if (attempts >= MAX_ATTEMPTS) setTimedOut(true)
      else timer = setTimeout(poll, POLL_INTERVAL_MS)
    }

    void poll()
    return () => {
      cancelled = true
      clearTimeout(timer)
    }
  }, [api, saleId])

  return (
    <div className="card tracker" role="status" aria-live="polite">
      <div className="tracker-head">
        <h3>Venta registrada</h3>
        <StatusBadge status={state.status} />
      </div>
      <p className="mono small">ID: {saleId}</p>
      {state.status === 'PENDING' && !timedOut && (
        <p className="muted">
          <span className="spinner" aria-hidden /> La venta está siendo validada y procesada…
        </p>
      )}
      {state.status === 'PENDING' && timedOut && (
        <p className="muted">El procesamiento está tardando más de lo normal. Revisa el panel más tarde.</p>
      )}
      {state.status === 'PROCESSED' && (
        <p>
          ¡Listo! La venta fue procesada. <Link to="/sales">Ver en el panel de ventas</Link>
        </p>
      )}
      {state.status === 'REJECTED' && (
        <p className="error-text">La venta fue rechazada{state.reason ? `: ${state.reason}` : '.'}</p>
      )}
      {error && <p className="error-text small">No se pudo consultar el estado: {error}</p>}
      <button className="btn btn-ghost" onClick={onClose}>
        Cerrar
      </button>
    </div>
  )
}
