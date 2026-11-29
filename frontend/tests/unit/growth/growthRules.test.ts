import { describe, expect, it } from 'vitest'
import { adgBasis, adgBasisText, adgForWindow, finishingProjection, finishingProgress, lastWeighingPerDay, projectionMessage, rowChangeMap, validWeights, weightAtNextWeighing } from '../../../src/features/growth/domain/growthRules'
import type { GrowthRecord } from '../../../src/features/growth/types'
import { fmtMeasuredAt, measuredAtOn } from '../../../src/features/growth/domain/growthFormat'

const record = (id: number, measuredAt: string, weightKg: number | undefined, patch: Partial<GrowthRecord> = {}): GrowthRecord => ({
  id, cattleCode: 'BC-1', measuredAt, recordedAt: measuredAt, measuredBy: 1, measuredByName: 'A', method: 'SCALE', weightKg,
  basis: 'MEASURED', status: 'VALID', corrected: false, version: 1, revisions: [], ...patch,
})

describe('tiến độ vỗ béo: cân hiện tại so với cân mục tiêu (D91)', () => {
  it('TC-08-17 actual result: 50 days from 01/11 lands on 21/12, while the spec row says 20/12', () => {
    const points = [
      { id: 1, at: '2026-10-02T08:00', kg: 370, basis: 'MEASURED' as const },
      { id: 2, at: '2026-11-01T08:00', kg: 400, basis: 'MEASURED' as const },
    ]

    expect(finishingProjection(points, 450, '2026-11-01T08:00')).toMatchObject({
      state: 'PROJECTED', targetKg: 450, missingKg: 50, adg60: 1, days: 50, projectedDate: '2026-12-21',
    })
  })

  it('TC-08-10/11: calculates 90-day ADG and suppresses ADG when the only gap is 10 days', () => {
    const points = [
      { id: 1, at: '2026-10-01T08:00', kg: 300, basis: 'MEASURED' as const },
      { id: 2, at: '2026-10-31T08:00', kg: 330, basis: 'MEASURED' as const },
    ]
    expect(adgForWindow(points, 90, '2026-11-05T12:00')).toBe(1)
    expect(adgForWindow([
      { id: 3, at: '2026-10-26T08:00', kg: 300, basis: 'MEASURED' as const },
      { id: 4, at: '2026-11-05T08:00', kg: 310, basis: 'MEASURED' as const },
    ], 90, '2026-11-05T12:00')).toBeUndefined()
  })

  it('phần trăm = cân hiện tại ÷ mục tiêu; phần tăng tính từ lần cân hợp lệ đầu, bỏ bản ghi đã loại trừ và lần chỉ chấm BCS', () => {
    const records = [
      record(4, '2026-10-10T07:20', 318, { method: 'TAPE', basis: 'ESTIMATED' }),
      record(3, '2026-09-12T07:05', 306),
      record(2, '2026-09-02T07:00', 251, { status: 'EXCLUDED' }),
      record(5, '2026-07-01T07:00', undefined, { bcs: 3 }),
      record(1, '2026-07-20T07:10', 282),
    ]
    expect(finishingProgress(records, 380)).toEqual({
      percent: 84, currentKg: 318, currentAt: '2026-10-10T07:20', currentBasis: 'ESTIMATED', targetKg: 380, gainedKg: 36, since: '2026-07-20T07:10',
    })
  })

  it('đủ 100% khi đã đạt mục tiêu; bò sụt cân vẫn ra đúng phần trăm cân hiện tại (trước đây về 0%)', () => {
    expect(finishingProgress([record(1, '2026-07-01T07:00', 300), record(2, '2026-08-01T07:00', 385)], 380)?.percent).toBe(100)
    expect(finishingProgress([record(1, '2026-07-01T07:00', 390)], 380)).toMatchObject({ percent: 100, gainedKg: 0 })
    expect(finishingProgress([record(1, '2026-07-01T07:00', 300), record(2, '2026-08-01T07:00', 290)], 380)).toMatchObject({ percent: 76, gainedKg: -10 })
    // Ảnh QA 29/11: 342 kg (01/10) → 99 kg, mục tiêu 450 kg.
    expect(finishingProgress([record(1, '2026-10-01T08:00', 342), record(2, '2026-11-29T17:08', 99)], 450)).toMatchObject({ percent: 22, gainedKg: -243 })
  })

  it('chưa có lần cân hợp lệ thì không có tiến độ', () => {
    expect(finishingProgress([record(1, '2026-07-01T07:00', 300, { status: 'EXCLUDED' })], 380)).toBeUndefined()
  })
})

describe('cân ước tính vào lần cân tới', () => {
  it('cân gần nhất + ADG 60 ngày × số ngày tới lần cân tới', () => {
    expect(weightAtNextWeighing(318, '2026-10-10T07:20', '2026-11-09', 0.44)).toBe(331.2)
  })

  it('không ước tính khi thiếu ADG 60 ngày hoặc chưa có lịch cân', () => {
    expect(weightAtNextWeighing(318, '2026-10-10T07:20', '2026-11-09', undefined)).toBeUndefined()
    expect(weightAtNextWeighing(318, '2026-10-10T07:20', undefined, 0.44)).toBeUndefined()
  })

  it('D91: không ngoại suy khi ADG ≤ 0 (trước đây ra cân âm)', () => {
    expect(weightAtNextWeighing(100, '2026-11-29T16:43', '2026-12-29', -4.1)).toBeUndefined()
    expect(weightAtNextWeighing(100, '2026-11-29T16:43', '2026-12-29', 0)).toBeUndefined()
  })
})

describe('căn cứ ADG hiển thị theo số ngày thật, không ghi cứng tên kỳ', () => {
  const today = '2026-11-22'
  it('dòng phụ ADG ghi đúng hai lần cân đầu / cuối kỳ và phần tăng, bỏ lần cân ngoài kỳ (D91)', () => {
    const weights = validWeights([record(1, '2026-09-01T07:00', 300), record(2, '2026-10-13T07:00', 330), record(3, '2026-11-22T07:00', 362)])
    const basis = adgBasis(weights, 60, today)
    expect(basis).toEqual({ from: '2026-10-13', to: '2026-11-22', fromKg: 330, toKg: 362, days: 40, count: 2 })
    expect(adgBasisText(adgForWindow(weights, 60, `${today}T23:59`), basis, 60)).toBe('330 kg (13/10) → 362 kg (22/11)\nTăng 32 kg trong 40 ngày')
    const falling = validWeights([record(1, '2026-10-01T08:00', 342), record(2, '2026-11-29T16:43', 100), record(3, '2026-11-29T17:08', 99)])
    expect(adgBasisText(-4.12, adgBasis(falling, 60, '2026-11-29'), 60)).toBe('342 kg (01/10) → 99 kg (29/11)\nGiảm 243 kg trong 59 ngày')
  })
  it('nói rõ lý do khi chưa có ADG: hai lần cân quá gần hoặc chưa đủ lần cân trong kỳ', () => {
    const close = validWeights([record(1, '2026-11-13T07:00', 340), record(2, '2026-11-22T07:00', 350)])
    expect(adgBasisText(undefined, adgBasis(close, 60, today), 60)).toBe('2 lần cân chỉ cách 9 ngày · cần từ 14 ngày')
    const single = validWeights([record(1, '2026-11-01T07:00', 340)])
    expect(adgBasisText(undefined, adgBasis(single, 90, today), 90)).toBe('Cần ≥ 2 lần cân cách nhau từ 14 ngày trong 90 ngày gần nhất')
  })
})

describe('D91: ADG theo ngày cân, lịch sử ghi chênh lệch kg, biểu đồ một điểm mỗi ngày', () => {
  const p = (id: number, at: string, kg: number) => ({ id, at, kg, basis: 'MEASURED' as const })
  const weights = [p(1, '2026-10-01T08:00', 342), p(2, '2026-11-01T08:30', 352), p(4, '2026-11-29T16:37', 150), p(5, '2026-11-29T16:39', 350), p(6, '2026-11-29T16:43', 100)]

  it('ADG bỏ giờ cân: 01/10 → 29/11 là 59 ngày như backend, lấy lần cuối trong ngày', () => {
    expect(adgForWindow(weights, 60, '2026-11-29T18:00')).toBeCloseTo(-242 / 59, 6)
    // 14 ngày theo lịch dù chưa đủ 14 × 24 giờ vẫn tính ADG.
    expect(adgForWindow([p(1, '2026-11-01T16:00', 300), p(2, '2026-11-15T08:00', 314)], 30, '2026-11-15T09:00')).toBe(1)
  })

  it('chênh lệch so với lần cân hợp lệ trước, kể cả cùng ngày; lần đầu không có mục', () => {
    expect(rowChangeMap(weights)).toEqual({
      2: { deltaKg: 10, previousAt: '2026-10-01T08:00' },
      4: { deltaKg: -202, previousAt: '2026-11-01T08:30' },
      5: { deltaKg: 200, previousAt: '2026-11-29T16:37' },
      6: { deltaKg: -250, previousAt: '2026-11-29T16:39' },
    })
  })

  it('biểu đồ giữ lần cân cuối cùng của mỗi ngày', () => {
    expect(lastWeighingPerDay(weights).map((w) => w.id)).toEqual([1, 2, 6])
    expect(lastWeighingPerDay([])).toEqual([])
  })

  it('lý do chưa có dự kiến xuất bán: cân không tăng khác với thiếu lần cân', () => {
    const falling = 'Cân không tăng trong 60 ngày gần nhất nên chưa dự kiến được.'
    expect(projectionMessage({ state: 'INSUFFICIENT', targetKg: 450, missingKg: 350, adg60: -4.1 })).toBe(falling)
    expect(projectionMessage({ state: 'INSUFFICIENT', targetKg: 450, missingKg: 350, adg60: 0 })).toBe(falling)
    expect(projectionMessage({ state: 'INSUFFICIENT', targetKg: 450, missingKg: 350 })).toBe('Chưa đủ số lần cân hợp lệ để dự kiến.')
    expect(projectionMessage({ state: 'REACHED', targetKg: 450, missingKg: 0 })).toBe('Đã đạt cân xuất bán mục tiêu.')
  })
})

describe('D94: ngày đo không chọn giờ phút', () => {
  it('đo hôm nay tự lấy giờ hiện tại; ngày trước đó lấy đầu ngày', () => {
    expect(measuredAtOn('2026-11-29', '2026-11-29T20:21')).toBe('2026-11-29T20:21')
    expect(measuredAtOn('2026-11-20', '2026-11-29T20:21')).toBe('2026-11-20T00:00')
  })

  it('lần đo chỉ có ngày không hiện 00:00; bản ghi có giờ vẫn hiện giờ', () => {
    expect(fmtMeasuredAt('2026-11-20T00:00')).toBe('20/11/2026')
    expect(fmtMeasuredAt('2026-11-29T16:43')).toBe('29/11/2026 16:43')
  })
})
