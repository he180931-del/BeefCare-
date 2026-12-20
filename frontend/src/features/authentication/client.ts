import { BackendError, createBackendClient } from '../../shared/api/backendClient'
import { clearSharedReadCache, sharedReadCache } from '../../shared/api/readCache'
import type { AuthClient, RegistrationRequest } from './types'
import { demo } from '../../demo/demoModules'

export function createBackendAuthClient(): AuthClient {
  const api = createBackendClient({ baseUrl: import.meta.env.VITE_BEEFCARE_API_URL || '' })
  return {
    mode: 'backend',
    // Verify the session and load `/api/account/profile` in a single round-trip: SessionProvider reuses the primed
    // snapshot immediately instead of waiting for a second serial request on every cold load or farm switch.
    async isAuthenticated() {
      try {
        const profile = await api.get('/api/account/profile')
        sharedReadCache.prime('/api/account/profile', profile)
        return true
      } catch (error) {
        clearSharedReadCache()
        if (error instanceof BackendError && error.status === 401) return false
        throw error
      }
    },
    async login(username: string, password: string, rememberMe = false) {
      clearSharedReadCache()
      await api.login(username, password, rememberMe)
      clearSharedReadCache()
    },
    async logout() {
      clearSharedReadCache()
      try {
        await api.logout()
      } finally {
        clearSharedReadCache()
      }
    },
    register: (request: RegistrationRequest) => api.request<void>('/api/register', { method: 'POST', body: request }),
    resendVerification: (email) => api.request<{ nextAllowedAt: string }>('/api/account/verification/resend', { method: 'POST', body: { email } }),
    requestPasswordReset: (email) => api.request<void>('/api/account/reset-password/init', { method: 'POST', body: { email } }),
    validatePasswordReset: (token) => api.get<{ valid: boolean; email?: string }>(`/api/account/reset-password/validate?token=${encodeURIComponent(token)}`),
    resetPassword: (token, newPassword, confirmPassword) => api.request<void>('/api/account/reset-password/finish', {
      method: 'POST', body: { key: token, newPassword, confirmPassword },
    }),
    getPublicLanding: () => api.get('/api/public/landing'),
    getPublicPrices: () => api.get('/api/public/prices'),
  }
}

const authMode = (import.meta.env as ImportMetaEnv & { VITE_BEEFCARE_AUTH_MODE?: string }).VITE_BEEFCARE_AUTH_MODE
export const defaultAuthClient: AuthClient = authMode === 'mock'
  ? demo.mockAuth.createMockAuthClient()
  : createBackendAuthClient()
