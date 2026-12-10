import { Navigate, Route, Routes } from 'react-router-dom'
import { RequireAuth } from './auth/RequireAuth'
import { Layout } from './components/Layout'
import { LoginPage } from './pages/LoginPage'
import { SalesPage } from './pages/SalesPage'
import { SessionPage } from './pages/SessionPage'
import { ShopPage } from './pages/ShopPage'

export function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/shop" element={<RequireAuth><ShopPage /></RequireAuth>} />
        <Route path="/sales" element={<RequireAuth><SalesPage /></RequireAuth>} />
        <Route path="/session" element={<RequireAuth><SessionPage /></RequireAuth>} />
        <Route path="*" element={<Navigate to="/shop" replace />} />
      </Route>
    </Routes>
  )
}
