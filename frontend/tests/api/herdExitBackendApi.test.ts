import assert from 'node:assert/strict'
import test from 'node:test'
import { createHerdExitBackendApi, type BackendTransport } from '../../src/features/herd-exit/api/herdExitBackendApi'
import { mapVoucher } from '../../src/features/herd-exit/api/herdExitMapper'

test('exit payments preserve identities and void metadata; amountCollected takes precedence over deposit', () => {
  const mapped = mapVoucher({ totalReceivable: 10000000, depositCollected: 5000000, amountCollected: 2000000, outstanding: 8000000, payments: [
    { id: 21, version: 0, status: 'VOIDED', paymentDate: '2026-10-20', amount: 3000000, recordedByName: 'An', method: 'CASH', note: 'Đợt đầu', voidReason: 'Nhập nhầm', voidedAt: '2026-11-22T18:05:00Z' },
    { amount: 2000000 },
  ] })
  assert.equal(mapped.collected, 2000000); assert.equal(mapped.due, 8000000)
  const [voided, legacy] = mapped.detail!.payments!
  assert.deepEqual([voided.id, voided.version, voided.status, voided.by, voided.note, voided.voidReason, voided.voidedAt], [21, 0, 'VOIDED', 'An', 'Đợt đầu', 'Nhập nhầm', '2026-11-22T18:05:00Z'])
  assert.equal(legacy.status, 'RECORDED'); assert.equal(legacy.id, undefined); assert.equal(legacy.version, undefined)
  assert.equal(mapVoucher({}).collected, undefined)
})
test('exit payment void uses the payment snapshot, trimmed reason, farm path and stable intent key', async () => {
  const calls: Array<{ path: string; body: unknown; key?: string }> = []
  const api = createHerdExitBackendApi({ farmId: 9, transport: {
    farmPath: (farm, path = '') => `/api/farms/${farm}${path}`,
    get: async () => { throw new Error('No eager snapshot refresh') },
    command: async (path, body, options) => { calls.push({ path, body, key: options?.key }); return { payment: { id: 21, status: 'VOIDED', version: 1 }, summary: { total: 10000000, paid: 2000000, outstanding: 8000000 } } },
  } })
  const result = await api.voidPayment(21, { reason: '  Thu nhầm  ', version: 0 })
  await api.voidPayment(21, { version: 0, reason: 'Thu nhầm' })
  await api.voidPayment(21, { reason: 'Khác', version: 0 })
  await api.voidPayment(22, { reason: 'Thu nhầm', version: 0 })
  await api.voidPayment(21, { reason: 'Thu nhầm', version: 1 })
  assert.equal(calls[0].path, '/api/farms/9/payments/21/void')
  assert.deepEqual(calls[0].body, { reason: 'Thu nhầm', version: 0 })
  assert.match(calls[0].key!, /^beefcare-voucher-payment-void-/)
  assert.equal(calls[0].key, calls[1].key)
  for (const call of calls.slice(2)) assert.notEqual(call.key, calls[0].key)
  assert.equal(result.payment.status, 'VOIDED'); assert.equal(result.summary.paid, 2000000)
  await assert.rejects(() => api.voidPayment(21, { reason: 'Thu nhầm', version: undefined }), /phiên bản/)
  assert.equal(calls.length, 5)
})

test('exit backend creates a buyer as an active BUYER trading partner', async () => {
  const calls: Array<{ path: string; body: unknown; method?: string; key?: string }> = []
  const api = createHerdExitBackendApi({ farmId: 9, transport: {
    farmPath: (farm, path = '') => `/api/farms/${farm}${path}`,
    get: async () => [],
    command: async (path, body, options) => {
      calls.push({ path, body, method: options?.method, key: options?.key })
      return { id: 42, name: 'Lò mổ mới', phone: '0900', status: 'ACTIVE', version: 0 }
    },
  } })
  const buyer = await api.saveBuyer({ name: '  Lò mổ mới  ', phone: ' 0900 ', area: ' Ba Vì ' }, { key: 'buyer-key-1' })
  assert.deepEqual(calls, [{ path: '/api/farms/9/trading-partners', method: 'POST', key: 'buyer-key-1', body: { name: 'Lò mổ mới', phone: '0900', area: 'Ba Vì', note: '', seller: false, buyer: true, supplier: false } }])
  assert.deepEqual(buyer, { id: '42', name: 'Lò mổ mới', phone: '0900', area: '', note: '', active: true, version: 0 })
})

const voucher = (status = 'DRAFT') => ({
  id: 61, code: 'PX-2026-0061', exitType: 'SALE', status, exitDate: '2026-10-29', buyer: { id: 8, name: 'Lò mổ Hà Đông' },
  destination: null, transportCertNo: 'VC-61', vehiclePlate: '30H-12345', note: 'Bán lứa 1', pricingBasis: 'PER_KG',
  deductions: 200000, depositCollected: 1000000, cattleCount: 1, totalWeightKg: 410, cattleAmount: 32800000,
  totalAmount: 32600000, paidAmount: 1000000, outstandingAmount: 31600000, version: 5,
  lines: [{ id: 71, cattleId: 301, cattleCode: 'BC-000301', earTagNumber: 'VN301', breedName: 'Brahman', sex: 'MALE', exitWeightKg: 410, lastPenCode: 'B1', lineAmount: 32800000 }],
  payments: [], documents: [], history: [],
})

test('exit void-check maps nullable last pens and server occupancy without fetching a replacement version', async () => {
  const gets: string[] = []
  const transport: BackendTransport = {
    farmPath: (id, suffix = '') => `/api/farms/${id}${suffix}`,
    command: async () => { throw new Error('No command expected') },
    get: async (path) => {
      gets.push(path)
      return { voucherId: 61, code: 'PX-61', version: 99, voidable: true, cattle: [
        { cattleId: 301, cattleCode: 'BC-301', lastPen: null, needsPenOverride: true },
        { cattleId: 302, cattleCode: 'BC-302', lastPen: { penId: 4, penCode: 'B4', active: true, freePlaces: 1 }, needsPenOverride: false },
      ], occupancyAfter: [{ penId: 4, penCode: 'B4', capacity: 10, before: 9, after: 10 }], message: { code: 'MSG-FE13-09', text: 'Chọn chuồng cho BC-301.' } }
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const result = await api.voidCheck('PX-61', 61)
  assert.deepEqual(gets, ['/api/farms/9/exit-vouchers/61/void-check'])
  assert.equal(result.version, 99)
  assert.equal(result.voidable, true)
  assert.equal(result.cattle[0].lastPen, null)
  assert.equal(result.cattle[0].needsPenOverride, true)
  assert.deepEqual(result.cattle[1].lastPen, { penId: 4, penCode: 'B4', active: true, freePlaces: 1 })
  assert.deepEqual(result.occupancyAfter, [{ penId: 4, penCode: 'B4', capacity: 10, before: 9, after: 10 }])
  assert.equal(result.message?.text, 'Chọn chuồng cho BC-301.')
})

test('exit void sends trimmed override/warning maps with the opened version and body-specific stable keys', async () => {
  const writes: Array<{ body: unknown; key?: string }> = []
  const transport: BackendTransport = {
    farmPath: (id, suffix = '') => `/api/farms/${id}${suffix}`,
    get: async () => { throw new Error('The opened backend id and version must be used') },
    command: async (_path, body, options) => { writes.push({ body, key: options?.key }); return { voucher: voucher('VOIDED') } },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const input = { reason: '  Trả lại  ', backendId: 61, expectedVersion: 3, penOverrides: { '301': 4 }, warningReasons: { '301': '  Nhận tạm  ', '302': '  ' } }
  await api.voidVoucher('PX-61', input)
  await api.voidVoucher('PX-61', input)
  await api.voidVoucher('PX-61', { ...input, penOverrides: { '301': 5 } })
  await api.voidVoucher('PX-61', { ...input, warningReasons: { '301': 'Đã kiểm tra' } })
  assert.deepEqual(writes[0].body, { reason: 'Trả lại', expectedVersion: 3, penOverrides: { '301': 4 }, warningReasons: { '301': 'Nhận tạm' } })
  assert.equal(writes[0].key, writes[1].key)
  assert.notEqual(writes[0].key, writes[2].key)
  assert.notEqual(writes[0].key, writes[3].key)
})

test('exit void loads canonical pens and their current headcounts', async () => {
  const gets: string[] = []
  const api = createHerdExitBackendApi({ farmId: 9, transport: {
    farmPath: (id, suffix = '') => `/api/farms/${id}${suffix}`,
    get: async (path) => { gets.push(path); return { pens: [{ id: 4, code: 'B4', name: 'Chuồng 4', headcount: 9, capacity: 10, status: 'ACTIVE' }, { id: 5, code: 'B5', headcount: 0, capacity: 10, status: 'INACTIVE' }] } },
    command: async () => undefined,
  } })
  const result = await api.listPens()
  assert.deepEqual(gets, ['/api/farms/9/pens'])
  assert.deepEqual(result[0], { id: 4, code: 'B4', name: 'Chuồng 4', count: 9, capacity: 10, status: 'ACTIVE', cows: [] })
  assert.equal(result[1].status, 'INACTIVE')
})

test('exit backend resolves cattle and buyer ids before creating and confirming a sale', async () => {
  const calls: Array<{ method: string; path: string; body?: unknown }> = []
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      calls.push({ method: 'GET', path })
      if (path.includes('/trading-partners')) return [{ id: 8, name: 'Lò mổ Hà Đông' }]
      if (path.endsWith('/selectable-cattle')) return [{ cattleId: 301, cattleCode: 'BC-000301' }]
      throw new Error(`Unexpected GET ${path}`)
    },
    command: async (path, body, options) => {
      calls.push({ method: options?.method ?? 'POST', path, body })
      return path.endsWith('/confirm') ? { voucher: voucher('CONFIRMED') } : voucher('DRAFT')
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const saved = await api.save({
    record: {
      date: '2026-10-29', type: 'Bán', status: 'Đã xuất', who: 'Lò mổ Hà Đông',
      draft: { buyerId: 'b1', quarantine: 'VC-61', plate: '30H-12345', note: 'Bán lứa 1', pricing: 'kg', deduction: 200000, collected: 1000000, method: 'Chuyển khoản', dueDate: '2026-11-05' },
    },
    cattleRows: [{ code: 'BC-000301', weight: 410, estimated: false, unitPrice: 80000 }],
  })

  assert.equal(saved.id, 'PX-2026-0061')
  assert.equal(saved.status, 'Đã xuất')
  const create = calls.find((call) => call.method === 'POST' && call.path.endsWith('/exit-vouchers'))
  assert.deepEqual(create?.body, {
    exitType: 'SALE', exitDate: '2026-10-29', buyerId: 8, destination: null, transportCertNo: 'VC-61', vehiclePlate: '30H-12345', note: 'Bán lứa 1',
    lossKind: null, deathCause: null, carcassDisposal: null, pricingBasis: 'PER_KG', deductions: 200000, depositCollected: 1000000,
    paymentMethod: 'BANK_TRANSFER', collectionDueDate: '2026-11-05', lines: [{ cattleId: 301, exitWeightKg: 410, weightBasis: 'MEASURED', unitPrice: 80000 }], expectedVersion: null,
  })
  assert.deepEqual(calls.at(-1), { method: 'POST', path: '/api/farms/9/exit-vouchers/61/confirm', body: { acknowledged: true, expectedVersion: 5 } })
})

test('exit backend preserves per-head pricing and maps persisted per-head drafts', async () => {
  const writes: Array<{ path: string; body: unknown }> = []
  const perHeadVoucher = { ...voucher('DRAFT'), pricingBasis: 'PER_HEAD', lines: [{ ...voucher('DRAFT').lines[0], unitPrice: 8500000 }] }
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [perHeadVoucher] }
      if (path.endsWith('/attachments')) return []
      if (path.endsWith('/selectable-cattle')) return [{ cattleId: 301, cattleCode: 'BC-000301' }]
      if (path.includes('/trading-partners')) return [{ id: 8, name: 'Lò mổ Hà Đông' }]
      return perHeadVoucher
    },
    command: async (path, body) => { writes.push({ path, body }); return { voucher: { ...perHeadVoucher, version: 6 } } },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })

  const loaded = await api.get('PX-2026-0061')
  await api.save({
    id: 'PX-2026-0061', expectedVersion: 5, record: { status: 'Nháp', type: 'Bán', date: '2026-10-29', draft: { pricing: 'con' } },
    cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 410, unitPrice: 8500000, estimated: false }],
  })

  assert.equal(loaded.draft?.pricing, 'con')
  assert.equal((writes[0]?.body as Record<string, unknown>)?.pricingBasis, 'PER_HEAD')
})

test('a per-head cull can be saved with a buyer and no recorded weight', async () => {
  let savedBody: unknown
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async () => [],
    command: async (_path, body) => {
      savedBody = body
      return { ...voucher(), exitType: 'CULL', pricingBasis: 'PER_HEAD' }
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  await api.save({
    record: { date: '2026-10-29', type: 'Loại thải', status: 'Nháp', draft: { buyerId: '8', pricing: 'con' } },
    cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 0, estimated: false, unitPrice: 8500000 }],
  })

  const body = savedBody as Record<string, unknown>
  assert.equal(body.exitType, 'CULL')
  assert.equal(body.buyerId, 8)
  assert.deepEqual(body.lines, [{ cattleId: 301, exitWeightKg: null, weightBasis: null, unitPrice: 8500000 }])
})

test('exit backend preserves an OTHER MISSING loss when reopening and saving a draft', async () => {
  const missingVoucher = {
    ...voucher('DRAFT'), exitType: 'OTHER', loss: true, lossKind: 'MISSING', deathCause: 'Báo mất tích', lines: [{ ...voucher('DRAFT').lines[0], penCode: 'C9' }],
  }
  const commands: Array<{ path: string; body: unknown }> = []
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [missingVoucher] }
      if (path.endsWith('/attachments')) return []
      if (path.endsWith('/selectable-cattle')) return [{ cattleId: 301, cattleCode: 'BC-000301' }]
      return missingVoucher
    },
    command: async (path, body) => { commands.push({ path, body }); return { voucher: missingVoucher } },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const loaded = await api.get('PX-2026-0061')
  assert.equal(loaded.type, 'Chết / mất')
  assert.equal(loaded.detail?.lossType, 'Mất tích')

  await api.save({
    id: loaded.id, expectedVersion: loaded.version,
    record: { status: 'Nháp', type: 'Khác', date: loaded.date, detail: { ...loaded.detail, lossType: loaded.detail?.lossType } },
    cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 410, estimated: false, unitPrice: 0 }],
  })

  assert.equal((commands[0]?.body as Record<string, unknown>)?.exitType, 'OTHER')
  assert.equal((commands[0]?.body as Record<string, unknown>)?.lossKind, 'MISSING')
})

test('exit backend sends explicit DIED loss fields and keeps MISSING as OTHER', async () => {
  const bodies: Array<Record<string, unknown>> = []
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => path.includes('/trading-partners') ? [] : path.endsWith('/selectable-cattle') ? [{ cattleId: 301, cattleCode: 'BC-000301' }] : [],
    command: async (_path, body) => { bodies.push(body as Record<string, unknown>); return voucher('DRAFT') },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  await api.save({ record: { date: '2026-10-29', type: 'Chết / mất', status: 'Nháp', draft: { lossKind: 'DIED', deathCause: 'Bệnh', carcassDisposal: 'Tiêu hủy', note: 'Bệnh' } }, cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 0, estimated: false, unitPrice: 0 }] })
  assert.equal(bodies[0]?.exitType, 'DEATH')
  assert.equal(bodies[0]?.lossKind, 'DIED')
  assert.equal(bodies[0]?.deathCause, 'Bệnh')
  assert.equal(bodies[0]?.carcassDisposal, 'Tiêu hủy')

  await api.save({ record: { date: '2026-10-29', type: 'Chết / mất', status: 'Nháp', draft: { lossKind: 'MISSING', deathCause: 'Không tìm thấy', note: 'Không tìm thấy' } }, cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 0, estimated: false, unitPrice: 0 }] })
  assert.equal(bodies[1]?.exitType, 'OTHER')
  assert.equal(bodies[1]?.lossKind, 'MISSING')
  assert.equal(bodies[1]?.carcassDisposal, null)
})

test('pending health-sourced loss keeps the authoritative backend loss kind when the screen is stale', async () => {
  const pending = {
    ...voucher('PENDING'), exitType: 'DEATH', loss: true, lossKind: 'DIED', deathCause: 'Ca nguồn',
    sourceHealthCase: { id: 77, label: 'HC-77' }, lines: [{ ...voucher('PENDING').lines[0], penCode: 'C9' }],
  }
  let savedBody: Record<string, unknown> | undefined
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [pending] }
      if (path.endsWith('/attachments')) return []
      if (path.endsWith('/selectable-cattle')) return [{ cattleId: 301, cattleCode: 'BC-000301' }]
      if (path.includes('/trading-partners')) return []
      return pending
    },
    command: async (_path, body) => { savedBody = body as Record<string, unknown>; return { voucher: pending } },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const loaded = await api.get('PX-2026-0061')
  assert.equal(loaded.detail?.sourceHealthCaseId, 77)
  assert.equal(loaded.detail?.lossKind, 'DIED')

  await api.save({
    id: loaded.id, expectedVersion: loaded.version,
    record: { status: 'Nháp', type: 'Chết / mất', date: loaded.date, detail: { ...loaded.detail, lossType: 'Mất tích' } },
    cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 410, estimated: false, unitPrice: 0 }],
  })
  assert.equal(savedBody?.exitType, 'DEATH')
  assert.equal(savedBody?.lossKind, 'DIED')
})

test('exit backend maps an OTHER MISSING loss kind to the UI loss label', async () => {
  const missingVoucher = { ...voucher('DRAFT'), exitType: 'OTHER', loss: true, lossKind: 'MISSING', deathCause: 'Báo mất tích' }
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => path.endsWith('/exit-vouchers') ? { vouchers: [missingVoucher] } : path.endsWith('/attachments') ? [] : missingVoucher,
    command: async () => ({ voucher: missingVoucher }),
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })

  const loaded = await api.get('PX-2026-0061')

  assert.equal(loaded.detail?.lossType, 'Mất tích')
  assert.equal(loaded.detail?.disposal, '')
})

test('exit backend keeps backend selectable cattle DTOs and defaults their unit price to zero', async () => {
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => path.endsWith('/selectable-cattle') ? [{
      cattleId: 991, cattleCode: 'BC-BACKEND-ONLY', earTagNumber: 'TAG-991', breedName: 'Brahman', sex: 'FEMALE', ageMonths: 31,
      herdGroup: 'BREEDING_FEMALES', lifeStage: 'ADULT', penCode: 'C9',
      latestWeight: { weightKg: 512, basis: 'MEASURED', date: '2026-10-28' }, withdrawalEndDate: '2026-11-03', openCaseId: 77,
    }] : [],
    command: async () => ({}),
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })

  assert.deepEqual(await api.selectableCattle(), [{
    code: 'BC-BACKEND-ONLY', backendId: 991, tag: 'TAG-991', breed: 'Brahman', sex: 'Cái', age: '31 tháng', group: 'Bò cái sinh sản', groupKey: 'BREEDING_FEMALES', stage: 'Bò trưởng thành', stageKey: 'ADULT', barn: 'C9',
    weight: 512, weightNote: 'cân 28/10/2026', estimated: false, unitPrice: 0, withdrawalUntil: '2026-11-03', openCase: 'HC-77',
  }])
})

test('exit backend records collection using ISO date, backend id and version', async () => {
  const commands: Array<{ path: string; body: unknown }> = []
  const keys: Array<string | undefined> = []
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => path.endsWith('/exit-vouchers')
      ? { vouchers: [{ id: 61, code: 'PX-2026-0061', exitType: 'SALE', status: 'CONFIRMED', exitDate: '2026-10-29', cattleCount: 1, totalWeightKg: 410, totalAmount: 32600000, outstandingAmount: 31600000, version: 5 }] }
      : voucher('CONFIRMED'),
    command: async (path, body, options) => { commands.push({ path, body }); keys.push(options?.key); return voucher('CONFIRMED') },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  await api.recordPayment('PX-2026-0061', { date: '2026-10-30', amount: 500000, method: 'Chuyển khoản', ref: 'MB-01', note: 'Đợt 2' }, { voucherVersion: 5 })
  assert.deepEqual(commands[0], {
    path: '/api/farms/9/vouchers/exit/61/payments',
    body: { paymentDate: '2026-10-30', amount: 500000, method: 'BANK_TRANSFER', reference: 'MB-01', note: 'Đợt 2', voucherVersion: 5 },
  })
  assert.ok(keys[0])
  assert.match(keys[0]!, /^beefcare-exit-collection-/)
  await api.recordPayment('PX-2026-0061', { date: '2026-10-30', amount: 500000, method: 'Chuyển khoản', ref: '', note: '' }, { voucherVersion: 5 })
  assert.deepEqual(commands[1]?.body, { paymentDate: '2026-10-30', amount: 500000, method: 'BANK_TRANSFER', reference: null, note: null, voucherVersion: 5 })
  assert.ok(keys[1])
})

test('exit backend void and dismiss commands keep the backend id and version', async () => {
  const commands: Array<{ path: string; body: unknown }> = []
  const keys: Array<string | undefined> = []
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async () => ({ vouchers: [{ id: 61, code: 'PX-2026-0061', exitType: 'SALE', status: 'CONFIRMED', exitDate: '2026-10-29', cattleCount: 1, version: 5 }] }),
    command: async (path, body, options) => {
      commands.push({ path, body })
      keys.push(options?.key)
      return path.endsWith('/dismiss')
        ? { voucher: voucher('DISMISSED'), message: { code: 'MSG-FE13-10', text: 'Đã bác phiếu PX-2026-0061. BC-1 vẫn ở trong đàn; ca HC-7 đã mở lại.' } }
        : { voucher: voucher('VOIDED'), message: { code: 'MSG-FE13-05', text: 'Đã hủy phiếu PX-2026-0061.' }, reviewList: [{ cattleId: 7, cattleCode: 'BC-1', cancelledDoseIds: [1, 2], cancelledReminderIds: [3], closedCaseIds: [], closedPregnancyId: null, pendingCalfIds: [] }] }
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const voided = await api.voidVoucher('PX-2026-0061', { reason: 'Khách trả lại', expectedVersion: 5 })
  assert.equal(voided.voucher.status, 'Đã hủy')
  assert.equal(voided.message, 'Đã hủy phiếu PX-2026-0061.')
  assert.deepEqual(voided.reviewList, [{ cattleId: 7, cattleCode: 'BC-1', cancelledDoseIds: [1, 2], cancelledReminderIds: [3], closedCaseIds: [], closedPregnancyId: null, pendingCalfIds: [] }])
  const dismissed = await api.dismissVoucher('PX-2026-0061', 'Ca sức khỏe sai', 9)
  assert.equal(dismissed.voucher.status, 'Đã bác')
  assert.match(dismissed.message, /ca HC-7 đã mở lại/)
  assert.deepEqual(commands, [
    { path: '/api/farms/9/exit-vouchers/61/void', body: { reason: 'Khách trả lại', penOverrides: {}, warningReasons: {}, expectedVersion: 5 } },
    { path: '/api/farms/9/exit-vouchers/61/dismiss', body: { reason: 'Ca sức khỏe sai', expectedVersion: 9 } },
  ])
  assert.match(keys[0]!, /^beefcare-exit-void-/)
  assert.match(keys[1]!, /^beefcare-exit-dismiss-/)
})

test('exit backend persists the loaded draft type, uploads documents, then confirms', async () => {
  const calls: Array<{ method: string; path: string; body?: unknown }> = []
  const draft = voucher('DRAFT')
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      calls.push({ method: 'GET', path })
      if (path.endsWith('/exit-vouchers')) return { vouchers: [draft] }
      if (path.endsWith('/attachments')) return []
      if (path.endsWith('/selectable-cattle')) return [{ cattleId: 301, cattleCode: 'BC-000301' }]
      if (path.includes('/trading-partners')) return [{ id: 8, name: 'Lò mổ Hà Đông' }]
      return draft
    },
    command: async (path, body, options) => {
      calls.push({ method: options?.method ?? 'POST', path, body })
      if (path.endsWith('/attachments')) return { id: 901, contentType: 'application/pdf', fileSize: 12, originalFilename: 'hop-dong.pdf' }
      if (path.endsWith('/confirm')) return { voucher: { ...draft, status: 'CONFIRMED', version: 7 } }
      return { voucher: { ...draft, version: 6 } }
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const file = new File(['%PDF-1.4'], 'hop-dong.pdf', { type: 'application/pdf' })
  await api.save({
    id: 'PX-2026-0061', expectedVersion: 5,
    record: { type: 'Bán', status: 'Đã xuất', date: '2026-10-29', who: 'Lò mổ Hà Đông', draft: { pricing: 'con' } },
    cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 410, estimated: false, unitPrice: 80000 }],
    documents: [file],
  })

  const writes = calls.filter((call) => call.method !== 'GET')
  assert.equal(writes[0]?.method, 'PUT')
  assert.equal(writes[0]?.path, '/api/farms/9/exit-vouchers/61')
  assert.equal((writes[0]?.body as Record<string, unknown>)?.exitType, 'SALE')
  assert.equal((writes[0]?.body as Record<string, unknown>)?.pricingBasis, 'PER_HEAD')
  assert.equal(writes[1]?.path, '/api/farms/9/exit-vouchers/61/attachments')
  assert.ok(writes[1]?.body instanceof FormData)
  assert.equal(writes[2]?.path, '/api/farms/9/exit-vouchers/61/confirm')
})

test('exit backend maps attachment metadata and downloads private bytes through the transport', async () => {
  const attachment = { id: 901, contentType: 'image/jpeg', fileSize: 18, originalFilename: 'anh-bo.jpg' }
  const bytes = new Blob(['private image'], { type: 'image/jpeg' })
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [{ ...voucher('CONFIRMED'), status: 'CONFIRMED' }] }
      if (path.endsWith('/attachments')) return [attachment]
      if (path.endsWith('/attachments/901')) return bytes
      if (path.includes('/trading-partners') || path.endsWith('/selectable-cattle')) return []
      return voucher('CONFIRMED')
    },
    command: async () => voucher('CONFIRMED'),
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const loaded = await api.get('PX-2026-0061')
  assert.deepEqual(loaded.detail?.docs, [{ id: 901, ext: 'JPG', name: 'anh-bo.jpg', size: 18, url: '/api/farms/9/exit-vouchers/61/attachments/901' }])
  assert.equal(await api.downloadAttachment('PX-2026-0061', 901), bytes)
})

test('exit backend loads the persisted voucher checks with per-cattle warning messages', async () => {
  const requests: string[] = []
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      requests.push(path)
      if (path.endsWith('/exit-vouchers')) return { vouchers: [{ ...voucher('DRAFT'), status: 'DRAFT' }] }
      if (path.endsWith('/checks')) return {
        voucherId: 61, code: 'PX-2026-0061', version: 5, exitDate: '2026-10-29',
        cattle: [{ cattleId: 301, cattleCode: 'BC-000301', penId: 11, penCode: 'B1', hasWarnings: true, messages: [{ code: 'MSG-FE13-07', text: 'Ngưng giết mổ đến 31/10/2026' }] }],
        occupancy: [{ penId: 11, penCode: 'B1', capacity: 10, before: 1, after: 0 }],
      }
      throw new Error(`Unexpected GET ${path}`)
    },
    command: async () => voucher('DRAFT'),
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })

  const result = await api.checks('PX-2026-0061')

  assert.equal(requests.at(-1), '/api/farms/9/exit-vouchers/61/checks')
  assert.equal(result.cattle[0]?.cattleCode, 'BC-000301')
  assert.deepEqual(result.cattle[0]?.messages, [{ code: 'MSG-FE13-07', text: 'Ngưng giết mổ đến 31/10/2026' }])
  assert.equal(result.cattle[0]?.hasWarnings, true)
})

test('exit backend confirms the exact checks version with acknowledgement', async () => {
  const writes: Array<{ path: string; body: unknown; options?: unknown }> = []
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [{ ...voucher('DRAFT'), status: 'DRAFT', version: 8 }] }
      return voucher('DRAFT')
    },
    command: async (path, body, options) => {
      writes.push({ path, body, options })
      return { voucher: { ...voucher('CONFIRMED'), status: 'CONFIRMED', version: 9 } }
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })

  await api.confirm('PX-2026-0061', 8)

  assert.deepEqual(writes, [{
    path: '/api/farms/9/exit-vouchers/61/confirm',
    body: { acknowledged: true, expectedVersion: 8 },
    options: { key: writes[0]?.options && (writes[0].options as { key?: string }).key },
  }])
  assert.ok((writes[0]?.options as { key?: string }).key)
  assert.ok(((writes[0]?.options as { key: string }).key).length <= 128)
})

test('exit backend stops before confirmation when a document upload fails', async () => {
  const writes: string[] = []
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [{ ...voucher('DRAFT'), status: 'DRAFT' }] }
      if (path.endsWith('/attachments')) return []
      if (path.endsWith('/selectable-cattle')) return [{ cattleId: 301, cattleCode: 'BC-000301' }]
      if (path.includes('/trading-partners')) return [{ id: 8, name: 'Lò mổ Hà Đông' }]
      return voucher('DRAFT')
    },
    command: async (path) => {
      writes.push(path)
      if (path.endsWith('/attachments')) throw new Error('upload failed')
      return { voucher: { ...voucher('DRAFT'), version: 6 } }
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  await assert.rejects(api.save({
    id: 'PX-2026-0061', expectedVersion: 5, record: { status: 'Đã xuất', type: 'Bán', date: '2026-10-29' },
    cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 410, unitPrice: 80000, estimated: false }],
    documents: [new File(['%PDF'], 'fail.pdf', { type: 'application/pdf' })],
  }), /upload failed/)
  assert.deepEqual(writes, ['/api/farms/9/exit-vouchers/61', '/api/farms/9/exit-vouchers/61/attachments'])
})

test('exit backend retries a partial upload without re-uploading the attachment that already succeeded', async () => {
  const writes: Array<{ path: string; body?: unknown; options?: unknown }> = []
  let uploadCount = 0
  let persisted = false
  let failSecond = true
  const first = new File(['1'], 'one.pdf', { type: 'application/pdf' })
  const second = new File(['2'], 'two.pdf', { type: 'application/pdf' })
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [{ ...voucher('DRAFT'), status: 'DRAFT', version: persisted ? 6 : 5 }] }
      if (path.endsWith('/attachments')) return persisted ? [{ id: 901, contentType: 'application/pdf', fileSize: 1, originalFilename: 'one.pdf' }] : []
      if (path.endsWith('/selectable-cattle')) return [{ cattleId: 301, cattleCode: 'BC-000301' }]
      if (path.includes('/trading-partners')) return [{ id: 8, name: 'Lò mổ Hà Đông' }]
      return { ...voucher('DRAFT'), version: persisted ? 6 : 5 }
    },
    command: async (path, body, options) => {
      writes.push({ path, body, options })
      if (path.endsWith('/attachments')) {
        uploadCount += 1
        if (uploadCount === 2 && failSecond) { failSecond = false; throw new Error('second upload failed') }
        persisted = true
        return path.includes('two') ? { id: 902, contentType: 'application/pdf', fileSize: 1, originalFilename: 'two.pdf' } : { id: 901, contentType: 'application/pdf', fileSize: 1, originalFilename: 'one.pdf' }
      }
      if (path.endsWith('/confirm')) return { voucher: { ...voucher('CONFIRMED'), status: 'CONFIRMED', version: 7 } }
      return { voucher: { ...voucher('DRAFT'), version: persisted ? 6 : 5 } }
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const input = {
    id: 'PX-2026-0061', expectedVersion: 5, record: { status: 'Đã xuất' as const, type: 'Bán' as const, date: '2026-10-29' },
    cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 410, unitPrice: 80000, estimated: false }], documents: [first, second],
  }

  await assert.rejects(api.save(input), /second upload failed/)
  const retry = await api.save(input)

  assert.equal(retry.status, 'Đã xuất')
  assert.equal(writes.filter((write) => write.path.endsWith('/attachments')).length, 3)
  assert.equal(writes.filter((write) => write.path.endsWith('/confirm')).length, 1)
})

test('exit backend retries a failed confirmation without uploading the same persisted file again', async () => {
  const writes: string[] = []
  let persisted = false
  let failConfirm = true
  const file = new File(['1'], 'one.pdf', { type: 'application/pdf' })
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [{ ...voucher('DRAFT'), status: 'DRAFT', version: persisted ? 6 : 5 }] }
      if (path.endsWith('/attachments')) return persisted ? [{ id: 901, contentType: 'application/pdf', fileSize: 1, originalFilename: 'one.pdf' }] : []
      if (path.endsWith('/selectable-cattle')) return [{ cattleId: 301, cattleCode: 'BC-000301' }]
      if (path.includes('/trading-partners')) return [{ id: 8, name: 'Lò mổ Hà Đông' }]
      return { ...voucher('DRAFT'), version: persisted ? 6 : 5 }
    },
    command: async (path) => {
      writes.push(path)
      if (path.endsWith('/attachments')) { persisted = true; return { id: 901, contentType: 'application/pdf', fileSize: 1, originalFilename: 'one.pdf' } }
      if (path.endsWith('/confirm') && failConfirm) { failConfirm = false; throw new Error('confirm failed') }
      if (path.endsWith('/confirm')) return { voucher: { ...voucher('CONFIRMED'), status: 'CONFIRMED', version: 7 } }
      return { voucher: { ...voucher('DRAFT'), version: 6 } }
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const input = {
    id: 'PX-2026-0061', expectedVersion: 5, record: { status: 'Đã xuất' as const, type: 'Bán' as const, date: '2026-10-29' },
    cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 410, unitPrice: 80000, estimated: false }], documents: [file],
  }

  await assert.rejects(api.save(input), /confirm failed/)
  await api.save(input)

  assert.equal(writes.filter((path) => path.endsWith('/attachments')).length, 1)
  assert.equal(writes.filter((path) => path.endsWith('/confirm')).length, 2)
})

test('exit backend reconciles a confirmation that succeeded before the response failed', async () => {
  const writes: string[] = []
  let confirmed = false
  let uploaded = false
  const file = new File(['1'], 'one.pdf', { type: 'application/pdf' })
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [{ ...voucher(confirmed ? 'CONFIRMED' : 'DRAFT'), status: confirmed ? 'CONFIRMED' : 'DRAFT', version: confirmed ? 7 : 5 }] }
      if (path.endsWith('/attachments')) return uploaded ? [{ id: 901, contentType: 'application/pdf', fileSize: 1, originalFilename: 'one.pdf' }] : []
      if (path.endsWith('/selectable-cattle')) return [{ cattleId: 301, cattleCode: 'BC-000301' }]
      if (path.includes('/trading-partners')) return [{ id: 8, name: 'Lò mổ Hà Đông' }]
      return { ...voucher(confirmed ? 'CONFIRMED' : 'DRAFT'), status: confirmed ? 'CONFIRMED' : 'DRAFT', version: confirmed ? 7 : 5 }
    },
    command: async (path) => {
      // The same key replays the committed confirmation after a lost response.
      if (path.endsWith('/confirm') && confirmed) return { voucher: { ...voucher('CONFIRMED'), version: 7 } }
      writes.push(path)
      if (path.endsWith('/confirm')) { confirmed = true; throw new Error('response lost after confirmation') }
      if (path.endsWith('/attachments')) { uploaded = true; return { id: 901, contentType: 'application/pdf', fileSize: 1, originalFilename: 'one.pdf' } }
      return { voucher: { ...voucher('DRAFT'), version: 6 } }
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const input = {
    id: 'PX-2026-0061', expectedVersion: 5, record: { status: 'Đã xuất' as const, type: 'Bán' as const, date: '2026-10-29' },
    cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 410, unitPrice: 80000, estimated: false }], documents: [file],
  }

  await assert.rejects(api.save(input), /response lost after confirmation/)
  const retry = await api.save(input)

  assert.equal(retry.status, 'Đã xuất')
  assert.equal(writes.filter((path) => path.endsWith('/attachments')).length, 1)
  assert.equal(writes.filter((path) => path.endsWith('/confirm')).length, 1)
})

test('exit backend removes a persisted attachment through the private route', async () => {
  const writes: Array<{ path: string; body: unknown; method?: string; key?: string }> = []
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [{ ...voucher('DRAFT'), status: 'DRAFT' }] }
      if (path.endsWith('/attachments')) return []
      return voucher('DRAFT')
    },
    command: async (path, body, options) => { writes.push({ path, body, method: options?.method, key: options?.key }); return { id: 901 } },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  await api.removeAttachment('PX-2026-0061', 901)
  assert.equal(writes.at(-1)?.path, '/api/farms/9/exit-vouchers/61/attachments/901')
  assert.equal(writes.at(-1)?.body, undefined)
  assert.equal(writes.at(-1)?.method, 'DELETE')
  assert.match(writes.at(-1)?.key ?? '', /^beefcare-exit-attachment-remove-/)
})

test('exit backend uses bounded content digests for stable save and upload idempotency keys', async () => {
  const keys: Array<{ path: string; key?: string }> = []
  const transport: BackendTransport = {
    farmPath: (farmId, suffix = '') => `/api/farms/${farmId}${suffix}`,
    get: async (path) => {
      if (path.endsWith('/exit-vouchers')) return { vouchers: [{ ...voucher('DRAFT'), status: 'DRAFT', version: 5 }] }
      if (path.endsWith('/attachments')) return []
      if (path.endsWith('/selectable-cattle')) return [{ cattleId: 301, cattleCode: 'BC-000301' }]
      if (path.includes('/trading-partners')) return [{ id: 8, name: 'Lò mổ Hà Đông' }]
      return voucher('DRAFT')
    },
    command: async (path, _body, options) => {
      keys.push({ path, key: options?.key })
      if (path.endsWith('/attachments')) return { id: 901, contentType: 'application/pdf', fileSize: 1, originalFilename: 'a'.repeat(255) + '.pdf' }
      return { voucher: { ...voucher('DRAFT'), version: 6 } }
    },
  }
  const api = createHerdExitBackendApi({ transport, farmId: 9 })
  const longName = `${'a'.repeat(255)}.pdf`
  const input = {
    id: 'PX-2026-0061', expectedVersion: 5, record: { status: 'Nháp' as const, type: 'Bán' as const, date: '2026-10-29' },
    cattleRows: [{ code: 'BC-000301', backendId: 301, weight: 410, unitPrice: 80000, estimated: false }],
    documents: [new File(['same-content'], longName, { type: 'application/pdf' })],
  }

  await api.save(input)
  const firstSaveKey = keys[0]?.key
  const firstUploadKey = keys[1]?.key
  await api.save(input)

  assert.ok(firstSaveKey)
  assert.ok(firstUploadKey)
  assert.ok(firstSaveKey!.length <= 128)
  assert.ok(firstUploadKey!.length <= 128)
  assert.equal(keys[2]?.key, firstSaveKey)
  assert.equal(keys[3]?.key, firstUploadKey)

  await api.save({ ...input, cattleRows: [{ ...input.cattleRows[0], weight: 411 }] })
  assert.notEqual(keys[4]?.key, firstSaveKey)
  await api.save({ ...input, documents: [new File(['changed-content'], longName, { type: 'application/pdf' })] })
  assert.notEqual(keys[6]?.key, firstUploadKey)
})

test('exit list sends period and type, and keeps server tiles and status counts (SCR-41)', async () => {
  const paths: string[] = []
  const api = createHerdExitBackendApi({ farmId: 9, transport: {
    farmPath: (farm, path = '') => `/api/farms/${farm}${path}`,
    get: async (path) => {
      paths.push(path)
      return {
        from: '2026-07-01', to: '2026-11-25',
        tiles: { cattleExitedByType: { SALE: 4, CULL: 1, DEATH: 0, OTHER: 2 }, cattleExited: 7, salesRevenue: 155400000, toCollect: 12400000, vouchersToCollect: 1, awaitingOwner: 1 },
        statusCounts: { ALL: 5, DRAFT: 1, PENDING: 1, CONFIRMED: 2, VOIDED: 1, DISMISSED: 0 },
        vouchers: [{ id: 7, code: 'PX-2026-0007', exitType: 'SALE', status: 'CONFIRMED', exitDate: '2026-10-15', cattleCount: 4, totalWeightKg: 1380, weightEstimated: true, pens: ['B1', 'B2'], closeReason: null, version: 3 }],
      }
    },
    command: async () => { throw new Error('no command') },
  } })
  const page = await api.listPage()
  assert.equal(paths[0], '/api/farms/9/exit-vouchers')
  assert.deepEqual([page.from, page.to], ['2026-07-01', '2026-11-25'])
  assert.deepEqual(page.tiles.cattleExitedByType, { 'Bán': 4, 'Loại thải': 1, 'Chết / mất': 0, 'Khác': 2 })
  assert.equal(page.tiles.salesRevenue, 155400000)
  assert.equal(page.statusCounts.CONFIRMED, 2)
  assert.deepEqual([page.vouchers[0].weightKg, page.vouchers[0].weightEstimated, page.vouchers[0].pens], [1380, true, ['B1', 'B2']])
  await api.listPage({ from: '2026-01-01', to: '2026-11-25', type: 'Loại thải' })
  assert.equal(paths[1], '/api/farms/9/exit-vouchers?from=2026-01-01&to=2026-11-25&type=CULL')
  await api.listPage({ from: '', to: '', type: '', all: true })
  assert.equal(paths[2], '/api/farms/9/exit-vouchers?all=true')
})

test('exit detail maps weight basis, unknown sex, actors and history time (SCR-76)', () => {
  const mapped = mapVoucher({
    code: 'PX-1', exitType: 'OTHER', status: 'DISMISSED', destination: 'Trại giống Ba Vì', totalWeightKg: null, estimatedWeightCount: 0,
    createdAt: '2026-10-14T13:30:00Z', confirmedBy: { id: 1, label: 'An' }, confirmedAt: '2026-10-15T00:10:00Z', closedBy: { id: 2, label: 'Bình' }, closedAt: '2026-10-16T02:00:00Z',
    lines: [{ cattleCode: 'BC-1', sex: null, breedName: 'Lai Sind', exitWeightKg: 180, weightBasis: 'ESTIMATED', estimated: true }],
    history: [{ time: '2026-10-14T13:30:00Z', type: 'CREATED', actor: 'An', text: 'Tạo phiếu' }, { time: '2026-10-14T13:30:00Z', type: 'CREATED', actor: 'An', text: 'Tạo phiếu' }],
  })
  assert.equal(mapped.weightKg, null)
  assert.equal(mapped.detail!.destination, 'Trại giống Ba Vì')
  assert.deepEqual([mapped.detail!.confirmedBy, mapped.detail!.closedBy], ['An', 'Bình'])
  const cow = mapped.detail!.cows![0]
  assert.deepEqual([cow.sex, cow.breed, cow.weight, cow.weightBasis], ['—', 'Lai Sind', 180, 'ESTIMATED'])
  assert.deepEqual(mapped.detail!.history![0], { time: '2026-10-14T13:30:00Z', type: 'CREATED', actor: 'An', text: 'Tạo phiếu' })
  assert.equal(mapped.detail!.history!.length, 2)
})
