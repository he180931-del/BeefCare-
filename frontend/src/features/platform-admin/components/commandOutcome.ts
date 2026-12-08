import { BackendError } from '../../../shared/api/backendClient'
import { MSG, PlatformAdminError, noChangeMessage } from '../domain/platformRules'
import { errorMessage } from './common'

/**
 * Kết quả lỗi của lệnh SCR-16 (A12 tạm ngưng / khôi phục; D32):
 * - `refused`: lỗi nghiệp vụ, đóng hộp thoại, hiện lý do trên khung chi tiết và tải lại, không tự thử lại bằng version mới;
 * - `field`: lỗi dữ liệu của một trường trong hộp thoại;
 * - `retry`: lỗi lưu / mạng, giữ hộp thoại và cùng Idempotency-Key (GBR-88).
 */
export type CommandOutcome = { kind: 'refused' | 'field' | 'retry'; message: string; field?: string }

const REFUSED_CODES = new Set([
  'MSG-FE03-17', 'MSG-FE03-20', 'MSG-COM-05', 'MSG-COM-08', 'MSG-COM-01', 'MSG-FE01-03',
])
const REFUSED_LOCAL = new Set(['LAST_SA', 'NO_CHANGE', 'STALE', 'NOT_FOUND', 'FORBIDDEN'])
const FIELD_MESSAGES: Record<string, Record<string, string>> = {
  'MSG-COM-06': { reason: MSG.reasonRequired },
  'MSG-COM-10': { reason: MSG.reasonRule },
}

export function commandOutcome(error: unknown, email: string): CommandOutcome {
  if (error instanceof PlatformAdminError) {
    if (error.code === 'VALIDATION') return { kind: 'field', message: error.message }
    return { kind: REFUSED_LOCAL.has(error.code) ? 'refused' : 'retry', message: error.message }
  }
  if (error instanceof BackendError) {
    const code = error.code?.toUpperCase() ?? ''
    const field = typeof error.params.field === 'string' ? error.params.field : ''
    const fieldMessage = FIELD_MESSAGES[code]?.[field]
    if (fieldMessage) return { kind: 'field', message: fieldMessage, field }
    if (REFUSED_CODES.has(code) || error.status === 404) {
      const target = typeof error.params.target === 'string' ? error.params.target : email
      const known: Record<string, string> = {
        'MSG-FE03-17': MSG.lastSa,
        'MSG-FE03-20': noChangeMessage(target, String(error.params.value ?? 'status')),
        'MSG-COM-05': MSG.stale,
        'MSG-COM-08': MSG.gone,
        'MSG-COM-01': MSG.forbidden,
      }
      return { kind: 'refused', message: known[code] ?? (error.status === 404 ? MSG.gone : errorMessage(error)) }
    }
  }
  return { kind: 'retry', message: errorMessage(error) }
}
