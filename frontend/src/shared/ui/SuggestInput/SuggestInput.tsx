import { useEffect, useId, useMemo, useRef, useState, type InputHTMLAttributes, type KeyboardEvent } from 'react'
import { cx } from '../cx'
import { Icon } from '../Icon/Icon'
import { searchKey } from '../SearchSelect/SearchSelect'

interface Props extends Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange' | 'onSelect' | 'role' | 'type'> {
  /** Các giá trị được phép, hiển thị đúng như được lưu (ví dụ "Phường Ba Đình"). */
  options: readonly string[]
  /** Giá trị đã chọn ('' = chưa chọn). Chữ đang gõ không bao giờ trở thành giá trị. */
  value: string
  /** Chỉ gọi khi chọn một gợi ý (click, Enter) hoặc gõ khớp đúng tên một gợi ý rồi rời ô. */
  onChange: (value: string) => void
  /** Số gợi ý tối đa hiển thị cùng lúc; gõ thêm để thu hẹp. */
  limit?: number
  /** Dòng hiện khi chữ đã gõ không khớp gợi ý nào. */
  emptyText?: string
  /** Dòng hiện khi chưa có gợi ý nào để đưa ra (ví dụ chưa chọn tỉnh nên chưa biết xã/phường); bỏ trống thì không mở danh sách. */
  noOptionsText?: string
  /** Mũi tên ▾ như ô chọn. */
  chevron?: boolean
}

/**
 * Ô chọn có gõ để tìm: chữ gõ (không cần dấu, không phân biệt hoa/thường) chỉ dùng để thu hẹp danh sách, không bao giờ
 * được lưu. Giá trị chỉ đổi khi chọn một gợi ý (click, Enter) hoặc gõ khớp đúng tên một gợi ý rồi rời ô ("ha noi" →
 * "Hà Nội"); rời ô mà chưa chọn thì ô trở lại giá trị đã chọn. ↑ / ↓ di chuyển, Esc đóng. Vừa vào ô (bấm hoặc Tab) là
 * danh sách mở ngay.
 */
export default function SuggestInput({ options, value, onChange, limit = 50, emptyText = 'Không có gợi ý phù hợp', noOptionsText, chevron, className, onBlur, onFocus, onClick, ...inputProps }: Props) {
  const listId = useId()
  const list = useRef<HTMLUListElement>(null)
  const [query, setQuery] = useState<string | null>(null) // null = không đang gõ: ô hiện giá trị đã chọn
  const [open, setOpen] = useState(false)
  const [active, setActive] = useState(-1)

  const keyed = useMemo(() => options.map((label) => ({ label, key: searchKey(label) })), [options])
  const typed = query == null ? '' : searchKey(query)
  const { shown, total } = useMemo(() => {
    const words = typed.split(' ').filter(Boolean)
    const matches = words.length === 0 ? keyed : keyed.filter((option) => words.every((word) => option.key.includes(word)))
    // Khớp từ đầu chuỗi, rồi khớp trọn từ, rồi khớp đầu từ lên trước ("ba" → "Xã Ba Vì" trước "Phường Bạch Mai"); sort ổn định giữ thứ tự A–Z.
    const rank = (key: string) => (key.startsWith(typed) ? 0 : ` ${key} `.includes(` ${typed} `) ? 1 : ` ${key}`.includes(` ${typed}`) ? 2 : 3)
    const sorted = words.length === 0 ? matches : [...matches].sort((a, b) => rank(a.key) - rank(b.key))
    return { shown: sorted.slice(0, limit), total: sorted.length }
  }, [keyed, typed, limit])

  const hasPopup = open && (options.length > 0 ? shown.length > 0 || typed !== '' : !!noOptionsText)
  const close = () => { setOpen(false); setQuery(null); setActive(-1) }
  const pick = (label: string) => { if (label !== value) onChange(label); close() }
  const openList = () => { setOpen(true); setActive(typed ? 0 : shown.findIndex((option) => option.label === value)) }
  const onKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      if (options.length === 0 && !noOptionsText) return
      event.preventDefault()
      if (!open) return openList()
      const step = event.key === 'ArrowDown' ? 1 : -1
      setActive((index) => (shown.length === 0 ? -1 : (index + step + shown.length) % shown.length))
    } else if (event.key === 'Enter') {
      // Chỉ chặn Enter khi đang chọn một gợi ý; còn lại Enter vẫn gửi form như ô văn bản thường.
      if (hasPopup && shown[active]) { event.preventDefault(); pick(shown[active].label) }
    } else if (event.key === 'Escape') {
      if (open) { event.preventDefault(); event.stopPropagation(); close() }
    }
  }
  useEffect(() => {
    if (hasPopup) list.current?.querySelector<HTMLElement>(`[data-index="${active}"]`)?.scrollIntoView?.({ block: 'nearest' })
  }, [hasPopup, active])

  return (
    <div className="relative">
      <input
        type="text"
        role="combobox"
        autoComplete="off"
        aria-autocomplete="list"
        aria-expanded={hasPopup}
        aria-controls={hasPopup ? listId : undefined}
        aria-activedescendant={hasPopup && shown[active] ? `${listId}-${active}` : undefined}
        {...inputProps}
        value={query ?? value}
        onChange={(event) => { setQuery(event.target.value); setOpen(true); setActive(searchKey(event.target.value) ? 0 : -1) }}
        onFocus={(event) => { if (!open) openList(); onFocus?.(event) }}
        onClick={(event) => { if (!open) openList(); onClick?.(event) }}
        onKeyDown={onKeyDown}
        onBlur={(event) => {
          // Gõ đúng tên (không dấu / sai hoa-thường) thì chuẩn hóa về dạng chuẩn; còn lại bỏ chữ đã gõ, giữ giá trị đã chọn.
          const exact = query != null && typed ? keyed.find((option) => option.key === typed) : undefined
          if (exact) pick(exact.label); else close()
          onBlur?.(event)
        }}
        className={cx(className, chevron && 'pr-8')}
      />
      {chevron && <Icon name="chevron-down" className="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 text-muted" />}
      {hasPopup && (
        <ul ref={list} id={listId} role="listbox" className="absolute left-0 right-0 z-30 mt-1 max-h-64 overflow-auto rounded-xl border border-edge bg-white py-1 shadow-lg">
          {shown.length === 0 && <li className="px-3 py-2 text-xs text-muted">{options.length === 0 ? noOptionsText : emptyText}</li>}
          {shown.map((option, index) => (
            <li
              key={option.label}
              id={`${listId}-${index}`}
              data-index={index}
              role="option"
              aria-selected={option.label === value}
              // mousedown giữ tiêu điểm trong ô để blur không đóng danh sách trước khi click kịp chọn.
              onMouseDown={(event) => event.preventDefault()}
              onMouseEnter={() => setActive(index)}
              onClick={() => pick(option.label)}
              className={cx('cursor-pointer px-3 py-1.5 text-sm', index === active && 'bg-surface-soft', option.label === value ? 'font-semibold text-brand' : 'text-ink')}
            >
              {option.label}
            </li>
          ))}
          {total > shown.length && <li className="px-3 py-1.5 text-xs text-muted">Còn {total - shown.length} kết quả — gõ thêm để lọc.</li>}
        </ul>
      )}
    </div>
  )
}
