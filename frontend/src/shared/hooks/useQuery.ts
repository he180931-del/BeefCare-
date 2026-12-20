import { useCallback, useLayoutEffect, useRef, useState, type DependencyList } from 'react'
import { clearSharedReadCache } from '../api/readCache'

/** Loads data for a page. A newer request (or `setData`) wins: the answer of an older, stale request is ignored and its AbortSignal is aborted. */
export function useQuery<T>(fetcher: (signal: AbortSignal) => Promise<T>, deps: DependencyList = []) {
  const [state, setState] = useState<{ data: T | null; loading: boolean; error: unknown }>({ data: null, loading: true, error: null })
  const fetcherRef = useRef(fetcher); fetcherRef.current = fetcher
  const requestId = useRef(0)
  const abortRef = useRef<AbortController | null>(null)
  const run = useCallback(async (): Promise<T> => {
    abortRef.current?.abort()
    const controller = new AbortController()
    abortRef.current = controller
    const currentRequest = ++requestId.current
    setState((s) => ({ ...s, loading: true, error: null }))
    try {
      const data = await fetcherRef.current(controller.signal)
      if (currentRequest === requestId.current) setState({ data, loading: false, error: null })
      return data
    } catch (error) {
      if (currentRequest === requestId.current) setState({ data: null, loading: false, error })
      throw error
    }
  }, [])
  const setData = useCallback((data: T) => {
    abortRef.current?.abort()
    abortRef.current = null
    requestId.current += 1
    setState({ data, loading: false, error: null })
  }, [])
  // Start before paint so cached reads settle immediately when returning to a visited page without a loading flash.
  useLayoutEffect(() => {
    void run().catch(() => undefined)
    return () => {
      abortRef.current?.abort()
      abortRef.current = null
      requestId.current += 1
    }
  }, deps)
  // Screens wire `onRetry={query.refetch}` and `await query.refetch()` after a command: always read fresh from the
  // server on explicit refetch, and keep failures in `error` (never an unhandled rejection).
  const refetch = useCallback((): Promise<T | undefined> => {
    clearSharedReadCache()
    return run().catch(() => undefined)
  }, [run])
  return { ...state, refetch, setData }
}
