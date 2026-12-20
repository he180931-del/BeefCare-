import { backendBaseUrl } from '../config/runtime'
import { createBackendClient } from './backendClient'
import { invalidateReadCache } from './readCache'
import { notifySessionExpired } from './sessionExpiry'

export interface BackendTransport {
  get(path: string, options?: { headers?: Record<string, string>; signal?: AbortSignal }): Promise<unknown>
  command(path: string, body: unknown, options?: { method?: string; key?: string; headers?: Record<string, string>; signal?: AbortSignal }): Promise<unknown>
  /** Null (no farm entered in this tab) builds a path the client refuses to send. */
  farmPath(farmId: string | number | null, suffix?: string): string
}

const rawTransport = createBackendClient({
  baseUrl: backendBaseUrl,
  onUnauthorized: notifySessionExpired,
})

/** The one HTTP client every feature API shares (CSRF token, credentials, Idempotency-Key, 401 signal). */
export const backendTransport: BackendTransport = {
  get: (path, options) => rawTransport.get(path, options),
  async command(path, body, options) {
    try {
      return await rawTransport.command(path, body, options)
    } finally {
      invalidateReadCache()
    }
  },
  farmPath: (farmId, suffix) => rawTransport.farmPath(farmId, suffix),
}
