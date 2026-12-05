const pad = (n: number) => String(n).padStart(2, '0')

export const fmtDate = (iso: string) => `${iso.slice(8, 10)}/${iso.slice(5, 7)}/${iso.slice(0, 4)}`
export const fmtDateTime = (iso: string) => `${fmtDate(iso)} ${iso.slice(11, 16)}`
/**
 * Ngày đo của một lần cân (D94: chỉ chọn ngày). Bản ghi cũ có giờ thật vẫn hiện giờ; lần đo chỉ có ngày (00:00) chỉ hiện
 * ngày, không hiện "00:00".
 */
export const fmtMeasuredAt = (iso: string) => {
  const time = iso.slice(11, 16)
  return time && time !== '00:00' ? fmtDateTime(iso) : fmtDate(iso)
}
/** Đổi ngày chọn (yyyy-mm-dd) thành thời điểm đo đầu ngày theo giờ trại (D94). */
export const startOfDay = (date: string) => `${date.slice(0, 10)}T00:00`
/**
 * Thời điểm đo từ ngày người dùng chọn (D94): ngày hôm nay thì tự lấy giờ hiện tại; ngày trước đó không biết giờ thật
 * nên lấy đầu ngày (lịch sử chỉ hiện ngày).
 *
 * @param date ngày chọn, yyyy-mm-dd
 * @param now  thời điểm hiện tại theo giờ trại, yyyy-mm-ddTHH:mm
 */
export const measuredAtOn = (date: string, now: string) => (date === now.slice(0, 10) ? now : startOfDay(date))
/** Thứ tự các lần đo: theo thời điểm đo, rồi thời điểm ghi (cùng ngày thì lần ghi sau đứng sau), rồi id. */
export const byMeasuredAt = (a: { measuredAt: string; recordedAt: string; id: number }, b: { measuredAt: string; recordedAt: string; id: number }) =>
  a.measuredAt.localeCompare(b.measuredAt) || a.recordedAt.localeCompare(b.recordedAt) || a.id - b.id
export const fmtDayMonth = (iso: string) => `${iso.slice(8, 10)}/${iso.slice(5, 7)}`
export const fmtDec = (n: number, digits = 1) => n.toFixed(digits).replace('.', ',')
export const fmtKg = (n: number) => (Number.isInteger(n) ? String(n) : fmtDec(n, 1))
/** Số thập phân có dấu trừ chuẩn "−" (U+2212) thay cho gạch nối, cùng kiểu với cột "Thay đổi" (D91). */
export const fmtSignedDec = (n: number, digits = 1) => fmtDec(n, digits).replace('-', '−')

/** Số ngày (có phần lẻ) kể từ 1970 của 'yyyy-mm-dd' hoặc 'yyyy-mm-ddTHH:mm'; dùng để trừ hai mốc thời gian. */
export function dayFloat(iso: string): number {
  const [y, m, d] = iso.slice(0, 10).split('-').map(Number)
  const hh = Number(iso.slice(11, 13) || 0)
  const mm = Number(iso.slice(14, 16) || 0)
  return Date.UTC(y, m - 1, d, hh, mm) / 86_400_000
}

export function addDays(dateIso: string, days: number): string {
  const [y, m, d] = dateIso.slice(0, 10).split('-').map(Number)
  const t = new Date(Date.UTC(y, m - 1, d) + days * 86_400_000)
  return `${t.getUTCFullYear()}-${pad(t.getUTCMonth() + 1)}-${pad(t.getUTCDate())}`
}
