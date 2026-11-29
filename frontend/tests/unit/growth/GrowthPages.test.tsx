import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { SessionContext, type Session } from '../../../src/app/session/sessionContext'
import { growthDemoStore } from '../../../src/features/growth/data/growthDemoStore'
import { growthApi } from '../../../src/features/growth/api/growthApi'
import GrowthRoutes from '../../../src/features/growth/pages/GrowthRoutes'
import { GrowthProfileTab, GrowthTechnicianTab } from '../../../src/features/growth'
import { buildProfile } from '../../../src/features/growth/domain/growthSummary'
import type { GrowthHerdRow, GrowthRecord } from '../../../src/features/growth/types'

const session = (role: Session['role']): Session => ({ role, fullName: 'Trần Quốc Long', email: 'x@y.vn', farmId: 1, farmName: 'Trại bò Yên Bài – Ba Vì', logout: async () => {} })
const renderAs = (role: Session['role'] | null, ui: React.ReactNode, path = '/') =>
  render(
    <SessionContext.Provider value={role ? session(role) : null}>
      <MemoryRouter initialEntries={[path]}>{ui}</MemoryRouter>
    </SessionContext.Provider>,
  )

beforeEach(async () => {
  await growthDemoStore.reset()
})

describe('danh sách đàn /can-nang', () => {
  it('hiện chỉ số, lọc theo tìm kiếm và báo rỗng khi không khớp', async () => {
    const user = userEvent.setup()
    renderAs('OWNER', <GrowthRoutes />, '/')
    expect(await screen.findByText('BC-000188')).toBeInTheDocument()
    // D72: một khối nổi bật "Cần cân lại"; khối cần chú ý đỏ nhạt khi có bò BCS / ADG thấp.
    const tiles = screen.getByRole('region', { name: 'Chỉ số tăng trưởng' })
    expect(tiles.querySelectorAll('.bg-brand-dark')).toHaveLength(1)
    expect(within(tiles).getByText('Cần cân lại')).toBeInTheDocument()
    expect(within(tiles).getByText(/^(Cần chú ý|Thể trạng ổn)$/)).toBeInTheDocument()
    await user.type(screen.getByLabelText('Tìm mã hiển thị, số tai'), 'Hoa')
    expect(await screen.findByText('BC-000125 · Hoa Đỏ')).toBeInTheDocument()
    expect(screen.queryByText('BC-000188')).not.toBeInTheDocument()
    await user.clear(screen.getByLabelText('Tìm mã hiển thị, số tai'))
    await user.type(screen.getByLabelText('Tìm mã hiển thị, số tai'), 'zzz')
    expect(await screen.findByText('Không có bò phù hợp')).toBeInTheDocument()
  })

  it('D74: "Xem" ở khối cần chú ý mở tab BCS thấp; tab Tất cả bỏ lọc', async () => {
    const user = userEvent.setup()
    renderAs('OWNER', <GrowthRoutes />, '/')
    await user.click(await screen.findByRole('button', { name: 'Xem bò BCS thấp' }))
    expect(await screen.findByRole('row', { name: /^Mở hồ sơ BC-000087/ })).toBeInTheDocument()
    const rows = screen.getAllByRole('row', { name: /^Mở hồ sơ / })
    rows.forEach((row) => expect(within(row).getByText('BCS thấp')).toBeInTheDocument())
    await user.click(screen.getByRole('button', { name: 'Tất cả' }))
    expect(await screen.findByText('BC-000188')).toBeInTheDocument()
  })

  it('D93: thẻ tổng hợp theo phạm vi; dòng có tháng tuổi, thay đổi cân, số ngày từ lần cân và lý do ADG trống', async () => {
    const row = (code: string, extra: Partial<GrowthHerdRow>): GrowthHerdRow => ({
      code, breed: 'Lai Sind', sex: 'Đực', penCode: 'B1', penName: 'Chuồng vỗ béo 1', flags: [], windowWeighings: 0, ...extra,
    })
    vi.spyOn(growthApi, 'listHerd').mockResolvedValue({
      rows: [
        row('BC-000002', { ageMonths: 16, latestWeightKg: 200, latestBasis: 'MEASURED', weighedAt: '2026-11-29', changeKg: 25, adg: 0.95, windowWeighings: 3, bcs: 3 }),
        row('BC-000010', { latestWeightKg: 300, latestBasis: 'ESTIMATED', weighedAt: '2026-10-20', changeKg: -12, windowWeighings: 1, flags: ['WEIGHING_OVERDUE'] }),
        row('BC-000008', {}),
      ],
      total: 3, page: 1, size: 7, scopeCount: 10, windowDays: 90, weighingIntervalDays: 30, averageAdg: 0.95, averageBcs: 2.8, today: '2026-11-29',
      tiles: { overdue: 4, lowAdg: 1, lowBcs: 1, weighedRecently: 8 },
    })
    renderAs('OWNER', <GrowthRoutes />, '/')

    const tiles = await screen.findByRole('region', { name: 'Chỉ số tăng trưởng' })
    expect(within(tiles).getByText('bò quá hạn cân (chu kỳ 30 ngày)')).toBeInTheDocument()
    expect(within(tiles).getByText((_, el) => el?.tagName === 'P' && el.textContent === 'Đã cân 8/10 con (80%) trong 30 ngày')).toBeInTheDocument()
    expect(within(tiles).getByText('bò BCS dưới 2,5')).toBeInTheDocument()
    expect(within(tiles).getByText('bò ADG dưới TB chuồng')).toBeInTheDocument()
    expect(within(tiles).getByText('ADG TB đàn · 90 ngày')).toBeInTheDocument()
    expect(within(tiles).getByText('10 bò · BCS TB 2,8')).toBeInTheDocument()

    const steer = screen.getByRole('row', { name: /^Mở hồ sơ BC-000002/ })
    expect(within(steer).getByText('Lai Sind · Đực · 16 tháng · Chuồng vỗ béo 1')).toBeInTheDocument()
    expect(within(steer).getByText('+25 kg')).toHaveClass('text-ok-fg')
    expect(within(steer).queryByText(/thực tế/)).not.toBeInTheDocument()
    expect(within(steer).getByText('Hôm nay')).toBeInTheDocument()
    const late = screen.getByRole('row', { name: /^Mở hồ sơ BC-000010/ })
    expect(within(late).getByText('−12 kg')).toHaveClass('text-err-fg')
    expect(within(late).getByText('ước tính')).toBeInTheDocument()
    expect(within(late).getByText('40 ngày trước')).toHaveClass('text-warn-fg')
    expect(within(late).getByText('1 lần cân trong kỳ')).toBeInTheDocument()
    const fresh = screen.getByRole('row', { name: /^Mở hồ sơ BC-000008/ })
    expect(within(fresh).getByText('Chưa cân')).toBeInTheDocument()
    expect(within(fresh).queryByText('Bình thường')).not.toBeInTheDocument()
    expect(within(fresh).getByText('Chưa cân trong kỳ')).toBeInTheDocument()
  })

  it('báo lỗi tải và cho thử lại', async () => {
    const spy = vi.spyOn(growthApi, 'listHerd').mockRejectedValueOnce(new Error('boom'))
    renderAs('OWNER', <GrowthRoutes />, '/')
    await userEvent.click(await screen.findByRole('button', { name: /Thử lại/ }))
    expect(await screen.findByText('BC-000188')).toBeInTheDocument()
    spy.mockRestore()
  })
})

describe('tab Tăng trưởng & BCS của hồ sơ bò', () => {
  it('TC-08-11: renders an em dash when there are not enough weighings for ADG', async () => {
    const profile = await growthApi.getProfile('BC-000203')
    vi.spyOn(growthApi, 'getProfile').mockResolvedValue({
      ...profile,
      cattle: { ...profile.cattle, herdGroup: 'BREEDING_FEMALES', targetWeightKg: undefined },
      records: [],
      rowChange: {},
      adg90: undefined,
      projection: undefined,
      chart: [],
    })

    renderAs('OWNER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth')

    const label = await screen.findByText('Tăng cân bình quân · 90 ngày')
    expect(label.parentElement).toHaveTextContent('—')
    expect(label.parentElement).toHaveTextContent('Cần ≥ 2 lần cân cách nhau từ 14 ngày trong 90 ngày gần nhất')
  })

  it('ưu tiên dự kiến xuất bán và tiến độ vỗ béo, sau đó là biểu đồ và lịch sử đo (Figma Tab 17)', async () => {
    renderAs('OWNER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth')
    const projection = await screen.findByRole('region', { name: 'Dự kiến xuất bán' })
    const progress = screen.getByRole('region', { name: 'Tiến độ vỗ béo' })
    const nextSteps = screen.getByRole('region', { name: 'Tăng cân và lần cân tới' })
    const trend = screen.getByRole('region', { name: 'Cân nặng theo thời gian' })
    const history = screen.getByRole('region', { name: /^Lịch sử đo/ })

    expect(within(projection).getByText('Ước tính')).toBeInTheDocument()
    expect(within(projection).getByText('Đủ 380 kg vào khoảng')).toBeInTheDocument()
    expect(within(projection).getByText('04/03/2027')).toBeInTheDocument()
    expect(within(projection).getByText('145 ngày sau lần cân 10/10')).toBeInTheDocument()
    expect(within(projection).getByText('≥ 380 kg')).toBeInTheDocument()
    // Lần cân hợp lệ đầu tiên 205 kg (25/03) → 318 kg (10/10), mục tiêu 380 kg: 318 / 380 = 84%.
    expect(within(progress).getByText('84%')).toBeInTheDocument()
    expect(within(progress).getByText('318 / 380 kg')).toBeInTheDocument()
    expect(within(progress).getByText('Đã tăng 113 kg từ 25/03')).toBeInTheDocument()
    expect(within(nextSteps).getByText('Cân tới · 09/11/2026')).toBeInTheDocument()
    expect(within(nextSteps).getByText('≈ 331 kg')).toBeInTheDocument()
    expect(projection.compareDocumentPosition(progress) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(nextSteps.compareDocumentPosition(trend) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(trend.compareDocumentPosition(history) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    const chart = within(trend).getByRole('img', { name: 'Biểu đồ cân nặng theo thời gian' })
    expect(within(chart).getByText('318 kg')).toBeInTheDocument()
    expect(within(chart).queryByText('251 kg')).not.toBeInTheDocument()
    // D91: biểu đồ vẽ cả lần cân cũ hơn 120 ngày (25/03).
    expect(within(chart).getByText('25/03')).toBeInTheDocument()
    // D43: lần đo đã xóa (loại trừ) không còn hiện trong lịch sử đo.
    expect(within(history).queryByText('251 kg')).not.toBeInTheDocument()
  })

  it('D91: bò sụt cân – không ngoại suy cân âm, nói đúng lý do và lịch sử ghi chênh lệch kg', async () => {
    const base = await growthApi.getProfile('BC-000203')
    const rec = (id: number, measuredAt: string, weightKg?: number, bcs?: number): GrowthRecord => ({
      id, cattleCode: 'BC-000203', measuredAt, recordedAt: measuredAt, measuredBy: 1, measuredByName: 'Local Owner',
      method: weightKg === undefined ? undefined : 'SCALE', basis: weightKg === undefined ? undefined : 'MEASURED',
      weightKg, bcs, status: 'VALID', corrected: false, version: 1, revisions: [],
    })
    // Như ảnh QA 29/11: ba lần cân trong cùng một ngày, lần cuối 100 kg.
    const records = [
      rec(1, '2026-10-01T08:00', 342), rec(2, '2026-11-01T08:30', 352), rec(3, '2026-11-05T09:00', undefined, 3),
      rec(4, '2026-11-29T16:37', 150), rec(5, '2026-11-29T16:39', 350), rec(6, '2026-11-29T16:43', 100),
    ]
    vi.spyOn(growthApi, 'getProfile').mockResolvedValue(buildProfile(base.cattle, records, '2026-11-29T18:00'))

    renderAs('OWNER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth')

    const projection = await screen.findByRole('region', { name: 'Dự kiến xuất bán' })
    expect(within(projection).getByText('Cân không tăng trong 60 ngày gần nhất nên chưa dự kiến được.')).toBeInTheDocument()
    const nextSteps = screen.getByRole('region', { name: 'Tăng cân và lần cân tới' })
    // ADG tính theo ngày cân như backend: (100 − 342) ÷ 59 ngày.
    expect(within(nextSteps).getByText('Tăng cân bình quân (ADG) · 60 ngày')).toBeInTheDocument()
    expect(within(nextSteps).getByText('−4,10 kg/ngày')).toBeInTheDocument()
    // Dòng phụ ghi đúng hai lần cân dùng để tính, không còn "6 lần cân".
    expect(within(nextSteps).getByText('342 kg (01/10) → 100 kg (29/11) Giảm 242 kg trong 59 ngày')).toBeInTheDocument()
    expect(within(projection).getByText('Tính theo ADG')).toBeInTheDocument()
    expect(within(projection).getByText('−4,10 kg/ngày')).toBeInTheDocument()
    expect(nextSteps).not.toHaveTextContent('kg/tháng')
    expect(nextSteps).not.toHaveTextContent('≈')
    expect(within(nextSteps).getByText('Cân không tăng nên không ước tính')).toBeInTheDocument()
    const progress = screen.getByRole('region', { name: 'Tiến độ vỗ béo' })
    // Bò demo mục tiêu 380 kg: 100 / 380 = 26%, không còn 0% khi bò sụt cân.
    expect(within(progress).getByText('26%')).toBeInTheDocument()
    expect(within(progress).getByText('100 / 380 kg')).toBeInTheDocument()
    expect(within(progress).getByText('Giảm 242 kg so với 01/10')).toHaveClass('text-warn-fg')

    // Biểu đồ: một điểm cho ngày 29/11 (lần cân cuối ngày), không vẽ 150 / 350 kg.
    const chart = within(screen.getByRole('region', { name: 'Cân nặng theo thời gian' })).getByRole('img')
    expect(chart.querySelectorAll('circle')).toHaveLength(3)
    expect(within(chart).queryByText('150 kg')).not.toBeInTheDocument()

    const history = screen.getByRole('region', { name: /^Lịch sử đo/ })
    expect(within(history).getByRole('columnheader', { name: 'Thay đổi' })).toBeInTheDocument()
    expect(within(history).queryByText(/ADG/)).not.toBeInTheDocument()
    const row = (at: string) => within(history).getByRole('row', { name: new RegExp(at) })
    expect(within(row('29/11/2026 16:43')).getByText('−250 kg')).toBeInTheDocument()
    expect(within(row('29/11/2026 16:43')).getByText('so với 16:39')).toBeInTheDocument()
    expect(within(row('29/11/2026 16:39')).getByText('+200 kg')).toBeInTheDocument()
    expect(within(row('29/11/2026 16:37')).getByText('−202 kg')).toBeInTheDocument()
    expect(within(row('29/11/2026 16:37')).getByText('so với 01/11')).toBeInTheDocument()
    expect(within(row('01/11/2026 08:30')).getByText('+10 kg')).toBeInTheDocument()
    expect(within(row('05/11/2026 09:00')).getAllByText('—').length).toBeGreaterThan(0)
  })

  it('D92: "Cân lúc nhập" hiện nguồn, không có Sửa / Xóa và không mở popup sửa', async () => {
    const base = await growthApi.getProfile('BC-000203')
    const rec = (id: number, measuredAt: string, weightKg: number, source: GrowthRecord['source']): GrowthRecord => ({
      id, cattleCode: 'BC-000203', measuredAt, recordedAt: measuredAt, measuredBy: 1, measuredByName: 'Local Owner',
      method: 'SCALE', basis: 'MEASURED', weightKg, status: 'VALID', corrected: false, version: 0, revisions: [], source,
    })
    const records = [rec(1, '2026-03-18T00:00', 200, 'HERD_ENTRY'), rec(2, '2026-11-29T18:12', 300, 'MANUAL')]
    vi.spyOn(growthApi, 'getProfile').mockResolvedValue(buildProfile(base.cattle, records, '2026-11-29T19:00'))

    renderAs('OWNER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth')
    const history = await screen.findByRole('region', { name: /^Lịch sử đo/ })
    const entryRow = within(history).getByRole('row', { name: /18\/03\/2026/ })
    expect(within(entryRow).getByText('Cân lúc nhập · thực tế')).toBeInTheDocument()
    expect(within(entryRow).getByText('18/03/2026')).toBeInTheDocument()
    expect(within(entryRow).getByText('Sửa qua phiếu nhập')).toBeInTheDocument()
    expect(within(entryRow).queryByRole('button', { name: 'Sửa' })).not.toBeInTheDocument()
    const manualRow = within(history).getByRole('row', { name: /29\/11\/2026/ })
    expect(within(manualRow).getByRole('button', { name: 'Sửa' })).toBeInTheDocument()
    // Biểu đồ có cả mốc cân lúc nhập (cũ hơn 120 ngày).
    const chart = within(screen.getByRole('region', { name: 'Cân nặng theo thời gian' })).getByRole('img')
    expect(chart.querySelectorAll('circle')).toHaveLength(2)
  })

  it('D92: mở thẳng popup sửa "Cân lúc nhập" qua URL thì báo sửa qua phiếu nhập', async () => {
    const base = await growthApi.getProfile('BC-000203')
    const entry: GrowthRecord = {
      id: 1, cattleCode: 'BC-000203', measuredAt: '2026-03-18T00:00', recordedAt: '2026-03-18T00:00', measuredBy: 1, measuredByName: 'Local Owner',
      method: 'SCALE', basis: 'MEASURED', weightKg: 200, status: 'VALID', corrected: false, version: 0, revisions: [], source: 'HERD_ENTRY',
    }
    vi.spyOn(growthApi, 'getProfile').mockResolvedValue(buildProfile(base.cattle, [entry], '2026-11-29T19:00'))

    renderAs('MANAGER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth&m=correct&r=1')
    expect(await screen.findByText('Cân lúc nhập chỉ sửa hoặc xóa được qua phiếu nhập.')).toBeInTheDocument()
    expect(screen.queryByRole('dialog', { name: 'Sửa bản ghi cân' })).not.toBeInTheDocument()
  })

  it('Quản lý ghi nhận được lần cân mới và danh sách cập nhật', async () => {
    const user = userEvent.setup()
    renderAs('MANAGER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth&m=record')
    await screen.findByLabelText('Cân nặng')
    const dialog = screen.getByRole('dialog')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu đánh giá' }))
    expect(await within(dialog).findByText('Nhập cân nặng, BCS hoặc cả hai.')).toBeInTheDocument()
    await user.type(within(dialog).getByLabelText('Cân nặng'), '322')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu đánh giá' }))
    expect(await screen.findByText('Đã lưu đánh giá cho BC-000203.')).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect((await screen.findAllByText('322 kg')).length).toBeGreaterThan(0)
  })

  it('D94: popup ghi cân không còn phương pháp / thước dây; BCS là ô chọn cạnh cân nặng', async () => {
    const user = userEvent.setup()
    const record = vi.spyOn(growthApi, 'record')
    renderAs('MANAGER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth&m=record')
    await screen.findByLabelText('Cân nặng')
    const dialog = screen.getByRole('dialog')
    expect(within(dialog).queryByText(/Phương pháp/)).not.toBeInTheDocument()
    expect(within(dialog).queryByLabelText('Thước dây')).not.toBeInTheDocument()
    expect(within(dialog).queryByLabelText(/Vòng ngực/)).not.toBeInTheDocument()
    const bcs = within(dialog).getByRole('combobox', { name: 'Điểm thể trạng BCS' })
    expect(bcs).toHaveDisplayValue('Không chấm')
    // Chỉ chọn ngày, mặc định hôm nay; giờ tự lấy giờ hiện tại.
    const { now } = await growthApi.formOptions('BC-000203')
    const day = within(dialog).getByLabelText('Ngày đo *')
    expect(day).toHaveAttribute('type', 'date')
    expect(day).toHaveValue(now.slice(0, 10))
    await user.type(within(dialog).getByLabelText('Cân nặng'), '322')
    await user.selectOptions(bcs, '3')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu đánh giá' }))
    expect(record).toHaveBeenCalledWith('BC-000203', expect.objectContaining({ measuredAt: now, weightKg: 322, bcs: 3 }))
    expect(record.mock.calls[0][1]).not.toHaveProperty('method')
  })

  it('D51: gõ chữ vào ô cân nặng thì báo dưới ô, không âm thầm chỉ lưu BCS', async () => {
    const user = userEvent.setup()
    const record = vi.spyOn(growthApi, 'record')
    renderAs('MANAGER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth&m=record')
    await screen.findByLabelText('Cân nặng')
    const dialog = screen.getByRole('dialog')
    await user.type(within(dialog).getByLabelText('Cân nặng'), 'ba trăm')
    await user.selectOptions(within(dialog).getByRole('combobox', { name: 'Điểm thể trạng BCS' }), '3')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu đánh giá' }))
    expect(await within(dialog).findByText('Cân nặng phải là số, ví dụ 325 hoặc 325,5.')).toBeInTheDocument()
    await expect(record.mock.results[0].value).rejects.toBeInstanceOf(Error)
    record.mockRestore()
  })

  it('D43: popup Sửa chỉ để sửa, ghi chú không bắt buộc và điền sẵn ghi chú của lần sửa gần nhất', async () => {
    const real = await growthDemoStore.getProfile('BC-000203')
    const target = real.records.find((r) => r.status === 'VALID')!
    const withNote = { ...target, revisions: [{ at: '2026-07-21T09:00', by: 'Lê Thị Mai', action: 'CORRECT' as const, reason: 'Đối chiếu sổ cân', before: { measuredAt: target.measuredAt } }] }
    const spy = vi.spyOn(growthApi, 'getProfile').mockResolvedValue({ ...real, records: real.records.map((r) => (r.id === target.id ? withNote : r)) })
    renderAs('MANAGER', <GrowthProfileTab cattleCode="BC-000203" />, `/?tab=growth&m=correct&r=${target.id}`)
    const dialog = await screen.findByRole('dialog', { name: /Sửa bản ghi cân/ })
    expect(within(dialog).queryByRole('radiogroup', { name: 'Hành động' })).not.toBeInTheDocument()
    expect(within(dialog).getByLabelText('Ghi chú')).toHaveValue('Đối chiếu sổ cân')
    spy.mockRestore()
  })

  it('D43: sửa được khi để trống ghi chú', async () => {
    const user = userEvent.setup()
    renderAs('MANAGER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth')
    await screen.findByText(/^Lịch sử đo \(/)
    await user.click(screen.getAllByRole('button', { name: 'Sửa' })[0])
    const dialog = await screen.findByRole('dialog')
    await user.clear(within(dialog).getByLabelText('Ghi chú'))
    await user.click(within(dialog).getByRole('button', { name: 'Lưu chỉnh sửa' }))
    expect(await screen.findByText(/Đã sửa bản ghi cân/)).toBeInTheDocument()
  })

  it('D43: Xóa hỏi xác nhận, rồi lần đo biến mất khỏi lịch sử đo', async () => {
    const user = userEvent.setup()
    renderAs('MANAGER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth')
    await screen.findByText(/^Lịch sử đo \(/)
    await user.click(screen.getAllByRole('button', { name: 'Xóa' })[0])
    const dialog = await screen.findByRole('dialog', { name: /Xóa lần đo/ })
    await user.click(within(dialog).getByRole('button', { name: 'Xóa' }))
    expect(await screen.findByText(/Đã xóa lần đo/)).toBeInTheDocument()
    expect(screen.queryByText('Đã xóa')).not.toBeInTheDocument()
  })

  it('D41: Chủ trại ghi nhận và sửa như Quản lý', async () => {
    renderAs('OWNER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth&m=record')
    expect(await screen.findByLabelText('Cân nặng')).toBeInTheDocument()
    expect(screen.getByRole('dialog')).toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: 'Sửa' }).length).toBeGreaterThan(0)
  })

  it('TECHNICIAN chỉ xem, không có nút ghi nhận và cột Thao tác', async () => {
    renderAs('TECHNICIAN', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth&m=record')
    await screen.findByText(/^Lịch sử đo \(/)
    expect(screen.queryByRole('button', { name: /Ghi nhận cân & BCS/ })).not.toBeInTheDocument()
    expect(screen.queryByText('Thao tác')).not.toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })

  // Lỗi phát hiện khi thử trên trình duyệt (16/11/2026): bò trên phiếu chết PENDING mất nút ghi cân mà không báo lý do.
  it('R-08-10: bò chờ xác nhận chết / mất báo lý do, không mở ghi mới nhưng vẫn sửa / xóa được', async () => {
    const real = await growthDemoStore.getProfile('BC-000203')
    const spy = vi.spyOn(growthApi, 'getProfile').mockResolvedValue({ ...real, cattle: { ...real.cattle, exitPending: true } })
    renderAs('MANAGER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth&m=record')
    expect(await screen.findByText(/Chờ xác nhận chết \/ mất: BC-000203 không ghi được lần cân mới/)).toBeInTheDocument()
    expect(screen.getByText(/Vẫn sửa hoặc xóa được các bản ghi cân đã có/)).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: 'Sửa' }).length).toBeGreaterThan(0)
    spy.mockRestore()
  })

  it('bò chờ xác nhận chết / mất: Kỹ thuật viên chỉ thấy lý do, không thấy câu về sửa / loại trừ', async () => {
    const real = await growthDemoStore.getProfile('BC-000203')
    const spy = vi.spyOn(growthApi, 'getProfile').mockResolvedValue({ ...real, cattle: { ...real.cattle, exitPending: true } })
    renderAs('TECHNICIAN', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth')
    expect(await screen.findByText(/Chờ xác nhận chết \/ mất: BC-000203/)).toBeInTheDocument()
    expect(screen.queryByText(/Vẫn sửa hoặc loại trừ/)).not.toBeInTheDocument()
    spy.mockRestore()
  })

  it('lần cân tới đã quá hạn: tô đỏ, ghi số ngày quá hạn mà vẫn giữ chữ "ước tính" cạnh số cân dự báo', async () => {
    const real = await growthDemoStore.getProfile('BC-000203')
    // Lần cân tới 09/11/2026 (10/10 + 30 ngày); hôm nay của trại 20/11/2026.
    const spy = vi.spyOn(growthApi, 'getProfile').mockResolvedValue({ ...real, today: '2026-11-20' })
    renderAs('MANAGER', <GrowthProfileTab cattleCode="BC-000203" />, '/?tab=growth')
    const nextSteps = await screen.findByRole('region', { name: 'Tăng cân và lần cân tới' })
    expect(within(nextSteps).getByText('≈ 331 kg')).toBeInTheDocument()
    expect(within(nextSteps).getByText('Quá hạn 11 ngày · Ước tính nếu giữ ADG hiện tại')).toBeInTheDocument()
    spy.mockRestore()
  })

  it('bò chưa có lần đo hiện trạng thái rỗng', async () => {
    renderAs('MANAGER', <GrowthProfileTab cattleCode="BC-000219" />, '/?tab=growth')
    expect(await screen.findByText('Chưa có lần đo nào')).toBeInTheDocument()
    expect(screen.getByText('Chưa có lần cân hợp lệ để vẽ biểu đồ.')).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Dự kiến xuất bán' })).not.toBeInTheDocument()
    // D72: không có dự kiến – một khối nổi bật "Cân gần nhất" (tăng cân, thể trạng, lần cân tới) đứng trước biểu đồ.
    const summary = screen.getByRole('heading', { name: 'Cân gần nhất' }).closest('section') as HTMLElement
    expect(summary).toHaveClass('bg-brand-dark')
    expect(within(summary).getByText('Thể trạng (BCS)')).toBeInTheDocument()
    expect(within(summary).getByText(/Lần cân tới/)).toBeInTheDocument()
    expect(summary.compareDocumentPosition(screen.getByRole('region', { name: 'Cân nặng theo thời gian' })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it('bản kỹ thuật viên chỉ đọc', async () => {
    renderAs('TECHNICIAN', <GrowthTechnicianTab cattleCode="BC-000203" />)
    expect(await screen.findByText('Cân nặng theo thời gian')).toBeInTheDocument()
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
  })
})
