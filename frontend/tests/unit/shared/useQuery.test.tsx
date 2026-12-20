import { describe, expect, it } from 'vitest'
import { act, renderHook, waitFor } from '@testing-library/react'
import { useQuery } from '../../../src/shared/hooks/useQuery'

describe('useQuery', () => {
  it('keeps a failed retry in error instead of rejecting, so onRetry={query.refetch} never leaks a rejection', async () => {
    let fail = true
    const { result } = renderHook(() => useQuery(async () => { if (fail) throw new Error('boom'); return 'ok' }))
    await waitFor(() => expect(result.current.error).toBeInstanceOf(Error))
    await act(async () => { await expect(result.current.refetch()).resolves.toBeUndefined() })
    expect((result.current.error as Error).message).toBe('boom')
    fail = false
    await act(async () => { await expect(result.current.refetch()).resolves.toBe('ok') })
    expect(result.current).toMatchObject({ data: 'ok', error: null, loading: false })
  })

  it('aborts the previous request AbortSignal when deps change or on unmount, and ignores stale resolutions', async () => {
    const signals: AbortSignal[] = []
    const resolvers: Array<(value: string) => void> = []
    const { result, rerender, unmount } = renderHook(
      ({ key }: { key: string }) => useQuery((signal) => new Promise<string>((resolve) => {
        signals.push(signal)
        resolvers.push(resolve)
      }), [key]),
      { initialProps: { key: 'a' } },
    )
    expect(signals).toHaveLength(1)
    expect(signals[0].aborted).toBe(false)

    rerender({ key: 'b' })
    expect(signals).toHaveLength(2)
    expect(signals[0].aborted).toBe(true)
    expect(signals[1].aborted).toBe(false)

    // Resolving the older aborted request must not overwrite state.
    await act(async () => { resolvers[0]('stale') })
    expect(result.current.data).toBeNull()

    await act(async () => { resolvers[1]('fresh') })
    expect(result.current).toMatchObject({ data: 'fresh', loading: false, error: null })

    unmount()
    expect(signals[1].aborted).toBe(true)
  })
})
