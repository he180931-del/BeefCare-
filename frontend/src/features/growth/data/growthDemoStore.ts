import type { CorrectGrowthCommand, GrowthCattle, GrowthFilters, GrowthFormOptions, GrowthRecord, RecordGrowthCommand } from '../types'
import { GrowthLargeChangeError, GrowthValidationError, largeChangeAgainst, validWeights } from '../domain/growthRules'
import { validateCorrectionNote, validateMeasurement } from '../validation/growthValidation'
import { buildHerdPage, buildProfile } from '../domain/growthSummary'
import { GROWTH_DEMO, GROWTH_FILTER_OPTIONS, GROWTH_MEMBERS, GROWTH_NOW } from './growthMock'

const unknownCattle = (code: string): GrowthCattle => ({
  code,
  breed: '',
  sex: 'Cái',
  penCode: '',
  penName: '',
  herdGroup: 'OTHER',
  lifeStage: 'ADULT',
  herdEntryDate: '2020-01-01',
  status: 'ACTIVE',
})

export function createGrowthDemoStore(seed = GROWTH_DEMO, now: () => string = () => GROWTH_NOW) {
  let cattle = structuredClone(seed.cattle)
  let records = structuredClone(seed.records)
  let nextId = seed.nextId

  const cattleOf = (code: string) => cattle.find((c) => c.code === code) ?? unknownCattle(code)
  const recordsOf = (code: string) => records.filter((r) => r.cattleCode === code)
  const assertActive = (c: GrowthCattle) => {
    if (c.status !== 'ACTIVE') throw new Error(`${c.code} đã rời đàn. Bản ghi chỉ để xem.`)
  }

  return {
    async listHerd(filters: GrowthFilters) {
      return structuredClone(buildHerdPage(cattle, records, filters, now()))
    },
    async filterOptions() {
      return structuredClone(GROWTH_FILTER_OPTIONS)
    },
    async getProfile(code: string) {
      return structuredClone(buildProfile(cattleOf(code), recordsOf(code), now()))
    },
    async formOptions(code: string): Promise<GrowthFormOptions> {
      return structuredClone({ cattle: cattleOf(code), members: GROWTH_MEMBERS, now: now() })
    },
    async record(code: string, command: RecordGrowthCommand) {
      const c = cattleOf(code)
      assertActive(c)
      const values = command
      const errors = validateMeasurement(values, { now: now(), herdEntryDate: c.herdEntryDate })
      if (Object.keys(errors).length) throw new GrowthValidationError(errors)
      if (values.weightKg !== undefined && !command.acknowledgedLargeChange) {
        const last = largeChangeAgainst(validWeights(recordsOf(code)), values.measuredAt, values.weightKg)
        if (last) throw new GrowthLargeChangeError(values.weightKg, last.kg, last.at)
      }
      const by = GROWTH_MEMBERS.find((m) => m.id === command.measuredBy)
      const row: GrowthRecord = {
        id: nextId++,
        cattleCode: code,
        measuredAt: values.measuredAt,
        recordedAt: now(),
        measuredBy: command.measuredBy ?? 0,
        measuredByName: command.measuredByName ?? by?.name ?? 'Quản lý trại',
        // D94: lần cân ghi mới luôn là cân điện tử (số thực tế).
        method: values.weightKg !== undefined ? 'SCALE' : undefined,
        weightKg: values.weightKg,
        basis: values.weightKg !== undefined ? 'MEASURED' : undefined,
        bcs: values.bcs,
        note: values.note?.trim() || undefined,
        status: 'VALID',
        corrected: false,
        version: 1,
        revisions: [],
      }
      records.push(row)
      return structuredClone(row)
    },
    async correct(code: string, recordId: number, command: CorrectGrowthCommand) {
      const c = cattleOf(code)
      assertActive(c)
      const row = records.find((r) => r.id === recordId && r.cattleCode === code)
      if (!row) throw new Error('Không tìm thấy bản ghi cân.')
      if (row.version !== command.expectedVersion || row.status !== 'VALID') throw new Error('Bản ghi đã thay đổi. Vui lòng tải lại và kiểm tra trước khi thử lại.')
      const reasonErrors = validateCorrectionNote(command.reason)
      if (Object.keys(reasonErrors).length) throw new GrowthValidationError(reasonErrors)

      const before = { measuredAt: row.measuredAt, method: row.method, weightKg: row.weightKg, bcs: row.bcs }
      let next = { ...row }
      if (command.action === 'CORRECT') {
        const merged = {
          measuredAt: command.values?.measuredAt ?? row.measuredAt,
          weightKg: command.values && 'weightKg' in command.values ? command.values.weightKg : row.weightKg,
          bcs: command.values && 'bcs' in command.values ? command.values.bcs : row.bcs,
          note: row.note,
        }
        const errors = validateMeasurement(merged, { now: now(), herdEntryDate: c.herdEntryDate })
        if (Object.keys(errors).length) throw new GrowthValidationError(errors)
        // Như backend (D94): giữ phương pháp của bản ghi cũ khi không đổi số cân; đổi số cân thì thành cân điện tử.
        const keepsLegacy = merged.weightKg !== undefined && merged.weightKg === row.weightKg && row.method !== 'SCALE'
        const weighing = keepsLegacy
          ? {}
          : { method: merged.weightKg !== undefined ? 'SCALE' as const : undefined, basis: merged.weightKg !== undefined ? 'MEASURED' as const : undefined, heartGirthCm: undefined, bodyLengthCm: undefined }
        next = { ...next, ...merged, ...weighing, corrected: true }
      } else {
        next.status = 'EXCLUDED'
      }
      next.version = row.version + 1
      next.revisions = [...row.revisions, { at: now(), by: 'Quản lý trại', action: command.action, reason: command.reason?.trim() ?? '', before }]
      records = records.map((r) => (r.id === row.id ? next : r))
      return structuredClone(next)
    },
    async reset() {
      cattle = structuredClone(seed.cattle)
      records = structuredClone(seed.records)
      nextId = seed.nextId
    },
  }
}
export type GrowthDemoStore = ReturnType<typeof createGrowthDemoStore>
export const growthDemoStore = createGrowthDemoStore()
