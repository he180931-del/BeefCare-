import { describe, expect, it } from 'vitest'
import { PROVINCES } from '../../../src/features/farm-workspace/constants/provinces'
import { WARDS_BY_PROVINCE } from '../../../src/features/farm-workspace/constants/wardsByProvince'

describe('Danh mục xã/phường theo tỉnh (hành chính 2 cấp từ 01/07/2025)', () => {
  it('có đúng 34 tỉnh/thành, trùng PROVINCES', () => {
    expect(Object.keys(WARDS_BY_PROVINCE).sort()).toEqual([...PROVINCES].sort())
  })

  it('đủ 3.321 xã/phường/đặc khu: 2.621 xã, 687 phường, 13 đặc khu', () => {
    const all = Object.values(WARDS_BY_PROVINCE).flat()
    expect(all).toHaveLength(3321)
    expect(all.filter((name) => name.startsWith('Xã '))).toHaveLength(2621)
    expect(all.filter((name) => name.startsWith('Phường '))).toHaveLength(687)
    expect(all.filter((name) => name.startsWith('Đặc khu '))).toHaveLength(13)
  })

  it('mỗi tỉnh có xã/phường, không trùng tên trong cùng tỉnh', () => {
    for (const [province, wards] of Object.entries(WARDS_BY_PROVINCE)) {
      expect(wards.length, province).toBeGreaterThan(0)
      expect(new Set(wards).size, province).toBe(wards.length)
    }
  })

  it('một số đơn vị mốc nằm đúng tỉnh', () => {
    expect(WARDS_BY_PROVINCE['Hà Nội']).toContain('Phường Ba Đình')
    expect(WARDS_BY_PROVINCE['Phú Thọ']).toContain('Xã Minh Đài')
    expect(WARDS_BY_PROVINCE['An Giang']).toContain('Đặc khu Phú Quốc')
    expect(WARDS_BY_PROVINCE['Hà Nội']).toHaveLength(126)
    expect(WARDS_BY_PROVINCE['TP. Hồ Chí Minh']).toHaveLength(168)
  })
})
