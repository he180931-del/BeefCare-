import { afterEach, describe, expect, it, vi } from 'vitest'
import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { SuggestInput } from '../../../src/shared/ui'

const OPTIONS = ['Phường Ba Đình', 'Phường Bạch Mai', 'Xã Đồng Bành', 'Xã Ba Vì', 'Hà Nội']

function Harness({ options = OPTIONS, initial = '', onChange = vi.fn(), onSubmit = vi.fn() }: { options?: readonly string[]; initial?: string; onChange?: (value: string) => void; onSubmit?: () => void }) {
  const [value, setValue] = useState(initial)
  return (
    <form onSubmit={(event) => { event.preventDefault(); onSubmit() }}>
      <SuggestInput aria-label="Xã/Phường" options={options} value={value} onChange={(next) => { setValue(next); onChange(next) }} limit={3} />
      <button type="button">khác</button>
    </form>
  )
}
const field = () => screen.getByRole('combobox', { name: 'Xã/Phường' }) as HTMLInputElement
const optionNames = () => screen.queryAllByRole('option').map((option) => option.textContent)
afterEach(cleanup)

describe('SuggestInput (gõ để tìm, chỉ chọn từ gợi ý)', () => {
  it('gợi ý theo chữ đã gõ, không cần dấu và không phân biệt hoa/thường; khớp trọn từ lên trước', async () => {
    const user = userEvent.setup()
    render(<Harness />)
    await user.type(field(), 'BA')
    // "Xã Ba Vì" ở cuối danh sách gốc nhưng khớp trọn từ "ba" nên đứng trước "Phường Bạch Mai" (chỉ khớp đầu từ).
    expect(optionNames()).toEqual(['Phường Ba Đình', 'Xã Ba Vì', 'Phường Bạch Mai'])
  })

  it('vừa vào ô (bấm hoặc Tab) là hiện ngay gợi ý, chưa cần gõ', async () => {
    const user = userEvent.setup()
    render(<Harness />)
    await user.tab()
    expect(field()).toHaveFocus()
    expect(optionNames()).toEqual(['Phường Ba Đình', 'Phường Bạch Mai', 'Xã Đồng Bành'])
  })

  it('giới hạn số gợi ý và báo còn bao nhiêu kết quả', async () => {
    const user = userEvent.setup()
    render(<Harness options={['Xã A1', 'Xã A2', 'Xã A3', 'Xã A4', 'Xã A5']} />)
    await user.click(field())
    expect(optionNames()).toEqual(['Xã A1', 'Xã A2', 'Xã A3'])
    expect(screen.getByText('Còn 2 kết quả — gõ thêm để lọc.')).toBeInTheDocument()
  })

  it('click một gợi ý mới đổi giá trị; chữ đang gõ thì chưa phải giá trị', async () => {
    const user = userEvent.setup()
    const onChange = vi.fn()
    render(<Harness onChange={onChange} />)
    await user.type(field(), 'dong')
    expect(onChange).not.toHaveBeenCalled()
    await user.click(screen.getByRole('option', { name: 'Xã Đồng Bành' }))
    expect(onChange).toHaveBeenCalledWith('Xã Đồng Bành')
    expect(field().value).toBe('Xã Đồng Bành')
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
  })

  it('chữ gõ tay không khớp gợi ý nào bị bỏ khi rời ô, ô trở lại giá trị đã chọn', async () => {
    const user = userEvent.setup()
    const onChange = vi.fn()
    render(<Harness initial="Xã Ba Vì" onChange={onChange} />)
    await user.clear(field())
    await user.type(field(), 'zzz')
    expect(screen.getByText('Không có gợi ý phù hợp')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'khác' }))
    expect(field().value).toBe('Xã Ba Vì')
    expect(onChange).not.toHaveBeenCalled()
  })

  it('chữ gõ dở (khớp một phần) cũng không được giữ lại khi rời ô', async () => {
    const user = userEvent.setup()
    render(<Harness />)
    await user.type(field(), 'phuong ba')
    await user.click(screen.getByRole('button', { name: 'khác' }))
    expect(field().value).toBe('')
  })

  it('Enter chọn gợi ý đang sáng (mặc định gợi ý đầu), ↓ đổi mục; Enter khi không có gợi ý thì vẫn gửi form', async () => {
    const user = userEvent.setup()
    const onSubmit = vi.fn()
    render(<Harness onSubmit={onSubmit} />)
    await user.type(field(), 'ba{ArrowDown}{Enter}')
    expect(field().value).toBe('Xã Ba Vì')
    expect(onSubmit).not.toHaveBeenCalled()
    await user.keyboard('{Enter}')
    expect(onSubmit).toHaveBeenCalledTimes(1)
  })

  it('Esc đóng danh sách và bỏ chữ đang gõ', async () => {
    const user = userEvent.setup()
    render(<Harness initial="Hà Nội" />)
    await user.type(field(), 'x{Escape}')
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
    expect(field().value).toBe('Hà Nội')
  })

  it('gõ đúng tên không dấu rồi rời ô thì chọn luôn dạng chuẩn', async () => {
    const user = userEvent.setup()
    const onChange = vi.fn()
    render(<Harness onChange={onChange} />)
    await user.type(field(), 'ha noi')
    await user.click(screen.getByRole('button', { name: 'khác' }))
    expect(field().value).toBe('Hà Nội')
    expect(onChange).toHaveBeenCalledWith('Hà Nội')
  })

  it('đã chọn rồi mở lại vẫn thấy cả danh sách và mục đang chọn được đánh dấu', async () => {
    const user = userEvent.setup()
    render(<Harness initial="Phường Ba Đình" />)
    await user.click(field())
    expect(optionNames()).toHaveLength(3)
    expect(screen.getByRole('option', { name: 'Phường Ba Đình' })).toHaveAttribute('aria-selected', 'true')
  })

  it('không có gợi ý nào nhưng có noOptionsText thì bấm vào ô hiện dòng hướng dẫn', async () => {
    const user = userEvent.setup()
    render(<SuggestInput aria-label="Xã/Phường" options={[]} value="" onChange={() => {}} noOptionsText="Chọn tỉnh/thành trước" />)
    await user.click(screen.getByRole('combobox'))
    expect(screen.getByText('Chọn tỉnh/thành trước')).toBeInTheDocument()
    expect(screen.queryAllByRole('option')).toHaveLength(0)
  })

  it('không có gợi ý nào và không có noOptionsText thì không mở danh sách', async () => {
    const user = userEvent.setup()
    render(<Harness options={[]} />)
    await user.type(field(), 'ba')
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
  })
})
