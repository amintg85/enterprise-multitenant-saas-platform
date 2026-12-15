// HTTP client. The access token lives only in memory; the refresh token is an HttpOnly cookie the
// browser sends to /api/auth/* only. A 401 triggers one shared refresh attempt, then the request is retried.

export interface ProblemDetail {
  title?: string
  status?: number
  detail?: string
  code?: string
  requestId?: string
  errors?: Record<string, string>
}

export class ApiError extends Error {
  readonly status: number
  readonly code: string | undefined
  readonly fieldErrors: Record<string, string>
  readonly requestId: string | undefined

  constructor(status: number, problem: ProblemDetail) {
    super(problem.detail || problem.title || `Request failed (${status})`)
    this.name = 'ApiError'
    this.status = status
    this.code = problem.code
    this.fieldErrors = problem.errors ?? {}
    this.requestId = problem.requestId
  }
}

let sessionVersion = 0
let accessToken: string | null = null
let refreshing: Promise<boolean> | null = null
let onSessionLost: (() => void) | null = null
let refresher: (() => Promise<boolean>) | null = null

export const tokenStore = {
  get: () => accessToken,
  version: () => sessionVersion,
  reset: () => {
    sessionVersion++
    accessToken = null
    refreshing = null
  },
  set: (token: string | null) => {
    accessToken = token
  },
}

/** Wired by the AuthProvider: how to refresh, and what to do when the session cannot be recovered. */
export function configureSession(options: { refresh: () => Promise<boolean>; onLost: () => void }) {
  refresher = options.refresh
  onSessionLost = options.onLost
}

async function refreshOnce(): Promise<boolean> {
  if (!refresher) return false
  const version = sessionVersion
  refreshing ??= refresher().finally(() => {
    if (version === sessionVersion) refreshing = null
  })
  return refreshing
}

type Body = Record<string, unknown> | unknown[] | undefined

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: Body
  query?: Record<string, string | number | boolean | null | undefined>
  /** Skip the automatic refresh-and-retry (used by the auth endpoints themselves). */
  noRetry?: boolean
  signal?: AbortSignal
}

export function buildUrl(path: string, query?: RequestOptions['query']) {
  if (!query) return path
  const params = new URLSearchParams()
  for (const [k, v] of Object.entries(query)) {
    if (v !== undefined && v !== null && v !== '') params.set(k, String(v))
  }
  const qs = params.toString()
  return qs ? `${path}?${qs}` : path
}

export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const version = sessionVersion
  const originalToken = accessToken
  const cookieOnly = path === '/api/auth/refresh' || path === '/api/auth/logout'
  const ensureCurrent = () => {
    if (version !== sessionVersion) throw new DOMException('Session changed', 'AbortError')
  }
  const doFetch = () => {
    const headers: Record<string, string> = { Accept: 'application/json', 'X-Requested-With': 'fetch' }
    if (options.body !== undefined) headers['Content-Type'] = 'application/json'
    if (accessToken && !cookieOnly) headers.Authorization = `Bearer ${accessToken}`
    return fetch(buildUrl(path, options.query), {
      method: options.method ?? 'GET',
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      credentials: 'same-origin',
      signal: options.signal,
    })
  }

  let response: Response
  try {
    response = await doFetch()
  } catch (e) {
    if ((e as Error).name === 'AbortError') throw e
    throw new ApiError(0, { title: 'Network error', detail: 'Could not reach the server. Check your connection and try again.' })
  }

  ensureCurrent()
  if (response.status === 401 && !cookieOnly && !options.noRetry && originalToken) {
    const recovered = accessToken !== originalToken || await refreshOnce()
    ensureCurrent()
    if (recovered) {
      response = await doFetch()
    } else {
      onSessionLost?.()
    }
  }

  ensureCurrent()
  if (response.status === 204) return undefined as T
  const text = await response.text()
  ensureCurrent()
  const data = text ? safeJson(text) : undefined
  if (!response.ok) {
    throw new ApiError(response.status, (data as ProblemDetail) ?? { detail: response.statusText })
  }
  return data as T
}

function safeJson(text: string): unknown {
  try {
    return JSON.parse(text)
  } catch {
    return { detail: text.slice(0, 200) }
  }
}

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message
  if (error instanceof Error) return error.message
  return 'Something went wrong.'
}
