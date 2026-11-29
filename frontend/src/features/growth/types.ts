// Tên trường bám DTO trong openapi (Measurement, Record, Correction); phần suy ra là của màn hình.
export type GrowthMethod = 'SCALE' | 'TAPE' | 'ESTIMATE'
export type GrowthBasis = 'MEASURED' | 'ESTIMATED'
export type GrowthRecordStatus = 'VALID' | 'EXCLUDED' | 'VOIDED'
/** D92: MANUAL – ghi ở tab Tăng trưởng; HERD_ENTRY – "Cân lúc nhập" do phiếu nhập sinh ra, chỉ sửa / hủy qua phiếu nhập. */
export type GrowthRecordSource = 'MANUAL' | 'HERD_ENTRY'
export type HerdGroup = 'CALVES' | 'FATTENING' | 'BREEDING_BULLS' | 'BREEDING_FEMALES' | 'YOUNG_STOCK' | 'OTHER'
export type LifeStage = 'UNWEANED_CALF' | 'WEANED_CALF' | 'YOUNG_STOCK' | 'ADULT'
export type GrowthWindow = 30 | 90 | 180

export interface GrowthCattle {
  code: string
  name?: string
  earTag?: string
  breed: string
  sex: 'Đực' | 'Cái'
  penCode: string
  penName: string
  herdGroup: HerdGroup
  lifeStage: LifeStage
  herdEntryDate: string // yyyy-mm-dd
  birthDate?: string // yyyy-mm-dd
  targetWeightKg?: number
  status: 'ACTIVE' | 'EXITED'
  /** Bò trên phiếu chết / mất PENDING (R-08-10, MSG-COM-17): không ghi mới, vẫn sửa / loại trừ bản ghi cũ. */
  exitPending?: boolean
}

export interface GrowthRevision {
  at: string
  by: string
  action: 'CORRECT' | 'EXCLUDE'
  reason: string
  before: { measuredAt: string; method?: GrowthMethod; weightKg?: number; bcs?: number }
}

export interface GrowthRecord {
  id: number
  cattleCode: string
  measuredAt: string // yyyy-mm-ddTHH:mm (giờ trại)
  recordedAt: string
  measuredBy: number
  measuredByName: string
  method?: GrowthMethod
  weightKg?: number
  basis?: GrowthBasis
  heartGirthCm?: number
  bodyLengthCm?: number
  bcs?: number
  note?: string
  status: GrowthRecordStatus
  corrected: boolean
  version: number
  revisions: GrowthRevision[]
  source?: GrowthRecordSource
}

export interface GrowthMember { id: number; name: string }

export interface RecordGrowthCommand {
  measuredAt: string
  measuredBy?: number
  measuredByName?: string
  method?: GrowthMethod
  weightKg?: number
  heartGirthCm?: number
  bodyLengthCm?: number
  bcs?: number
  note?: string
  acknowledgedLargeChange?: boolean
}

export interface CorrectGrowthCommand {
  action: 'CORRECT' | 'EXCLUDE'
  values?: Partial<Pick<RecordGrowthCommand, 'measuredAt' | 'method' | 'weightKg' | 'heartGirthCm' | 'bodyLengthCm' | 'bcs'>>
  /** Ghi chú, không bắt buộc (D43); gửi lên API ở trường `reason`. */
  reason?: string
  expectedVersion: number
}

export interface GrowthFilters {
  q?: string
  penCode?: string
  herdGroup?: string
  lifeStage?: string
  windowDays?: GrowthWindow
  page?: number
  size?: number
  dir?: 'asc' | 'desc' // sắp xếp theo ngày cân
  flag?: GrowthHerdFlag // D74: chỉ lấy bò có cờ này; trống là tất cả
}

/** Cờ tình trạng của một con bò (một con có thể có nhiều cờ); trùng giá trị tham số `flag` của API (D74). */
export type GrowthHerdFlag = 'WEIGHING_OVERDUE' | 'LOW_ADG' | 'LOW_BCS'

export interface GrowthHerdRow {
  code: string
  name?: string
  breed: string
  sex: string
  penCode: string
  penName: string
  latestWeightKg?: number
  latestBasis?: GrowthBasis
  weighedAt?: string
  adg?: number
  bcs?: number
  flags: GrowthHerdFlag[]
  /** D93: tuổi theo tháng; trống khi không có ngày sinh. */
  ageMonths?: number
  /** D93: cân gần nhất trừ lần cân hợp lệ ngay trước; trống khi mới có một lần cân. */
  changeKg?: number
  /** D93: số lần cân hợp lệ trong kỳ ADG, để giải thích ADG trống. */
  windowWeighings: number
}

export interface GrowthHerdPage {
  rows: GrowthHerdRow[]
  total: number
  page: number
  size: number
  /** D93: số bò theo bộ lọc (chưa lọc tab) – mẫu số của các số đếm. */
  scopeCount: number
  windowDays: GrowthWindow
  /** Chu kỳ cân của trại (tham số, mặc định 30 ngày). */
  weighingIntervalDays: number
  /** D93: ADG / BCS trung bình của các bò trong phạm vi có số liệu. */
  averageAdg?: number
  averageBcs?: number
  /** Ngày nghiệp vụ hiện tại của trại (yyyy-mm-dd), để tính "n ngày trước". */
  today: string
  /** weighedRecently (D93): số bò có lần cân hợp lệ trong chu kỳ cân. */
  tiles: { overdue: number; lowAdg: number; lowBcs: number; weighedRecently: number }
}

export interface GrowthProjection {
  state: 'PROJECTED' | 'REACHED' | 'INSUFFICIENT'
  targetKg: number
  missingKg: number
  adg60?: number
  days?: number
  projectedDate?: string
}

export interface GrowthChartPoint { at: string; kg: number; basis: GrowthBasis }

export interface GrowthProfile {
  cattle: GrowthCattle
  records: GrowthRecord[] // mới nhất trước, gồm bản ghi đã loại trừ
  /** D91: chênh lệch kg của từng lần cân so với lần cân hợp lệ trước (lần đầu không có mục). */
  rowChange: Record<number, { deltaKg: number; previousAt: string }>
  latest?: { kg: number; basis: GrowthBasis; at: string }
  adg90?: number
  latestBcs?: number
  count: number
  correctedCount: number
  nextWeighingDate?: string
  /** Ngày nghiệp vụ hiện tại của trại (yyyy-mm-dd), để biết lần cân tới đã quá hạn chưa. */
  today: string
  projection?: GrowthProjection
  chart: GrowthChartPoint[]
}

export interface GrowthFormOptions {
  cattle: GrowthCattle
  members: GrowthMember[]
  now: string
}

export interface GrowthFilterOptions {
  pens: Array<{ code: string; label: string }>
  herdGroups: Array<{ value: HerdGroup; label: string }>
  lifeStages: Array<{ value: LifeStage; label: string }>
}
