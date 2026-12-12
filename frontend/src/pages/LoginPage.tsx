import { Navigate, useLocation } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext'

export function LoginPage() {
  const { isAuthenticated, inProgress, login, mode } = useAuth()
  const location = useLocation()
  const from = (location.state as { from?: string } | null)?.from ?? '/shop'

  if (isAuthenticated) return <Navigate to={from} replace />

  return (
    <section className="login card">
      <h1>Bienvenido</h1>
      <p className="muted">Inicia sesión para comprar y revisar las ventas procesadas.</p>
      <button className="btn btn-primary" disabled={inProgress} onClick={() => void login()}>
        {mode === 'entra' ? 'Iniciar sesión con Microsoft' : 'Entrar (usuario de prueba)'}
      </button>
      {mode === 'mock' && (
        <p className="hint">
          Autenticación simulada para desarrollo. Configura <code>VITE_AUTH_MODE=entra</code> para usar Microsoft Entra
          ID.
        </p>
      )}
    </section>
  )
}
