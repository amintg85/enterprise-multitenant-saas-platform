import { useEffect, useState } from 'react'
import { useSearchParams } from 'react-router'

export function useDebounced<T>(value: T, delay = 300): T {
  const [debounced, setDebounced] = useState(value)
  useEffect(() => {
    const id = window.setTimeout(() => setDebounced(value), delay)
    return () => window.clearTimeout(id)
  }, [value, delay])
  return debounced
}

/** Browser tab title, so tabs and history entries are distinguishable. */
export function useDocumentTitle(title: string) {
  useEffect(() => {
    document.title = `${title} · Nimbus`
  }, [title])
}

/** Table state (search, filters, sort, page) kept in the URL so views are shareable and survive reloads. */
export function useTableParams(defaults: Record<string, string> = {}) {
  const [params, setParams] = useSearchParams()
  const get = (key: string) => params.get(key) ?? defaults[key] ?? ''
  const set = (updates: Record<string, string | number | null>, resetPage = true) => {
    setParams(
      (prev) => {
        const next = new URLSearchParams(prev)
        for (const [k, v] of Object.entries(updates)) {
          if (v === null || v === '' || v === defaults[k]) next.delete(k)
          else next.set(k, String(v))
        }
        if (resetPage && !('page' in updates)) next.delete('page')
        return next
      },
      { replace: true },
    )
  }
  return { get, set, page: Number(get('page') || 0) }
}

/** Applies API field errors (ProblemDetail.errors) to a react-hook-form instance; returns true if any matched. */
export function applyFieldErrors(error: unknown, setError: (name: never, e: { message: string }) => void, fields: readonly string[]) {
  const fieldErrors = (error as { fieldErrors?: Record<string, string> })?.fieldErrors ?? {}
  let matched = false
  for (const [k, v] of Object.entries(fieldErrors)) {
    if (fields.includes(k)) {
      setError(k as never, { message: v })
      matched = true
    }
  }
  return matched
}
