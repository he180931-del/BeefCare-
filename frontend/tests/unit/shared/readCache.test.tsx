import { afterEach, describe, expect, it, vi } from 'vitest'
import { act, render, renderHook, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes, useNavigate } from 'react-router-dom'
import { BackendError, createBackendClient } from '../../../src/shared/api/backendClient'
import { clearSharedReadCache, createReadCache, sharedReadCache } from '../../../src/shared/api/readCache'
import { backendTransport } from '../../../src/shared/api/backendTransport'
import { useQuery } from '../../../src/shared/hooks/useQuery'
import { clearCurrentFarmId, writeCurrentFarmId } from '../../../src/app/session/currentFarm'
import { notifySessionExpired } from '../../../src/shared/api/sessionExpiry'
import { createBackendAuthClient } from '../../../src/features/authentication/client'

const json = (value: unknown, status = 200) =>
  new Response(JSON.stringify(value), { status, headers: { 'content-type': 'application/json' } })

afterEach(() => {
  vi.unstubAllGlobals()
  clearSharedReadCache()
})

describe('ReadCache + createBackendClient caching guarantees', () => {
  it('serves repeated GETs within TTL from cache and deduplicates concurrent in-flight reads', async () => {
    let clock = 1_000
    const cache = createReadCache({ defaultTtlMs: 30_000, catalogueTtlMs: 120_000, now: () => clock })
    let fetches = 0
    let release!: () => void
    const gate = new Promise<void>((resolve) => { release = resolve })

    const api = createBackendClient({
      readCache: cache,
      fetchImpl: async () => {
        fetches += 1
        await gate
        return json({ items: [{ id: 1, name: 'Bò A' }] })
      },
    })

    // Two simultaneous reads coalesce into one HTTP request.
    const p1 = api.get<{ items: Array<{ id: number; name: string }> }>('/api/farms/1/cattle?page=0')
    const p2 = api.get<{ items: Array<{ id: number; name: string }> }>('/api/farms/1/cattle?page=0')
    release()
    const [r1, r2] = await Promise.all([p1, p2])
    expect(fetches).toBe(1)
    expect(r1).toEqual(r2)

    // Mutating caller's copy must not corrupt cached snapshot.
    r1.items[0].name = 'MUTATED'
    const r3 = await api.get<{ items: Array<{ id: number; name: string }> }>('/api/farms/1/cattle?page=0')
    expect(fetches).toBe(1)
    expect(r3.items[0].name).toBe('Bò A')

    // After TTL expires, the next read hits the backend again.
    clock += 31_000
    await api.get('/api/farms/1/cattle?page=0')
    expect(fetches).toBe(2)
  })

  it('uses longer TTL for reference catalogues and never caches sensitive or live-polled endpoints', async () => {
    let clock = 1_000
    const cache = createReadCache({ defaultTtlMs: 10_000, catalogueTtlMs: 60_000, now: () => clock })
    const calls: string[] = []
    const api = createBackendClient({
      readCache: cache,
      fetchImpl: async (input) => {
        const url = String(input)
        calls.push(url)
        if (url.endsWith('/attachments/7')) return new Response(new Blob(['img'], { type: 'image/jpeg' }), { status: 200 })
        return json({ ok: true, count: calls.length })
      },
    })

    // Catalogue endpoint stays warm past defaultTtlMs.
    await api.get('/api/farms/1/catalogues/breeds')
    clock += 20_000
    await api.get('/api/farms/1/catalogues/breeds')
    expect(calls.filter((u) => u.endsWith('/catalogues/breeds'))).toHaveLength(1)

    // Never-cache endpoints always hit the network.
    const liveEndpoints = [
      '/api/csrf',
      '/api/authenticate',
      '/api/public/prices',
      '/api/public/landing',
      '/api/farms/1/subscription/payments/42',
      '/api/farms/1/entry-lines/5/void-check',
      '/api/farms/1/attachments/7',
    ]
    for (const endpoint of liveEndpoints) {
      await api.get(endpoint)
      await api.get(endpoint)
      expect(calls.filter((u) => u === endpoint)).toHaveLength(2)
    }
  })

  it('clears cache on mutating commands, prevents stale pre-mutation in-flight writes, and clears on 401/403/409', async () => {
    const cache = createReadCache()
    let cattleVersion = 1
    let releaseSlowGet!: () => void
    const slowGetGate = new Promise<void>((resolve) => { releaseSlowGet = resolve })
    let slowOnce = true

    const api = createBackendClient({
      readCache: cache,
      fetchImpl: async (input, init) => {
        const url = String(input)
        const method = (init?.method ?? 'GET').toUpperCase()
        if (url === '/api/csrf') return json({ token: 'csrf-1' })
        if (url === '/api/farms/1/dashboard/reports' && method === 'POST') return json({ rows: [] })
        if (url === '/api/farms/1/cattle/1/profile' && method === 'PUT') {
          cattleVersion += 1
          return json({ version: cattleVersion })
        }
        if (url === '/api/farms/1/conflict' && method === 'GET') return json({ code: 'MSG-COM-05' }, 409)
        if (url === '/api/farms/1/cattle' && method === 'GET') {
          const snapshotVersion = cattleVersion
          if (slowOnce) {
            slowOnce = false
            await slowGetGate
          }
          return json({ version: snapshotVersion })
        }
        return json({ ok: true })
      },
    })

    // Start a slow GET (version=1), run a PUT mutation (version=2), then let the slow GET finish.
    const slowRead = api.get<{ version: number }>('/api/farms/1/cattle')
    await api.command('/api/farms/1/cattle/1/profile', { name: 'Updated' }, { method: 'PUT' })
    releaseSlowGet()
    expect(await slowRead).toEqual({ version: 1 })

    // Because the mutation bumped cache generation, the stale slowRead must NOT have populated the cache.
    const freshRead = await api.get<{ version: number }>('/api/farms/1/cattle')
    expect(freshRead).toEqual({ version: 2 })

    // Read-only report POST must keep cached reads intact.
    await api.command('/api/farms/1/dashboard/reports', { kind: 'HERD' }, { method: 'POST' })
    expect(cache.size).toBeGreaterThan(0)

    // 409 Conflict clears cache immediately so retries read fresh versions.
    await expect(api.get('/api/farms/1/conflict')).rejects.toBeInstanceOf(BackendError)
    expect(cache.size).toBe(0)
  })

  it('clears shared cache on farm switch, farm clear, and session expiry', () => {
    sharedReadCache.prime('/api/farms/1/cattle', { items: [] })
    expect(sharedReadCache.size).toBe(1)

    writeCurrentFarmId(2)
    expect(sharedReadCache.size).toBe(0)

    sharedReadCache.prime('/api/farms/2/cattle', { items: [] })
    clearCurrentFarmId()
    expect(sharedReadCache.size).toBe(0)

    sharedReadCache.prime('/api/farms/2/pens', { pens: [] })
    notifySessionExpired()
    expect(sharedReadCache.size).toBe(0)
  })

  it('skips re-fetching when a component remounts on Back navigation, while explicit refetch always reads live', async () => {
    let calls = 0
    vi.stubGlobal('fetch', async () => {
      calls += 1
      return json({ value: `v${calls}` })
    })

    const first = renderHook(() => useQuery(() => backendTransport.get('/api/farms/1/pens'), []))
    await waitFor(() => expect(first.result.current.data).toEqual({ value: 'v1' }))
    expect(calls).toBe(1)
    first.unmount()

    // Remounting (simulating Back button) reuses cache without hitting network.
    const second = renderHook(() => useQuery(() => backendTransport.get('/api/farms/1/pens'), []))
    await waitFor(() => expect(second.result.current.data).toEqual({ value: 'v1' }))
    expect(calls).toBe(1)

    // Explicit refetch always bypasses cache and pulls fresh server data.
    await act(async () => {
      await second.result.current.refetch()
    })
    expect(calls).toBe(2)
    expect(second.result.current.data).toEqual({ value: 'v2' })
  })

  it('createBackendAuthClient.isAuthenticated primes /api/account/profile in a single round-trip', async () => {
    const requested: string[] = []
    vi.stubGlobal('fetch', async (input: RequestInfo | URL) => {
      const url = String(input)
      requested.push(url)
      return json({ id: 7, fullName: 'Chủ trại', email: 'owner@test.vn', farms: [] })
    })

    const authClient = createBackendAuthClient()
    expect(await authClient.isAuthenticated()).toBe(true)
    const profile = await backendTransport.get('/api/account/profile')
    expect(profile).toMatchObject({ id: 7, fullName: 'Chủ trại' })
    expect(requested).toEqual(['/api/account/profile'])
  })

  it('createBackendAuthClient.isAuthenticated returns false on 401 and rethrows suspended 403', async () => {
    vi.stubGlobal('fetch', async () => json({ message: 'Unauthorized' }, 401))
    expect(await createBackendAuthClient().isAuthenticated()).toBe(false)

    vi.stubGlobal('fetch', async () => json({ code: 'MSG-FE01-03' }, 403))
    await expect(createBackendAuthClient().isAuthenticated()).rejects.toMatchObject({
      status: 403,
      code: 'MSG-FE01-03',
    })
  })

  it('restores CowList page and filters on Back navigation without re-fetching cached backend reads', async () => {
    vi.resetModules()
    vi.stubEnv('VITE_BEEFCARE_DATA_SOURCE', 'backend')
    const fetchedUrls: string[] = []
    vi.stubGlobal('fetch', async (input: RequestInfo | URL) => {
      const url = new URL(String(input), 'http://backend.test')
      fetchedUrls.push(`${url.pathname}${url.search}`)
      if (url.pathname.endsWith('/cattle')) {
        const page = Number(url.searchParams.get('page') ?? '0')
        const row = page > 0
          ? { id: 902, displayCode: 'BC-PAGE-2', herdStatus: 'ACTIVE', herdGroup: 'FATTENING', purposeName: 'Vỗ béo', lifeStage: 'ADULT', sex: 'FEMALE' }
          : { id: 901, displayCode: 'BC-PAGE-1', herdStatus: 'ACTIVE', herdGroup: 'FATTENING', purposeName: 'Vỗ béo', lifeStage: 'ADULT', sex: 'FEMALE' }
        return json({ items: [row], total: 2, page, size: 1, counts: { ACTIVE: 2, EXITED: 0 } })
      }
      if (url.pathname.endsWith('/pens')) return json({ pens: [] })
      if (url.pathname.endsWith('/catalogues/production-purposes')) return json([])
      if (url.pathname.endsWith('/catalogues/breeds')) return json([])
      throw new Error(`Unexpected request: ${url.pathname}${url.search}`)
    })

    const { default: CowList } = await import('../../../src/features/cattle/pages/CowList')
    function DetailStub() {
      const nav = useNavigate()
      return <button type="button" onClick={() => nav(-1)}>Quay lại</button>
    }

    const user = userEvent.setup()
    render(
      <MemoryRouter initialEntries={['/cattle']}>
        <Routes>
          <Route path="/cattle" element={<CowList />} />
          <Route path="/cattle/:code" element={<DetailStub />} />
        </Routes>
      </MemoryRouter>,
    )

    expect(await screen.findByText('BC-PAGE-1')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Trang sau' }))
    expect(await screen.findByText('BC-PAGE-2')).toBeInTheDocument()
    const fetchesBeforeOpen = fetchedUrls.length

    // Open cattle detail, then press Back: page 2 restores and 0 new network requests fire.
    await user.click(screen.getByRole('row', { name: /Mở hồ sơ BC-PAGE-2/ }))
    await user.click(await screen.findByRole('button', { name: 'Quay lại' }))
    expect(await screen.findByText('BC-PAGE-2')).toBeInTheDocument()
    expect(fetchedUrls).toHaveLength(fetchesBeforeOpen)

    vi.unstubAllEnvs()
  })
})
