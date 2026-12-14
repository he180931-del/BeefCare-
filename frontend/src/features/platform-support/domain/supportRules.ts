import { businessDateTime, DEFAULT_FARM_TIME_ZONE, parseBusinessTime } from '../../../shared/lib/date/farmTime'
import type { InternalOutcome, InternalStatus, QueueFilters, QueueTab, Ticket, TicketCategory, TicketPriority, TicketRow, TicketStatus, TargetRole, InternalView, Actor } from '../types'

export type SupportErrorCode = 'NOT_FOUND' | 'FORBIDDEN' | 'CONFLICT' | 'VALIDATION' | 'SAVE_FAILED_AFTER_DOMAIN'

export class SupportError extends Error {
  readonly code: SupportErrorCode
  constructor(code: SupportErrorCode, message: string) {
    super(message)
    this.code = code
  }
}

export const STATUS_LABEL: Record<TicketStatus, string> = {
  OPEN: 'Mới mở',
  IN_PROGRESS: 'Đang xử lý',
  WAITING_CUSTOMER: 'Chờ khách phản hồi',
  RESOLVED: 'Đã giải quyết',
  CLOSED: 'Đã đóng',
}
export const PRIORITY_LABEL: Record<TicketPriority, string> = { LOW: 'Thấp', NORMAL: 'Thường', HIGH: 'Cao' }
export const CATEGORY_LABEL: Record<TicketCategory, string> = {
  ACCOUNT_ACCESS: 'Truy cập tài khoản',
  PAYMENT: 'Thanh toán',
  FARM_SERVICE: 'Dịch vụ trại',
  SYSTEM_USAGE: 'Sử dụng hệ thống',
  OTHER: 'Khác',
}

/** D58: category controls which specialist roles CS may target for an IR. */
export function internalRequestRoles(category: TicketCategory): TargetRole[] {
  switch (category) {
    case 'ACCOUNT_ACCESS': return ['SA']
    case 'PAYMENT':
    case 'FARM_SERVICE': return ['PM']
    case 'SYSTEM_USAGE':
    case 'OTHER': return ['PM', 'SA']
  }
}

export const defaultInternalRequestRole = (category: TicketCategory): TargetRole => internalRequestRoles(category)[0]
export const IR_STATUS_LABEL: Record<InternalStatus, string> = { OPEN: 'Mới mở', WAITING_CS: 'Chờ CS bổ sung', DONE: 'Hoàn thành', CANCELLED: 'Đã hủy' }
export const INTERNAL_CANCEL_ON_TICKET_CLOSE_REASON = 'Hiện không có chăm sóc khách hàng hỗ trợ yêu cầu này.'
export const OUTCOME_LABEL: Record<InternalOutcome, string> = {
  CONFIRMED: 'Đã xác nhận', NOT_CONFIRMED: 'Không xác nhận', NEED_MORE_INFO: 'Cần bổ sung thông tin', OUT_OF_SCOPE: 'Ngoài phạm vi',
}
export const ROLE_LABEL: Record<TargetRole, string> = { PM: 'Quản lý nền tảng', SA: 'Quản trị hệ thống' }
export const PLATFORM_ROLE_LABEL: Record<'CS' | TargetRole, string> = { CS: 'Nhân viên hỗ trợ', PM: 'Quản lý nền tảng', SA: 'Quản trị hệ thống' }

const PRIORITY_RANK: Record<TicketPriority, number> = { HIGH: 0, NORMAL: 1, LOW: 2 }

/** Formats backend instants in the business timezone; timezone-less demo values are already local. */
export function formatStamp(iso: string, withYear = false): string {
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/.exec(iso)
  if (!m) return iso
  if (!/(?:Z|[+-]\d{2}:?\d{2})$/i.test(iso)) return `${m[3]}/${m[2]}${withYear ? `/${m[1]}` : ''} ${m[4]}:${m[5]}`
  const parts = Object.fromEntries(new Intl.DateTimeFormat('en-CA', {
    timeZone: DEFAULT_FARM_TIME_ZONE, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
  }).formatToParts(new Date(parseBusinessTime(iso))).map(({ type, value }) => [type, value]))
  return `${parts.day}/${parts.month}${withYear ? `/${parts.year}` : ''} ${parts.hour}:${parts.minute}`
}

export function nowIso(): string {
  return businessDateTime().slice(0, 16) + ':00'
}

export const initials = (name: string) => {
  const words = name.trim().split(/\s+/).filter(Boolean)
  if (!words.length) return ''
  const first = words[0].charAt(0)
  return (words.length > 1 ? first + words[words.length - 1].charAt(0) : first).toLocaleUpperCase('vi')
}

export const isClosed = (t: Pick<Ticket, 'status'>) => t.status === 'CLOSED'
export const openIrOf = (t: Pick<Ticket, 'internalRequests'>, role?: TargetRole): InternalView | undefined =>
  t.internalRequests.find((r) => (r.status === 'OPEN' || r.status === 'WAITING_CS') && (!role || r.targetRole === role))
/** Backend trả resolution mới nhất trước; luôn chọn theo version để không phụ thuộc thứ tự API. */
export const latestResolution = (t: Pick<Ticket, 'resolutions'>) => t.resolutions.reduce((latest, current) => !latest || current.version > latest.version ? current : latest, undefined as Ticket['resolutions'][number] | undefined)

export function isAssignedTo(t: Pick<Ticket, 'assignedCsId' | 'assignedAvailable'>, actor: Pick<Actor, 'id'>) {
  return t.assignedCsId === actor.id && t.assignedAvailable
}
/** Chỉ nhận được ticket chưa có CS, hoặc CS phụ trách không còn khả dụng (GBR-77). */
export const isClaimable = (t: Pick<Ticket, 'status' | 'assignedCsId' | 'assignedAvailable'>) =>
  t.status !== 'CLOSED' && (t.assignedCsId === null || !t.assignedAvailable)

export function required(value: string | undefined, label: string, max?: number): string {
  const v = (value ?? '').trim()
  if (!v) throw new SupportError('VALIDATION', `${label} là bắt buộc.`)
  if (max && v.length > max) throw new SupportError('VALIDATION', `${label} tối đa ${max} ký tự.`)
  return v
}

export function closeConditions(t: Ticket) {
  const res = latestResolution(t)
  const openIr = openIrOf(t)
  return {
    resolved: { ok: t.status === 'RESOLVED' && !!res, version: res?.version, at: res?.resolvedAt },
    noOpenIr: { ok: !openIr, code: openIr?.code },
    acknowledged: { ok: !!res?.acknowledged, version: res?.version, at: res?.acknowledgedAt, comment: res?.acknowledgmentComment },
    get all() { return this.resolved.ok && this.noOpenIr.ok && this.acknowledged.ok },
  }
}

export function toRow(t: Ticket): TicketRow {
  return {
    id: t.id, version: t.version, code: t.code, subject: t.subject, category: t.category, priority: t.priority, status: t.status,
    farmName: t.farmName, requester: t.requester, assignedCsId: t.assignedCsId, assignedCs: t.assignedCs,
    assignedAvailable: t.assignedAvailable, createdAt: t.createdAt, updatedAt: t.updatedAt,
  }
}

const matchesTab = (t: Ticket, tab: QueueTab, actorId: number) => {
  switch (tab) {
    case 'unassigned': return t.assignedCsId === null
    case 'mine': return t.assignedCsId === actorId
    case 'waiting': return t.status === 'WAITING_CUSTOMER'
    case 'resolved': return t.status === 'RESOLVED'
    default: return true
  }
}

/** Hàng đợi không chứa ticket đã đóng; ticket chưa có người xử lý luôn đứng trước. */
export function filterQueue(all: Ticket[], f: QueueFilters, actorId: number): Ticket[] {
  const q = (f.q ?? '').trim().toLowerCase()
  return all
    .filter((t) => t.status !== 'CLOSED')
    .filter((t) => matchesTab(t, f.tab ?? 'all', actorId))
    .filter((t) => !q || `${t.code} ${t.subject} ${t.requester}`.toLowerCase().includes(q))
    .filter((t) => !f.farm || f.farm === 'all' || t.farmName === f.farm)
    .filter((t) => !f.category || f.category === 'all' || t.category === f.category)
    .filter((t) => !f.priority || f.priority === 'all' || t.priority === f.priority)
    .filter((t) => {
      const a = f.assignment ?? 'all'
      if (a === 'all') return true
      if (a === 'unassigned') return t.assignedCsId === null
      if (a === 'unavailable') return t.assignedCsId !== null && !t.assignedAvailable
      return String(t.assignedCsId) === a
    })
    .sort((a, b) => {
      const aNeedsHandling = a.assignedCsId === null || !a.assignedAvailable ? 0 : 1
      const bNeedsHandling = b.assignedCsId === null || !b.assignedAvailable ? 0 : 1
      return aNeedsHandling - bNeedsHandling || PRIORITY_RANK[a.priority] - PRIORITY_RANK[b.priority] || b.createdAt.localeCompare(a.createdAt)
    })
}

export function queueCounts(all: Ticket[], actorId: number) {
  const open = all.filter((t) => t.status !== 'CLOSED')
  const count = (tab: QueueTab) => open.filter((t) => matchesTab(t, tab, actorId)).length
  return {
    all: count('all'), unassigned: count('unassigned'), mine: count('mine'), waiting: count('waiting'), resolved: count('resolved'),
    unassignedHigh: open.filter((t) => t.assignedCsId === null && t.priority === 'HIGH').length,
  }
}
