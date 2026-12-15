import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router'
import { ApiError } from '@/lib/api'
import { LoginPage } from './LoginPage'

const login = vi.fn()
vi.mock('@/lib/auth', () => ({ useAuth: () => ({ login }) }))

function renderLogin() {
  return render(
    <MemoryRouter initialEntries={['/login']}>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/" element={<h1>Dashboard</h1>} />
        <Route path="/admin" element={<h1>Admin</h1>} />
      </Routes>
    </MemoryRouter>,
  )
}

describe('LoginPage', () => {
  beforeEach(() => { login.mockReset() })

  it('validates fields before calling the API', async () => {
    renderLogin()
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByText(/valid email/i)).toBeInTheDocument()
    expect(screen.getByLabelText('Email')).toHaveAttribute('aria-invalid', 'true')
    expect(login).not.toHaveBeenCalled()
  })

  it('shows the server error on failure', async () => {
    login.mockRejectedValue(new ApiError(401, { detail: 'Invalid email or password.' }))
    renderLogin()
    await userEvent.type(screen.getByLabelText('Email'), 'owner@lumen.example')
    await userEvent.type(screen.getByLabelText('Password', { exact: true }), 'wrong-password-1')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Invalid email or password.')
  })

  it('sends platform admins without an organization to the admin console', async () => {
    login.mockResolvedValue({ organization: null })
    renderLogin()
    await userEvent.type(screen.getByLabelText('Email'), 'superadmin@nimbus.dev')
    await userEvent.type(screen.getByLabelText('Password', { exact: true }), 'Nimbus-demo-2026!')
    await userEvent.click(screen.getByRole('button', { name: 'Sign in' }))
    expect(await screen.findByRole('heading', { name: 'Admin' })).toBeInTheDocument()
    expect(login).toHaveBeenCalledWith('superadmin@nimbus.dev', 'Nimbus-demo-2026!')
  })

  it('offers one-click demo accounts', async () => {
    renderLogin()
    expect(screen.getAllByText(/lumen health/i).length).toBeGreaterThan(0)
  })
})
