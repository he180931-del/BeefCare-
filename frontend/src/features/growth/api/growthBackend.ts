import { BackendError } from '../../../shared/api/backendClient'
import { asRecord, asRows, textValue } from '../../../shared/api/parse'
import { type BackendTransport } from '../../../shared/api/backendTransport'
import { fromFarmLocal, toFarmLocal } from '../../../shared/lib/date/farmTime'
import { GROWTH_HERD_GROUPS, GROWTH_LIFE_STAGES } from '../constants/growthOptions'
import { fmtDate } from '../domain/growthFormat'
import { ENTRY_WEIGHING_LOCKED } from '../domain/growthLabels'
import { buildProfile } from '../domain/growthSummary'
import { GrowthLargeChangeError, GrowthValidationError, tapeWeightKg, type GrowthFieldErrors, type GrowthFieldKey, type MeasurementInput } from '../domain/growthRules'
import { validateCorrectionNote, validateMeasurement } from '../validation/growthValidation'
import type {
  CorrectGrowthCommand, GrowthBasis, GrowthCattle, GrowthFilterOptions, GrowthFilters, GrowthFormOptions, GrowthHerdFlag, GrowthHerdPage,
  GrowthHerdRow, GrowthHerdStatus, GrowthMethod, GrowthProfile, GrowthProjection, GrowthRecord, GrowthRecordStatus, GrowthRevision, GrowthWindow,
  HerdGroup, LifeStage, RecordGrowthCommand,
} from '../types'

/**
 * Adapter FE-08 cho chế độ backend.
 * Route: GET /growth, GET /cattle/resolve, GET /cattle/{id}/growth, POST /cattle/{id}/growth, POST .../{recordId}/correction,
 * GET /pens, GET /members. Giờ nghiệp vụ cố định UTC+7.
 */
export const HERD_PAGE_SIZE = 7

const num = (value: unknown): number | undefined => {
  if (typeof value === 'number' && Number.isFinite(value)) return value
  if (typeof value === 'string' && value.trim() !== '' && Number.isFinite(Number(value))) return Number(value)
  return undefined
}
const text = (value: unknown): string | undefined => (typeof value === 'string' && value !== '' ? value : undefined)

/** Instant ISO → 'yyyy-mm-ddTHH:mm' theo giờ trại (mặc định UTC+7). */
export const toFarmTime = (instant: unknown): string => toFarmLocal(textValue(instant))
/** 'yyyy-mm-ddTHH:mm' giờ trại → Instant có offset của trại để backend đọc đúng. */
export const toInstant = (farmTime: string): string => fromFarmLocal(farmTime)
const farmNow = (clock: () => Date) => toFarmTime(clock().toISOString())

// Backend dùng OTHER cho "ước lượng" và cho bản ghi chỉ có BCS.
const toMethod = (method: unknown, weightKg: number | undefined): GrowthMethod | undefined => {
  if (method === 'SCALE' || method === 'TAPE') return method
  return method === 'OTHER' && weightKg !== undefined ? 'ESTIMATE' : undefined
}
const fromMethod = (method?: GrowthMethod) => (method === 'ESTIMATE' ? 'OTHER' : method)
const toBasis = (value: unknown): GrowthBasis | undefined => (value === 'MEASURED' || value === 'ESTIMATED' ? value : undefined)
const toStatus = (value: unknown): GrowthRecordStatus => (value === 'EXCLUDED' || value === 'VOIDED' ? value : 'VALID')

/** Revision của bản ghi cân (GAP-FE08-01): giá trị trước khi sửa / loại trừ, người, thời điểm, lý do (BR-D15). */
export function mapRevision(raw: unknown): GrowthRevision {
  const r = asRecord(raw)
  const b = asRecord(r.before)
  const weightKg = num(b.weightKg)
  return {
    at: toFarmTime(r.changedAt),
    by: textValue(r.changedBy),
    action: textValue(r.action).toUpperCase() === 'EXCLUDE' ? 'EXCLUDE' : 'CORRECT',
    reason: textValue(r.reason),
    before: { measuredAt: toFarmTime(b.measuredAt), method: toMethod(b.method, weightKg), weightKg, bcs: num(b.bcs) },
  }
}

export function mapRecord(raw: unknown, cattleCode: string): GrowthRecord {
  const r = asRecord(raw)
  const weightKg = num(r.weightKg)
  return {
    id: num(r.id) ?? 0,
    cattleCode,
    measuredAt: toFarmTime(r.measuredAt),
    recordedAt: toFarmTime(r.recordedAt),
    measuredBy: num(r.measuredBy) ?? 0,
    measuredByName: textValue(r.measuredByName),
    method: toMethod(r.method, weightKg),
    weightKg,
    basis: toBasis(r.basis),
    heartGirthCm: num(r.heartGirthCm),
    bodyLengthCm: num(r.bodyLengthCm),
    bcs: num(r.bcs),
    note: text(r.note),
    status: toStatus(r.status),
    corrected: r.corrected === true || r.status === 'CORRECTED',
    version: num(r.version) ?? 0,
    revisions: asRows(r.revisions).map((x) => mapRevision(x)),
    source: r.source === 'HERD_ENTRY' ? 'HERD_ENTRY' : 'MANUAL',
  }
}

// GBR-107: finishingStatus của backend → trạng thái dự kiến xuất chuồng trên SCR-30 #4.
const PROJECTION_STATE: Record<string, GrowthProjection['state']> = { PROJECTED: 'PROJECTED', TARGET_REACHED: 'REACHED', INSUFFICIENT_WEIGHTS: 'INSUFFICIENT' }
/** Dự kiến xuất chuồng (GAP-FE08-02): chỉ bò FATTENING khi trại có cân mục tiêu. */
export function mapProjection(raw: unknown): GrowthProjection | undefined {
  const body = asRecord(raw)
  const targetKg = num(body.targetKg)
  const state = PROJECTION_STATE[textValue(body.finishingStatus)]
  if (targetKg === undefined || state === undefined) return undefined
  const projection: GrowthProjection = { state, targetKg, missingKg: num(body.missingKg) ?? targetKg }
  const adg60 = num(body.adg60)
  const days = num(body.finishingDays)
  const projectedDate = text(body.projectedFinishingDate)
  if (adg60 !== undefined) projection.adg60 = adg60
  if (days !== undefined) projection.days = days
  if (projectedDate !== undefined) projection.projectedDate = projectedDate
  return projection
}

export function mapCattle(raw: unknown): GrowthCattle {
  const p = asRecord(raw)
  return {
    code: textValue(p.displayCode),
    name: text(p.name),
    earTag: text(p.earTagNumber),
    breed: textValue(p.breedName),
    sex: p.sex === 'FEMALE' ? 'Cái' : 'Đực',
    penCode: textValue(p.penCode),
    penName: textValue(p.penName),
    herdGroup: (text(p.herdGroup) ?? 'OTHER') as HerdGroup,
    lifeStage: textValue(p.lifeStage) as LifeStage,
    herdEntryDate: textValue(asRecord(p.entry).entryDate),
    // Cân mục tiêu lấy từ /cattle/{id}/growth (targetKg) khi mở hồ sơ tăng trưởng.
    targetWeightKg: undefined,
    status: p.herdStatus === 'ACTIVE' || p.herdStatus === undefined ? 'ACTIVE' : 'EXITED',
    exitPending: p.exitPending === true,
  }
}

const HERD_FLAGS: GrowthHerdFlag[] = ['WEIGHING_OVERDUE', 'LOW_ADG', 'LOW_BCS']
const rowFlags = (flags: unknown): GrowthHerdFlag[] => (Array.isArray(flags) ? HERD_FLAGS.filter((f) => flags.includes(f)) : [])

const rowStatus = (flags: unknown): GrowthHerdStatus => {
  const list = Array.isArray(flags) ? flags : []
  if (list.includes('WEIGHING_OVERDUE')) return 'OVERDUE'
  if (list.includes('LOW_ADG')) return 'LOW_ADG'
  if (list.includes('LOW_BCS')) return 'LOW_BCS'
  return 'NORMAL'
}

export function mapHerdRow(raw: unknown): GrowthHerdRow {
  const r = asRecord(raw)
  return {
    code: textValue(r.code),
    breed: textValue(r.breed),
    sex: r.sex === 'FEMALE' ? 'Cái' : 'Đực',
    penCode: textValue(r.penCode),
    penName: textValue(r.penName),
    latestWeightKg: num(r.weightKg),
    latestBasis: toBasis(r.basis),
    weighedAt: text(r.weighedOn),
    adg: num(r.adg),
    bcs: num(r.bcs),
    status: rowStatus(r.flags),
    flags: rowFlags(r.flags),
  }
}

const FIELD_KEYS: GrowthFieldKey[] = ['measuredAt', 'method', 'weightKg', 'heartGirthCm', 'bodyLengthCm', 'bcs', 'note', 'reason']
const FIELD_MESSAGE: Record<string, string> = {
  measuredAt: 'Thời điểm đo không hợp lệ.',
  method: 'Chọn phương pháp đo.',
  weightKg: 'Cân nặng phải từ 1 đến 1.500 kg, tối đa 1 chữ số thập phân.',
  heartGirthCm: 'Vòng ngực phải từ 50 đến 300 cm.',
  bodyLengthCm: 'Dài thân phải từ 30 đến 250 cm.',
  bcs: 'BCS không đúng thang điểm của trại.',
  note: 'Ghi chú tối đa 500 ký tự.',
  reason: 'Ghi chú tối đa 500 ký tự.',
}

/** Đổi lỗi backend sang lỗi màn hình đang bắt (GrowthLargeChangeError / GrowthValidationError). */
export function mapGrowthError(error: unknown): unknown {
  if (!(error instanceof BackendError)) return error
  if (error.code === 'MSG-FE08-04') {
    const p = error.params
    return new GrowthLargeChangeError(num(p.new) ?? 0, num(p.last) ?? 0, textValue(p.date))
  }
  if (error.code === 'MSG-FE08-02') return new GrowthValidationError({ form: 'Nhập ít nhất cân nặng hoặc BCS.' })
  // D92: "Cân lúc nhập" chỉ sửa / hủy qua phiếu nhập – lỗi điều kiện nên hiện popup (ô form).
  if (error.code === 'MSG-FE08-07') return new GrowthValidationError({ form: ENTRY_WEIGHING_LOCKED })
  // R-08-03: lỗi thời điểm đo của backend hiện dưới ô Thời điểm đo, không hiện câu tiếng Anh ở đầu form.
  // Backend trả mã đầy đủ "MSG-COM-07"; vẫn nhận dạng ngắn "COM-07".
  const code = textValue(error.code).replace(/^MSG-/, '')
  if (code === 'COM-07') return new GrowthValidationError({ measuredAt: 'Thời điểm đo không được ở tương lai.' })
  if (code === 'COM-15') {
    const entryDate = textValue(error.params.date)
    return new GrowthValidationError({ measuredAt: entryDate ? `Thời điểm không được trước ngày nhập đàn (${fmtDate(entryDate)}).` : 'Thời điểm không được trước ngày nhập đàn.' })
  }
  const fields: Partial<Record<GrowthFieldKey, string>> = {}
  const field = textValue(error.params.field)
  if (field === 'tapeDimensions') fields.heartGirthCm = 'Chỉ nhập vòng ngực, dài thân khi đo bằng thước dây.'
  else if ((FIELD_KEYS as string[]).includes(field)) fields[field as GrowthFieldKey] = FIELD_MESSAGE[field]
  for (const fe of error.fieldErrors) {
    const key = fe.field.replace(/^values\./, '')
    if ((FIELD_KEYS as string[]).includes(key)) fields[key as GrowthFieldKey] = FIELD_MESSAGE[key] ?? fe.message
  }
  return Object.keys(fields).length ? new GrowthValidationError(fields) : error
}

const query = (params: Record<string, string | number | undefined>) => {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) if (value !== undefined && value !== '') search.set(key, String(value))
  const s = search.toString()
  return s ? `?${s}` : ''
}

export function createGrowthBackend({ farmId, transport, clock = () => new Date() }: { farmId: string | number | null; transport: BackendTransport; clock?: () => Date }) {
  const path = (suffix: string) => transport.farmPath(farmId, suffix)
  const resolved = new Map<string, { cattleId: number; cattle: GrowthCattle }>()
  const records = new Map<number, GrowthRecord>()

  /** `fresh`: đọc lại trạng thái bò (chờ xuất, chuồng) thay vì dùng kết quả đã lưu trong phiên. */
  async function resolve(code: string, fresh = false) {
    const hit = resolved.get(code)
    if (hit && !fresh) return hit
    const body = asRecord(await transport.get(path(`/cattle/resolve${query({ code })}`)))
    const cattleId = num(body.cattleId)
    if (cattleId === undefined) throw new Error(`Không tìm thấy bò ${code}.`)
    const cattle = mapCattle(body.cattle)
    // /cattle/resolve không trả thông tin nhập đàn (entry = null); ngày nhập đàn lấy từ hồ sơ chi tiết /cattle/{id}
    // để popup chặn được thời điểm đo trước ngày nhập đàn (R-08-03). Ngày nhập đàn không đổi nên dùng lại khi đọc lại.
    if (!cattle.herdEntryDate && hit?.cattleId === cattleId) cattle.herdEntryDate = hit.cattle.herdEntryDate
    if (!cattle.herdEntryDate) cattle.herdEntryDate = textValue(asRecord(asRecord(await transport.get(path(`/cattle/${cattleId}`))).entry).entryDate)
    const value = { cattleId, cattle }
    resolved.set(code, value)
    return value
  }

  async function pens() {
    const response = await transport.get(path('/pens'))
    const rows = Array.isArray(response) ? asRows(response) : asRows(asRecord(response).pens)
    return rows.map((p) => ({ id: num(p.id), code: textValue(p.code), name: textValue(p.name, textValue(p.code)) }))
  }

  async function run<T>(action: () => Promise<T>): Promise<T> {
    try {
      return await action()
    } catch (error) {
      throw mapGrowthError(error)
    }
  }

  const measurement = (cmd: RecordGrowthCommand) => ({
    measuredAt: toInstant(cmd.measuredAt),
    measuredBy: cmd.measuredBy ?? null,
    method: fromMethod(cmd.method) ?? null,
    // Không gửi basis: backend suy ra từ method (GBR-37).
    weightKg: cmd.weightKg ?? null,
    heartGirthCm: cmd.heartGirthCm ?? null,
    bodyLengthCm: cmd.bodyLengthCm ?? null,
    bcs: cmd.bcs ?? null,
    note: cmd.note ?? null,
    acknowledgedLargeChange: cmd.acknowledgedLargeChange === true,
  })

  return {
    async listHerd(filters: GrowthFilters = {}): Promise<GrowthHerdPage> {
      const penId = filters.penCode ? (await pens()).find((p) => p.code === filters.penCode)?.id : undefined
      const page = Math.max(1, filters.page ?? 1)
      const size = filters.size ?? HERD_PAGE_SIZE
      const sort = filters.dir === 'asc' ? 'weighedOn' : filters.dir === 'desc' ? '-weighedOn' : undefined
      const body = asRecord(await transport.get(path(`/growth${query({
        q: filters.q?.trim(), penId, herdGroup: filters.herdGroup, lifeStage: filters.lifeStage, flag: filters.flag,
        windowDays: filters.windowDays ?? 90, page: page - 1, size, sort,
      })}`)))
      const summary = asRecord(body.summary)
      const total = num(body.total) ?? 0
      return {
        rows: asRows(body.items).map(mapHerdRow),
        total,
        page: (num(body.page) ?? page - 1) + 1,
        size: num(body.size) ?? size,
        // GAP-FE08-03: số bò ACTIVE của cả trại, không phụ thuộc bộ lọc.
        activeCount: num(body.activeCount) ?? total,
        windowDays: (num(body.windowDays) ?? filters.windowDays ?? 90) as GrowthWindow,
        tiles: {
          overdue: num(summary.WEIGHING_OVERDUE) ?? 0,
          lowAdg: num(summary.LOW_ADG) ?? 0,
          lowBcs: num(summary.LOW_BCS) ?? 0,
          weighings30: num(summary.WEIGHINGS_30_DAYS) ?? 0,
        },
      }
    },

    async filterOptions(): Promise<GrowthFilterOptions> {
      return {
        pens: (await pens()).map((p) => ({ code: p.code, label: p.name })),
        herdGroups: structuredClone(GROWTH_HERD_GROUPS),
        lifeStages: structuredClone(GROWTH_LIFE_STAGES),
      }
    },

    async getProfile(code: string): Promise<GrowthProfile> {
      // R-08-10: phiếu chết / mất có thể vừa tạo hoặc vừa xử lý, nên mỗi lần mở hồ sơ đọc lại trạng thái bò.
      const { cattleId, cattle } = await resolve(code, true)
      const body = asRecord(await transport.get(path(`/cattle/${cattleId}/growth?windowDays=90`)))
      const list = asRows(body.records).map((r) => mapRecord(r, code))
      list.forEach((r) => records.set(r.id, r))
      const projection = mapProjection(body)
      const profile = buildProfile({ ...cattle, targetWeightKg: projection?.targetKg }, list, farmNow(clock))
      // Số liệu tổng hợp lấy theo backend; phần còn lại (biểu đồ, ADG từng dòng) tính lại từ records.
      return {
        ...profile,
        adg90: num(body.adg),
        latestBcs: num(body.latestBcs),
        nextWeighingDate: text(body.nextWeighing),
        count: profile.count,
        // GAP-FE08-02 / GBR-107: dự kiến xuất chuồng theo backend (tham số trại, ADG 60 ngày).
        projection,
      }
    },

    async formOptions(code: string): Promise<GrowthFormOptions> {
      const [{ cattle }, members] = await Promise.all([resolve(code), transport.get(path('/members'))])
      const list = Array.isArray(members) ? asRows(members) : asRows(asRecord(members).members ?? asRecord(members).items)
      return {
        cattle,
        members: list
          .filter((m) => m.status === undefined || m.status === 'ACTIVE')
          .map((m) => ({ id: num(m.userId) ?? num(m.id) ?? 0, name: textValue(m.fullName, textValue(m.email)) })),
        now: farmNow(clock),
      }
    },

    async record(code: string, command: RecordGrowthCommand): Promise<GrowthRecord> {
      return run(async () => {
        const { cattleId, cattle } = await resolve(code)
        // Kiểm tra trước khi gửi bằng đúng quy tắc của chế độ local (spec FE-08 mục 6): lỗi hiện ngay dưới ô.
        assertValid(validateMeasurement(withTapeWeight(command), { now: farmNow(clock), herdEntryDate: cattle.herdEntryDate }))
        const saved = mapRecord(await transport.command(path(`/cattle/${cattleId}/growth`), measurement(command)), code)
        records.set(saved.id, saved)
        return saved
      })
    },

    async correct(code: string, recordId: number, command: CorrectGrowthCommand): Promise<GrowthRecord> {
      assertValid(validateCorrectionNote(command.reason))
      return run(async () => {
        const { cattleId, cattle } = await resolve(code)
        const before = records.get(recordId)
        if (command.action === 'CORRECT') {
          assertValid(validateMeasurement(withTapeWeight({
            measuredAt: command.values?.measuredAt ?? before?.measuredAt ?? '',
            method: command.values?.method ?? before?.method,
            weightKg: pick(command.values, 'weightKg', before?.weightKg),
            heartGirthCm: pick(command.values, 'heartGirthCm', before?.heartGirthCm),
            bodyLengthCm: pick(command.values, 'bodyLengthCm', before?.bodyLengthCm),
            bcs: pick(command.values, 'bcs', before?.bcs),
            note: before?.note,
          }), { now: farmNow(clock), herdEntryDate: cattle.herdEntryDate }))
        }
        // Correction.values là Measurement đầy đủ (measuredAt bắt buộc): ghép giá trị cũ với phần người dùng sửa.
        const values = command.action === 'CORRECT'
          ? measurement({
            measuredAt: command.values?.measuredAt ?? before?.measuredAt ?? '',
            measuredBy: before?.measuredBy,
            method: command.values?.method ?? before?.method,
            weightKg: pick(command.values, 'weightKg', before?.weightKg),
            heartGirthCm: pick(command.values, 'heartGirthCm', before?.heartGirthCm),
            bodyLengthCm: pick(command.values, 'bodyLengthCm', before?.bodyLengthCm),
            bcs: pick(command.values, 'bcs', before?.bcs),
            note: before?.note,
            acknowledgedLargeChange: true,
          })
          : null
        const saved = mapRecord(await transport.command(path(`/cattle/${cattleId}/growth/${recordId}/correction`), {
          action: command.action, values, reason: command.reason?.trim() || null, expectedVersion: command.expectedVersion,
        }), code)
        records.set(saved.id, saved)
        return saved
      })
    },
  }
}

// Giữ giá trị cũ khi người dùng không đụng tới trường; trường có trong values (kể cả undefined) là ý định xoá.
function pick<K extends 'weightKg' | 'heartGirthCm' | 'bodyLengthCm' | 'bcs'>(values: CorrectGrowthCommand['values'], key: K, fallback: number | undefined) {
  return values && Object.hasOwn(values, key) ? values[key] : fallback
}

function assertValid(errors: GrowthFieldErrors) {
  if (Object.keys(errors).length) throw new GrowthValidationError(errors)
}

/** Thước dây: cân ước tính từ vòng ngực × dài thân khi người dùng chưa nhập cân (GBR-39), như chế độ local. */
function withTapeWeight<T extends MeasurementInput>(v: T): T {
  return v.method === 'TAPE' && v.weightKg === undefined && v.heartGirthCm !== undefined && v.bodyLengthCm !== undefined
    ? { ...v, weightKg: tapeWeightKg(v.heartGirthCm, v.bodyLengthCm) }
    : v
}
