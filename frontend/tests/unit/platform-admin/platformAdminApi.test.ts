import { describe, expect, it, vi } from 'vitest'
import { BackendError } from '../../../src/shared/api/backendClient'
import { accountsPath, auditDetail, auditPath, createPlatformAdminApi } from '../../../src/features/platform-admin/api/platformAdminApi'
import { createPlatformAdminDemoStore } from '../../../src/features/platform-admin/data/platformAdminDemoStore'
import { createPlatformAdminSeed } from '../../../src/features/platform-admin/data/platformAdminMock'
import { MSG } from '../../../src/features/platform-admin/domain/platformRules'

const NOW = new Date('2026-10-18T08:30:00')
const HUNG = 1, HA = 2, NAM = 4, TAI = 6, LOC = 10
const transport = () => ({ get: vi.fn(), command: vi.fn(), farmPath: vi.fn() }) as never

function make() {
  const store = createPlatformAdminDemoStore(createPlatformAdminSeed(NOW))
  return { store, api: createPlatformAdminApi({ mode: 'local', farmId: 1, transport: transport(), store }) }
}

describe('tạm ngưng và khôi phục tài khoản (UC8, D32)', () => {
  it('bắt buộc lý do 5–500 ký tự, đúng phiên bản, ghi audit và không tạm ngưng hai lần', async () => {
    const { api } = make()
    const acc = await api.getAccount(HUNG)
    expect(acc.actions).toEqual(['SUSPEND'])
    await expect(api.suspendAccount(HUNG, { reason: '  ', expectedVersion: acc.version })).rejects.toMatchObject({ code: 'VALIDATION', message: 'Lý do là bắt buộc.' })
    await expect(api.suspendAccount(HUNG, { reason: ' a b c d ', expectedVersion: acc.version })).rejects.toMatchObject({ code: 'VALIDATION', message: /từ 5 đến 500/ })
    await expect(api.suspendAccount(HUNG, { reason: 'x'.repeat(501), expectedVersion: acc.version })).rejects.toMatchObject({ code: 'VALIDATION' })
    await expect(api.suspendAccount(HUNG, { reason: 'Nghi ngờ lộ tài khoản', expectedVersion: acc.version + 1 })).rejects.toMatchObject({ code: 'STALE' })
    const done = await api.suspendAccount(HUNG, { reason: 'Nghi ngờ lộ tài khoản', expectedVersion: acc.version })
    expect(done).toMatchObject({ accountStatus: 'SUSPENDED', version: acc.version + 1, actions: ['RESTORE'] })
    // Đã ở trạng thái yêu cầu: MSG-FE03-20 trước lỗi version (D32)
    await expect(api.suspendAccount(HUNG, { reason: 'Lần hai', expectedVersion: acc.version })).rejects.toMatchObject({ code: 'NO_CHANGE' })
    const audit = await api.listAudit({ from: '2026-10-18', to: '2026-10-18' })
    expect(audit.content[0]).toMatchObject({ action: 'ACCOUNT_SUSPENDED', targetLabel: 'Nguyễn Văn Hùng' })
  })

  it('mở khóa chỉ áp dụng cho tài khoản đang tạm khóa', async () => {
    const { api } = make()
    const tai = await api.getAccount(TAI)
    const restored = await api.restoreAccount(TAI, { reason: 'Đã xác minh danh tính qua ticket TK-1102', expectedVersion: tai.version })
    expect(restored.accountStatus).toBe('ACTIVE')
    await expect(api.restoreAccount(TAI, { reason: 'Lại mở', expectedVersion: restored.version })).rejects.toMatchObject({ code: 'NO_CHANGE' })
  })

  it('không tạm ngưng chính mình: A10 không có SUSPEND, lệnh báo MSG-FE03-17 sau khi kiểm lý do', async () => {
    const { api } = make()
    const nam = await api.getAccount(NAM)
    expect(nam.actions).toEqual([])
    await expect(api.suspendAccount(NAM, { reason: 'Thử', expectedVersion: nam.version })).rejects.toMatchObject({ code: 'VALIDATION' })
    await expect(api.suspendAccount(NAM, { reason: 'Thử tự tạm ngưng', expectedVersion: nam.version + 9 }))
      .rejects.toMatchObject({ code: 'LAST_SA', message: /Phải luôn còn ít nhất một System Admin/ })
  })
})

describe('danh sách tài khoản (A9, D31)', () => {
  it('tìm theo tên hoặc email, không phân biệt hoa thường, giữ dấu; không tìm theo SĐT', async () => {
    const { api } = make()
    expect((await api.listAccounts({ q: 'hung' })).content.map((a) => a.id)).toEqual([HUNG]) // khớp email
    expect((await api.listAccounts({ q: '  hồ VĂN ' })).content.map((a) => a.id)).toEqual([TAI])
    expect((await api.listAccounts({ q: 'ho van' })).content).toEqual([]) // giữ dấu: "ho van" không khớp "Hồ Văn"
    expect((await api.listAccounts({ q: '0912345678' })).content).toEqual([])
  })

  it('lọc trạng thái và vai trò nền tảng đang ACTIVE; "Không có" gồm cả vai trò đã thu hồi', async () => {
    const { api } = make()
    expect((await api.listAccounts({ status: 'SUSPENDED' })).content.map((a) => a.id)).toEqual([TAI])
    const cs = (await api.listAccounts({ platformRole: 'CS' })).content.map((a) => a.id)
    expect(cs).toEqual([HA]) // Trịnh Văn Lộc có CS đã thu hồi
    const none = (await api.listAccounts({ platformRole: 'NONE' })).content
    expect(none.map((a) => a.id)).toContain(LOC)
    expect(none.every((a) => a.platformRole === null || a.platformAccessStatus === 'REVOKED')).toBe(true)
  })

  it('xếp theo tên tiếng Việt, đảo chiều, 20 dòng/trang và chỉ trả cột của danh sách', async () => {
    const { api } = make()
    const page = await api.listAccounts()
    expect(page.size).toBe(20)
    expect(page.content.map((a) => a.fullName)).toEqual([
      'Đỗ Minh Quân', 'Hồ Văn Tài', 'Lê Thị Mai', 'Lý Quốc Bảo', 'Ngô Minh Khang', 'Nguyễn Văn Hùng', 'Phạm Thu Hà', 'Trần Thị Hoa', 'Trịnh Văn Lộc', 'Vũ Hoàng Nam',
    ])
    const desc = await api.listAccounts({ dir: 'desc' })
    expect(desc.content.map((a) => a.id)).toEqual([...page.content.map((a) => a.id)].reverse())
    expect((await api.listAccounts({ size: 3, page: 2 })).content).toHaveLength(3)
    expect(Object.keys(page.content[0]).sort()).toEqual(['accountStatus', 'email', 'emailVerified', 'farmCount', 'farmRoles', 'fullName', 'id', 'platformAccessStatus', 'platformRole'])
    const hung = await api.getAccount(HUNG)
    expect(hung).toMatchObject({ farmCount: 3, farmRoles: ['OWNER'], ownedFarms: ['Trại bò Yên Bài – Ba Vì', 'Trại Tản Lĩnh', 'Trại Suối Hai'] })
    expect(hung).not.toHaveProperty('phone')
  })
})

describe('A9 / A10 ở chế độ backend (D31)', () => {
  const row = { id: 12, email: 'an@x.vn', fullName: 'An', accountStatus: 'ACTIVE', platformRole: 'CS', platformAccessStatus: 'REVOKED', emailVerified: true, farmCount: 2, farmRoles: ['MANAGER', 'TECHNICIAN'] }
  const detail = {
    ...row, signInMethods: ['PASSWORD', 'GOOGLE'], createdAt: '2025-01-15T02:30:00Z', lastSignInAt: null,
    ownerRegistrationCompleted: false, ownerRegistrationCompletedAt: null, ownedFarms: [], version: 4, actions: ['SUSPEND'],
  }
  const backend = (get: (path: string) => Promise<unknown>) => {
    const store = createPlatformAdminDemoStore(createPlatformAdminSeed(NOW))
    const list = vi.spyOn(store, 'listAccounts')
    const one = vi.spyOn(store, 'getAccount')
    const http = { get: vi.fn(get), command: vi.fn(async () => ({ ...detail, accountStatus: 'SUSPENDED', version: 5, actions: ['RESTORE'] })), farmPath: vi.fn() }
    return { api: createPlatformAdminApi({ mode: 'backend', farmId: 1, transport: http as never, store }), http, list, one, store }
  }

  it('gửi bộ lọc, trang từ 0, 20 dòng, sắp theo tên và đổi phong bì sang trang của màn hình', async () => {
    const { api, http, list } = backend(async () => ({ items: [row], total: 21, page: 1, size: 20 }))
    const page = await api.listAccounts({ q: '  an ', status: 'ACTIVE', platformRole: 'NONE', dir: 'desc', page: 2 })
    expect(http.get).toHaveBeenCalledWith('/api/platform/accounts?q=an&status=ACTIVE&platformRole=NONE&page=1&size=20&sort=name&dir=desc')
    expect(page).toEqual({ content: [row], totalElements: 21, totalPages: 2, number: 1, size: 20 })
    expect(accountsPath()).toBe('/api/platform/accounts?page=0&size=20&sort=name&dir=asc')
    expect(new URL(`http://beefcare.test${accountsPath({ q: '%_' })}`).searchParams.get('q')).toBe('%_')
    expect(list).not.toHaveBeenCalled()
  })

  it('đọc chi tiết theo id và giữ nguyên các trường null', async () => {
    const { api, http, one } = backend(async () => detail)
    await expect(api.getAccount(12)).resolves.toEqual(detail)
    expect(http.get).toHaveBeenCalledWith('/api/platform/accounts/12')
    expect(one).not.toHaveBeenCalled()
  })

  it('báo lỗi khi máy chủ thiếu hoặc sai trường, không tự gán mặc định', async () => {
    for (const broken of [{ ...row, farmCount: undefined }, { ...row, accountStatus: 'BLOCKED' }, { ...row, farmRoles: ['OWNER', 'CS'] }, { ...row, id: 0 }]) {
      const { api } = backend(async () => ({ items: [broken], total: 1, page: 0, size: 20 }))
      await expect(api.listAccounts()).rejects.toThrow('Dữ liệu máy chủ không có')
    }
    for (const broken of [
      { ...detail, createdAt: undefined }, { ...detail, signInMethods: 'GOOGLE' }, { ...detail, ownedFarms: [1] }, { ...detail, version: undefined },
      { ...detail, actions: undefined }, { ...detail, actions: ['DELETE'] },
    ]) {
      const { api } = backend(async () => broken)
      await expect(api.getAccount(12)).rejects.toThrow('Dữ liệu máy chủ không có')
    }
    const { api } = backend(async () => [row])
    await expect(api.listAccounts()).rejects.toThrow('danh sách tài khoản')
  })

  it('A12 (D32): gửi lý do đã bỏ khoảng trắng, version và Idempotency-Key; đọc phản hồi là A10', async () => {
    const { api, http, store } = backend(async () => detail)
    const suspend = vi.spyOn(store, 'suspendAccount')
    const done = await api.suspendAccount(12, { reason: '  Nghi ngờ lộ mật khẩu  ', expectedVersion: 4 }, 'key-1')
    expect(http.command).toHaveBeenCalledWith('/api/platform/accounts/12/suspend', { reason: 'Nghi ngờ lộ mật khẩu', version: 4 }, { key: 'key-1' })
    expect(done).toMatchObject({ accountStatus: 'SUSPENDED', version: 5, actions: ['RESTORE'] })
    await api.restoreAccount(12, { reason: 'Đã đổi mật khẩu', expectedVersion: 5 }, 'key-2')
    expect(http.command).toHaveBeenLastCalledWith('/api/platform/accounts/12/restore', { reason: 'Đã đổi mật khẩu', version: 5 }, { key: 'key-2' })
    expect(suspend).not.toHaveBeenCalled()
    http.command.mockResolvedValueOnce({ ...detail, actions: undefined } as never)
    await expect(api.suspendAccount(12, { reason: 'Nghi ngờ lộ mật khẩu', expectedVersion: 4 }, 'key-3')).rejects.toThrow('thao tác tài khoản')
  })
})

describe('audit nền tảng (UC-FE17-01, D34)', () => {
  it('mặc định 7 ngày gồm hôm nay, mới nhất trước, đảo chiều, lọc theo hành động, loại đối tượng, người thực hiện và "Hệ thống"', async () => {
    const { api, store } = make()
    const range = api.auditDefaultRange()
    expect(range).toEqual({ from: '2026-10-12', to: '2026-10-18' })
    const page = await api.listAudit(range)
    expect(page.content.map((e) => e.action)).toEqual(['PLATFORM_ACCESS_GRANTED', 'PAYMENT_CONFIRMED', 'FARM_SERVICE_RESTORED', 'ACCOUNT_SUSPENDED', 'MEMBERSHIP_ROLE_CHANGED'])
    expect((await api.listAudit({ ...range, dir: 'asc' })).content.map((e) => e.id)).toEqual([5, 4, 3, 2, 1])
    expect((await api.listAudit({ from: '2026-10-01', to: '2026-10-18' })).content).toHaveLength(8)
    expect((await api.listAudit({ ...range, action: 'ACCOUNT_SUSPENDED' })).content).toHaveLength(1)
    expect((await api.listAudit({ ...range, targetType: 'PLATFORM_ACCESS' })).content.map((e) => e.id)).toEqual([1])
    expect((await api.listAudit({ ...range, actor: 'Hệ thống' })).content.map((e) => e.action)).toEqual(['PAYMENT_CONFIRMED'])
    expect((await api.listAudit({ ...range, actor: 'quan.dm' })).content.map((e) => e.id)).toEqual([3])
    expect((await api.listAudit({ ...range, actor: 'hoàng nam' })).content.map((e) => e.id)).toEqual([1, 4])
    await expect(api.listAudit({ from: '2025-01-01', to: '2026-10-18' })).rejects.toMatchObject({ code: 'VALIDATION' })
    await expect(store.getAuditEntry(999)).rejects.toMatchObject({ code: 'NOT_FOUND' })
    expect((await api.listAuditActions()).map((a) => a.code)).toContain('TICKET_CLOSED')
  })

  it('chi tiết chỉ có trường được phép: không nội dung ticket, chứng từ hay lý do', async () => {
    const { api } = make()
    const closed = await api.getAuditEntry(8)
    expect(closed).toMatchObject({ before: { status: 'RESOLVED' }, after: { status: 'CLOSED' }, correlationId: null, actor: null })
    expect(JSON.stringify(closed)).not.toContain('Nội dung ticket')
    const paid = await api.getAuditEntry(2)
    expect(paid.after).toEqual({ amountVnd: '1200000', termYears: '1', receiptCode: 'RC-5012' })
    expect(JSON.stringify(paid)).not.toContain('FT26291')
    expect(JSON.stringify(await api.getAuditEntry(3))).not.toContain('xác minh lại giấy tờ')
  })

  it('tạm ngưng tài khoản ghi một mục ACCOUNT_SUSPENDED có vai trò, mã truy vết và trạng thái trước / sau', async () => {
    const { api } = make()
    const acc = await api.getAccount(HUNG)
    await api.suspendAccount(HUNG, { reason: 'Nghi ngờ lộ tài khoản', expectedVersion: acc.version })
    const [row] = (await api.listAudit({ from: '2026-10-18', to: '2026-10-18', action: 'ACCOUNT_SUSPENDED' })).content
    expect(row).toMatchObject({ targetType: 'ACCOUNT', targetLabel: 'Nguyễn Văn Hùng', actor: { name: 'Vũ Hoàng Nam', role: 'SA' } })
    const detail = await api.getAuditEntry(row.id)
    expect(detail).toMatchObject({ before: { status: 'ACTIVE' }, after: { status: 'SUSPENDED' } })
    expect(detail.correlationId).toMatch(/^req-/)
    expect(JSON.stringify(detail)).not.toContain('Nghi ngờ lộ tài khoản')
  })
})

describe('audit nền tảng: hợp đồng A1/A2/A3 ở chế độ backend (D34)', () => {
  it('dựng query: ngày, "Hệ thống" thành system=true, trang từ 0, mặc định mới nhất trước', () => {
    expect(auditPath({ from: '2026-10-12', to: '2026-10-18' })).toBe('/api/platform/audit?from=2026-10-12&to=2026-10-18&dir=desc&page=0&size=20')
    expect(auditPath({ from: '2026-10-12', to: '2026-10-18', actor: ' Hệ thống ', action: 'PAYMENT_CONFIRMED', targetType: 'PAYMENT', dir: 'asc', page: 3 }))
      .toBe('/api/platform/audit?from=2026-10-12&to=2026-10-18&system=true&action=PAYMENT_CONFIRMED&targetType=PAYMENT&dir=asc&page=2&size=20')
    expect(auditPath({ from: '2026-10-12', to: '2026-10-18', actor: 'nam@' })).toContain('actor=nam%40')
  })

  it('đọc A1, A2, A3 từ máy chủ, không đụng store mock, và báo lỗi khi thiếu trường', async () => {
    const store = createPlatformAdminDemoStore(createPlatformAdminSeed(NOW))
    const local = vi.spyOn(store, 'listAudit')
    const t = { get: vi.fn(), command: vi.fn(), farmPath: vi.fn() }
    const api = createPlatformAdminApi({ mode: 'backend', farmId: 1, transport: t as never, store })
    const row = { id: 41, time: '2026-10-18T01:02:00Z', actor: { id: 4, name: 'Vũ Hoàng Nam', initials: 'VN', role: 'SA' }, action: 'ACCOUNT_SUSPENDED', targetType: 'ACCOUNT', targetLabel: 'Hồ Văn Tài' }
    t.get.mockResolvedValueOnce({ items: [row, { ...row, id: 42, actor: null }], total: 21, page: 1, size: 20 })
    const page = await api.listAudit({ from: '2026-10-12', to: '2026-10-18', page: 2 })
    expect(t.get).toHaveBeenLastCalledWith('/api/platform/audit?from=2026-10-12&to=2026-10-18&dir=desc&page=1&size=20')
    expect(page).toMatchObject({ totalElements: 21, totalPages: 2, number: 1 })
    expect(page.content[1].actor).toBeNull()
    t.get.mockResolvedValueOnce({ ...row, farm: null, targetId: 6, before: { status: 'ACTIVE' }, after: { status: 'SUSPENDED' }, correlationId: 'req-1' })
    expect(await api.getAuditEntry(41)).toMatchObject({ targetId: 6, before: { status: 'ACTIVE' }, correlationId: 'req-1' })
    expect(t.get).toHaveBeenLastCalledWith('/api/platform/audit/41')
    t.get.mockResolvedValueOnce([{ code: 'TICKET_CLOSED', targetType: 'TICKET' }])
    expect(await api.listAuditActions()).toEqual([{ code: 'TICKET_CLOSED', targetType: 'TICKET' }])
    expect(local).not.toHaveBeenCalled()
    expect(() => auditDetail({ ...row, farm: null, targetId: 6, before: { status: 1 }, after: {}, correlationId: null })).toThrow(/giá trị trước/)
    expect(() => auditDetail({ ...row, targetType: 'COW', farm: null, targetId: 6, before: {}, after: {} })).toThrow(/loại đối tượng/)
  })
})

describe('thông báo của SA', () => {
  it('mở thông báo đánh dấu đã đọc, kiểm tra lại giao việc và đánh dấu tất cả', async () => {
    const { api } = make()
    let list = await api.listNotifications()
    expect(list.filter((n) => !n.readTime)).toHaveLength(2)
    const opened = await api.openNotification(list[0].id)
    expect(opened.path).toBe('/nen-tang/yeu-cau/IR-081')
    list = await api.listNotifications()
    expect(list.filter((n) => !n.readTime)).toHaveLength(1)
    const cancelled = list.find((n) => n.targetCode === 'IR-076')!
    await expect(api.openNotification(cancelled.id)).rejects.toMatchObject({ code: 'NOT_ASSIGNED' })
    expect(await api.markAllNotificationsRead()).toBe(1)
    expect((await api.listNotifications()).every((n) => n.readTime)).toBe(true)
  })
})

describe('chế độ backend', () => {
  const requestNotice = (overrides: Record<string, unknown> = {}) => ({
    id: 31, category: 'SUPPORT', title: 'Bạn có yêu cầu nội bộ mới IR-0081', summary: 'Trạng thái: OPEN',
    targetType: 'INTERNAL_REQUEST', targetId: 81, createdTime: '2026-11-15T08:30:00Z', readTime: null,
    ...overrides,
  })

  const backend = () => {
    const store = createPlatformAdminDemoStore(createPlatformAdminSeed(NOW))
    const get = vi.fn()
    const command = vi.fn()
    const http = { get, command, farmPath: vi.fn() }
    return { store, get, command, api: createPlatformAdminApi({ mode: 'backend', farmId: 1, transport: http as never, store }) }
  }

  it('SCR-46 GET: only displays SUPPORT / INTERNAL_REQUEST rows and reads from the server', async () => {
    const { api, get, store } = backend()
    const local = vi.spyOn(store, 'listNotifications')
    get.mockResolvedValue([
      requestNotice(),
      requestNotice({ id: 32, targetId: 82, readTime: '2026-11-15T08:40:00Z' }),
      requestNotice({ id: 33, targetType: 'SUPPORT_TICKET', targetId: 83 }),
      requestNotice({ id: 34, category: 'RECONCILIATION', targetType: 'PAYMENT', targetId: 84 }),
    ])

    await expect(api.listNotifications()).resolves.toEqual([
      { id: 31, category: 'SUPPORT', title: 'Bạn có yêu cầu nội bộ mới IR-0081', summary: 'Trạng thái: OPEN', targetType: 'INTERNAL_REQUEST', targetId: 81, createdTime: '2026-11-15T08:30:00Z', readTime: null, targetCode: '81' },
      { id: 32, category: 'SUPPORT', title: 'Bạn có yêu cầu nội bộ mới IR-0081', summary: 'Trạng thái: OPEN', targetType: 'INTERNAL_REQUEST', targetId: 82, createdTime: '2026-11-15T08:30:00Z', readTime: '2026-11-15T08:40:00Z', targetCode: '82' },
    ])
    expect(get).toHaveBeenCalledWith('/api/notifications/mine')
    expect(local).not.toHaveBeenCalled()
  })

  it('SCR-46 open: marks through the API and navigates only to the returned internal request ID', async () => {
    const { api, command, store } = backend()
    const local = vi.spyOn(store, 'openNotification')
    command.mockResolvedValueOnce(requestNotice({ readTime: '2026-11-15T08:41:00Z' }))
    await expect(api.openNotification(31)).resolves.toEqual({ path: '/nen-tang/yeu-cau/81' })
    expect(command).toHaveBeenCalledWith('/api/notifications/31/read', undefined, { method: 'PUT' })
    expect(local).not.toHaveBeenCalled()

    command.mockResolvedValueOnce(requestNotice({ targetType: 'SUPPORT_TICKET', targetId: 999 }))
    await expect(api.openNotification(31)).rejects.toThrow('loại đích thông báo')
    await expect(api.openNotification(0)).rejects.toThrow('mã thông báo')
    expect(command).toHaveBeenCalledTimes(2)
  })

  it('SCR-46 open: shows FE20-19 before the generic 404 fallback but keeps other hidden 404s generic', async () => {
    const { api, command } = backend()
    command.mockRejectedValueOnce(new BackendError(404, { code: 'MSG-FE20-19', message: 'MSG-FE20-19' }))
    await expect(api.openNotification(31)).rejects.toMatchObject({ code: 'NOT_ASSIGNED', message: MSG.noLongerAssigned })

    const hiddenTarget = new BackendError(404, { code: 'MSG-COM-08', message: 'MSG-COM-08' })
    command.mockRejectedValueOnce(hiddenTarget)
    await expect(api.openNotification(31)).rejects.toBe(hiddenTarget)
  })

  it('SCR-46 mark all: calls the recipient-scoped API and validates its count', async () => {
    const { api, command, store } = backend()
    const local = vi.spyOn(store, 'markAllNotificationsRead')
    command.mockResolvedValueOnce(3)
    await expect(api.markAllNotificationsRead()).resolves.toBe(3)
    expect(command).toHaveBeenCalledWith('/api/notifications/read-all', undefined, { method: 'PUT' })
    expect(local).not.toHaveBeenCalled()
    command.mockResolvedValueOnce('3')
    await expect(api.markAllNotificationsRead()).rejects.toThrow('số thông báo đã đọc')
  })
})
