import { useQueryClient } from '@tanstack/react-query'
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { api, ApiError, configureSession, tokenStore } from './api'
import type { Permission, Session } from './types'

interface AuthState {
  session: Session | null
  status: 'loading' | 'authenticated' | 'anonymous'
  login: (email: string, password: string) => Promise<Session>
  register: (input: { fullName: string; email: string; password: string; organizationName: string }) => Promise<Session>
  acceptInvitation: (token: string, input: { fullName?: string; password: string }) => Promise<Session>
  logout: () => Promise<void>
  switchOrganization: (organizationId: string) => Promise<void>
  reload: () => Promise<void>
  can: (permission: Permission) => boolean
}

const AuthContext = createContext<AuthState | null>(null)

let inFlight: Promise<Session | null> | null = null

/**
 * Refreshes the access token from the HttpOnly cookie; null when there is no valid session. Other failures (offline,
 * API restarting, rate limit) reject, so a temporary outage never signs anyone out. Concurrent callers share one
 * request, because each refresh rotates the cookie and the server treats stale reuse as theft.
 */
function refreshSession(): Promise<Session | null> {
  inFlight ??= api<Session | undefined>('/api/auth/refresh', { method: 'POST', noRetry: true })
    .then((s) => s ?? null)
    .catch((e: unknown) => {
      if (e instanceof ApiError && (e.status === 401 || e.status === 403)) return null
      throw e
    })
    .finally(() => {
      inFlight = null
    })
  return inFlight
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null)
  const [status, setStatus] = useState<AuthState['status']>('loading')
  const queryClient = useQueryClient()
  const scope = useRef<string | null>(null)
  const timer = useRef<number | undefined>(undefined)
  const applyRef = useRef<(next: Session | null) => void>(() => {})

  const apply = useCallback(
    (next: Session | null) => {
      window.clearTimeout(timer.current)
      const identity = next ? JSON.stringify([next.user.id, next.organization?.id, next.role, next.user.superAdmin]) : null
      if (!next || scope.current !== identity) {
        scope.current = identity
        tokenStore.reset()
        queryClient.clear()
      }
      if (!next) {
        setSession(null)
        setStatus('anonymous')
        return
      }
      tokenStore.set(next.accessToken)
      setSession(next)
      setStatus('authenticated')
      // Refresh shortly before the access token expires so long-lived tabs stay signed in.
      if (next.expiresAt) {
        const delay = Math.max(10_000, new Date(next.expiresAt).getTime() - Date.now() - 60_000)
        const renew = async () => {
          const version = tokenStore.version()
          try {
            const refreshed = await refreshSession()
            if (version === tokenStore.version()) applyRef.current(refreshed)
          } catch {
            if (version === tokenStore.version()) timer.current = window.setTimeout(renew, 30_000)
          }
        }
        timer.current = window.setTimeout(renew, delay)
      }
    },
    [queryClient],
  )
  useEffect(() => {
    applyRef.current = apply
  }, [apply])

  useEffect(() => {
    configureSession({
      refresh: async () => {
        const version = tokenStore.version()
        const next = await refreshSession()
        if (version !== tokenStore.version()) return false
        if (next) apply(next)
        return next !== null
      },
      onLost: () => apply(null),
    })
    let cancelled = false
    refreshSession()
      .catch(() => null)
      .then((s) => {
        if (!cancelled) apply(s)
      })
    return () => {
      cancelled = true
      window.clearTimeout(timer.current)
    }
  }, [apply])

  const login = useCallback(
    async (email: string, password: string) => {
      const s = await api<Session>('/api/auth/login', { method: 'POST', body: { email, password }, noRetry: true })
      queryClient.clear()
      apply(s)
      return s
    },
    [apply, queryClient],
  )

  const register = useCallback(
    async (input: { fullName: string; email: string; password: string; organizationName: string }) => {
      const s = await api<Session>('/api/auth/register', { method: 'POST', body: input, noRetry: true })
      queryClient.clear()
      apply(s)
      return s
    },
    [apply, queryClient],
  )

  const acceptInvitation = useCallback(
    async (token: string, input: { fullName?: string; password: string }) => {
      const s = await api<Session>(`/api/invitations/${encodeURIComponent(token)}/accept`, { method: 'POST', body: input, noRetry: true })
      queryClient.clear()
      apply(s)
      return s
    },
    [apply, queryClient],
  )

  const logout = useCallback(async () => {
    try {
      await api('/api/auth/logout', { method: 'POST', noRetry: true })
    } finally {
      apply(null)
    }
  }, [apply])

  const switchOrganization = useCallback(
    async (organizationId: string) => {
      const s = await api<Session>('/api/auth/switch', { method: 'POST', body: { organizationId } })
      queryClient.clear()
      apply(s)
    },
    [apply, queryClient],
  )

  const reload = useCallback(async () => {
    const me = await api<Session>('/api/auth/me')
    setSession((prev) => (prev ? { ...me, accessToken: prev.accessToken, expiresAt: prev.expiresAt } : prev))
  }, [])

  const value = useMemo<AuthState>(
    () => ({
      session,
      status,
      login,
      register,
      acceptInvitation,
      logout,
      switchOrganization,
      reload,
      can: (p) => session?.permissions.includes(p) ?? false,
    }),
    [session, status, login, register, acceptInvitation, logout, switchOrganization, reload],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth() {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside <AuthProvider>')
  return ctx
}
