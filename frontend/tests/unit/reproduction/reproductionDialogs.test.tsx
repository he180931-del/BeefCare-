import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import ReproductionActionDialog from '../../../src/features/reproduction/components/ReproductionActionDialog'
import { REPRODUCTION_DEMO } from '../../../src/features/reproduction/data/reproductionMock'
import { ReproductionValidationError } from '../../../src/features/reproduction/domain/reproductionRules'
import type { CalvingRecord, ReproductionCommand, ReproductionEvent, ReproductionFemale } from '../../../src/features/reproduction/types'
import { SessionContext, type Session } from '../../../src/app/session/sessionContext'

type Target = Parameters<typeof ReproductionActionDialog>[0]['target']
const cow = (code: string): ReproductionFemale => REPRODUCTION_DEMO.find((row) => row.cattleCode === code)!
const eventOf = (code: string, id: string) => cow(code).events.find((event) => event.id === id)!

function open(target: Target, code: string) {
  const handlers = {
    onClose: vi.fn(),
    onRecord: vi.fn(async (_command: ReproductionCommand) => undefined),
    onCorrectEvent: vi.fn(async (_id: string, _patch: Partial<ReproductionEvent>, _reason: string) => undefined),
    onVoidEvent: vi.fn(async (_id: string, _reason: string) => undefined),
    onCorrectCalving: vi.fn(async (_id: string, _patch: Partial<CalvingRecord>, _reason: string) => undefined),
    onVoidCalving: vi.fn(async (_id: string, _reason: string) => undefined),
    onVoidCalf: vi.fn(async (_id: string, _calf: string, _reason: string) => undefined),
  }
  render(<MemoryRouter><ReproductionActionDialog target={target} profile={cow(code)} {...handlers} /></MemoryRouter>)
  return { user: userEvent.setup(), ...handlers }
}

describe('record dialogs follow the Figma frames', () => {
  it('estrus: signs use the frame wording and the observer comes from the member list', async () => {
    const { user, onRecord } = open({ mode: 'record', action: 'RECORD_ESTRUS' }, 'BC-000142')
    const dialog = screen.getByRole('dialog', { name: 'Ghi động dục' })
    for (const sign of ['Đứng yên cho nhảy', 'Chảy dịch nhờn trong', 'Nhảy lên con khác', 'Kêu rống', 'Âm hộ sưng đỏ']) {
      expect(within(dialog).getByRole('checkbox', { name: sign })).toBeInTheDocument()
    }
    expect(within(dialog).getByRole('option', { name: 'Lê Thị Mai · Kỹ thuật viên' })).toBeInTheDocument()
    // D71: con bò chỉ hiện ở dòng phụ dưới tiêu đề, không còn ô "Bò cái" chỉ đọc.
    expect(within(dialog).getByText('BC-000142 · Số tai 0142 · Zebu đỏ · Chuồng C1')).toBeInTheDocument()
    expect(within(dialog).queryByLabelText('Bò cái')).not.toBeInTheDocument()

    await user.selectOptions(within(dialog).getByRole('combobox', { name: 'Người quan sát' }), 'Lê Thị Mai')
    await user.click(within(dialog).getByRole('checkbox', { name: 'Đứng yên cho nhảy' }))
    await user.click(within(dialog).getByRole('checkbox', { name: 'Chảy dịch nhờn trong' }))
    // Outside the 12-hour duplicate window of the seeded estrus events.
    fireEvent.change(within(dialog).getByLabelText('Thời điểm quan sát', { selector: 'input' }), { target: { value: '2026-10-18T09:00' } })
    await user.click(within(dialog).getByRole('button', { name: 'Lưu động dục' }))

    expect(onRecord).toHaveBeenCalledWith(expect.objectContaining({
      type: 'ESTRUS', observer: 'Lê Thị Mai', signs: ['Đứng yên cho nhảy', 'Chảy dịch nhờn trong'],
    }))
  })

  it('breeding: shows the eligibility badge, links the latest estrus and computes the read-only expected date', async () => {
    const { user, onRecord } = open({ mode: 'record', action: 'RECORD_BREEDING' }, 'BC-000142')
    const dialog = screen.getByRole('dialog', { name: 'Ghi phối giống – lần phối 1' })
    expect(within(dialog).getByText('Đạt 3/3 · tuổi, cân nặng, sức khỏe')).toBeInTheDocument()

    fireEvent.change(within(dialog).getByLabelText('Thời điểm phối', { selector: 'input' }), { target: { value: '2026-10-20T15:10' } })
    expect(within(dialog).getByRole('combobox', { name: 'Liên kết động dục' })).toHaveValue('re-142-e3')
    const expected = within(dialog).getByLabelText('Ngày dự kiến đẻ (tạm tính)')
    expect(expected).toHaveValue('30/07/2027')
    expect(expected).toHaveAttribute('readonly')

    await user.selectOptions(within(dialog).getByRole('combobox', { name: 'Đực giống trong trại' }), 'sire-1')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu phối giống' }))
    expect(onRecord).toHaveBeenCalledWith(expect.objectContaining({
      type: 'BREEDING', linkedEstrusId: 're-142-e3', sireSource: 'FARM', farmSireId: 'sire-1', method: 'NATURAL_SERVICE',
    }))
  })

  it('breeding: a female who does not meet the conditions gets a warning but can still save', async () => {
    const { user, onRecord } = open({ mode: 'record', action: 'RECORD_BREEDING' }, 'BC-000188')
    const dialog = screen.getByRole('dialog', { name: 'Ghi phối giống – lần phối 1' })
    expect(within(dialog).getByText(/Chưa đạt 2\/3 · cân nặng/)).toBeInTheDocument()
    expect(within(dialog).getByText(/Chưa đạt điều kiện phối.*vẫn có thể ghi/)).toBeInTheDocument()
    await user.click(within(dialog).getByRole('radio', { name: 'Ngoài trại' }))
    await user.selectOptions(within(dialog).getByRole('combobox', { name: 'Giống đực giống' }), 'Brahman đỏ')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu phối giống' }))
    expect(onRecord).toHaveBeenCalledWith(expect.objectContaining({ type: 'BREEDING', sireSource: 'EXTERNAL', externalSireBreed: 'Brahman đỏ' }))
  })

  it('ghi chú của popup phối giống và khám thai là ô nhiều dòng như các popup khác', () => {
    open({ mode: 'record', action: 'RECORD_BREEDING' }, 'BC-000188')
    const note = within(screen.getByRole('dialog')).getByLabelText('Ghi chú')
    expect(note.tagName).toBe('TEXTAREA')
    expect(within(screen.getByRole('dialog')).getByText('Tối đa 500 ký tự')).toBeInTheDocument()
  })

  it('D95: phối tự nhiên mới có nguồn đực giống; mỗi nguồn hiện đúng một ô', async () => {
    const { user } = open({ mode: 'record', action: 'RECORD_BREEDING' }, 'BC-000188')
    const dialog = screen.getByRole('dialog', { name: 'Ghi phối giống – lần phối 1' })
    expect(within(dialog).getByRole('radio', { name: 'Trong trại' })).toBeChecked()
    expect(within(dialog).getByRole('combobox', { name: 'Đực giống trong trại' })).toBeInTheDocument()
    expect(within(dialog).queryByRole('combobox', { name: 'Giống đực giống' })).not.toBeInTheDocument()
    for (const name of ['Giống tinh', 'Mã ống tinh / lô tinh', 'Nhà cung cấp tinh']) expect(within(dialog).queryByLabelText(name)).not.toBeInTheDocument()
    await user.click(within(dialog).getByRole('radio', { name: 'Ngoài trại' }))
    expect(within(dialog).queryByRole('combobox', { name: 'Đực giống trong trại' })).not.toBeInTheDocument()
    expect(within(dialog).getByRole('combobox', { name: 'Giống đực giống' })).toBeInTheDocument()
  })

  it('D95: thụ tinh nhân tạo ẩn nguồn đực giống, bắt buộc giống tinh, hiện mã tinh và nhà cung cấp', async () => {
    const { user, onRecord } = open({ mode: 'record', action: 'RECORD_BREEDING' }, 'BC-000188')
    const dialog = screen.getByRole('dialog', { name: 'Ghi phối giống – lần phối 1' })
    await user.click(within(dialog).getByRole('radio', { name: 'Thụ tinh nhân tạo' }))
    expect(within(dialog).queryByRole('radio', { name: 'Trong trại' })).not.toBeInTheDocument()
    expect(within(dialog).queryByRole('combobox', { name: 'Đực giống trong trại' })).not.toBeInTheDocument()
    // "Giống tinh *" bắt buộc (kiểm tra ở reproductionRules, TC trong reproductionRules.test).
    expect(within(dialog).getByText('Giống tinh *')).toBeInTheDocument()

    await user.selectOptions(within(dialog).getByRole('combobox', { name: 'Giống tinh' }), 'Brahman đỏ')
    await user.type(within(dialog).getByLabelText('Mã ống tinh / lô tinh'), 'BRD-118')
    await user.type(within(dialog).getByLabelText('Nhà cung cấp tinh'), 'Trung tâm giống')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu phối giống' }))
    expect(onRecord).toHaveBeenCalledWith(expect.objectContaining({
      method: 'ARTIFICIAL_INSEMINATION', sireSource: 'EXTERNAL', farmSireId: '', externalSireBreed: 'Brahman đỏ', semenCode: 'BRD-118', semenSupplier: 'Trung tâm giống',
    }))
  })

  it('D95: người thực hiện là ô chọn có sẵn tài khoản đang dùng; "Khác" cho nhập tên', async () => {
    const onRecord = vi.fn(async (_command: ReproductionCommand) => undefined)
    const session = { role: 'OWNER', fullName: 'Trần Quốc Long', email: 'x@y.vn', farmId: 1, farmName: 'Trại', logout: async () => {} } as Session
    render(
      <SessionContext.Provider value={session}>
        <MemoryRouter><ReproductionActionDialog target={{ mode: 'record', action: 'RECORD_BREEDING' }} profile={cow('BC-000188')} onClose={vi.fn()} onRecord={onRecord}
          onCorrectEvent={vi.fn()} onVoidEvent={vi.fn()} onCorrectCalving={vi.fn()} onVoidCalving={vi.fn()} onVoidCalf={vi.fn()} /></MemoryRouter>
      </SessionContext.Provider>,
    )
    const user = userEvent.setup()
    const dialog = screen.getByRole('dialog', { name: 'Ghi phối giống – lần phối 1' })
    const performer = within(dialog).getByRole('combobox', { name: 'Người thực hiện' })
    expect(performer).toHaveValue('Trần Quốc Long')
    await user.selectOptions(performer, 'Khác (nhập tên)')
    await user.type(within(dialog).getByLabelText('Người thực hiện – tên người ngoài'), 'Dẫn tinh viên xã')
    await user.click(within(dialog).getByRole('radio', { name: 'Thụ tinh nhân tạo' }))
    await user.selectOptions(within(dialog).getByRole('combobox', { name: 'Giống tinh' }), 'Brahman đỏ')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu phối giống' }))
    expect(onRecord).toHaveBeenCalledWith(expect.objectContaining({ performer: 'Dẫn tinh viên xã' }))
  })

  it('pregnancy check: proposes the latest breeding and shows the read-only expected date', () => {
    open({ mode: 'record', action: 'RECORD_PREGNANCY_CHECK' }, 'BC-000061')
    const dialog = screen.getByRole('dialog', { name: 'Ghi khám thai' })
    expect(within(dialog).getByRole('combobox', { name: 'Lần phối liên kết' })).toHaveValue('re-061-b1')
    expect(within(dialog).getByLabelText('Ngày dự kiến đẻ')).toHaveValue('30/06/2027')
    // D95: chỉ Có thai / Không có thai; phương pháp "Quan sát lên giống"; người khám là ô chọn chỉ có tên.
    expect(within(dialog).queryByRole('radio', { name: 'Chưa xác định' })).not.toBeInTheDocument()
    expect(within(dialog).getByRole('option', { name: 'Quan sát lên giống' })).toBeInTheDocument()
    expect(within(dialog).getByRole('combobox', { name: 'Người khám' })).toBeInTheDocument()
    for (const option of within(within(dialog).getByRole('combobox', { name: 'Người khám' })).getAllByRole('option')) expect(option.textContent).not.toContain(' · ')
    expect(within(dialog).queryByLabelText('Cơ sở ngày dự kiến đẻ')).not.toBeInTheDocument()
  })

  it('D95: kết quả Không có thai ẩn số tháng chửa và ngày dự kiến đẻ', async () => {
    const { user } = open({ mode: 'record', action: 'RECORD_PREGNANCY_CHECK' }, 'BC-000061')
    const dialog = screen.getByRole('dialog', { name: 'Ghi khám thai' })
    await user.click(within(dialog).getByRole('radio', { name: 'Không có thai' }))
    expect(within(dialog).queryByLabelText('Số tháng chửa')).not.toBeInTheDocument()
    expect(within(dialog).queryByLabelText('Ngày dự kiến đẻ')).not.toBeInTheDocument()
  })

  it('pregnancy update: a loss asks for confirmation before saving and the case link is only for complications', async () => {
    const { user, onRecord } = open({ mode: 'record', action: 'RECORD_PREGNANCY_UPDATE' }, 'BC-000087')
    const dialog = screen.getByRole('dialog', { name: 'Ghi diễn biến thai' })
    expect(within(dialog).queryByLabelText('Liên kết ca bệnh')).not.toBeInTheDocument()
    await user.click(within(dialog).getByRole('radio', { name: 'Biến chứng' }))
    expect(within(dialog).getByRole('option', { name: 'HC-0415 · Phù chân sau – cận đẻ' })).toBeInTheDocument()

    await user.click(within(dialog).getByRole('radio', { name: 'Sẩy thai' }))
    expect(within(dialog).queryByLabelText('Liên kết ca bệnh')).not.toBeInTheDocument()
    await user.type(within(dialog).getByRole('textbox', { name: 'Chi tiết' }), 'Bò sẩy thai ở tháng thứ 8')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu diễn biến' }))
    expect(onRecord).not.toHaveBeenCalled()
    expect(within(dialog).getByText(/Sẩy thai sẽ kết thúc thai kỳ/)).toBeInTheDocument()
    await user.click(within(dialog).getByRole('button', { name: 'Xác nhận' }))
    expect(onRecord).toHaveBeenCalledWith(expect.objectContaining({ type: 'PREGNANCY_UPDATE', updateType: 'LOSS' }))
  })
})

describe('correct and void dialogs show current against new values and need a reason', () => {
  it('estrus: shows the record, the value table and saves a correction only with a reason', async () => {
    const event = eventOf('BC-000142', 're-142-e2')
    const { user, onCorrectEvent } = open({ mode: 'revise', record: { kind: 'event', event }, action: 'correct' }, 'BC-000142')
    const dialog = screen.getByRole('dialog', { name: 'Sửa bản ghi động dục' })
    // D69: không còn ô chọn hành động; ghi chú không bắt buộc.
    expect(within(dialog).queryByRole('radio', { name: 'Hủy bản ghi' })).not.toBeInTheDocument()
    expect(within(dialog).getByText('BC-000142 · 19/10/2026 18:10')).toBeInTheDocument()
    expect(within(dialog).getByLabelText('Bản ghi')).toHaveValue('Động dục · BC-000142 · 19/10/2026 18:10 · Lê Thị Mai')
    for (const heading of ['Trường thông tin', 'Giá trị hiện tại', 'Giá trị mới']) expect(within(dialog).getByText(heading)).toBeInTheDocument()
    expect(within(dialog).getAllByText('Bồn chồn, nhảy lên con khác').length).toBeGreaterThan(0)

    const save = within(dialog).getByRole('button', { name: 'Lưu chỉnh sửa' })
    await user.clear(within(dialog).getByRole('textbox', { name: 'Mô tả' }))
    await user.type(within(dialog).getByRole('textbox', { name: 'Mô tả' }), 'Bồn chồn, nhảy lên con khác, kêu rống')
    await user.type(within(dialog).getByRole('textbox', { name: 'Ghi chú' }), 'Bổ sung dấu hiệu kêu rống theo sổ ghi chép')
    await user.click(save)
    expect(onCorrectEvent).toHaveBeenCalledWith('re-142-e2', expect.objectContaining({ details: 'Bồn chồn, nhảy lên con khác, kêu rống', observer: 'Lê Thị Mai' }), 'Bổ sung dấu hiệu kêu rống theo sổ ghi chép')
  })

  it('D69: estrus linked by a breeding cannot be deleted – the popup says so and offers only Đóng', async () => {
    const event = eventOf('BC-000061', 're-061-e1')
    const { user, onVoidEvent, onClose } = open({ mode: 'revise', record: { kind: 'event', event }, action: 'void' }, 'BC-000061')
    const dialog = screen.getByRole('dialog', { name: 'Xóa bản ghi động dục?' })
    expect(within(dialog).getByText(/Không xóa được: Lần phối giống 20\/09\/2026 07:00 đang liên kết bản ghi này/)).toBeInTheDocument()
    expect(within(dialog).queryByRole('button', { name: 'Xóa' })).not.toBeInTheDocument()
    // Nút chân popup (nút X góc trên cũng có tên "Đóng").
    await user.click(within(dialog).getAllByRole('button', { name: 'Đóng' }).at(-1)!)
    expect(onClose).toHaveBeenCalled()
    expect(onVoidEvent).not.toHaveBeenCalled()
  })

  it('pregnancy check: has its own title and five fields (D70: no data source)', async () => {
    const event = eventOf('BC-000087', 're-087-pc3')
    const { user, onCorrectEvent } = open({ mode: 'revise', record: { kind: 'event', event }, action: 'correct' }, 'BC-000087')
    const dialog = screen.getByRole('dialog', { name: 'Sửa kết quả khám thai' })
    expect(within(dialog).getByText('BC-000087 · khám 20/02/2026 08:30')).toBeInTheDocument()
    for (const field of ['Kết quả', 'Thời điểm khám', 'Phương pháp', 'Người khám', 'Lần phối liên kết']) {
      expect(within(dialog).getAllByText(field).length).toBeGreaterThan(0)
    }
    await user.selectOptions(within(dialog).getByRole('combobox', { name: 'Phương pháp' }), 'ULTRASOUND')
    await user.type(within(dialog).getByRole('textbox', { name: 'Ghi chú' }), 'Nhập nhầm phương pháp – đối chiếu sổ thú y')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu chỉnh sửa' }))
    expect(onCorrectEvent).toHaveBeenCalledWith('re-087-pc3', expect.objectContaining({ method: 'ULTRASOUND' }), 'Nhập nhầm phương pháp – đối chiếu sổ thú y')
  })

  it('pregnancy and calving: the record type switches the table and a calving correction leaves registered calves out', async () => {
    const event = eventOf('BC-000087', 're-087-pu1')
    const { user, onCorrectCalving } = open({ mode: 'revise', record: { kind: 'event', event }, action: 'correct' }, 'BC-000087')
    const dialog = screen.getByRole('dialog', { name: 'Sửa bản ghi mang thai & sinh bê' })
    expect(within(dialog).getByText('BC-000087 · thai kỳ 3')).toBeInTheDocument()
    expect(within(dialog).getByRole('radio', { name: 'Diễn biến thai' })).toBeChecked()
    expect(within(dialog).getByRole('combobox', { name: 'Loại cập nhật' })).toBeInTheDocument()

    await user.click(within(dialog).getByRole('radio', { name: 'Sự kiện đẻ' }))
    expect(within(dialog).queryByRole('combobox', { name: 'Loại cập nhật' })).not.toBeInTheDocument()
    // D95: không còn sửa kiểu đẻ, tình trạng bò mẹ, sót nhau – chỉ thời điểm đẻ và người đỡ đẻ.
    for (const name of ['Kiểu đẻ', 'Tình trạng bò mẹ sau đẻ', 'Sót nhau (quá 12 giờ)']) expect(within(dialog).queryByRole('combobox', { name })).not.toBeInTheDocument()
    await user.type(within(dialog).getByRole('textbox', { name: 'Ghi chú' }), 'Bổ sung diễn biến')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu chỉnh sửa' }))
    expect(onCorrectCalving).toHaveBeenCalledWith('calv-087-2', expect.not.objectContaining({ course: expect.anything() }), 'Bổ sung diễn biến')
    expect(onCorrectCalving.mock.calls[0]![1]).not.toHaveProperty('calves')
  })
})

describe('D51: lỗi nhập liệu hiện dưới ô, lỗi điều kiện hiện popup', () => {
  it('khám thai: số tháng là ô chữ, lỗi có ô hiện dưới ô và không mở popup', async () => {
    const { user, onRecord } = open({ mode: 'record', action: 'RECORD_PREGNANCY_CHECK' }, 'BC-000061')
    onRecord.mockRejectedValueOnce(new ReproductionValidationError([{ field: 'estimatedMonths', message: 'Số tháng mang thai phải là số nguyên từ 1 đến 9.' }]))
    const dialog = screen.getByRole('dialog', { name: 'Ghi khám thai' })
    await user.click(within(dialog).getByRole('radio', { name: 'Có thai' }))
    const months = within(dialog).getByRole('textbox', { name: 'Số tháng chửa' })
    await user.type(months, 'hai')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu kết quả khám' }))
    expect(onRecord).toHaveBeenCalledWith(expect.objectContaining({ estimatedMonths: Number.NaN }))
    expect(await within(dialog).findByText('Số tháng mang thai phải là số nguyên từ 1 đến 9.')).toHaveClass('text-err-fg')
    expect(months).toHaveValue('hai')
    expect(screen.queryByRole('dialog', { name: 'Chưa ghi được sự kiện' })).not.toBeInTheDocument()
  })

  it('khám thai: lỗi điều kiện (không gắn ô) hiện popup và đóng được', async () => {
    const { user, onRecord } = open({ mode: 'record', action: 'RECORD_PREGNANCY_CHECK' }, 'BC-000061')
    onRecord.mockRejectedValueOnce(new ReproductionValidationError([{ message: 'Chỉ ghi sự kiện cho bò đang nuôi.' }]))
    await user.click(screen.getByRole('button', { name: 'Lưu kết quả khám' }))
    const notice = await screen.findByRole('dialog', { name: 'Chưa ghi được sự kiện' })
    expect(within(notice).getByText('Chỉ ghi sự kiện cho bò đang nuôi.')).toBeInTheDocument()
    await user.click(within(notice).getByRole('button', { name: 'Đã hiểu' }))
    expect(screen.queryByRole('dialog', { name: 'Chưa ghi được sự kiện' })).not.toBeInTheDocument()
  })

  it('sửa kết quả bê: cân gõ sai báo dưới ô và không gửi đi (không lưu null âm thầm)', async () => {
    // Bê mẫu đều đã đăng ký (ô cân bị khóa) nên dùng bản sao có bê chưa đăng ký.
    const base = cow('BC-000087')
    const profile: ReproductionFemale = {
      ...base,
      calvings: base.calvings.map((calving) => ({ ...calving, calves: calving.calves.map((calf) => ({ ...calf, registrationStatus: null })) })),
    }
    const onCorrectCalving = vi.fn(async (_id: string, _patch: Partial<CalvingRecord>, _reason: string) => undefined)
    const noop = vi.fn(async () => undefined)
    render(
      <MemoryRouter>
        <ReproductionActionDialog
          target={{ mode: 'revise', record: { kind: 'event', event: eventOf('BC-000087', 're-087-pu1') }, action: 'correct' }}
          profile={profile} onClose={vi.fn()} onRecord={noop} onCorrectEvent={noop} onVoidEvent={noop}
          onCorrectCalving={onCorrectCalving} onVoidCalving={noop} onVoidCalf={noop}
        />
      </MemoryRouter>,
    )
    const user = userEvent.setup()
    const dialog = screen.getByRole('dialog', { name: 'Sửa bản ghi mang thai & sinh bê' })
    await user.click(within(dialog).getByRole('radio', { name: 'Kết quả bê' }))
    const weight = within(dialog).getByRole('textbox', { name: 'Cân sơ sinh' })
    await user.clear(weight)
    await user.type(weight, 'abc')
    await user.type(within(dialog).getByRole('textbox', { name: 'Ghi chú' }), 'Sửa cân')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu chỉnh sửa' }))
    expect(onCorrectCalving).not.toHaveBeenCalled()
    expect(within(dialog).getByText('Cân sơ sinh phải là số từ 1 đến 80 kg, ví dụ 21 hoặc 21,5.')).toHaveClass('text-err-fg')
    expect(weight).toHaveValue('abc')

    await user.clear(weight)
    await user.type(weight, '23,5')
    await user.click(within(dialog).getByRole('button', { name: 'Lưu chỉnh sửa' }))
    expect(onCorrectCalving).toHaveBeenCalledWith(expect.any(String), expect.objectContaining({ calves: [expect.objectContaining({ weightKg: 23.5 })] }), 'Sửa cân')
  })
})
