import { describe, expect, it } from 'vitest'
import { entryPeriodLabel, previousQuarterStart } from '../../../src/features/herd-entry/domain/entryDateFilters'

describe('entry list date defaults', () => {
  it.each([
    ['2026-11-21', '2026-07-01'],
    ['2026-01-05', '2025-10-01'],
    ['2026-04-01', '2026-01-01'],
  ])('starts at the previous quarter for %s', (today, expected) => {
    expect(previousQuarterStart(today)).toBe(expected)
  })

  it('labels the period, with "Tất cả thời gian" when both ends are empty', () => {
    const fmt = (iso: string) => iso.split('-').reverse().join('/')
    expect(entryPeriodLabel('2026-07-01', '2026-11-21', fmt)).toBe('01/07/2026 – 21/11/2026')
    expect(entryPeriodLabel('', '', fmt)).toBe('Tất cả thời gian')
    expect(entryPeriodLabel('2026-07-01', '', fmt)).toBe('Từ 01/07/2026')
    expect(entryPeriodLabel('', '2026-11-21', fmt)).toBe('Đến 21/11/2026')
  })
})
