import { useState, type ChangeEvent } from 'react'
import { Badge, type BadgeTone, Icon, type IconName, Radio } from '../../../shared/ui'
import { money } from '../../../shared/lib/format'

/** <select> không viền, chỉ hiện chữ + ▾ (ô trong bảng của Figma). Đổi giá trị bằng <select> phủ trong suốt. */
export function GhostSelect({ value, onChange, options, className }: { value: string; onChange: (value: string) => void; options: Array<{ value: string; label: string }>; className?: string }) {
  const label = options.find((o) => o.value === value)?.label ?? value
  return (
    <span className={`relative inline-block rounded whitespace-nowrap text-xs focus-within:ring-2 focus-within:ring-brand/30 ${className || ''}`}>
      {label} <Icon name="chevron-down" size={12} className="inline align-middle" />
      <select value={value} onChange={(e) => onChange(e.target.value)} className="absolute inset-0 size-full cursor-pointer opacity-0">
        {options.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
      </select>
    </span>
  )
}

/** Số tiền dạng chữ trần: hiện "1.500.000 đ", khi bấm vào hiện số thô để sửa. */
export function GhostMoney({ value, onChange }: { value: number; onChange: (value: number) => void }) {
  const [focused, setFocused] = useState(false)
  return (
    <input
      inputMode="numeric"
      value={focused ? value : `${money(value)} đ`}
      onFocus={() => setFocused(true)}
      onBlur={() => setFocused(false)}
      onChange={(e: ChangeEvent<HTMLInputElement>) => onChange(Number(e.target.value.replace(/\D/g, '')) || 0)}
      className="w-full rounded bg-transparent p-0 text-[13px] font-medium text-ink focus:outline-none focus:underline"
    />
  )
}

/** Hàng radio cách nhau 18px. */
export function RadioRow({ name, value, options, onChange }: { name: string; value: string; options: string[]; onChange: (value: string) => void }) {
  return (
    <div className="flex flex-wrap gap-[18px]">
      {options.map((o) => (
        <Radio key={o} name={name} checked={value === o} onChange={() => onChange(o)} className="text-[13px]">
          {o}
        </Radio>
      ))}
    </div>
  )
}

const STATUS: Record<string, { tone: BadgeTone | undefined; icon: IconName }> = {
  'Nháp': { tone: undefined, icon: 'pencil' },
  'Đã nhập': { tone: 'ok', icon: 'circle-check' },
  'Đã hủy': { tone: 'err', icon: 'circle-x' },
}
/** Huy hiệu trạng thái phiếu nhập kèm icon như Figma. */
export function EntryStatusBadge({ status }: { status: string }) {
  const s = STATUS[status]
  return <Badge tone={s?.tone} icon={s?.icon}>{status}</Badge>
}
