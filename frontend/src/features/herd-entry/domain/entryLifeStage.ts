/**
 * Giai đoạn sống của dòng nhập (GBR-25). Bốn giai đoạn là enum LifeStage của backend; mốc tuổi chuyển giai đoạn
 * lấy từ Danh mục & Tham số → "Giai đoạn sống" (phiên bản tham số hiệu lực tại ngày nhập), không đặt cứng ở đây.
 */
export type EntryLifeStage = 'UNWEANED_CALF' | 'WEANED_CALF' | 'YOUNG_STOCK' | 'ADULT'

/** Tuổi (tháng) bắt đầu giai đoạn bê cai sữa, bò tơ, trưởng thành — WEANING / YOUNG_STOCK / ADULT_AGE_MONTHS. */
export interface LifeStageAges {
  weaningAgeMonths: number
  youngStockAgeMonths: number
  adultAgeMonths: number
}

/** Nhãn trùng hồ sơ bò (cattle LIFE_STAGE_OPTIONS) để cùng một con không đổi tên giai đoạn giữa hai màn. */
export const ENTRY_LIFE_STAGES: ReadonlyArray<{ value: EntryLifeStage; label: string }> = [
  { value: 'UNWEANED_CALF', label: 'Bê chưa cai sữa' },
  { value: 'WEANED_CALF', label: 'Bê cai sữa' },
  { value: 'YOUNG_STOCK', label: 'Bò tơ' },
  { value: 'ADULT', label: 'Bò trưởng thành' },
]

const CODES = new Set<string>(ENTRY_LIFE_STAGES.map((stage) => stage.value))
/** Nhãn cũ của bản mô phỏng / nháp trước khi giai đoạn theo tham số trại. */
const LEGACY_LABELS: Record<string, EntryLifeStage> = {
  'bê theo mẹ': 'UNWEANED_CALF', 'bê chưa cai sữa': 'UNWEANED_CALF', 'bê sơ sinh': 'UNWEANED_CALF',
  'bê cai sữa': 'WEANED_CALF',
  'bò tơ': 'YOUNG_STOCK', 'bò tơ / hậu bị': 'YOUNG_STOCK',
  'bò trưởng thành': 'ADULT', 'trưởng thành': 'ADULT', 'vỗ béo': 'ADULT', 'bò cái': 'ADULT', 'đực giống': 'ADULT',
}

/** Mã giai đoạn từ mã backend hoặc nhãn; '' khi chưa xác định. */
export const entryLifeStageCode = (value: unknown): EntryLifeStage | '' => {
  const raw = String(value ?? '').trim()
  if (CODES.has(raw)) return raw as EntryLifeStage
  return LEGACY_LABELS[raw.toLocaleLowerCase('vi-VN')] ?? ''
}

export const entryLifeStageLabel = (value: unknown): string => {
  const code = entryLifeStageCode(value)
  return ENTRY_LIFE_STAGES.find((stage) => stage.value === code)?.label ?? (String(value ?? '').trim() || 'Chưa xác định')
}

/** Cùng ranh giới với LifeStageAgeService.LifeStageAges.propose (backend). Tuổi âm (sinh sau ngày nhập) không đề xuất. */
export const proposeEntryLifeStage = (ageMonths: number, ages: LifeStageAges): EntryLifeStage | '' => {
  if (!Number.isFinite(ageMonths) || ageMonths < 0) return ''
  if (ageMonths < ages.weaningAgeMonths) return 'UNWEANED_CALF'
  if (ageMonths < ages.youngStockAgeMonths) return 'WEANED_CALF'
  return ageMonths < ages.adultAgeMonths ? 'YOUNG_STOCK' : 'ADULT'
}

/** Khoảng tuổi của từng giai đoạn theo tham số, ví dụ "6–11 tháng". */
export const entryLifeStageRange = (stage: EntryLifeStage, ages: LifeStageAges): string => {
  switch (stage) {
    case 'UNWEANED_CALF': return `dưới ${ages.weaningAgeMonths} tháng`
    case 'WEANED_CALF': return `${ages.weaningAgeMonths}–${ages.youngStockAgeMonths - 1} tháng`
    case 'YOUNG_STOCK': return `${ages.youngStockAgeMonths}–${ages.adultAgeMonths - 1} tháng`
    default: return `từ ${ages.adultAgeMonths} tháng`
  }
}
