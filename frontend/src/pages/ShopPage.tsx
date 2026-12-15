import { useCallback, useRef, useState } from 'react'
import { useApi } from '../api/ApiContext'
import type { Product } from '../api/types'
import { useCart } from '../cart/CartContext'
import { cartSubtotal } from '../cart/cartReducer'
import { OrderTracker } from '../components/OrderTracker'
import { formatMoney } from '../format'
import { errorText, useAsync } from '../hooks'

export function ShopPage() {
  const api = useApi()
  const { cart, dispatch } = useCart()

  const loadCatalog = useCallback(
    () => Promise.all([api.listStores(), api.listProducts()]).then(([stores, products]) => ({ stores, products })),
    [api],
  )
  const catalog = useAsync(loadCatalog)

  const [storeId, setStoreId] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [checkoutError, setCheckoutError] = useState<string | null>(null)
  const [trackedSaleId, setTrackedSaleId] = useState<string | null>(null)
  const [eventNotice, setEventNotice] = useState<string | null>(null)
  // Same key for every retry of the same checkout, so the backend can deduplicate it.
  const idempotencyKey = useRef<string | null>(null)

  const selectedStore = storeId || catalog.data?.stores[0]?.id || ''
  const subtotal = cartSubtotal(cart)

  async function checkout() {
    if (cart.lines.length === 0 || !selectedStore) return
    idempotencyKey.current ??= crypto.randomUUID()
    setSubmitting(true)
    setCheckoutError(null)
    setEventNotice(null)
    try {
      const result = await api.createSale(
        {
          storeId: selectedStore,
          items: cart.lines.map((line) => ({ productId: line.product.id, quantity: line.quantity })),
        },
        idempotencyKey.current,
      )
      idempotencyKey.current = null
      dispatch({ type: 'clear' })
      setTrackedSaleId(result.saleId)
    } catch (err) {
      setCheckoutError(errorText(err))
    } finally {
      setSubmitting(false)
    }
  }

  async function triggerInvalidSale() {
    if (!selectedStore || submitting) return
    const invalidProduct = catalog.data?.products.find((p) => p.price <= 0)
    const productId = invalidProduct?.id ?? 'p-999'
    setSubmitting(true)
    setCheckoutError(null)
    setEventNotice(null)
    try {
      const result = await api.createSale(
        {
          storeId: selectedStore,
          items: [{ productId, quantity: 1 }],
        },
        crypto.randomUUID(),
      )
      setTrackedSaleId(result.saleId)
      setEventNotice(`Venta inválida enviada (${productId}). El validador debería rechazarla.`)
    } catch (err) {
      setCheckoutError(errorText(err))
    } finally {
      setSubmitting(false)
    }
  }

  async function triggerLateSale() {
    if (!selectedStore || submitting) return
    const validProduct = catalog.data?.products.find((p) => p.price > 0 && p.stock > 0)
    const productId = validProduct?.id ?? 'p-001'
    const lateEventTime = new Date(Date.now() - 5 * 60 * 1000).toISOString()
    setSubmitting(true)
    setCheckoutError(null)
    setEventNotice(null)
    try {
      const result = await api.createSale(
        {
          storeId: selectedStore,
          items: [{ productId, quantity: 1 }],
          eventTime: lateEventTime,
        },
        crypto.randomUUID(),
      )
      setTrackedSaleId(result.saleId)
      setEventNotice(`Venta tardía enviada (${productId}, eventTime: ${lateEventTime}).`)
    } catch (err) {
      setCheckoutError(errorText(err))
    } finally {
      setSubmitting(false)
    }
  }

  const quantityByProduct = new Map(cart.lines.map((line) => [line.product.id, line.quantity]))
  const quantityOf = (product: Product) => quantityByProduct.get(product.id) ?? 0

  function handleStoreChange(nextStoreId: string) {
    idempotencyKey.current = null
    setStoreId(nextStoreId)
  }

  function handleAddProduct(product: Product) {
    idempotencyKey.current = null
    dispatch({ type: 'add', product })
  }

  function handleSetQuantity(productId: string, quantity: number) {
    idempotencyKey.current = null
    dispatch({ type: 'setQuantity', productId, quantity })
  }

  function handleRemoveProduct(productId: string) {
    idempotencyKey.current = null
    dispatch({ type: 'remove', productId })
  }

  return (
    <div className="shop">
      <section className="catalog">
        <div className="section-head">
          <h1>Catálogo</h1>
          {catalog.data && (
            <label className="field-inline">
              Tienda
              <select value={selectedStore} onChange={(e) => handleStoreChange(e.target.value)}>
                {catalog.data.stores.map((store) => (
                  <option key={store.id} value={store.id}>
                    {store.name}
                  </option>
                ))}
              </select>
            </label>
          )}
        </div>

        {catalog.loading && <p className="muted">Cargando catálogo…</p>}
        {catalog.error && (
          <div className="alert">
            No se pudo cargar el catálogo: {catalog.error}{' '}
            <button className="btn btn-ghost" onClick={catalog.reload}>
              Reintentar
            </button>
          </div>
        )}

        <div className="grid">
          {catalog.data?.products.map((product) => {
            const inCart = quantityOf(product)
            const soldOut = product.stock <= 0
            const maxed = inCart >= product.stock
            return (
              <article key={product.id} className="card product">
                <div className="product-img" aria-hidden>
                  {product.name.charAt(0)}
                </div>
                <h3>{product.name}</h3>
                <p className="muted small">{product.description}</p>
                <p className="mono small">SKU {product.sku}</p>
                <div className="product-foot">
                  <strong>{formatMoney(product.price)}</strong>
                  <span className={soldOut ? 'error-text small' : 'muted small'}>
                    {soldOut ? 'Sin stock' : `Stock: ${product.stock}`}
                  </span>
                </div>
                <button
                  className="btn btn-primary"
                  disabled={soldOut || maxed}
                  onClick={() => handleAddProduct(product)}
                >
                  {inCart > 0 ? `Agregar (${inCart} en carrito)` : 'Agregar al carrito'}
                </button>
              </article>
            )
          })}
        </div>
      </section>

      <aside className="cart card" aria-label="Carrito">
        <h2>Carrito</h2>
        {cart.lines.length === 0 ? (
          <p className="muted">Tu carrito está vacío.</p>
        ) : (
          <ul className="cart-lines">
            {cart.lines.map((line) => (
              <li key={line.product.id}>
                <div>
                  <div>{line.product.name}</div>
                  <div className="muted small">{formatMoney(line.product.price)} c/u</div>
                </div>
                <div className="qty">
                  <input
                    type="number"
                    min={0}
                    max={line.product.stock}
                    value={line.quantity}
                    aria-label={`Cantidad de ${line.product.name}`}
                    onChange={(e) => handleSetQuantity(line.product.id, Number(e.target.value))}
                  />
                  <button
                    className="btn btn-icon"
                    aria-label={`Quitar ${line.product.name}`}
                    onClick={() => handleRemoveProduct(line.product.id)}
                  >
                    ×
                  </button>
                </div>
              </li>
            ))}
          </ul>
        )}
        <div className="cart-total">
          <span>Total estimado</span>
          <strong>{formatMoney(subtotal)}</strong>
        </div>
        <p className="hint">El total final lo confirma el procesamiento de la venta.</p>
        {checkoutError && <p className="error-text">{checkoutError}</p>}
        <button
          className="btn btn-primary btn-block"
          disabled={cart.lines.length === 0 || submitting || !selectedStore}
          onClick={() => void checkout()}
        >
          {submitting ? 'Enviando…' : checkoutError ? 'Reintentar compra' : 'Confirmar compra'}
        </button>

        <div className="event-actions" aria-label="Generador de eventos de prueba" style={{ marginTop: '1rem', display: 'grid', gap: '0.5rem' }}>
          <p className="hint" style={{ margin: 0 }}>Simular eventos de prueba:</p>
          <button
            type="button"
            className="btn btn-ghost btn-block"
            disabled={submitting || !selectedStore}
            onClick={() => void triggerInvalidSale()}
          >
            Crear venta inválida
          </button>
          <button
            type="button"
            className="btn btn-ghost btn-block"
            disabled={submitting || !selectedStore}
            onClick={() => void triggerLateSale()}
          >
            Crear venta tardía
          </button>
          {eventNotice && <p className="muted small" style={{ margin: 0 }}>{eventNotice}</p>}
        </div>

        {trackedSaleId && (
          <OrderTracker key={trackedSaleId} saleId={trackedSaleId} onClose={() => setTrackedSaleId(null)} />
        )}
      </aside>
    </div>
  )
}
