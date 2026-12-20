import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from './api'

export interface ApiState<T> {
  data: T | undefined
  error: unknown
  loading: boolean
  reload: () => void
  /** Replace data locally (optimistic updates). */
  setData: (updater: (prev: T | undefined) => T | undefined) => void
}

/** Fetches `path` (skips when null) and refetches when it changes. Aborts stale requests. */
export function useApi<T>(path: string | null): ApiState<T> {
  const [data, setDataState] = useState<T>()
  const [error, setError] = useState<unknown>()
  const [loading, setLoading] = useState(path !== null)
  const [nonce, setNonce] = useState(0)
  const mounted = useRef(true)

  useEffect(() => {
    mounted.current = true
    return () => {
      mounted.current = false
    }
  }, [])

  useEffect(() => {
    if (path === null) return
    const ctrl = new AbortController()
    let active = true
    Promise.resolve().then(() => {
      if (!active) return
      setLoading(true)
      setError(undefined)
    })
    api
      .get<T>(path, ctrl.signal)
      .then((d) => {
        if (active) setDataState(d)
      })
      .catch((e: unknown) => {
        if (active && !(e instanceof DOMException && e.name === 'AbortError')) setError(e)
      })
      .finally(() => {
        if (active) setLoading(false)
      })
    return () => {
      active = false
      ctrl.abort()
    }
  }, [path, nonce])

  const reload = useCallback(() => setNonce((n) => n + 1), [])
  const setData = useCallback((updater: (prev: T | undefined) => T | undefined) => setDataState((p) => updater(p)), [])
  return { data, error, loading, reload, setData }
}
