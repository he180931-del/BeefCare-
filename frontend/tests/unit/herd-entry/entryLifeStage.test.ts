import { describe, expect, it } from 'vitest'
import { entryLifeStageCode, entryLifeStageLabel, entryLifeStageRange, proposeEntryLifeStage } from '../../../src/features/herd-entry/domain/entryLifeStage'
import { lifeStage } from '../../../src/features/herd-entry/api/herdEntryMapper'

const farm = { weaningAgeMonths: 4, youngStockAgeMonths: 10, adultAgeMonths: 18 }

describe('entry life stage (GBR-25, FE-18 Giai đoạn sống)', () => {
  it('proposes from the farm stage ages at each boundary', () => {
    expect([0, 3, 4, 9, 10, 17, 18, 40].map((age) => proposeEntryLifeStage(age, farm)))
      .toEqual(['UNWEANED_CALF', 'UNWEANED_CALF', 'WEANED_CALF', 'WEANED_CALF', 'YOUNG_STOCK', 'YOUNG_STOCK', 'ADULT', 'ADULT'])
    expect(proposeEntryLifeStage(-1, farm)).toBe('')
  })

  it('shows each range from the parameters', () => {
    expect(entryLifeStageRange('UNWEANED_CALF', farm)).toBe('dưới 4 tháng')
    expect(entryLifeStageRange('WEANED_CALF', farm)).toBe('4–9 tháng')
    expect(entryLifeStageRange('YOUNG_STOCK', farm)).toBe('10–17 tháng')
    expect(entryLifeStageRange('ADULT', farm)).toBe('từ 18 tháng')
  })

  it('maps backend codes and legacy draft labels; the request carries the code', () => {
    expect(entryLifeStageCode('YOUNG_STOCK')).toBe('YOUNG_STOCK')
    expect(entryLifeStageCode('Bê theo mẹ')).toBe('UNWEANED_CALF')
    expect(entryLifeStageCode('Vỗ béo')).toBe('ADULT')
    expect(entryLifeStageCode('Chưa xác định')).toBe('')
    expect(entryLifeStageLabel('UNWEANED_CALF')).toBe('Bê chưa cai sữa')
    expect(lifeStage('Bê chưa cai sữa')).toBe('UNWEANED_CALF')
    expect(lifeStage('Bò trưởng thành')).toBe('ADULT')
  })
})
