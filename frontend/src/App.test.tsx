import { describe, expect, it } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { App } from './App'
import { MockAuthProvider } from './auth/MockAuthProvider'
import { Providers } from './components/Providers'

function renderApp() {
  window.history.pushState({}, '', '/shop')
  return render(
    <Providers auth={(children) => <MockAuthProvider>{children}</MockAuthProvider>}>
      <App />
    </Providers>,
  )
}

describe('shopping flow (mock auth + mock API)', () => {
  it('requires login, then lets the user buy and track the sale', async () => {
    const user = userEvent.setup()
    renderApp()

    // Protected route redirects to login.
    await user.click(await screen.findByRole('button', { name: /entrar/i }))

    // Catalog loads and products can be added to the cart.
    const keyboard = (await screen.findByText('Teclado mecánico')).closest('article')!
    await user.click(within(keyboard).getByRole('button', { name: /agregar/i }))
    await user.click(within(keyboard).getByRole('button', { name: /agregar/i }))

    const cart = screen.getByRole('complementary', { name: 'Carrito' })
    expect(within(cart).getByLabelText('Cantidad de Teclado mecánico')).toHaveValue(2)

    // Sold-out products cannot be added.
    const hub = screen.getByText('Hub USB-C 7 en 1').closest('article')!
    expect(within(hub).getByRole('button')).toBeDisabled()

    // Checkout registers the sale as PENDING and empties the cart.
    await user.click(within(cart).getByRole('button', { name: 'Confirmar compra' }))
    expect(await within(cart).findByText('Venta registrada')).toBeInTheDocument()
    expect(within(cart).getByText('En proceso')).toBeInTheDocument()
    expect(within(cart).getByText('Tu carrito está vacío.')).toBeInTheDocument()

    // A PENDING sale is not shown in the processed sales panel.
    await user.click(screen.getByRole('link', { name: 'Ventas procesadas' }))
    expect(await screen.findByText('Aún no hay ventas procesadas.')).toBeInTheDocument()
  })

  it('triggers invalid and late test sales from the shop panel', async () => {
    const user = userEvent.setup()
    renderApp()

    await user.click(await screen.findByRole('button', { name: /entrar/i }))
    await screen.findByText('Teclado mecánico')

    const cart = screen.getByRole('complementary', { name: 'Carrito' })

    await user.click(within(cart).getByRole('button', { name: 'Crear venta inválida' }))
    expect(await within(cart).findByText(/Venta inválida enviada \(p-999\)/i)).toBeInTheDocument()
    expect(within(cart).getByText('Venta registrada')).toBeInTheDocument()

    await user.click(within(cart).getByRole('button', { name: 'Crear venta tardía' }))
    expect(await within(cart).findByText(/Venta tardía enviada \(p-001, eventTime:/i)).toBeInTheDocument()
    expect(within(cart).getByText('Venta registrada')).toBeInTheDocument()
  })
})
