/**
 * Short-lived in-memory read cache with in-flight request deduplication, scoped per transport instance.
 *
 * Isolation & safety guarantees:
 * - Stored in a WeakMap keyed by the transport object so tests with independent fake transports never share state.
 * - Callers MUST include `farmId` (or explicit global scope) in every cache key.
 * - Any write command (`backendTransport.command`), 401 session expiry, or sign-out bumps the global epoch,
 *   immediately invalidating all cached entries and preventing any older in-flight GET from populating the cache.
 * - Rejected promises are never cached.
 */

export const DEFAULT_READ_CACHE_TTL_MS = 30_000

type CacheEntry = {
  value: unknown
  expiresAt: number
  globalEpoch: number
  bucketEpoch: number
}

type InflightEntry = {
  promise: Promise<unknown>
  globalEpoch: number
  bucketEpoch: number
}

type TransportBucket = {
  epoch: number
  entries: Map<string, CacheEntry>
  inflight: Map<string, InflightEntry>
}

let globalEpoch = 0
const buckets = new WeakMap<object, TransportBucket>()

function bucketFor(transport: object): TransportBucket {
  let bucket = buckets.get(transport)
  if (!bucket) {
    bucket = { epoch: 0, entries: new Map(), inflight: new Map() }
    buckets.set(transport, bucket)
  }
  return bucket
}

/** Invalidate all cached reads across every transport (e.g. after a write command, 401, or sign-out). */
export function invalidateReadCache(): void {
  globalEpoch += 1
}

/** Invalidate cached reads for a single transport instance (or only keys matching `keyPrefix`). */
export function invalidateTransportReadCache(transport: object, keyPrefix?: string): void {
  const bucket = buckets.get(transport)
  if (!bucket) return
  if (!keyPrefix) {
    bucket.epoch += 1
    bucket.entries.clear()
    bucket.inflight.clear()
    return
  }
  for (const key of bucket.entries.keys()) {
    if (key.startsWith(keyPrefix)) bucket.entries.delete(key)
  }
  for (const key of bucket.inflight.keys()) {
    if (key.startsWith(keyPrefix)) bucket.inflight.delete(key)
  }
}

/**
 * Read a value through the transport-scoped TTL cache with in-flight deduplication.
 * Callers should pass a stable key including farmId and query parameters.
 */
export function cachedRead<T>(
  transport: object,
  key: string,
  fetcher: () => Promise<T>,
  ttlMs = DEFAULT_READ_CACHE_TTL_MS,
): Promise<T> {
  const bucket = bucketFor(transport)
  const now = Date.now()
  const hit = bucket.entries.get(key)
  if (hit && hit.globalEpoch === globalEpoch && hit.bucketEpoch === bucket.epoch && hit.expiresAt > now) {
    return Promise.resolve(hit.value as T)
  }
  if (hit) bucket.entries.delete(key)

  const pending = bucket.inflight.get(key)
  if (pending && pending.globalEpoch === globalEpoch && pending.bucketEpoch === bucket.epoch) {
    return pending.promise as Promise<T>
  }

  const startGlobalEpoch = globalEpoch
  const startBucketEpoch = bucket.epoch
  const promise = Promise.resolve()
    .then(fetcher)
    .then((value) => {
      if (globalEpoch === startGlobalEpoch && bucket.epoch === startBucketEpoch && ttlMs > 0) {
        bucket.entries.set(key, {
          value,
          expiresAt: Date.now() + ttlMs,
          globalEpoch: startGlobalEpoch,
          bucketEpoch: startBucketEpoch,
        })
      }
      return value
    })
    .finally(() => {
      const current = bucket.inflight.get(key)
      if (current?.promise === promise) bucket.inflight.delete(key)
    })

  bucket.inflight.set(key, { promise, globalEpoch: startGlobalEpoch, bucketEpoch: startBucketEpoch })
  return promise
}
