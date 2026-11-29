import { beforeEach, describe, expect, it } from 'vitest'
import { fireEvent, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { reproductionApi, resetReproductionDemo } from '../../../src/features/reproduction/api/reproductionApi'
import ReproductionProfileTab from '../../../src/features/reproduction/components/ReproductionProfileTab'
import ReproductionTechnicianTab from '../../../src/features/reproduction/components/ReproductionTechnicianTab'
import CalvingPage from '../../../src/features/reproduction/pages/CalvingPage'
import TechnicianProfile from '../../../src/features/cattle/components/TechnicianProfile'
import { SessionContext } from '../../../src/app/session/sessionContext'

const technician = { role: 'TECHNICIAN' as const, fullName: 'Lê Thị Mai', email: 'mai@x.vn', farmId: 1, farmName: 'Trại bò Yên Bài – Ba Vì', logout: async () => undefined }
const profileAt = (code: string, role: 'MANAGER' | 'OWNER' | 'TECHNICIAN' = 'MANAGER') =>
  render(<MemoryRouter initialEntries={[`/cattle/${code}?tab=repro`]}><ReproductionProfileTab cattleCode={code} role={role} /></MemoryRouter>)

beforeEach(async () => { await resetReproductionDemo() })

describe('profile tab: awaiting adult female', () => {
  it('TC-11-01: shows Chờ phối and both record actions for an adult breeding cow with no events', async () => {
    const cow = await reproductionApi.getProfile('BC-000240')
    expect(cow).toMatchObject({ lifeStage: 'ADULT', purposeType: 'BREEDING', status: 'AWAITING_BREEDING', servicesInCurrentCycle: 0, events: [] })

    profileAt('BC-000240')
    expect(await screen.findByText('Chờ phối')).toBeInTheDocument()
    expect(screen.queryByText('Số lần phối (chu kỳ này)')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ghi động dục' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ghi phối giống' })).toBeInTheDocument()
  })
})

describe('profile tab: More menu', () => {
  it('ẩn nút "Thêm" khi mọi thao tác trong menu đã có nút riêng (bò mang thai)', async () => {
    profileAt('BC-000087')
    expect(await screen.findByText('Trạng thái sinh sản')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ghi khám thai' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ghi sự kiện đẻ' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Thêm' })).not.toBeInTheDocument()
  })
  it('bò đã phối – chờ khám thai không có nút Ghi phối giống (spec FE-11 §3.3)', async () => {
    profileAt('BC-000061')
    expect(await screen.findByText('Đã phối – chờ khám thai')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Ghi phối giống' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ghi khám thai' })).toBeInTheDocument()
  })
})

describe('profile tab: estrus female (frame 2616:4352)', () => {
  it('shows the status card with record buttons, indicators note, eligibility, window and timeline', async () => {
    const user = userEvent.setup()
    profileAt('BC-000142')
    expect(await screen.findByText('Trạng thái sinh sản')).toBeInTheDocument()
    expect(screen.getByText('236 kg')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ghi động dục' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ghi phối giống' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Ghi sự kiện đẻ' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Thêm' }))
    expect(screen.getByRole('menuitem', { name: 'Ghi khám thai' })).toBeInTheDocument()
    expect(screen.getByRole('menuitem', { name: /Ghi sự kiện đẻ/ })).toBeInTheDocument()

    // D68: bò chưa đẻ và chưa phối trong chu kỳ thì không có dải chỉ số (không hiện ô "—").
    expect(screen.queryByText('Chỉ số sinh sản')).not.toBeInTheDocument()
    expect(screen.getByText('Điều kiện xét phối')).toBeInTheDocument()
    expect(screen.getByText('Đạt 3/3')).toBeInTheDocument()
    expect(screen.getByText('Tuổi ≥ 13 tháng')).toBeInTheDocument()
    expect(screen.getByText('Cân ≥ 230 kg')).toBeInTheDocument()
    expect(screen.getByText('Cửa sổ phối gợi ý')).toBeInTheDocument()
    expect(screen.getByText(/14:30 – 18:30/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Sửa 19/10/2026 18:10' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Xóa 22/09/2026 07:00' })).toBeInTheDocument()
  })

  it('opens the correct dialog from a timeline row and marks the row as edited after saving', async () => {
    const user = userEvent.setup()
    profileAt('BC-000142')
    await user.click(await screen.findByRole('button', { name: 'Sửa 19/10/2026 18:10' }))
    const dialog = await screen.findByRole('dialog', { name: 'Sửa bản ghi động dục' })
    await user.type(within(dialog).getByRole('textbox', { name: 'Mô tả' }), ', kêu rống')
    await user.type(within(dialog).getByRole('textbox', { name: 'Ghi chú' }), 'Bổ sung dấu hiệu')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu chỉnh sửa' }))
    expect(await screen.findByText('Đã sửa')).toBeInTheDocument()
    expect(screen.getByText('Bồn chồn, nhảy lên con khác, kêu rống')).toBeInTheDocument()
  })

  it('gives the owner the record buttons like a manager (D41)', async () => {
    profileAt('BC-000142', 'OWNER')
    await screen.findByText('Trạng thái sinh sản')
    expect(screen.getByRole('button', { name: 'Ghi động dục' })).toBeInTheDocument()
  })

  it('gives the technician a read-only tab without record buttons or row actions', async () => {
    profileAt('BC-000142', 'TECHNICIAN')
    await screen.findByText('Trạng thái sinh sản')
    expect(screen.queryByRole('button', { name: 'Ghi động dục' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^Sửa / })).not.toBeInTheDocument()
  })
})

describe('profile tab: pregnant female (frame 2617:10399)', () => {
  it('shows the current pregnancy, calf history, indicator strip and a primary calving button', async () => {
    const user = userEvent.setup()
    profileAt('BC-000087')
    expect(await screen.findByText('Thai kỳ hiện tại')).toBeInTheDocument()
    expect(screen.getByText('22/10/2026 · đã xác nhận')).toBeInTheDocument()
    expect(screen.getByText('12/01/2026 · TTNT · BRD-204')).toBeInTheDocument()
    expect(screen.getByText('Ngày phối + 283 ngày')).toBeInTheDocument()
    expect(screen.getByText('Lịch sử sinh bê')).toBeInTheDocument()
    expect(screen.getByText('Bê 1: Sống · Cái · 22 kg')).toBeInTheDocument()
    // D79: Chỉ số sinh sản gập sẵn, dòng tóm tắt giữ số lứa và lần đẻ gần nhất; mở ra mới thấy đủ.
    const indicators = screen.getByRole('button', { name: 'Chỉ số sinh sản' })
    expect(indicators).toHaveAttribute('aria-expanded', 'false')
    expect(screen.getByText(/^Số lứa đẻ: \d+ · Lần đẻ gần nhất: /)).toBeInTheDocument()
    expect(screen.queryByText('Tuổi đẻ lứa đầu')).not.toBeInTheDocument()
    await user.click(indicators)
    expect(screen.getByText('Tuổi đẻ lứa đầu')).toBeInTheDocument()
    expect(screen.getByText('3 lần đậu / 5 lần phối')).toBeInTheDocument()
    for (const label of ['Ghi khám thai', 'Ghi diễn biến thai', 'Ghi sự kiện đẻ']) expect(screen.getByRole('button', { name: label })).toBeInTheDocument()

    await user.selectOptions(screen.getByRole('combobox', { name: 'Loại sự kiện' }), 'PREGNANCY_CHECK')
    expect(screen.getAllByText('Khám thai').length).toBeGreaterThan(1)
    expect(screen.queryByText('Biến chứng · Phù chân sau, đi lại chậm · ca HC-0415')).not.toBeInTheDocument()
  })
})

describe('calving page (frames 2617:10907, 2617:11217)', () => {
  const calvingAt = (role: 'MANAGER' | 'OWNER' | 'TECHNICIAN' = 'MANAGER') => render(
    <MemoryRouter initialEntries={['/cattle/BC-000087/sinh-san/de']}>
      <Routes>
        <Route path="/cattle/:code/sinh-san/de" element={<CalvingPage role={role} />} />
        <Route path="/cattle/:code" element={<h1>Hồ sơ bò</h1>} />
      </Routes>
    </MemoryRouter>,
  )

  it('lays the page out like the frame and links back to the profile', async () => {
    calvingAt()
    expect(await screen.findByRole('heading', { name: 'Ghi sự kiện đẻ' })).toBeInTheDocument()
    expect(screen.getByText('BC-000087 “Mận” · Lai Sind · Chuồng D – Chuồng đẻ · thai kỳ 3')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Quay lại hồ sơ' })).toHaveAttribute('href', '/cattle/BC-000087?tab=repro')
    expect(screen.getByText('Kết quả bê (1)')).toBeInTheDocument()
    expect(screen.getByLabelText('Bò mẹ')).toHaveValue('BC-000087 · Lai Sind · D')
    // D95: bỏ sót nhau, kiểu đẻ, tình trạng bò mẹ và cơ sở cân; người đỡ đẻ là ô chọn.
    for (const text of ['Sót nhau (quá 12 giờ)', 'Kiểu đẻ', 'Tình trạng bò mẹ sau đẻ', 'Cơ sở cân']) expect(screen.queryByText(text)).not.toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: 'Người đỡ đẻ' })).toBeInTheDocument()
  })

  it('shows the red duplicate-tag error on the field, keeps the typed values, then saves and updates the profile', async () => {
    const user = userEvent.setup()
    calvingAt()
    const group = await screen.findByRole('group', { name: 'Bê số 1' })
    await user.click(within(group).getByRole('radio', { name: 'Đăng ký ngay' }))
    const tag = within(group).getByRole('textbox', { name: 'Số thẻ tai' })
    await user.type(tag, 'QR-6701-0001')
    fireEvent.change(within(group).getByRole('textbox', { name: 'Cân sơ sinh' }), { target: { value: '24' } })
    await user.click(screen.getByRole('button', { name: 'Lưu sự kiện đẻ' }))

    // D51: lỗi trùng mã là lỗi nhập liệu nên chỉ hiện đỏ dưới ô, không mở popup.
    expect(await within(group).findByText('Mã QR-6701-0001 đã dùng cho bò BC-000112')).toBeInTheDocument()
    expect(screen.queryByRole('dialog', { name: 'Chưa ghi được sự kiện đẻ' })).not.toBeInTheDocument()
    expect(tag).toHaveAttribute('aria-invalid', 'true')
    expect(tag).toHaveValue('QR-6701-0001')
    expect(within(group).getByText('Mã QR-6701-0001 đã dùng cho bò BC-000112')).toHaveClass('text-err-fg')
    expect(within(group).getByRole('textbox', { name: 'Cân sơ sinh' })).toHaveValue('24')
    expect((await reproductionApi.getProfile('BC-000087')).status).toBe('PREGNANT')

    await user.clear(tag)
    await user.type(tag, 'QR-6701-0249')
    await user.click(screen.getByRole('button', { name: 'Lưu sự kiện đẻ' }))
    expect(await screen.findByRole('heading', { name: 'Hồ sơ bò' })).toBeInTheDocument()
    const saved = await reproductionApi.getProfile('BC-000087')
    expect(saved.status).toBe('POST_CALVING')
    expect(saved.calvings[0]?.calves[0]).toMatchObject({ earTag: 'QR-6701-0249', weightKg: 24, weightBasis: 'MEASURED', registrationStatus: 'REGISTERED' })

    render(<MemoryRouter><ReproductionProfileTab cattleCode="BC-000087" role="MANAGER" /></MemoryRouter>)
    expect(await screen.findAllByText('Lịch sử sinh bê')).not.toHaveLength(0)
    expect(screen.getAllByText(/QR-6701-0249/).length).toBeGreaterThan(0)
  })

  it('FE-12 Q5 / D36: registers a calf now without a tag; the hint says the code is given when the entry voucher is posted', async () => {
    const user = userEvent.setup()
    calvingAt()
    const group = await screen.findByRole('group', { name: 'Bê số 1' })
    await user.click(within(group).getByRole('radio', { name: 'Đăng ký ngay' }))
    expect(within(group).getByText('Số thẻ tai')).toBeInTheDocument()
    expect(within(group).queryByText('Số thẻ tai *')).not.toBeInTheDocument()
    // D95: bỏ chú thích dưới ô Số thẻ tai.
    expect(within(group).queryByText(/Để trống thì hệ thống cấp mã/)).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Lưu sự kiện đẻ' }))
    expect(await screen.findByRole('heading', { name: 'Hồ sơ bò' })).toBeInTheDocument()
    const calf = (await reproductionApi.getProfile('BC-000087')).calvings[0]?.calves[0]
    expect(calf).toMatchObject({ registrationStatus: 'REGISTERED' })
    expect(calf?.earTag).toMatch(/^BC-\d{6}$/) // local mode gives a code like the backend does when posting
  })

  it('adds, limits and removes calf blocks', async () => {
    const user = userEvent.setup()
    calvingAt()
    await screen.findByRole('group', { name: 'Bê số 1' })
    for (let i = 0; i < 5; i += 1) await user.click(screen.getByRole('button', { name: 'Thêm bê' }))
    expect(screen.getAllByRole('group', { name: /^Bê số / })).toHaveLength(4)
    expect(screen.getByRole('button', { name: 'Thêm bê' })).toBeDisabled()
    await user.click(within(screen.getByRole('group', { name: 'Bê số 4' })).getByRole('button', { name: 'Xóa bê' }))
    expect(screen.getAllByRole('group', { name: /^Bê số / })).toHaveLength(3)
  })

  it('D51: cân sơ sinh gõ chữ báo đỏ dưới ô, giữ nguyên chữ đã gõ, không lưu', async () => {
    const user = userEvent.setup()
    calvingAt()
    const first = await screen.findByRole('group', { name: 'Bê số 1' })
    fireEvent.change(within(first).getByRole('textbox', { name: 'Cân sơ sinh' }), { target: { value: 'hai mươi' } })
    await user.click(screen.getByRole('button', { name: 'Lưu sự kiện đẻ' }))
    expect(await within(first).findByText('Bê số 1: cân nặng phải từ 1 đến 80 kg.')).toBeInTheDocument()
    expect(within(first).getByRole('textbox', { name: 'Cân sơ sinh' })).toHaveValue('hai mươi')
    expect((await reproductionApi.getProfile('BC-000087')).status).toBe('PREGNANT')
  })

  it('lets the owner record like a manager (D41)', async () => {
    calvingAt('OWNER')
    await screen.findByRole('heading', { name: 'Ghi sự kiện đẻ' })
    expect(screen.queryByText(/xem ở chế độ chỉ đọc/)).not.toBeInTheDocument()
    expect(await screen.findByRole('button', { name: 'Lưu sự kiện đẻ' })).toBeEnabled()
  })

  it('stays read-only for the technician', async () => {
    calvingAt('TECHNICIAN')
    await screen.findByRole('heading', { name: 'Ghi sự kiện đẻ' })
    expect(screen.getByText('Chế độ chỉ xem.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Lưu sự kiện đẻ' })).toBeDisabled()
  })
})

describe('technician tab (frames 2617:12112, 2617:12205)', () => {
  it('computes the breeding condition from the real rule and links "Xem tất cả" to the timeline tab', async () => {
    render(<MemoryRouter><ReproductionTechnicianTab cattleCode="BC-000142" /></MemoryRouter>)
    expect(await screen.findByText('Điều kiện phối')).toBeInTheDocument()
    expect(screen.getByText('Đạt 3/3')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Xem tất cả' })).toHaveAttribute('href', '/kt/dan-bo/BC-000142?tab=timeline')
  })

  it('shows a failed condition instead of a fixed pass', async () => {
    render(<MemoryRouter><ReproductionTechnicianTab cattleCode="BC-000188" /></MemoryRouter>)
    expect(await screen.findByText('Chưa đạt 2/3')).toBeInTheDocument()
    expect(screen.queryByText('Đạt 3/3')).not.toBeInTheDocument()
  })

  it('shows the pregnancy card and calf history for a pregnant cow', async () => {
    render(<MemoryRouter><ReproductionTechnicianTab cattleCode="BC-000087" /></MemoryRouter>)
    expect(await screen.findByText('Thai kỳ lần 3')).toBeInTheDocument()
    expect(screen.getByText('LỊCH SỬ SINH BÊ')).toBeInTheDocument()
    expect(screen.getByText('Bê 1: Sống · Cái · 22 kg · BC-000171')).toBeInTheDocument()
  })

  it('opens the Sinh sản tab of the technician profile from ?tab=repro', async () => {
    render(
      <SessionContext.Provider value={technician}>
        <MemoryRouter initialEntries={['/kt/dan-bo/BC-000142?tab=repro']}>
          <Routes><Route path="/kt/dan-bo/:code" element={<TechnicianProfile />} /></Routes>
        </MemoryRouter>
      </SessionContext.Provider>,
    )
    expect(await screen.findByText('Cửa sổ phối gợi ý')).toBeInTheDocument()
    expect(screen.getByText('DÒNG THỜI GIAN SINH SẢN')).toBeInTheDocument()
  })
})
