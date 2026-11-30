export function previousQuarterStart(date: string): string {
  const year = Number(date.slice(0, 4))
  const month = Number(date.slice(5, 7)) - 1
  const currentQuarterStart = Math.floor(month / 3) * 3
  const previousQuarterMonth = currentQuarterStart - 3
  const previousYear = previousQuarterMonth < 0 ? year - 1 : year
  const normalizedMonth = (previousQuarterMonth + 12) % 12 + 1
  return `${previousYear}-${String(normalizedMonth).padStart(2, '0')}-01`
}

/**
 * SCR-23 #4 label. Both ends empty = "Tất cả thời gian": no date limit, so an old voucher that still owes money is
 * not hidden by the default "từ đầu quý trước" period.
 */
export function entryPeriodLabel(from: string, to: string, format: (iso: string) => string): string {
  if (!from && !to) return 'Tất cả thời gian'
  if (!from) return `Đến ${format(to)}`
  if (!to) return `Từ ${format(from)}`
  return `${format(from)} – ${format(to)}`
}
