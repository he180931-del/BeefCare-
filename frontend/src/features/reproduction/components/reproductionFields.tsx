import { useRef, useState, type ReactNode } from 'react'
import { Field, Icon, inputCls, Radio, Select } from '../../../shared/ui'
import { reproductionApi } from '../api/reproductionApi'
import { useReproductionOptions } from './reproductionOptions'

export const RESULT_OPTIONS: Array<[string, string]> = [['PREGNANT', 'Có thai'], ['NOT_PREGNANT', 'Không có thai'], ['INCONCLUSIVE', 'Chưa xác định']]
/** D95: khi ghi / sửa chỉ chọn Có thai / Không có thai; "Chưa xác định" chỉ còn để đọc bản ghi cũ. */
export const RECORD_RESULT_OPTIONS = RESULT_OPTIONS.filter(([key]) => key !== 'INCONCLUSIVE')
export const CHECK_METHOD_OPTIONS: Array<[string, string]> = [['ULTRASOUND', 'Siêu âm'], ['RECTAL', 'Khám trực tràng'], ['OBSERVATION', 'Quan sát lên giống'], ['OTHER', 'Khác']]
export const UPDATE_TYPE_OPTIONS: Array<[string, string]> = [['OBSERVATION', 'Theo dõi'], ['COMPLICATION', 'Biến chứng'], ['LOSS', 'Sẩy thai']]
export const COURSE_OPTIONS: Array<[string, string]> = [['NORMAL', 'Bình thường'], ['ASSISTED', 'Can thiệp'], ['CAESAREAN', 'Mổ đẻ']]
export const DAM_CONDITION_OPTIONS: Array<[string, string]> = [['GOOD', 'Tốt'], ['MONITORING', 'Cần theo dõi'], ['CRITICAL', 'Nguy kịch']]
export const SIGNS = ['Đứng yên cho nhảy', 'Chảy dịch nhờn trong', 'Nhảy lên con khác', 'Kêu rống', 'Âm hộ sưng đỏ']

export const nowLocal = (): string => reproductionApi.now()

/** Label without the required marker, used as the control's accessible name. */
export const plain = (label: string): string => label.replace(/ \*$/, '')

export function ReadOnlyField({ label, value, hint }: { label: string; value: string; hint?: ReactNode }) {
  return (
    <Field label={label} id={`ro-${plain(label)}`} hint={hint}>
      <input id={`ro-${plain(label)}`} aria-label={plain(label)} readOnly className={inputCls} value={value} />
    </Field>
  )
}

// Not inputCls: its read-only: variant would grey out a div.
const BOX = 'w-full rounded-xl border border-field bg-white px-2.5 py-3 text-sm text-ink'
const formatLocal = (value: string) => (value ? `${value.slice(8, 10)}/${value.slice(5, 7)}/${value.slice(0, 4)} ${value.slice(11, 16)}` : 'dd/mm/yyyy hh:mm')

/** Shows "dd/mm/yyyy hh:mm" with the calendar icon like the frames; the native picker sits invisibly on top. */
export function DateTimeInput({ label, value, onChange, max = nowLocal(), disabled, id }: { label: string; value: string; onChange: (value: string) => void; max?: string; disabled?: boolean; id?: string }) {
  const ref = useRef<HTMLInputElement>(null)
  return (
    <div className="relative">
      <div className={`${BOX} flex items-center gap-1.5 ${disabled ? 'opacity-60' : ''}`}>
        <span className="min-w-0 flex-1 whitespace-nowrap">{formatLocal(value)}</span>
        <Icon name="calendar-event" className="text-muted" />
      </div>
      <input
        ref={ref} id={id} aria-label={label} type="datetime-local" disabled={disabled} value={value} max={max}
        onChange={(event) => onChange(event.target.value)} onClick={() => ref.current?.showPicker?.()}
        className="absolute inset-0 size-full cursor-pointer opacity-0 disabled:cursor-not-allowed"
      />
    </div>
  )
}

/** Lỗi nhập liệu hiện ngay dưới ô (D51). */
export const FieldMessage = ({ children }: { children?: ReactNode }) =>
  children ? <span role="alert" className="text-[11px] text-err-fg">{children}</span> : null

/** Ô số nguyên đọc nghiêm: trống → null, "5" → 5, gõ sai (chữ, số thập phân) → NaN để báo dưới ô (D51). */
export const parseIntegerText = (text: string): number | null => {
  const t = text.trim()
  if (!t) return null
  return /^\d+$/.test(t) ? Number(t) : Number.NaN
}

/** Ô số thập phân đọc nghiêm: "21", "21,5", "21.5" → số; gõ sai → NaN (không bị JSON đổi thành null âm thầm) (D51). */
export const parseDecimalText = (text: string): number | null => {
  const t = text.trim()
  if (!t) return null
  return /^\d+([.,]\d+)?$/.test(t) ? Number(t.replace(',', '.')) : Number.NaN
}

export function DateTimeField({ label, value, onChange, hint, max, error }: { label: string; value: string; onChange: (value: string) => void; hint?: ReactNode; max?: string; error?: string }) {
  return (
    <Field label={label} id={`dt-${plain(label)}`} hint={hint}>
      <DateTimeInput id={`dt-${plain(label)}`} label={plain(label)} value={value} onChange={onChange} max={max} />
      <FieldMessage>{error}</FieldMessage>
    </Field>
  )
}

/** A row of radio options; `name` groups them. */
export function RadioRow({ name, value, options, onChange, disabled }: { name: string; value: string; options: Array<[string, string]>; onChange: (value: string) => void; disabled?: boolean }) {
  return (
    <div role="radiogroup" aria-label={name} className="flex min-h-5 flex-wrap items-center gap-x-5 gap-y-2 py-0.5">
      {options.map(([optionValue, label]) => (
        <Radio key={optionValue} name={`${name}-${disabled ? 'off' : 'on'}`} checked={value === optionValue} onChange={() => !disabled && onChange(optionValue)} className="text-[13px]">{label}</Radio>
      ))}
    </div>
  )
}

export function RadioField({ label, name, value, options, onChange, hint }: { label: string; name: string; value: string; options: Array<[string, string]>; onChange: (value: string) => void; hint?: ReactNode }) {
  return (
    <Field label={label} hint={hint}>
      <RadioRow name={name} value={value} options={options} onChange={onChange} />
    </Field>
  )
}

export const memberLabel = (member: { name: string; role: string }) => `${member.name} · ${member.role}`

/** Dropdown of ACTIVE members (observer). */
export function MemberSelect({ label, value, onChange }: { label: string; value: string; onChange: (value: string) => void }) {
  const { members } = useReproductionOptions()
  const known = members.some((member) => member.name === value)
  return (
    <Select aria-label={label} value={value} onChange={(event) => onChange(event.target.value)}>
      <option value="">Chọn người</option>
      {!known && value && <option value={value}>{value}</option>}
      {members.map((member) => <option key={member.id} value={member.name}>{memberLabel(member)}</option>)}
    </Select>
  )
}

const OTHER_PERSON = '__other__'

/**
 * D95: chọn thành viên trại (mặc định tài khoản đang đăng nhập); mục "Khác" mở ô nhập tên người ngoài. Tên thành viên
 * được gửi dưới dạng id (P1).
 */
export function PersonSelect({ label, value, onChange, id }: { label: string; value: string; onChange: (value: string) => void; id: string }) {
  const { members } = useReproductionOptions()
  const [typing, setTyping] = useState(false)
  const known = members.some((member) => member.name === value)
  return (
    <>
      <Select id={id} aria-label={label} value={typing ? OTHER_PERSON : value}
        onChange={(event) => {
          const next = event.target.value
          setTyping(next === OTHER_PERSON)
          onChange(next === OTHER_PERSON ? '' : next)
        }}>
        <option value="">Chọn người</option>
        {/* Tên đang có chưa nằm trong danh sách (danh sách chưa tải xong, hoặc tên người ngoài) vẫn giữ để hiện đúng. */}
        {!typing && value && !known && <option value={value}>{value}</option>}
        {/* Chỉ hiện tên, không kèm chức vụ. */}
        {members.map((member) => <option key={member.id} value={member.name}>{member.name}</option>)}
        <option value={OTHER_PERSON}>Khác (nhập tên)</option>
      </Select>
      {typing && (
        <input aria-label={`${label} – tên người ngoài`} maxLength={100} className={`${inputCls} mt-2`} placeholder="Nhập tên người thực hiện"
          value={value} onChange={(event) => onChange(event.target.value)} />
      )}
    </>
  )
}

/** Member name or a typed outside person (performer, examiner, birth attendant); a member name is sent as its id (P1). */
export function PersonInput({ label, value, onChange, id }: { label: string; value: string; onChange: (value: string) => void; id: string }) {
  const listId = `${id}-people`
  const { members, externalPeople } = useReproductionOptions()
  return (
    <>
      <input id={id} list={listId} aria-label={label} maxLength={100} className={inputCls} value={value} onChange={(event) => onChange(event.target.value)} placeholder="Chọn thành viên hoặc nhập tên" />
      <datalist id={listId}>
        {[...new Set([...members.map((member) => member.name), ...externalPeople])].map((name) => <option key={name} value={name} />)}
      </datalist>
    </>
  )
}
