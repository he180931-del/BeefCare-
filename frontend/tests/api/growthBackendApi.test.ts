import assert from 'node:assert/strict'
import test from 'node:test'
import { BackendError, createBackendClient } from '../../src/shared/api/backendClient'
import type { BackendTransport } from '../../src/shared/api/backendTransport'
import { createGrowthBackend, toFarmTime, toInstant } from '../../src/features/growth/api/growthBackend'
import { GrowthLargeChangeError, GrowthValidationError } from '../../src/features/growth/domain/growthRules'

type Call = { method: string; path: string; body?: unknown; key?: string }

/** Transport giả: ghi lại request, trả response theo path. */
function fakeTransport(routes: Record<string, unknown | ((body: unknown) => unknown)>) {
  const calls: Call[] = []
  const answer = (path: string, body?: unknown) => {
    const bare = path.split('?')[0]
    // Trại hiện tại (múi giờ) mặc định Asia/Ho_Chi_Minh, trừ khi test khai báo route riêng.
    const hit = routes[path] ?? routes[bare] ?? (bare === '/api/farms/1/context' ? { id: 1, timeZone: 'Asia/Ho_Chi_Minh' } : undefined)
    if (hit === undefined) throw new Error(`Unexpected request: ${path}`)
    return typeof hit === 'function' ? (hit as (b: unknown) => unknown)(body) : structuredClone(hit)
  }
  const transport: BackendTransport = {
    async get(path) { calls.push({ method: 'GET', path }); return answer(path) },
    async command(path, body, options) { calls.push({ method: options?.method ?? 'POST', path, body, key: options?.key }); return answer(path, body) },
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
  }
  return { transport, calls }
}

const profile = {
  id: 203, displayCode: 'BC-000203', earTagNumber: 'VN-203', name: 'Mận', sex: 'FEMALE', breedName: 'Brahman',
  lifeStage: 'ADULT', herdStatus: 'ACTIVE', herdGroup: 'FATTENING', penId: 11, penCode: 'A1', penName: 'Chuồng A1',
  entry: { source: 'PURCHASE', entryDate: '2026-06-01' },
}
const resolve = { farmId: 1, cattleId: 203, switchFarmRequired: false, replacedTag: false, cattle: profile }
const record = (id: number, at: string, kg: number | null, extra: Record<string, unknown> = {}) => ({
  id, cattleId: 203, measuredAt: at, recordedAt: at, measuredBy: 5, measuredByName: 'Trần Quốc Long', method: 'SCALE',
  weightKg: kg, basis: kg === null ? null : 'MEASURED', heartGirthCm: null, bodyLengthCm: null, bcs: 3, note: null,
  status: 'VALID', corrected: false, version: 0, ...extra,
})
const summary = {
  currentWeight: record(2, '2026-10-01T01:00:00Z', 420), latestBcs: 3, adg: 0.85, windowDays: 90, nextWeighing: '2026-10-31',
  projectedFinishingDate: null, finishingStatus: 'NOT_APPLICABLE', measurements: 2,
  records: [record(2, '2026-10-01T01:00:00Z', 420), record(1, '2026-08-01T01:00:00Z', 368, { method: 'OTHER', basis: 'ESTIMATED', status: 'CORRECTED' })],
}
const clock = () => new Date('2026-11-09T03:00:00Z')

test('TC-08-API01: giờ trại đổi qua lại Instant theo UTC+7', () => {
  assert.equal(toFarmTime('2026-10-01T01:00:00Z'), '2026-10-01T08:00')
  assert.equal(toFarmTime('2026-10-01T20:30:00Z'), '2026-10-02T03:30')
  assert.equal(toInstant('2026-10-02T03:30'), '2026-10-02T03:30:00+07:00')
  assert.equal(Date.parse(toInstant(toFarmTime('2026-10-01T20:30:00Z'))), Date.parse('2026-10-01T20:30:00Z'))
})

test('Tăng trưởng dùng UTC+7 cả khi trại có múi giờ cũ', async () => {
  assert.equal(toFarmTime('2026-10-01T01:00:00Z'), '2026-10-01T08:00')
  assert.equal(toInstant('2026-10-01T10:00'), '2026-10-01T10:00:00+07:00')
  const routes = {
    '/api/farms/1/context': { id: 1, timeZone: 'Asia/Tokyo' },
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/cattle/203/growth': (body: unknown) => (body ? record(9, '2026-11-09T02:30:00Z', 300) : summary),
    '/api/farms/1/members': [],
  }
  const { transport, calls } = fakeTransport(routes)
  const api = createGrowthBackend({ farmId: 1, transport, clock })
  assert.equal((await api.formOptions('BC-000203')).now, '2026-11-09T10:00')
  const saved = await api.record('BC-000203', { measuredAt: '2026-11-09T09:30', method: 'SCALE', weightKg: 300 })
  assert.equal((calls.find((c) => c.method === 'POST')!.body as Record<string, unknown>).measuredAt, '2026-11-09T09:30:00+07:00')
  assert.equal(saved.measuredAt, '2026-11-09T09:30')
  assert.equal(calls.filter((c) => c.path === '/api/farms/1/context').length, 0)

})

test('GAP-FE08-01/02: hồ sơ hiện lịch sử sửa (revision giữ 340) và dự kiến xuất chuồng theo backend', async () => {
  const corrected = record(1, '2026-08-01T01:00:00Z', 342, { corrected: true, version: 1, revisions: [
    { id: 7, changedAt: '2026-11-05T02:00:00Z', changedBy: 'Lê Quản Lý', action: 'CORRECT', reason: 'Đọc nhầm số',
      before: { measuredAt: '2026-08-01T01:00:00Z', method: 'SCALE', weightKg: 340, bcs: null }, after: { weightKg: 342 } },
  ] })
  const { transport } = fakeTransport({
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/cattle/203/growth': { ...summary, records: [record(2, '2026-10-01T01:00:00Z', 420, { revisions: [] }), corrected],
      projectedFinishingDate: '2026-11-06', finishingStatus: 'PROJECTED', targetKg: 450, missingKg: 30, adg60: 0.85, finishingDays: 36 },
  })
  const profile = await createGrowthBackend({ farmId: 1, transport, clock }).getProfile('BC-000203')
  const row = profile.records.find((r) => r.id === 1)!
  assert.deepEqual(row.revisions, [{ at: '2026-11-05T09:00', by: 'Lê Quản Lý', action: 'CORRECT', reason: 'Đọc nhầm số',
    before: { measuredAt: '2026-08-01T08:00', method: 'SCALE', weightKg: 340, bcs: undefined } }])
  assert.deepEqual(profile.projection, { state: 'PROJECTED', targetKg: 450, missingKg: 30, adg60: 0.85, days: 36, projectedDate: '2026-11-06' })
  assert.equal(profile.cattle.targetWeightKg, 450)

  const reached = fakeTransport({ '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/cattle/203/growth': { ...summary, finishingStatus: 'TARGET_REACHED', targetKg: 450, missingKg: 0 } })
  assert.deepEqual((await createGrowthBackend({ farmId: 1, transport: reached.transport, clock }).getProfile('BC-000203')).projection, { state: 'REACHED', targetKg: 450, missingKg: 0 })
  const none = fakeTransport({ '/api/farms/1/cattle/resolve': resolve, '/api/farms/1/cattle/203/growth': summary })
  assert.equal((await createGrowthBackend({ farmId: 1, transport: none.transport, clock }).getProfile('BC-000203')).projection, undefined, 'không phải bò vỗ béo / trại không có cân mục tiêu')
})

test('D93: phạm vi, chu kỳ cân và trung bình đàn lấy theo backend; thiếu thì dùng tổng và chu kỳ mặc định', async () => {
  const { transport } = fakeTransport({
    '/api/farms/1/growth': { items: [], total: 3, page: 0, size: 7, windowDays: 90, summary: { WEIGHED_RECENTLY: 8 }, scopeCount: 10, weighingIntervalDays: 45, averageAdg: 0.95, averageBcs: 2.8 },
  })
  const page = await createGrowthBackend({ farmId: 1, transport, clock }).listHerd({ flag: 'LOW_BCS' })
  assert.equal(page.scopeCount, 10)
  assert.equal(page.weighingIntervalDays, 45)
  assert.equal(page.averageAdg, 0.95)
  assert.equal(page.averageBcs, 2.8)
  assert.equal(page.tiles.weighedRecently, 8)
  assert.match(page.today, /^\d{4}-\d{2}-\d{2}$/)

  const bare = fakeTransport({ '/api/farms/1/growth': { items: [], total: 4, page: 0, size: 7, windowDays: 90, summary: {} } })
  const fallback = await createGrowthBackend({ farmId: 1, transport: bare.transport, clock }).listHerd()
  assert.equal(fallback.scopeCount, 4)
  assert.equal(fallback.weighingIntervalDays, 30)
  assert.equal(fallback.averageAdg, undefined)
})

test('TC-08-API03: danh sách đàn gửi bộ lọc, đổi trang 1-based ↔ 0-based và map cờ cảnh báo', async () => {
  const { transport, calls } = fakeTransport({
    '/api/farms/1/pens': { pens: [{ id: 11, code: 'A1', name: 'Chuồng A1' }, { id: 12, code: 'B1', name: 'Chuồng B1' }] },
    '/api/farms/1/growth': {
      items: [
        { cattleId: 203, code: 'BC-000203', breed: 'Brahman', sex: 'FEMALE', penCode: 'B1', penName: 'Chuồng B1', weightKg: 420, basis: 'MEASURED', weighedOn: '2026-10-01', adg: 0.85, bcs: 3, flags: ['LOW_ADG'], ageMonths: 16, changeKg: 25, windowWeighings: 3 },
        { cattleId: 204, code: 'BC-000204', breed: 'Lai Sind', sex: 'MALE', penCode: 'B1', penName: 'Chuồng B1', weightKg: null, basis: null, weighedOn: null, adg: null, bcs: 2, flags: ['WEIGHING_OVERDUE', 'LOW_BCS'] },
      ],
      total: 9, page: 1, size: 7, windowDays: 30, summary: { WEIGHING_OVERDUE: 3, LOW_ADG: 2, LOW_BCS: 1, WEIGHED_RECENTLY: 6 },
    },
  })
  const api = createGrowthBackend({ farmId: 1, transport, clock })
  const page = await api.listHerd({ q: ' 203 ', penCode: 'B1', herdGroup: 'FATTENING', lifeStage: 'ADULT', windowDays: 30, page: 2, dir: 'desc', flag: 'LOW_BCS' })

  const growthCall = calls.find((c) => c.path.startsWith('/api/farms/1/growth'))!
  const params = new URL(growthCall.path, 'http://x').searchParams
  assert.equal(params.get('q'), '203')
  assert.equal(params.get('penId'), '12')
  assert.equal(params.get('herdGroup'), 'FATTENING')
  assert.equal(params.get('lifeStage'), 'ADULT')
  assert.equal(params.get('windowDays'), '30')
  assert.equal(params.get('page'), '1')
  assert.equal(params.get('size'), '7')
  assert.equal(params.get('sort'), '-weighedOn')
  assert.equal(params.get('flag'), 'LOW_BCS') // D74

  assert.equal(page.page, 2)
  assert.equal(page.total, 9)
  assert.equal(page.windowDays, 30)
  assert.deepEqual(page.tiles, { overdue: 3, lowAdg: 2, lowBcs: 1, weighedRecently: 6 })
  assert.deepEqual(page.rows[0].flags, ['LOW_ADG'])
  assert.equal(page.rows[0].ageMonths, 16)
  assert.equal(page.rows[0].changeKg, 25)
  assert.equal(page.rows[0].windowWeighings, 3)
  assert.equal(page.rows[0].sex, 'Cái')
  assert.equal(page.rows[0].latestWeightKg, 420)
  assert.deepEqual(page.rows[1].flags, ['WEIGHING_OVERDUE', 'LOW_BCS'])
  assert.equal(page.rows[1].changeKg, undefined)
  assert.equal(page.rows[1].windowWeighings, 0)
  assert.equal(page.rows[1].latestWeightKg, undefined)
})

test('TC-08-API02: bộ lọc chuồng lấy từ /pens, không hardcode', async () => {
  const { transport } = fakeTransport({ '/api/farms/1/pens': { pens: [{ id: 11, code: 'A1', name: 'Chuồng A1' }] } })
  const options = await createGrowthBackend({ farmId: 1, transport, clock }).filterOptions()
  assert.deepEqual(options.pens, [{ code: 'A1', label: 'Chuồng A1' }])
  assert.ok(options.herdGroups.length > 0 && options.lifeStages.length > 0)
})

test('TC-08-API04: hồ sơ tăng trưởng tra mã bò rồi đọc /cattle/{id}/growth, số tổng hợp lấy theo backend', async () => {
  const { transport, calls } = fakeTransport({
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/cattle/203/growth': summary,
  })
  const api = createGrowthBackend({ farmId: 1, transport, clock })
  const p = await api.getProfile('BC-000203')

  const paths = calls.map((c) => c.path).filter((path) => path !== '/api/farms/1/context')
  assert.equal(paths[0], '/api/farms/1/cattle/resolve?code=BC-000203')
  assert.equal(paths[1], '/api/farms/1/cattle/203/growth?windowDays=90')
  assert.equal(p.cattle.code, 'BC-000203')
  assert.equal(p.cattle.sex, 'Cái')
  assert.equal(p.cattle.herdEntryDate, '2026-06-01')
  assert.equal(p.adg90, 0.85)
  assert.equal(p.latestBcs, 3)
  assert.equal(p.nextWeighingDate, '2026-10-31')
  assert.equal(p.count, 2)
  assert.equal(p.records[0].measuredAt, '2026-10-01T08:00')
  assert.equal(p.latest?.kg, 420)
  // OTHER của backend = "ước lượng" ở màn hình; CORRECTED = hợp lệ + đã sửa.
  assert.equal(p.records[1].method, 'ESTIMATE')
  assert.equal(p.records[1].status, 'VALID')
  assert.equal(p.records[1].corrected, true)
  assert.equal(p.correctedCount, 1)

  assert.equal(p.cattle.exitPending, false)
})

// Lỗi phát hiện khi thử trên trình duyệt (16/11/2026): bò trên phiếu chết PENDING mất nút ghi cân mà không báo lý do.
test('R-08-10: hồ sơ tăng trưởng đọc lại cờ chờ xuất mỗi lần mở, không dùng kết quả resolve cũ', async () => {
  let pending = false
  const { transport, calls } = fakeTransport({
    '/api/farms/1/cattle/resolve': () => ({ ...resolve, cattle: { ...profile, entry: null, exitPending: pending } }),
    '/api/farms/1/cattle/203': { ...profile, entry: { source: 'PURCHASE', entryDate: '2026-06-01' } },
    '/api/farms/1/cattle/203/growth': summary,
  })
  const api = createGrowthBackend({ farmId: 1, transport, clock })
  assert.equal((await api.getProfile('BC-000203')).cattle.exitPending, false)
  pending = true
  const again = await api.getProfile('BC-000203')
  assert.equal(again.cattle.exitPending, true, 'phiếu chết vừa tạo thì lần mở sau phải thấy')
  assert.equal(again.cattle.herdEntryDate, '2026-06-01')
  assert.equal(calls.filter((c) => c.path === '/api/farms/1/cattle/203').length, 1, 'ngày nhập đàn chỉ đọc một lần')
})

test('TC-08-20: hộp thoại ghi nhận lấy người đo từ /members (userId, chỉ ACTIVE) và giờ trại hiện tại', async () => {
  const { transport } = fakeTransport({
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/members': [
      { id: 1, userId: 5, fullName: 'Trần Quốc Long', role: 'TECHNICIAN', status: 'ACTIVE' },
      { id: 2, userId: 6, fullName: 'Nghỉ việc', role: 'WORKER', status: 'REMOVED' },
    ],
  })
  const options = await createGrowthBackend({ farmId: 1, transport, clock }).formOptions('BC-000203')
  assert.deepEqual(options.members, [{ id: 5, name: 'Trần Quốc Long' }])
  assert.equal(options.now, '2026-11-09T10:00')
  assert.equal(options.cattle.penCode, 'A1')
})

test('TC-08-20 với A1 dạng {items, counts} (FE-03 D29): vẫn lấy người đo đang hoạt động theo userId', async () => {
  const { transport } = fakeTransport({
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/members': {
      farmName: 'Trại', timeZone: 'Asia/Ho_Chi_Minh', serviceStatus: 'ACTIVE', counts: { all: 2, managers: 1, technicians: 1 },
      items: [
        { id: 1, userId: 5, fullName: 'Trần Quốc Long', email: 'long@example.test', role: 'MANAGER', status: 'ACTIVE', joinedAt: '2024-05-02T02:00:00Z', version: 1, actions: [] },
        { id: 2, userId: 6, fullName: 'Lê Thị Mai', email: 'mai@example.test', role: 'TECHNICIAN', status: 'ACTIVE', joinedAt: '2025-01-02T02:00:00Z', version: 1, actions: [] },
      ],
    },
  })
  const options = await createGrowthBackend({ farmId: 1, transport, clock }).formOptions('BC-000203')
  assert.deepEqual(options.members, [{ id: 5, name: 'Trần Quốc Long' }, { id: 6, name: 'Lê Thị Mai' }])
})

test('TC-08-06: ghi nhận gửi Measurement đúng DTO, không gửi basis, có Idempotency-Key', async () => {
  let sent: Record<string, unknown> = {}
  let key: string | null = null
  const fetchImpl: typeof fetch = async (input, init) => {
    const url = String(input)
    if (url.endsWith('/api/csrf')) return Response.json({ token: 'csrf-ok' })
    if (url.includes('/cattle/resolve')) return Response.json(resolve)
    if (url.endsWith('/api/farms/1/context')) return Response.json({ id: 1, timeZone: 'Asia/Ho_Chi_Minh' })
    if (url.endsWith('/api/farms/1/cattle/203/growth') && init?.method === 'POST') {
      sent = JSON.parse(String(init.body))
      key = new Headers(init.headers).get('Idempotency-Key')
      return Response.json(record(9, '2026-11-09T00:30:00Z', 431.5, { method: 'TAPE', basis: 'ESTIMATED', heartGirthCm: 190, bodyLengthCm: 140 }), { status: 201 })
    }
    throw new Error(`Unexpected request: ${url}`)
  }
  const api = createGrowthBackend({ farmId: 1, transport: createBackendClient({ fetchImpl }), clock })
  const saved = await api.record('BC-000203', { measuredAt: '2026-11-09T07:30', measuredBy: 5, method: 'TAPE', heartGirthCm: 190, bodyLengthCm: 140, bcs: 3, note: 'Cân tháng 11' })

  assert.ok(key, 'thiếu Idempotency-Key')
  assert.equal(sent.measuredAt, '2026-11-09T07:30:00+07:00')
  assert.equal(sent.method, 'TAPE')
  assert.equal(sent.measuredBy, 5)
  assert.equal(sent.weightKg, null)
  assert.equal(sent.acknowledgedLargeChange, false)
  assert.equal(Object.hasOwn(sent, 'basis'), false)
  assert.equal(saved.basis, 'ESTIMATED')
  assert.equal(saved.weightKg, 431.5)
  assert.equal(saved.measuredAt, '2026-11-09T07:30')
})

test('TC-08-API05: phương pháp "ước lượng" gửi lên backend là OTHER', async () => {
  const { transport, calls } = fakeTransport({
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/cattle/203/growth': record(10, '2026-11-09T00:30:00Z', 400, { method: 'OTHER', basis: 'ESTIMATED' }),
  })
  const saved = await createGrowthBackend({ farmId: 1, transport, clock }).record('BC-000203', { measuredAt: '2026-11-09T07:30', method: 'ESTIMATE', weightKg: 400 })
  assert.equal((calls.find((c) => c.method === 'POST')!.body as Record<string, unknown>).method, 'OTHER')
  assert.equal(saved.method, 'ESTIMATE')
})

test('TC-08-07: MSG-FE08-04 đổi thành GrowthLargeChangeError; gửi lại kèm acknowledgedLargeChange', async () => {
  let attempt = 0
  const { transport, calls } = fakeTransport({
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/cattle/203/growth': (body: unknown) => {
      attempt += 1
      if (!(body as { acknowledgedLargeChange: boolean }).acknowledgedLargeChange) {
        throw new BackendError(422, { code: 'MSG-FE08-04', params: { new: 520, last: 420, date: '2026-10-01' } })
      }
      return record(11, '2026-11-09T00:30:00Z', 520)
    },
  })
  const api = createGrowthBackend({ farmId: 1, transport, clock })
  const command = { measuredAt: '2026-11-09T07:30', method: 'SCALE' as const, weightKg: 520 }
  await assert.rejects(api.record('BC-000203', command), (error: unknown) => {
    assert.ok(error instanceof GrowthLargeChangeError)
    assert.equal(error.newKg, 520)
    assert.equal(error.lastKg, 420)
    assert.equal(error.lastAt, '2026-10-01')
    return true
  })
  const saved = await api.record('BC-000203', { ...command, acknowledgedLargeChange: true })
  assert.equal(saved.weightKg, 520)
  assert.equal(attempt, 2)
  assert.equal((calls.at(-1)!.body as Record<string, unknown>).acknowledgedLargeChange, true)
})

test('TC-08-01/02: lỗi trường của backend hiện đúng ô (COM-10 field, MSG-FE08-02)', async () => {
  const failWith = (body: unknown) => fakeTransport({
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/cattle/203/growth': () => { throw new BackendError(400, body) },
  }).transport
  // Lệnh hợp lệ ở frontend để đi tới backend; backend vẫn có thể từ chối (ví dụ thang BCS của trại khác).
  const cmd = { measuredAt: '2026-11-09T07:30', method: 'SCALE' as const, weightKg: 500 }

  await assert.rejects(createGrowthBackend({ farmId: 1, transport: failWith({ code: 'COM-10', params: { field: 'weightKg' } }), clock }).record('BC-000203', cmd),
    (error: unknown) => error instanceof GrowthValidationError && Boolean(error.fields.weightKg))
  await assert.rejects(createGrowthBackend({ farmId: 1, transport: failWith({ code: 'MSG-FE08-02' }), clock }).record('BC-000203', { ...cmd, weightKg: undefined, bcs: 3 }),
    (error: unknown) => error instanceof GrowthValidationError && Boolean(error.fields.form))
  await assert.rejects(createGrowthBackend({ farmId: 1, transport: failWith({ code: 'COM-02', message: 'Không có quyền' }), clock }).record('BC-000203', cmd),
    (error: unknown) => error instanceof BackendError && error.code === 'COM-02', 'lỗi khác giữ nguyên để màn hình hiện thông báo chung')
})

test('TC-08-01/02/05/10: kiểm tra trường ngay ở frontend, không gửi lệnh sai lên backend', async () => {
  const { transport, calls } = fakeTransport({ '/api/farms/1/cattle/resolve': resolve, '/api/farms/1/cattle/203': { id: 203, entry: { entryDate: '2026-06-01' } } })
  const api = createGrowthBackend({ farmId: 1, transport, clock })
  const fields = async (cmd: Parameters<typeof api.record>[1]) => {
    try { await api.record('BC-000203', cmd); return {} } catch (error) { assert.ok(error instanceof GrowthValidationError, String(error)); return error.fields }
  }
  assert.ok((await fields({ measuredAt: '2026-11-09T07:30' })).form, 'thiếu cả cân và BCS (MSG-FE08-02)')
  assert.ok((await fields({ measuredAt: '2026-11-09T07:30', method: 'SCALE', weightKg: 0 })).weightKg, 'cân 0 kg')
  assert.ok((await fields({ measuredAt: '2026-11-09T07:30', method: 'SCALE', weightKg: 1500.5 })).weightKg, 'cân > 1.500 kg')
  assert.ok((await fields({ measuredAt: '2026-11-09T07:30', method: 'SCALE', weightKg: 300.25 })).weightKg, 'quá 1 chữ số thập phân')
  assert.ok((await fields({ measuredAt: '2026-11-09T07:30', weightKg: 300 })).method, 'có cân thì bắt buộc phương pháp')
  assert.ok((await fields({ measuredAt: '2026-11-09T07:30', bcs: 3.2 })).bcs, 'BCS ngoài thang 0,5')
  assert.ok((await fields({ measuredAt: '2026-11-09T07:30', method: 'TAPE', heartGirthCm: 40, bodyLengthCm: 140 })).heartGirthCm, 'vòng ngực < 50 cm')
  assert.ok((await fields({ measuredAt: '2026-11-10T12:00', bcs: 3 })).measuredAt, 'thời điểm ở tương lai')
  assert.ok((await fields({ measuredAt: '2026-05-01T08:00', bcs: 3 })).measuredAt, 'trước ngày nhập đàn (MSG-COM-15)')
  assert.ok((await fields({ measuredAt: '2026-11-09T07:30', bcs: 3, note: 'x'.repeat(501) })).note, 'ghi chú > 500 ký tự')
  assert.equal(calls.filter((c) => c.method !== 'GET').length, 0, 'không gửi lệnh ghi khi còn lỗi')
  // D43: ghi chú không bắt buộc, chỉ chặn khi quá 500 ký tự.
  await assert.rejects(api.correct('BC-000203', 2, { action: 'EXCLUDE', reason: 'x'.repeat(501), expectedVersion: 0 }), (error: unknown) => error instanceof GrowthValidationError && Boolean(error.fields.reason))
})

test('TC-08-13: sửa bản ghi gửi Measurement đầy đủ, lý do và expectedVersion', async () => {
  const { transport, calls } = fakeTransport({
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/cattle/203/growth': summary,
    '/api/farms/1/cattle/203/growth/2/correction': record(2, '2026-10-01T01:00:00Z', 425, { version: 1, status: 'CORRECTED' }),
  })
  const api = createGrowthBackend({ farmId: 1, transport, clock })
  await api.getProfile('BC-000203')
  const saved = await api.correct('BC-000203', 2, { action: 'CORRECT', reason: 'Nhập nhầm', expectedVersion: 0, values: { measuredAt: '2026-10-01T08:00', method: 'SCALE', weightKg: 425 } })

  const sent = calls.at(-1)!
  assert.equal(sent.method, 'POST')
  const body = sent.body as { action: string; reason: string; expectedVersion: number; values: Record<string, unknown> }
  assert.equal(body.action, 'CORRECT')
  assert.equal(body.reason, 'Nhập nhầm')
  assert.equal(body.expectedVersion, 0)
  assert.equal(body.values.measuredAt, '2026-10-01T08:00:00+07:00')
  assert.equal(body.values.weightKg, 425)
  assert.equal(body.values.bcs, 3, 'giữ BCS cũ khi người dùng không sửa trường này')
  assert.equal(body.values.measuredBy, 5)
  assert.equal(saved.corrected, true)
  assert.equal(saved.version, 1)
})

test('TC-08-15: loại trừ không gửi values; xung đột version giữ nguyên lỗi backend', async () => {
  const { transport, calls } = fakeTransport({
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/cattle/203/growth/2/correction': (body: unknown) => {
      if ((body as { expectedVersion: number }).expectedVersion !== 1) throw new BackendError(409, { code: 'COM-05' })
      return record(2, '2026-10-01T01:00:00Z', 420, { version: 2, status: 'EXCLUDED' })
    },
  })
  const api = createGrowthBackend({ farmId: 1, transport, clock })
  await assert.rejects(api.correct('BC-000203', 2, { action: 'EXCLUDE', reason: 'Cân lỗi', expectedVersion: 0 }),
    (error: unknown) => error instanceof BackendError && error.status === 409)
  const saved = await api.correct('BC-000203', 2, { action: 'EXCLUDE', reason: 'Cân lỗi', expectedVersion: 1 })
  assert.equal((calls.at(-1)!.body as { values: unknown }).values, null)
  assert.equal(saved.status, 'EXCLUDED')
})

test('R-08-03 (backend thật): /cattle/resolve trả entry = null → ngày nhập đàn đọc từ /cattle/{id}', async () => {
  const { transport, calls } = fakeTransport({
    // Response thật của /cattle/resolve: cattle không có thông tin nhập đàn.
    '/api/farms/1/cattle/resolve': { ...resolve, cattle: { ...profile, entry: null } },
    '/api/farms/1/cattle/203': { ...profile, entry: { source: 'PURCHASE', entryDate: '2026-08-01', weightKg: 300 } },
    '/api/farms/1/members': [],
  })
  const api = createGrowthBackend({ farmId: 1, transport, clock })
  const options = await api.formOptions('BC-000203')
  assert.equal(options.cattle.herdEntryDate, '2026-08-01')
  await api.formOptions('BC-000203')
  assert.equal(calls.filter((c) => c.path === '/api/farms/1/cattle/203').length, 1, 'đọc hồ sơ chi tiết một lần rồi dùng lại')
})

test('R-08-03 (backend thật): resolve đã có ngày nhập đàn thì không đọc thêm /cattle/{id}', async () => {
  const { transport, calls } = fakeTransport({ '/api/farms/1/cattle/resolve': resolve, '/api/farms/1/members': [] })
  const options = await createGrowthBackend({ farmId: 1, transport, clock }).formOptions('BC-000203')
  assert.equal(options.cattle.herdEntryDate, '2026-06-01')
  assert.equal(calls.some((c) => c.path === '/api/farms/1/cattle/203'), false)
})

test('TC-08-04 (backend thật): MSG-COM-15 / MSG-COM-07 hiện dưới ô Thời điểm đo bằng tiếng Việt', async () => {
  const failWith = (body: unknown) => fakeTransport({
    '/api/farms/1/cattle/resolve': resolve,
    '/api/farms/1/cattle/203/growth': () => { throw new BackendError(422, body) },
  }).transport
  const cmd = { measuredAt: '2026-11-09T07:30', method: 'SCALE' as const, weightKg: 300 }
  await assert.rejects(
    createGrowthBackend({ farmId: 1, transport: failWith({ code: 'MSG-COM-15', params: { date: '2026-08-01' }, message: 'The time cannot be earlier than the herd entry date (2026-08-01).' }), clock }).record('BC-000203', cmd),
    (error: unknown) => error instanceof GrowthValidationError && error.fields.measuredAt === 'Thời điểm không được trước ngày nhập đàn (01/08/2026).')
  await assert.rejects(
    createGrowthBackend({ farmId: 1, transport: failWith({ code: 'MSG-COM-07', params: {}, message: 'The time cannot be in the future.' }), clock }).record('BC-000203', cmd),
    (error: unknown) => error instanceof GrowthValidationError && error.fields.measuredAt === 'Thời điểm đo không được ở tương lai.')
})
