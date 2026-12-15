import { ApiError, api, configureSession, tokenStore } from './api'

const json = (status: number, body: unknown) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

describe('api client', () => {
  afterEach(() => {
    vi.restoreAllMocks()
    tokenStore.set(null)
  })

  it('sends the bearer token and the CSRF header', async () => {
    tokenStore.set('abc')
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(200, { ok: true }))
    await api('/api/things', { query: { q: 'x', empty: '', none: undefined } })
    const [url, init] = fetchMock.mock.calls[0]!
    expect(url).toBe('/api/things?q=x')
    expect((init!.headers as Record<string, string>).Authorization).toBe('Bearer abc')
    expect((init!.headers as Record<string, string>)['X-Requested-With']).toBe('fetch')
  })

  it('turns problem details into ApiError with field errors', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      json(400, { title: 'Bad Request', detail: 'Validation failed', code: 'validation', errors: { email: 'must be valid' } }),
    )
    const error = await api('/api/x').catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    expect((error as ApiError).status).toBe(400)
    expect((error as ApiError).fieldErrors).toEqual({ email: 'must be valid' })
    expect((error as ApiError).message).toBe('Validation failed')
  })

  it('refreshes once for concurrent 401s, then retries each request', async () => {
    tokenStore.set('expired')
    let refreshes = 0
    configureSession({
      refresh: async () => {
        refreshes++
        await new Promise((r) => setTimeout(r, 10))
        tokenStore.set('fresh')
        return true
      },
      onLost: () => {},
    })
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (_url, init) => {
      const auth = (init!.headers as Record<string, string>).Authorization
      return auth === 'Bearer fresh' ? json(200, { ok: true }) : json(401, { title: 'Unauthorized' })
    })
    const results = await Promise.all([api('/api/a'), api('/api/b'), api('/api/c')])
    expect(results).toEqual([{ ok: true }, { ok: true }, { ok: true }])
    expect(refreshes).toBe(1)
  })

  it('reports a lost session when refresh fails', async () => {
    tokenStore.set('expired')
    const onLost = vi.fn()
    configureSession({ refresh: async () => false, onLost })
    vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(401, { title: 'Unauthorized' }))
    await expect(api('/api/a')).rejects.toMatchObject({ status: 401 })
    expect(onLost).toHaveBeenCalledOnce()
  })

  it.each(['refresh', 'logout'])('uses only cookies for %s even with an expired bearer', async (action) => {
    tokenStore.set('expired')
    const request = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(204, undefined))
    await api('/api/auth/' + action, { method: 'POST', noRetry: true })
    expect(request.mock.calls[0]![1]?.headers).not.toHaveProperty('Authorization')
    expect(request.mock.calls[0]![1]?.credentials).toBe('same-origin')
  })

  it('never retries a mutation in another organization', async () => {
    tokenStore.set('tenant-a')
    configureSession({
      refresh: async () => {
        tokenStore.reset()
        tokenStore.set('tenant-b')
        return true
      },
      onLost: vi.fn(),
    })
    const request = vi.spyOn(globalThis, 'fetch').mockResolvedValue(json(401, {}))
    await expect(api('/api/customers', { method: 'POST', body: {} })).rejects.toMatchObject({ name: 'AbortError' })
    expect(request).toHaveBeenCalledOnce()
  })

  it('maps network failures to a readable error', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new TypeError('Failed to fetch'))
    await expect(api('/api/a')).rejects.toMatchObject({ status: 0, message: expect.stringMatching(/could not reach the server/i) })
  })
})
