import { describe, expect, it, vi } from 'vitest'
import { createGrowthApi } from '../../../src/features/growth/api/growthApi'
import { createGrowthDemoStore } from '../../../src/features/growth/data/growthDemoStore'
import { GrowthLargeChangeError, GrowthValidationError, basisOf, tapeWeightKg } from '../../../src/features/growth/domain/growthRules'
import { createGrowthBackend, mapGrowthError, mapRecord } from '../../../src/features/growth/api/growthBackend'
import { BackendError } from '../../../src/shared/api/backendClient'

const transport = () => ({ get: vi.fn(), command: vi.fn(), farmPath: vi.fn() })
const make = () => {
  const store = createGrowthDemoStore()
  return { store, api: createGrowthApi({ mode: 'local', farmId: 1, transport: transport() as never, store }) }
}
const base = { measuredAt: '2026-10-20T07:30', measuredBy: 1, measuredByName: 'Trần Quốc Long' }

describe('quy tắc tính toán', () => {
  it('TC-08-05: công thức thước dây 88,4 × VN² × DTC và cơ sở ESTIMATED', () => {
    expect(tapeWeightKg(158, 132)).toBe(291.3)
    expect(tapeWeightKg(180, 150)).toBe(429.6)
    expect(basisOf('SCALE')).toBe('MEASURED')
    expect(basisOf('TAPE')).toBe('ESTIMATED')
    expect(basisOf('ESTIMATE')).toBe('ESTIMATED')
  })
})

describe('ghi nhận cân & BCS', () => {
  it('lưu cân điện tử là số đo thực tế và cập nhật chỉ số', async () => {
    const { api } = make()
    const rec = await api.record('BC-000203', { ...base, method: 'SCALE', weightKg: 322, bcs: 3 })
    expect(rec).toMatchObject({ basis: 'MEASURED', status: 'VALID', weightKg: 322 })
    const profile = await api.getProfile('BC-000203')
    expect(profile.latest).toMatchObject({ kg: 322, basis: 'MEASURED' })
    expect(profile.count).toBe(9) // 10 bản ghi, trừ 1 lần đo đã xóa (D43: không đếm)
  })

  it('tự tính cân nặng từ thước dây khi không nhập cân', async () => {
    const { api } = make()
    const rec = await api.record('BC-000203', { ...base, method: 'TAPE', heartGirthCm: 158, bodyLengthCm: 132 })
    expect(rec).toMatchObject({ weightKg: 291.3, basis: 'ESTIMATED' })
  })

  it('cho phép chỉ ghi BCS', async () => {
    const { api } = make()
    const rec = await api.record('BC-000203', { ...base, bcs: 3.5 })
    expect(rec.weightKg).toBeUndefined()
    expect((await api.getProfile('BC-000203')).latestBcs).toBe(3.5)
  })

  it.each([
    ['không có cân và BCS', { ...base }, 'form'],
    ['cân nặng ngoài khoảng', { ...base, method: 'SCALE', weightKg: 1600 }, 'weightKg'],
    ['cân nặng không dương', { ...base, method: 'SCALE', weightKg: 0 }, 'weightKg'],
    ['có cân nhưng thiếu phương pháp', { ...base, weightKg: 300 }, 'method'],
    ['thời điểm ở tương lai', { ...base, measuredAt: '2026-10-21T07:30', bcs: 3 }, 'measuredAt'],
    ['trước ngày nhập đàn', { ...base, measuredAt: '2025-03-01T07:30', bcs: 3 }, 'measuredAt'],
    ['BCS ngoài thang', { ...base, bcs: 2.2 }, 'bcs'],
    ['vòng ngực ngoài khoảng', { ...base, method: 'TAPE', heartGirthCm: 20, bodyLengthCm: 130, weightKg: 300 }, 'heartGirthCm'],
  ])('từ chối: %s', async (_name, cmd, field) => {
    const { api, store } = make()
    const before = (await store.getProfile('BC-000203')).count
    await expect(api.record('BC-000203', cmd as never)).rejects.toSatisfy((e: unknown) => e instanceof GrowthValidationError && Boolean(e.fields[field as 'form']))
    expect((await store.getProfile('BC-000203')).count).toBe(before)
  })

  it('đòi xác nhận khi cân lệch hơn 20% so với lần cân trong 30 ngày', async () => {
    const { api } = make()
    const cmd = { ...base, method: 'SCALE' as const, weightKg: 400 }
    await expect(api.record('BC-000203', cmd)).rejects.toBeInstanceOf(GrowthLargeChangeError)
    await expect(api.record('BC-000203', { ...cmd, acknowledgedLargeChange: true })).resolves.toMatchObject({ weightKg: 400 })
  })
})

describe('sửa hoặc loại trừ bản ghi', () => {
  const findByDate = async (api: ReturnType<typeof make>['api'], day: string) => (await api.getProfile('BC-000203')).records.find((r) => r.measuredAt.startsWith(day))!

  it('sửa giá trị giữ bản ghi gốc trong lịch sử thay đổi', async () => {
    const { api } = make()
    const target = await findByDate(api, '2026-08-15')
    const next = await api.correct('BC-000203', target.id, { action: 'CORRECT', values: { weightKg: 295 }, reason: 'Nhập nhầm', expectedVersion: target.version })
    expect(next).toMatchObject({ weightKg: 295, corrected: true, version: target.version + 1 })
    expect(next.revisions.at(-1)).toMatchObject({ reason: 'Nhập nhầm', before: { weightKg: 293 } })
  })

  it('loại trừ bản ghi thì không còn trong biểu đồ và ADG', async () => {
    const { api } = make()
    const target = await findByDate(api, '2026-10-10')
    await api.correct('BC-000203', target.id, { action: 'EXCLUDE', reason: 'Cân sai', expectedVersion: target.version })
    const profile = await api.getProfile('BC-000203')
    expect(profile.latest?.kg).toBe(306)
    expect(profile.chart.some((p) => p.at.startsWith('2026-10-10'))).toBe(false)
    expect(profile.records.find((r) => r.id === target.id)?.status).toBe('EXCLUDED')
  })

  it('D43: ghi chú không bắt buộc nhưng tối đa 500 ký tự; phát hiện bản ghi đã bị đổi', async () => {
    const { api } = make()
    const target = await findByDate(api, '2026-08-15')
    await expect(api.correct('BC-000203', target.id, { action: 'EXCLUDE', reason: 'x'.repeat(501), expectedVersion: target.version })).rejects.toBeInstanceOf(GrowthValidationError)
    await expect(api.correct('BC-000203', target.id, { action: 'EXCLUDE', expectedVersion: target.version + 5 })).rejects.toThrow(/đã thay đổi/)
    const deleted = await api.correct('BC-000203', target.id, { action: 'EXCLUDE', reason: '  ', expectedVersion: target.version })
    expect(deleted.status).toBe('EXCLUDED')
  })
})

describe('danh sách đàn', () => {
  it('suy ra tình trạng và lọc theo tìm kiếm, chuồng', async () => {
    const { api } = make()
    const all = await api.listHerd({ size: 50 })
    const flags = (code: string) => all.rows.find((r) => r.code === code)?.flags
    expect(flags('BC-000219')).toContain('WEIGHING_OVERDUE')
    expect(flags('BC-000203')).toContain('LOW_ADG')
    expect(flags('BC-000087')).toContain('LOW_BCS')
    expect(flags('BC-000125')).toEqual([])
    expect(all.tiles.overdue).toBeGreaterThan(0)
    expect((await api.listHerd({ q: 'bão' })).rows.map((r) => r.code)).toEqual(['BC-000203'])
    expect((await api.listHerd({ penCode: 'B1', size: 50 })).rows.every((r) => r.penCode === 'B1')).toBe(true)
  })

  it('D93: dòng có tháng tuổi, thay đổi cân, số lần cân trong kỳ; phạm vi và trung bình theo bộ lọc', async () => {
    const { api } = make()
    const all = await api.listHerd({ size: 50 })
    const steer = all.rows.find((r) => r.code === 'BC-000203')!
    expect(steer.ageMonths).toBeGreaterThan(20)
    expect(steer.changeKg).toBeDefined()
    expect(steer.windowWeighings).toBeGreaterThan(0)
    expect(all.scopeCount).toBe(all.total)
    expect(all.weighingIntervalDays).toBe(30)
    expect(all.averageAdg).toBeDefined()
    const pen = await api.listHerd({ size: 50, penCode: 'B1' })
    expect(pen.scopeCount).toBe(pen.rows.length)
    expect(pen.scopeCount).toBeLessThan(all.scopeCount)
    // Số đếm và phạm vi theo bộ lọc, không theo tab (D74).
    const overdue = await api.listHerd({ size: 50, flag: 'WEIGHING_OVERDUE' })
    expect(overdue.scopeCount).toBe(all.scopeCount)
    expect(overdue.tiles.weighedRecently).toBe(all.tiles.weighedRecently)
  })

  it('D74: lọc theo cờ tình trạng, số đếm giữ nguyên', async () => {
    const { api } = make()
    const all = await api.listHerd({ size: 50 })
    const lowBcs = await api.listHerd({ size: 50, flag: 'LOW_BCS' })
    expect(lowBcs.rows.length).toBe(all.tiles.lowBcs)
    expect(lowBcs.rows.map((r) => r.code)).toContain('BC-000087')
    expect(lowBcs.rows.every((r) => r.flags.includes('LOW_BCS'))).toBe(true)
    expect(lowBcs.tiles).toEqual(all.tiles)
    expect((await api.listHerd({ size: 50, flag: 'WEIGHING_OVERDUE' })).total).toBe(all.tiles.overdue)
  })
})

describe('chế độ backend', () => {
  it('TC-08-06: derives basis from measurement method and never serializes a client-supplied basis', async () => {
    const t = transport()
    t.farmPath.mockImplementation((id: number, suffix = '') => `/api/farms/${id}${suffix}`)
    t.get.mockResolvedValue({
      cattleId: 203,
      cattle: { displayCode: 'BC-000203', breedName: 'Lai Sind', sex: 'FEMALE', lifeStage: 'ADULT', herdStatus: 'ACTIVE', entry: { entryDate: '2025-01-01' } },
    })
    t.command.mockResolvedValue({
      id: 88, measuredAt: '2026-11-01T01:00:00Z', recordedAt: '2026-11-01T02:00:00Z', measuredBy: 7,
      method: 'SCALE', weightKg: 300, basis: 'MEASURED', status: 'VALID', version: 1, revisions: [],
    })
    const api = createGrowthBackend({ farmId: 1, transport: t as never, clock: () => new Date('2026-11-01T02:00:00Z') })
    const command = { ...base, measuredAt: '2026-11-01T08:00', method: 'SCALE' as const, weightKg: 300, basis: 'ESTIMATED' } as never

    await api.record('BC-000203', command)

    expect(t.command).toHaveBeenCalledTimes(1)
    const payload = t.command.mock.calls[0][1] as Record<string, unknown>
    expect(payload).toMatchObject({ method: 'SCALE', weightKg: 300 })
    expect(Object.hasOwn(payload, 'basis')).toBe(false)
  })

  it('D92: nhận nguồn bản ghi; "Cân lúc nhập" bị chặn sửa thì báo popup tiếng Việt', () => {
    const raw = { id: 9, measuredAt: '2026-03-18T00:00:00Z', recordedAt: '2026-03-18T00:00:00Z', method: 'SCALE', weightKg: 200, basis: 'MEASURED', status: 'VALID', version: 0 }
    expect(mapRecord({ ...raw, source: 'HERD_ENTRY' }, 'BC-000001').source).toBe('HERD_ENTRY')
    expect(mapRecord(raw, 'BC-000001').source).toBe('MANUAL')
    const error = mapGrowthError(new BackendError(422, { code: 'MSG-FE08-07' }))
    expect(error).toBeInstanceOf(GrowthValidationError)
    expect((error as GrowthValidationError).fields).toEqual({ form: 'Cân lúc nhập chỉ sửa hoặc xóa được qua phiếu nhập.' })
  })

  it('không đọc hay ghi mock', async () => {
    const store = createGrowthDemoStore()
    const spies = [vi.spyOn(store, 'listHerd'), vi.spyOn(store, 'record'), vi.spyOn(store, 'getProfile')]
    const t = transport()
    t.farmPath.mockImplementation((id: number, suffix = '') => `/api/farms/${id}${suffix}`)
    t.get.mockRejectedValue(new Error('backend down'))
    const api = createGrowthApi({ mode: 'backend', farmId: 1, transport: t as never, store })
    await expect(api.listHerd()).rejects.toThrow(/backend down/)
    await expect(api.record('BC-000203', { ...base, bcs: 3 })).rejects.toThrow(/backend down/)
    await expect(api.getProfile('BC-000203')).rejects.toThrow(/backend down/)
    spies.forEach((s) => expect(s).not.toHaveBeenCalled())
    expect(t.get).toHaveBeenCalledWith('/api/farms/1/growth?windowDays=90&page=0&size=7')
  })
})
