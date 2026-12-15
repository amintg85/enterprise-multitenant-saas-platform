import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { api } from './api'
import { AuthProvider, useAuth } from './auth'

const session = { accessToken: 't1', expiresAt: null, user: { id: 'u', email: 'a@b.c', fullName: 'A', superAdmin: false }, organization: null, role: null, permissions: [], memberships: [] }
const reply = (status: number, body?: unknown) => new Response(body === undefined ? null : JSON.stringify(body), { status })
const Status = () => <p>{useAuth().status}</p>
const mount = () =>
  render(
    <QueryClientProvider client={new QueryClient()}>
      <AuthProvider>
        <Status />
      </AuthProvider>
    </QueryClientProvider>,
  )

afterEach(() => vi.unstubAllGlobals())

it('treats a visitor without a session cookie (204) as signed out', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => reply(204)))
  mount()
  await screen.findByText('anonymous')
})

it('keeps the session when a refresh fails temporarily and drops it when the server rejects it', async () => {
  let refresh = reply(200, session)
  vi.stubGlobal('fetch', vi.fn(async (url: string) => (url === '/api/auth/refresh' ? refresh : reply(401, {}))))
  mount()
  await screen.findByText('authenticated')

  refresh = reply(503, { detail: 'restarting' })
  await expect(api('/api/customers')).rejects.toThrow('restarting')
  expect(screen.getByText('authenticated')).toBeInTheDocument()

  refresh = reply(401, {})
  await expect(api('/api/customers')).rejects.toThrow()
  await waitFor(() => expect(screen.getByText('anonymous')).toBeInTheDocument())
})
