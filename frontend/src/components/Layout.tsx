import { NavLink, Outlet } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext'
import { useCart } from '../cart/CartContext'
import { cartUnits } from '../cart/cartReducer'
import { config } from '../config'

export function Layout() {
  const { user, logout, isAuthenticated } = useAuth()
  const { cart } = useCart()
  const units = cartUnits(cart)

  return (
    <div className="app">
      <header className="topbar">
        <span className="brand">ET Cloud Native</span>
        {isAuthenticated && (
          <nav className="nav">
            <NavLink to="/shop">Tienda{units > 0 && <span className="badge">{units}</span>}</NavLink>
            <NavLink to="/sales">Ventas procesadas</NavLink>
            <NavLink to="/session">Sesión</NavLink>
          </nav>
        )}
        <div className="topbar-right">
          {(config.authMode === 'mock' || config.apiMode === 'mock') && (
            <span className="tag tag-warn" title="Modo de desarrollo: ver .env.example">
              {config.authMode === 'mock' ? 'auth simulada' : 'Entra ID'} · {config.apiMode === 'mock' ? 'API simulada' : 'API real'}
            </span>
          )}
          {user && (
            <>
              <span className="user" title={user.username}>{user.name}</span>
              <button className="btn btn-ghost" onClick={() => void logout()}>
                Cerrar sesión
              </button>
            </>
          )}
        </div>
      </header>
      <main className="content">
        <Outlet />
      </main>
    </div>
  )
}
