import { describe, expect, it } from 'vitest'
import type { Product } from '../api/types'
import { cartReducer, cartSubtotal, cartUnits, emptyCart } from './cartReducer'

const keyboard: Product = { id: 'p1', sku: 'K', name: 'Teclado', description: '', price: 1000, stock: 2 }
const mouse: Product = { id: 'p2', sku: 'M', name: 'Mouse', description: '', price: 500, stock: 10 }
const soldOut: Product = { id: 'p3', sku: 'S', name: 'Agotado', description: '', price: 100, stock: 0 }

describe('cartReducer', () => {
  it('adds products and increments quantity', () => {
    let state = cartReducer(emptyCart, { type: 'add', product: keyboard })
    state = cartReducer(state, { type: 'add', product: keyboard })
    state = cartReducer(state, { type: 'add', product: mouse })
    expect(state.lines).toHaveLength(2)
    expect(cartUnits(state)).toBe(3)
    expect(cartSubtotal(state)).toBe(2500)
  })

  it('never exceeds the available stock', () => {
    let state = emptyCart
    for (let i = 0; i < 5; i++) state = cartReducer(state, { type: 'add', product: keyboard })
    expect(state.lines[0].quantity).toBe(2)
    state = cartReducer(state, { type: 'setQuantity', productId: 'p1', quantity: 99 })
    expect(state.lines[0].quantity).toBe(2)
  })

  it('ignores products without stock', () => {
    expect(cartReducer(emptyCart, { type: 'add', product: soldOut })).toBe(emptyCart)
  })

  it('removes a line when quantity is set to zero or negative', () => {
    let state = cartReducer(emptyCart, { type: 'add', product: mouse })
    state = cartReducer(state, { type: 'setQuantity', productId: 'p2', quantity: -3 })
    expect(state.lines).toHaveLength(0)
  })

  it('clears the cart', () => {
    const state = cartReducer(emptyCart, { type: 'add', product: mouse })
    expect(cartReducer(state, { type: 'clear' })).toEqual(emptyCart)
  })
})
