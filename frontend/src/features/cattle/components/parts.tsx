import { useState, type ReactNode, type TdHTMLAttributes, type ThHTMLAttributes } from 'react'
import { Icon, type IconName, Td as UiTd, Th as UiTh } from '../../../shared/ui'
import type { Tone } from '../types'

const cx = (...c: Array<string | false | null | undefined>) => c.filter(Boolean).join(' ')

// Nhãn trạng thái không viền (Figma); tone grey có viền xám.
const CHIP_TONE = {
  ok: 'bg-ok-bg text-ok-fg',
  err: 'bg-err-bg text-err-fg',
  warn: 'bg-warn-bg text-warn-fg',
  info: 'bg-info-bg text-info-fg',
  grey: 'border border-edge bg-white text-ink-strong',
}
export function Chip({ tone = 'grey', icon, className, children }: { tone?: Tone; icon?: IconName; className?: string; children?: ReactNode }) {
  return (
    <span className={cx('inline-flex items-center gap-1 whitespace-nowrap rounded-[10px] px-2 py-[2px] text-[11px] font-medium', CHIP_TONE[tone], className)}>
      {icon && <Icon name={icon} size={12} />}
      {children}
    </span>
  )
}

// Icon của nhãn trạng thái theo Figma (tab 00).
const CHIP_ICONS: Record<string, IconName> = {
  ACTIVE: 'circle-check', 'Khỏe': 'heart', 'Khỏe mạnh': 'heart', 'Theo dõi': 'eye', 'Đang điều trị': 'pill',
  'Mang thai': 'heartbeat', 'Đang mang thai': 'heartbeat', 'Khai báo chửa': 'heartbeat', 'Sắp đẻ': 'baby-carriage', 'Động dục': 'flame', 'Đã phối': 'clock', 'Đã phối – chờ khám thai': 'clock',
}
export const chipIcon = (label: string): IconName | undefined => CHIP_ICONS[label]

/**
 * Phân đoạn: chỉ tab đang chọn có viền (Figma). `scroll` (D79): một hàng, màn hẹp cuộn ngang thay vì xuống nhiều hàng –
 * dùng khi có nhiều lựa chọn như chip dòng thời gian.
 */
export function Seg({ options, value, onChange, scroll }: { options: ReadonlyArray<readonly [string, string]>; value: string; onChange: (value: string) => void; scroll?: boolean }) {
  return (
    <div className={cx('inline-flex max-w-full gap-[3px] rounded-[5px] bg-chip p-[3px]', scroll ? 'no-scrollbar flex-nowrap overflow-x-auto' : 'flex-wrap')}>
      {options.map(([v, label]) => (
        <button
          key={v}
          type="button"
          onClick={() => onChange(v)}
          className={cx(
            'shrink-0 cursor-pointer whitespace-nowrap rounded border px-3.5 py-[7px] text-xs leading-[normal]',
            v === value ? 'border-faint bg-white font-semibold text-ink-strong' : 'border-transparent text-muted',
          )}
        >
          {label}
        </button>
      ))}
    </div>
  )
}

/**
 * Thẻ nội dung của hồ sơ bò theo Bento (docs/BeefCare-Bento-Grid.md §2–3, Figma Tab 16 ①b): bo 16 px, viền nhạt, tiêu đề
 * 14px đậm. `tone="emphasis"`: khối nổi bật nền xanh đậm chữ trắng; `tone="ok"`: trạng thái hiện tại nền xanh nhạt.
 * `gap` đổi theo thẻ theo Figma.
 */
export function Panel({ title, action, gap = 'gap-3', pad = 'p-4', tone = 'default', className, children }: { title?: ReactNode; action?: ReactNode; gap?: string; pad?: string; tone?: 'default' | 'emphasis' | 'ok'; className?: string; children: ReactNode }) {
  return (
    <section className={cx('flex min-w-0 flex-col rounded-2xl border', tone === 'emphasis' ? 'border-brand-dark bg-brand-dark text-white' : tone === 'ok' ? 'border-ok-bg bg-ok-bg' : 'border-field bg-white', pad, gap, className)}>
      {(title || action) && (
        <div className="flex flex-wrap items-center gap-3">
          {title && <h3 className={cx('m-0 text-sm font-semibold', tone === 'emphasis' ? 'text-white' : 'text-ink-strong')}>{title}</h3>}
          <div className="flex-1" />
          {action}
        </div>
      )}
      {children}
    </section>
  )
}

/**
 * Khối Bento gập được (D79): tiêu đề là nút, nội dung chỉ dựng khi mở để tab Tổng quan không dài trên điện thoại.
 * `note` là tóm tắt một dòng luôn thấy, trả lời được câu hỏi thường gặp mà không cần mở.
 */
export function Collapsible({ title, note, defaultOpen = false, className, children }: {
  title: string
  note?: ReactNode
  defaultOpen?: boolean
  className?: string
  children: ReactNode
}) {
  const [open, setOpen] = useState(defaultOpen)
  return (
    <section className={cx('flex min-w-0 flex-col gap-3 rounded-2xl border border-field bg-white p-4', className)}>
      <div className="flex flex-wrap items-center gap-3">
        <button
          type="button"
          aria-expanded={open}
          onClick={() => setOpen((v) => !v)}
          className="flex cursor-pointer items-center gap-1.5 rounded text-sm font-semibold text-ink-strong focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
        >
          {title}
          <Icon name="chevron-down" size={14} className={cx('transition-transform motion-reduce:transition-none', open && 'rotate-180')} />
        </button>
        {note && <span className="text-[12px] text-muted">{note}</span>}
      </div>
      {open && children}
    </section>
  )
}

/**
 * Lưới nhãn/giá trị: nhãn 11px #666 (5,7:1 trên nền trắng; #8f8f8f cũ chỉ 3,2:1), giá trị 13px medium. `dark`: trên khối
 * xanh đậm, nhãn #d9e8df và giá trị trắng.
 */
export function Fields({ items, cols = 'grid-cols-2 sm:grid-cols-4', gap = 'gap-x-4 gap-y-3', dark, className }: { items: Array<readonly [ReactNode, ReactNode, ReactNode?]>; cols?: string; gap?: string; dark?: boolean; className?: string }) {
  return (
    <dl className={cx('m-0 grid', cols, gap, className)}>
      {items.map(([k, v, extra]) => (
        <div key={String(k)} className="min-w-0">
          <dt className={cx('mb-[3px] text-[11px]', dark ? 'text-side-text' : 'text-muted')}>{k}</dt>
          <dd className={cx('m-0 break-words text-[13px] font-medium', dark ? 'text-white' : 'text-ink-strong')}>
            {v || '—'}
            {extra}
          </dd>
        </div>
      ))}
    </dl>
  )
}

// Th/Td theo Figma: lề trong 4px, chữ 11px/12px.
export const Th = ({ className, ...p }: ThHTMLAttributes<HTMLTableCellElement>) => <UiTh className={cx('!px-1', className)} {...p} />
export const Td = ({ className, ...p }: TdHTMLAttributes<HTMLTableCellElement>) => <UiTd className={cx('!px-1 !text-[12px] !leading-[normal]', className)} {...p} />

/** Ô nhập theo Figma trong modal: cao 44, chữ 14px, không dãn dòng. */
export const fieldCls = 'w-full rounded-xl border border-field bg-white px-2.5 py-3 text-sm text-ink !leading-[normal] focus:outline-none focus:border-brand focus:ring-2 focus:ring-brand/25 read-only:bg-page read-only:text-muted'
