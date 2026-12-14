import { describe, expect, it } from 'vitest'
import { localView } from '../../../src/features/herd-entry/data/entryLocalAdapter'

describe('entryLocalAdapter.localView owedVouchers', () => {
  it('returns owedVouchers matching posted purchase vouchers with debt > 0', async () => {
    const view = await localView({})
    const owedToSellers = Number(view.tiles.owedToSellers ?? 0)
    const owedVouchers = view.tiles.owedVouchers as Array<{ id: string; code: string; outstanding: number }>

    expect(Array.isArray(owedVouchers)).toBe(true)
    if (owedToSellers > 0) {
      expect(owedVouchers.length).toBeGreaterThan(0)
      expect(owedVouchers.reduce((sum, item) => sum + item.outstanding, 0)).toBe(owedToSellers)
    } else {
      expect(owedVouchers).toHaveLength(0)
    }
  })
})
