import { onSessionExpired } from './sessionExpiry'

export type ReadCacheOptions = {
  /** Freshness window for operational GET responses (lists, dashboards, profiles). */
  defaultTtlMs?: number
  /** Freshness window for farm reference catalogues (breeds, purposes, vaccines, medicines, members…). */
  catalogueTtlMs?: number
  /** Upper bound on stored entries to keep memory bounded in long sessions. */
  maxEntries?: number
  /** Injectable clock for deterministic tests. */
  now?: () => number
}

export interface ReadCache {
  readonly generation: number
  readonly size: number
  shouldCache(path: string): boolean
  ttlFor(path: string): number
  shouldInvalidateOnCommand(path: string): boolean
  get<T>(key: string): { hit: true; value: T } | { hit: false }
  setIfCurrent<T>(key: string, value: T, startedGeneration: number, ttlMs?: number): void
  prime<T>(key: string, value: T, ttlMs?: number): void
  getInFlight<T>(key: string): Promise<T> | undefined
  setInFlight<T>(key: string, promise: Promise<T>): void
  deleteInFlight(key: string, promise: Promise<unknown>): void
  clear(): void
}

const DEFAULT_TTL_MS = 45_000
const CATALOGUE_TTL_MS = 180_000
const MAX_ENTRIES = 120

/**
 * Endpoints that must NEVER be served from client read cache:
 * - Auth / CSRF / one-time token verification (FE-01)
 * - Public landing & pricing (R-22-03: never display cached prices)
 * - Invitation previews & acceptance checks
 * - Subscription payment polling (SePay 5s live confirmation)
 * - Pre-void business eligibility checks (must reflect live server state)
 * - Individual attachment/file downloads (binary blobs & strict no-store)
 */
const NEVER_CACHE_PATTERNS: readonly RegExp[] = [
  /^\/api\/csrf$/,
  /^\/api\/authenticate$/,
  /^\/api\/activate$/,
  /^\/api\/account\/reset-password\//,
  /^\/api\/public\/(?:prices|landing)$/,
  /^\/api\/invitations\//,
  /\/subscription\/payments(?:\/|$)/,
  /\/void-check$/,
  /\/attachments\/[^/]+$/,
  /\/import-template$/,
  /\/(?:export|workbook)$/,
]

/** Farm reference/catalogue GET endpoints reused across many screens; still cleared immediately on any write. */
const CATALOGUE_PATTERNS: readonly RegExp[] = [
  /\/catalogues\/breeds$/,
  /\/catalogues\/production-purposes$/,
  /\/vaccines$/,
  /\/medicines$/,
  /\/feed\/catalogue$/,
  /\/parameters\/versions$/,
  /\/trading-partners$/,
  /\/sellers$/,
  /\/buyers$/,
  /\/members$/,
  /\/context$/,
  /\/my-permissions$/,
]

/** Strictly read-only POST endpoints that do not mutate server state and should not wipe read caches. */
const READ_ONLY_POST_PATTERNS: readonly RegExp[] = [
  /^\/api\/farms\/\d+\/dashboard\/reports$/,
  /^\/api\/farms\/\d+\/pen-moves\/check$/,
]

function pathnameOf(path: string): string {
  const queryIndex = path.indexOf('?')
  return queryIndex >= 0 ? path.slice(0, queryIndex) : path
}

/** Deep-clones JSON payloads so caller mutations cannot corrupt cached snapshots. */
export function cloneCachedValue<T>(value: T): T {
  if (value === null || typeof value !== 'object') return value
  if (typeof structuredClone === 'function') {
    try {
      return structuredClone(value)
    } catch {
      // Fall through to JSON round-trip for non-structured-cloneable mocks.
    }
  }
  try {
    return JSON.parse(JSON.stringify(value)) as T
  } catch {
    return value
  }
}

export function createReadCache(options: ReadCacheOptions = {}): ReadCache {
  const defaultTtlMs = options.defaultTtlMs ?? DEFAULT_TTL_MS
  const catalogueTtlMs = options.catalogueTtlMs ?? CATALOGUE_TTL_MS
  const maxEntries = options.maxEntries ?? MAX_ENTRIES
  const now = options.now ?? Date.now

  const entries = new Map<string, { value: unknown; expiresAt: number }>()
  const inflight = new Map<string, Promise<unknown>>()
  let currentGeneration = 0

  const shouldCache = (path: string): boolean => {
    if (!path.startsWith('/api/')) return false
    const pathname = pathnameOf(path)
    return !NEVER_CACHE_PATTERNS.some((pattern) => pattern.test(pathname))
  }

  const ttlFor = (path: string): number => {
    const pathname = pathnameOf(path)
    return CATALOGUE_PATTERNS.some((pattern) => pattern.test(pathname)) ? catalogueTtlMs : defaultTtlMs
  }

  const shouldInvalidateOnCommand = (path: string): boolean => {
    const pathname = pathnameOf(path)
    if (pathname === '/api/csrf') return false
    return !READ_ONLY_POST_PATTERNS.some((pattern) => pattern.test(pathname))
  }

  const store = (key: string, value: unknown, ttlMs?: number) => {
    if (value === undefined) return
    if (typeof Blob !== 'undefined' && value instanceof Blob) return
    if (!shouldCache(key)) return
    const effectiveTtl = ttlMs ?? ttlFor(key)
    if (effectiveTtl <= 0) return
    // Refresh insertion order so eviction drops oldest-used entries first.
    if (entries.has(key)) entries.delete(key)
    entries.set(key, { value: cloneCachedValue(value), expiresAt: now() + effectiveTtl })
    while (entries.size > maxEntries) {
      const oldestKey = entries.keys().next().value
      if (oldestKey === undefined) break
      entries.delete(oldestKey)
    }
  }

  return {
    get generation() {
      return currentGeneration
    },
    get size() {
      return entries.size
    },
    shouldCache,
    ttlFor,
    shouldInvalidateOnCommand,
    get<T>(key: string): { hit: true; value: T } | { hit: false } {
      const entry = entries.get(key)
      if (!entry) return { hit: false }
      if (now() >= entry.expiresAt) {
        entries.delete(key)
        return { hit: false }
      }
      // Touch entry to maintain recency order.
      entries.delete(key)
      entries.set(key, entry)
      return { hit: true, value: cloneCachedValue(entry.value as T) }
    },
    setIfCurrent<T>(key: string, value: T, startedGeneration: number, ttlMs?: number) {
      if (startedGeneration !== currentGeneration) return
      store(key, value, ttlMs)
    },
    prime<T>(key: string, value: T, ttlMs?: number) {
      store(key, value, ttlMs)
    },
    getInFlight<T>(key: string): Promise<T> | undefined {
      return inflight.get(key) as Promise<T> | undefined
    },
    setInFlight<T>(key: string, promise: Promise<T>) {
      inflight.set(key, promise)
    },
    deleteInFlight(key: string, promise: Promise<unknown>) {
      if (inflight.get(key) === promise) inflight.delete(key)
    },
    clear() {
      currentGeneration += 1
      entries.clear()
      inflight.clear()
    },
  }
}

/** Shared in-memory read cache for the tab's active backend transport. */
export const sharedReadCache = createReadCache()

export function clearSharedReadCache(): void {
  sharedReadCache.clear()
}

if (typeof window !== 'undefined') {
  onSessionExpired(clearSharedReadCache)
}
