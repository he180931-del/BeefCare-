import type { GrowthBasis, GrowthMethod, GrowthProjection, GrowthRecord } from '../types'
import { addDays, dayFloat, fmtDate, fmtDayMonth, fmtKg } from './growthFormat'

export const BCS_SCALE = [1, 1.5, 2, 2.5, 3, 3.5, 4, 4.5, 5]
export const WEIGHT_MIN = 1
export const WEIGHT_MAX = 1500
export const GIRTH_RANGE = [50, 300] as const
export const LENGTH_RANGE = [30, 250] as const
export const WEIGHING_INTERVAL_DAYS = 30
export const LARGE_CHANGE_RATIO = 0.2
export const MIN_ADG_GAP_DAYS = 14
export const NOTE_MAX = 500

export const round = (n: number, digits: number) => Math.round(n * 10 ** digits) / 10 ** digits

/** GBR-39: cân nặng ước tính = 88,4 × vòng ngực (m)² × dài thân chéo (m). */
export const tapeWeightKg = (girthCm: number, lengthCm: number) => round(88.4 * (girthCm / 100) ** 2 * (lengthCm / 100), 1)

/** GBR-38: cân điện tử là số đo thực tế, mọi phương pháp khác là ước tính. */
export const basisOf = (method?: GrowthMethod): GrowthBasis | undefined => (method ? (method === 'SCALE' ? 'MEASURED' : 'ESTIMATED') : undefined)

export interface MeasurementInput {
  measuredAt: string
  method?: GrowthMethod
  weightKg?: number
  heartGirthCm?: number
  bodyLengthCm?: number
  bcs?: number
  note?: string
}

export type GrowthFieldKey = 'form' | 'measuredAt' | 'method' | 'weightKg' | 'heartGirthCm' | 'bodyLengthCm' | 'bcs' | 'note' | 'reason'
export type GrowthFieldErrors = Partial<Record<GrowthFieldKey, string>>

export class GrowthValidationError extends Error {
  fields: GrowthFieldErrors
  constructor(fields: GrowthFieldErrors) {
    super(Object.values(fields)[0] ?? 'Dữ liệu không hợp lệ.')
    this.name = 'GrowthValidationError'
    this.fields = fields
  }
}

export class GrowthLargeChangeError extends Error {
  constructor(public newKg: number, public lastKg: number, public lastAt: string) {
    super(`Cân nặng mới (${newKg} kg) chênh hơn 20% so với lần cân trước (${lastKg} kg ngày ${fmtDate(lastAt)}). Vẫn lưu?`)
    this.name = 'GrowthLargeChangeError'
  }
}

export interface WeightPoint { at: string; kg: number; basis: GrowthBasis; id: number }

/** Các lần cân hợp lệ, cũ trước mới sau. Bản ghi loại trừ hoặc hủy không dùng trong tính toán (GBR-39, GBR-40). */
export function validWeights(records: GrowthRecord[]): WeightPoint[] {
  return records
    .filter((r) => r.status === 'VALID' && r.weightKg !== undefined)
    .map((r) => ({ at: r.measuredAt, kg: r.weightKg as number, basis: r.basis ?? 'ESTIMATED', id: r.id }))
    .sort((a, b) => (a.at < b.at ? -1 : a.at > b.at ? 1 : 0))
}

/** Số ngày giữa hai mốc, chỉ theo ngày cân (bỏ giờ) như backend (GBR-39, D91). */
const daysBetween = (fromIso: string, toIso: string) => Math.round(dayFloat(toIso.slice(0, 10)) - dayFloat(fromIso.slice(0, 10)))

/**
 * GBR-39: ADG của một kỳ = (cân cuối − cân đầu trong kỳ) ÷ số ngày giữa hai ngày cân; chỉ hiện khi hai lần cách nhau
 * từ 14 ngày. Kỳ và số ngày tính theo ngày (không theo giờ) để cùng số với backend (D91).
 */
export function adgForWindow(weights: WeightPoint[], windowDays: number, now: string): number | undefined {
  const today = now.slice(0, 10)
  const from = addDays(today, -windowDays)
  const inWindow = weights.filter((w) => w.at.slice(0, 10) >= from && w.at.slice(0, 10) <= today)
  if (inWindow.length < 2) return undefined
  const first = inWindow[0]
  const last = inWindow[inWindow.length - 1]
  const days = daysBetween(first.at, last.at)
  if (days < MIN_ADG_GAP_DAYS) return undefined
  return (last.kg - first.kg) / days
}

/** Căn cứ thật của một ADG kỳ: lần cân đầu / cuối trong kỳ (ngày, kg), số ngày giữa chúng và số lần cân. */
export interface AdgBasis { from: string; to: string; fromKg: number; toKg: number; days: number; count: number }

/**
 * Các lần cân hợp lệ mà ADG kỳ `windowDays` thực sự dùng (theo ngày cân, như backend), để hiển thị
 * "tính trên X ngày" thay cho tên kỳ cố định. Trả về undefined khi trong kỳ chưa có lần cân nào.
 */
export function adgBasis(weights: WeightPoint[], windowDays: number, today: string): AdgBasis | undefined {
  const from = addDays(today, -windowDays)
  const inWindow = weights.filter((w) => w.at.slice(0, 10) >= from && w.at.slice(0, 10) <= today)
  if (inWindow.length === 0) return undefined
  const first = inWindow[0]
  const last = inWindow[inWindow.length - 1]
  return {
    from: first.at.slice(0, 10), to: last.at.slice(0, 10), fromKg: first.kg, toKg: last.kg,
    days: daysBetween(first.at, last.at), count: inWindow.length,
  }
}

/**
 * Dòng giải thích dưới số ADG (D91): ghi đúng hai lần cân mà công thức dùng (đầu và cuối kỳ) cùng phần tăng / giảm,
 * để người xem tự kiểm được phép chia; hoặc vì sao chưa có ADG.
 */
export function adgBasisText(adg: number | undefined, basis: AdgBasis | undefined, windowDays: number): string {
  if (adg !== undefined && basis && basis.count >= 2) {
    const change = round(basis.toKg - basis.fromKg, 1)
    const trend = change === 0 ? 'Không đổi' : `${change > 0 ? 'Tăng' : 'Giảm'} ${fmtKg(Math.abs(change))} kg`
    // Hai dòng cố định (ngắt dòng bằng ký tự xuống dòng): hai lần cân, rồi phần tăng / giảm – tránh chữ tự ngắt giữa cụm
    // trong thẻ hẹp. Nơi hiển thị dùng `whitespace-pre-line`.
    return `${fmtKg(basis.fromKg)} kg (${fmtDayMonth(basis.from)}) → ${fmtKg(basis.toKg)} kg (${fmtDayMonth(basis.to)})\n${trend} trong ${basis.days} ngày`
  }
  if (basis && basis.count >= 2 && basis.days < MIN_ADG_GAP_DAYS) {
    return `${basis.count} lần cân chỉ cách ${basis.days} ngày · cần từ ${MIN_ADG_GAP_DAYS} ngày`
  }
  return `Cần ≥ 2 lần cân cách nhau từ ${MIN_ADG_GAP_DAYS} ngày trong ${windowDays} ngày gần nhất`
}

/** Chênh lệch của một lần cân so với lần cân hợp lệ ngay trước nó (cột "Thay đổi" của lịch sử đo, D91). */
export interface WeightChange { deltaKg: number; previousAt: string }

/**
 * D91: lịch sử đo ghi chênh lệch kg so với lần cân hợp lệ trước (kể cả cùng ngày) thay cho ADG từng dòng — ADG chỉ
 * có ý nghĩa trên một kỳ ≥ 14 ngày nên chỉ còn ở ô tổng. Lần cân đầu tiên không có mục.
 */
export function rowChangeMap(weights: WeightPoint[]): Record<number, WeightChange> {
  const out: Record<number, WeightChange> = {}
  weights.forEach((w, i) => {
    if (i === 0) return
    const prev = weights[i - 1]
    out[w.id] = { deltaKg: round(w.kg - prev.kg, 1), previousAt: prev.at }
  })
  return out
}

/** D91: biểu đồ vẽ một điểm mỗi ngày — lần cân cuối cùng trong ngày, cùng mốc mà ADG dùng làm cân cuối kỳ. */
export function lastWeighingPerDay(weights: WeightPoint[]): WeightPoint[] {
  return weights.filter((w, i) => i === weights.length - 1 || weights[i + 1].at.slice(0, 10) !== w.at.slice(0, 10))
}

/** MSG-FE08-04: lệch hơn 20% so với lần cân hợp lệ gần nhất trong 30 ngày trước đó. */
export function largeChangeAgainst(weights: WeightPoint[], measuredAt: string, newKg: number): WeightPoint | undefined {
  const before = weights.filter((w) => w.at <= measuredAt)
  const last = before[before.length - 1]
  if (!last || dayFloat(measuredAt) - dayFloat(last.at) > 30) return undefined
  return Math.abs(newKg - last.kg) / last.kg > LARGE_CHANGE_RATIO ? last : undefined
}

/** GBR-107: dự kiến ngày đạt cân xuất = ngày cân gần nhất + (mục tiêu − cân) ÷ ADG 60 ngày. */
export function finishingProjection(weights: WeightPoint[], targetKg: number | undefined, now: string): GrowthProjection | undefined {
  if (!targetKg) return undefined
  const latest = weights[weights.length - 1]
  if (!latest) return { state: 'INSUFFICIENT', targetKg, missingKg: targetKg }
  const missingKg = Math.max(0, targetKg - latest.kg)
  if (missingKg === 0) return { state: 'REACHED', targetKg, missingKg }
  const adg60 = adgForWindow(weights, 60, now)
  if (adg60 === undefined || adg60 <= 0) return { state: 'INSUFFICIENT', targetKg, missingKg, adg60 }
  const days = Math.ceil(missingKg / adg60)
  return { state: 'PROJECTED', targetKg, missingKg, adg60, days, projectedDate: addDays(latest.at, days) }
}

export interface FinishingProgress {
  percent: number
  currentKg: number
  currentAt: string
  currentBasis: GrowthBasis
  targetKg: number
  gainedKg: number
  since: string
}

/**
 * Tiến độ vỗ béo (D91): cân hiện tại ÷ cân mục tiêu, tối đa 100% – khớp với số "cân hiện tại / mục tiêu" hiện ngay
 * dưới vòng. Trước đây tính theo chặng từ lần cân đầu nên bò sụt cân luôn về 0% dù vẫn có cân.
 * Cân hiện tại là lần cân hợp lệ gần nhất — cùng mốc mà dự kiến xuất bán (GBR-107) dùng; phần tăng / giảm tính
 * từ lần cân hợp lệ đầu tiên.
 */
export function finishingProgress(records: GrowthRecord[], targetKg: number): FinishingProgress | undefined {
  const weights = validWeights(records)
  const first = weights[0]
  const last = weights[weights.length - 1]
  if (!first || !last) return undefined
  const percent = last.kg >= targetKg ? 100 : Math.round((last.kg / targetKg) * 100)
  return { percent, currentKg: last.kg, currentAt: last.at, currentBasis: last.basis, targetKg, gainedKg: round(last.kg - first.kg, 1), since: first.at }
}

/** ADG đã tính được nhưng không dương: bò đứng cân hoặc sụt cân trong kỳ. */
export const isNotGaining = (adg: number | undefined) => adg !== undefined && adg <= 0

/**
 * Câu giải thích khi chưa có ngày dự kiến xuất bán (GBR-107). Backend trả cùng trạng thái INSUFFICIENT_WEIGHTS cho
 * cả hai trường hợp, nên phân biệt bằng ADG 60 ngày: đã có ADG mà ≤ 0 là cân không tăng, không phải thiếu lần cân (D91).
 */
export function projectionMessage(projection: GrowthProjection): string {
  if (projection.state === 'REACHED') return 'Đã đạt cân xuất bán mục tiêu.'
  if (isNotGaining(projection.adg60)) return 'Cân không tăng trong 60 ngày gần nhất nên chưa dự kiến được.'
  return 'Chưa đủ số lần cân hợp lệ để dự kiến.'
}

/**
 * Cân ước tính vào ngày cân tới nếu giữ ADG 60 ngày (Figma Tab 17 "Cân tới"): cân gần nhất + ADG × số ngày.
 * Không ước tính khi ADG ≤ 0 – ngoại suy sụt cân cho ra số vô nghĩa, có thể âm (D91).
 */
export function weightAtNextWeighing(currentKg: number, currentAt: string, nextWeighingDate: string | undefined, adg60: number | undefined): number | undefined {
  if (adg60 === undefined || adg60 <= 0 || !nextWeighingDate) return undefined
  const days = Math.max(0, Math.round(dayFloat(nextWeighingDate) - dayFloat(currentAt.slice(0, 10))))
  return round(currentKg + adg60 * days, 1)
}
