import { StrictMode, type ReactNode } from 'react'
import { BrowserRouter } from 'react-router-dom'
import { ApiProvider } from '../api/ApiContext'
import { CartProvider } from '../cart/CartContext'

/** Shared provider tree. `auth` wraps it with the chosen auth provider (Entra ID or mock). */
export function Providers({ auth, children }: { auth: (children: ReactNode) => ReactNode; children: ReactNode }) {
  return (
    <StrictMode>
      <BrowserRouter>
        {auth(
          <ApiProvider>
            <CartProvider>{children}</CartProvider>
          </ApiProvider>,
        )}
      </BrowserRouter>
    </StrictMode>
  )
}
