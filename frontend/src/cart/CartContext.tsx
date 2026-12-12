import { createContext, useContext, useEffect, useReducer, type Dispatch, type ReactNode } from 'react'
import { cartReducer, emptyCart, type CartAction, type CartState } from './cartReducer'

const STORAGE_KEY = 'et.cart'

interface CartContextValue {
  cart: CartState
  dispatch: Dispatch<CartAction>
}

const CartContext = createContext<CartContextValue | null>(null)

function loadCart(): CartState {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY)
    return raw ? (JSON.parse(raw) as CartState) : emptyCart
  } catch {
    return emptyCart
  }
}

export function CartProvider({ children }: { children: ReactNode }) {
  const [cart, dispatch] = useReducer(cartReducer, undefined, loadCart)

  useEffect(() => {
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(cart))
  }, [cart])

  return <CartContext.Provider value={{ cart, dispatch }}>{children}</CartContext.Provider>
}

// eslint-disable-next-line react-refresh/only-export-components
export function useCart(): CartContextValue {
  const ctx = useContext(CartContext)
  if (!ctx) throw new Error('useCart must be used inside CartProvider')
  return ctx
}
