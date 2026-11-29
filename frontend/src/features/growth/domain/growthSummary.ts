import type { GrowthCattle, GrowthFilters, GrowthHerdFlag, GrowthHerdPage, GrowthHerdRow, GrowthProfile, GrowthRecord, GrowthWindow } from '../types'
import { addDays, dayFloat } from './growthFormat'
import { adgForWindow, finishingProjection, lastWeighingPerDay, rowChangeMap, validWeights, WEIGHING_INTERVAL_DAYS } from './growthRules'

const PAGE_SIZE = 7

const latestBcs = (records: GrowthRecord[]) =>
  records
    .filter((r) => r.status === 'VALID' && r.bcs !== undefined)
    .sort((a, b) => (a.measuredAt < b.measuredAt ? 1 : -1))[0]?.bcs

/** Trung bình các số có mặt; trống khi không có số nào. */
const mean = (values: (number | undefined)[]) => {
  const present = values.filter((v): v is number => v !== undefined)
  return present.length ? present.reduce((a, b) => a + b, 0) / present.length : undefined
}

/** Tuổi theo tháng tròn tính đến hôm nay (giống ChronoUnit.MONTHS của backend). */
const ageInMonths = (birthDate: string | undefined, today: string) => {
  if (!birthDate) return undefined
  const [by, bm, bd] = birthDate.split('-').map(Number)
  const [ty, tm, td] = today.split('-').map(Number)
  return (ty - by) * 12 + (tm - bm) - (td < bd ? 1 : 0)
}

/**
 * Danh sách tăng trưởng đàn ở chế độ local, cùng quy tắc với backend (GrowthOverviewService): ADG trung bình chuồng
 * tính trên mọi bò đang nuôi; số đếm, phạm vi và trung bình theo bộ lọc nhưng không theo tab (D74, D93).
 */
export function buildHerdPage(cattle: GrowthCattle[], records: GrowthRecord[], filters: GrowthFilters, now: string): GrowthHerdPage {
  const windowDays: GrowthWindow = filters.windowDays ?? 90
  const today = now.slice(0, 10)
  const byCattle = new Map<string, GrowthRecord[]>()
  records.forEach((r) => byCattle.set(r.cattleCode, [...(byCattle.get(r.cattleCode) ?? []), r]))

  const stats = cattle.filter((c) => c.status === 'ACTIVE').map((c) => {
    const recs = byCattle.get(c.code) ?? []
    const weights = validWeights(recs)
    return { c, weights, adg: adgForWindow(weights, windowDays, now), bcs: latestBcs(recs) }
  })
  const penAdg = new Map<string, number[]>()
  stats.forEach((s) => s.adg !== undefined && penAdg.set(s.c.penCode, [...(penAdg.get(s.c.penCode) ?? []), s.adg]))

  const q = filters.q?.trim().toLowerCase()
  const scoped = stats.filter(({ c }) =>
    (!filters.penCode || c.penCode === filters.penCode) &&
    (!filters.herdGroup || c.herdGroup === filters.herdGroup) &&
    (!filters.lifeStage || c.lifeStage === filters.lifeStage) &&
    (!q || [c.code, c.name, c.earTag].some((v) => v?.toLowerCase().includes(q))))

  const windowStart = addDays(today, -windowDays)
  const cycleStart = addDays(today, -WEIGHING_INTERVAL_DAYS)
  const rowsAll: GrowthHerdRow[] = scoped.map(({ c, weights, adg, bcs }) => {
    const latest = weights[weights.length - 1]
    const previous = weights[weights.length - 2]
    const overdue = !latest || dayFloat(now) - dayFloat(latest.at) > WEIGHING_INTERVAL_DAYS
    const avg = mean(penAdg.get(c.penCode) ?? [])
    const lowBcs = bcs !== undefined && bcs < 2.5
    const lowAdg = adg !== undefined && avg !== undefined && adg < avg
    // Như backend: đủ các cờ của con bò, để tab lọc thấy cả bò vừa quá hạn cân vừa BCS thấp (D74).
    const flags: GrowthHerdFlag[] = [...(overdue ? ['WEIGHING_OVERDUE' as const] : []), ...(lowAdg ? ['LOW_ADG' as const] : []), ...(lowBcs ? ['LOW_BCS' as const] : [])]
    return {
      code: c.code,
      name: c.name,
      breed: c.breed,
      sex: c.sex,
      penCode: c.penCode,
      penName: c.penName,
      latestWeightKg: latest?.kg,
      latestBasis: latest?.basis,
      weighedAt: latest?.at,
      adg,
      bcs,
      flags,
      ageMonths: ageInMonths(c.birthDate, today),
      changeKg: latest && previous ? Math.round((latest.kg - previous.kg) * 10) / 10 : undefined,
      windowWeighings: weights.filter((w) => w.at.slice(0, 10) >= windowStart).length,
    }
  })

  const tiles = {
    overdue: rowsAll.filter((r) => r.flags.includes('WEIGHING_OVERDUE')).length,
    lowAdg: rowsAll.filter((r) => r.flags.includes('LOW_ADG')).length,
    lowBcs: rowsAll.filter((r) => r.flags.includes('LOW_BCS')).length,
    weighedRecently: scoped.filter((s) => s.weights.some((w) => w.at.slice(0, 10) >= cycleStart)).length,
  }

  const matched = rowsAll.filter((r) => !filters.flag || r.flags.includes(filters.flag))
  const dir = filters.dir === 'asc' ? 1 : -1
  matched.sort((a, b) => {
    if (!a.weighedAt && !b.weighedAt) return a.code.localeCompare(b.code)
    if (!a.weighedAt) return 1
    if (!b.weighedAt) return -1
    return a.weighedAt === b.weighedAt ? a.code.localeCompare(b.code) : a.weighedAt < b.weighedAt ? -dir : dir
  })

  const size = filters.size ?? PAGE_SIZE
  const pageCount = Math.max(1, Math.ceil(matched.length / size))
  const page = Math.min(Math.max(1, filters.page ?? 1), pageCount)
  return {
    rows: matched.slice((page - 1) * size, page * size),
    total: matched.length,
    page,
    size,
    scopeCount: rowsAll.length,
    windowDays,
    weighingIntervalDays: WEIGHING_INTERVAL_DAYS,
    averageAdg: mean(rowsAll.map((r) => r.adg)),
    averageBcs: mean(rowsAll.map((r) => r.bcs)),
    today,
    tiles,
  }
}

export function buildProfile(cattle: GrowthCattle, records: GrowthRecord[], now: string): GrowthProfile {
  const sorted = [...records].filter((r) => r.status !== 'VOIDED').sort((a, b) => (a.measuredAt < b.measuredAt ? 1 : -1))
  const weights = validWeights(sorted)
  const latest = weights[weights.length - 1]
  return {
    cattle,
    records: sorted,
    rowChange: rowChangeMap(weights),
    latest: latest && { kg: latest.kg, basis: latest.basis, at: latest.at },
    adg90: adgForWindow(weights, 90, now),
    latestBcs: latestBcs(sorted),
    // Lần đo đã xóa (EXCLUDED) không còn hiện trong lịch sử nên không đếm (D43).
    count: sorted.filter((r) => r.status === 'VALID').length,
    correctedCount: sorted.filter((r) => r.corrected).length,
    nextWeighingDate: latest ? addDays(latest.at, WEIGHING_INTERVAL_DAYS) : undefined,
    today: now.slice(0, 10),
    projection: cattle.herdGroup === 'FATTENING' ? finishingProjection(weights, cattle.targetWeightKg, now) : undefined,
    // D91: vẽ mọi lần cân hợp lệ (mỗi ngày một điểm), không cắt 120 ngày – bò cân thưa chỉ còn 1 điểm, không thấy xu hướng.
    chart: lastWeighingPerDay(weights).map((w) => ({ at: w.at, kg: w.kg, basis: w.basis })),
  }
}
