import type { Product } from '../api/types'

export interface CartLine {
  product: Product
  quantity: number
}

export interface CartState {
  lines: CartLine[]
}

export type CartAction =
  | { type: 'add'; product: Product }
  | { type: 'setQuantity'; productId: string; quantity: number }
  | { type: 'remove'; productId: string }
  | { type: 'clear' }

export const emptyCart: CartState = { lines: [] }

const clamp = (quantity: number, stock: number) => Math.max(0, Math.min(Math.floor(quantity), stock))

export function cartReducer(state: CartState, action: CartAction): CartState {
  switch (action.type) {
    case 'add': {
      const { product } = action
      if (product.stock <= 0) return state
      const existing = state.lines.find((line) => line.product.id === product.id)
      if (!existing) return { lines: [...state.lines, { product, quantity: 1 }] }
      return cartReducer(state, { type: 'setQuantity', productId: product.id, quantity: existing.quantity + 1 })
    }
    case 'setQuantity': {
      const lines = state.lines
        .map((line) =>
          line.product.id === action.productId
            ? { ...line, quantity: clamp(action.quantity, line.product.stock) }
            : line,
        )
        .filter((line) => line.quantity > 0)
      return { lines }
    }
    case 'remove':
      return { lines: state.lines.filter((line) => line.product.id !== action.productId) }
    case 'clear':
      return emptyCart
  }
}

/** Estimated total shown in the cart. The final total is calculated by the business processor. */
export function cartSubtotal(state: CartState): number {
  return state.lines.reduce((sum, line) => sum + line.product.price * line.quantity, 0)
}

export function cartUnits(state: CartState): number {
  return state.lines.reduce((sum, line) => sum + line.quantity, 0)
}
