import { useState } from 'react'
import { ErrorBlock, Field, inputCls, LoadingBlock, Modal, ModalButton, ModalFooter, Note, NoticeDialog, Select, Textarea } from '../../../shared/ui'
import { userFacingError } from '../../../shared/api/userFacingError'
import { useSession } from '../../../app/session/sessionContext'
import { fmtDec, measuredAtOn } from '../domain/growthFormat'
import { BCS_SCALE, GrowthLargeChangeError, GrowthValidationError, type GrowthFieldErrors } from '../domain/growthRules'
import { useGrowthCommands, useGrowthFormOptions } from '../hooks/useGrowthUseCase'
import type { GrowthFormOptions, RecordGrowthCommand } from '../types'
import { FieldError, UnitInput, parseNum } from './growthParts'

interface Props { cattleCode: string; onClose: () => void; onSaved: (message: string) => void }

export default function GrowthRecordModal(props: Props) {
  const options = useGrowthFormOptions(props.cattleCode)
  if (!options.data) {
    return (
      <Modal title="Ghi nhận cân" width={640} onClose={props.onClose}>
        {options.error ? <ErrorBlock message={userFacingError(options.error, 'Không tải được thông tin bò.')} onRetry={options.refetch} /> : <LoadingBlock />}
      </Modal>
    )
  }
  return <RecordForm {...props} options={options.data} />
}

function RecordForm({ cattleCode, options, onClose, onSaved }: Props & { options: GrowthFormOptions }) {
  const session = useSession()
  const { record } = useGrowthCommands()
  const { cattle, now } = options
  const members = session?.fullName && !options.members.some((m) => m.name === session.fullName) ? [{ id: 0, name: session.fullName }, ...options.members] : options.members
  const today = now.slice(0, 10)
  const defaultMember = members.find((m) => m.name === session?.fullName) ?? members[0]
  const [measuredOn, setMeasuredOn] = useState(today)
  const [measuredBy, setMeasuredBy] = useState(defaultMember ? String(defaultMember.id) : '')
  const [weight, setWeight] = useState('')
  const [bcs, setBcs] = useState('')
  const [note, setNote] = useState('')
  const [errors, setErrors] = useState<GrowthFieldErrors>({})
  const [largeChange, setLargeChange] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)

  const submit = async (acknowledgedLargeChange = false) => {
    const member = members.find((m) => String(m.id) === measuredBy)
    // D94: chỉ cân điện tử – không chọn phương pháp, không còn thước dây.
    const command: RecordGrowthCommand = {
      measuredAt: measuredAtOn(measuredOn, now),
      measuredBy: member && member.id > 0 ? member.id : undefined,
      measuredByName: member?.name,
      weightKg: parseNum(weight),
      bcs: bcs === '' ? undefined : Number(bcs),
      note,
      acknowledgedLargeChange,
    }
    setSaving(true)
    setErrors({})
    try {
      await record(cattleCode, command)
      onSaved(`Đã lưu đánh giá cho ${cattleCode}.`)
    } catch (error) {
      if (error instanceof GrowthValidationError) setErrors(error.fields)
      else if (error instanceof GrowthLargeChangeError) setLargeChange(error.message)
      else setErrors({ form: userFacingError(error, 'Không lưu được dữ liệu. Vui lòng thử lại.') })
    } finally {
      setSaving(false)
    }
  }

  // Tên chuồng đã có chữ "Chuồng" (ví dụ "Chuồng vỗ béo 1") nên không thêm tiền tố, tránh "Chuồng Chuồng …".
  const cow = [`${cattle.code}${cattle.name ? ` “${cattle.name}”` : ''}`, cattle.breed, cattle.sex, cattle.penName].filter(Boolean).join(' · ')
  return (
    <Modal title="Ghi nhận cân" width={640} onClose={onClose}>
      <Field label="Bò" id="gr-cattle"><input id="gr-cattle" readOnly value={cow} className={`${inputCls} bg-page text-muted`} /></Field>
      <div className="grid gap-4 sm:grid-cols-2">
        {/* D94: chỉ chọn ngày đo (mặc định hôm nay); giờ tự lấy giờ hiện tại khi đo hôm nay. */}
        <Field label="Ngày đo *" id="gr-measured-at">
          <input id="gr-measured-at" type="date" max={today} value={measuredOn} onChange={(e) => setMeasuredOn(e.target.value)} className={inputCls} />
          <FieldError>{errors.measuredAt}</FieldError>
        </Field>
        <Field label="Người đo" id="gr-measured-by">
          <Select id="gr-measured-by" value={measuredBy} onChange={(e) => setMeasuredBy(e.target.value)}>
            {members.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
          </Select>
        </Field>
      </div>
      {/* D94: cân và BCS cùng một hàng; BCS là ô chọn gọn thay cho dải 9 nút. */}
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label="Cân nặng" id="gr-weight">
          <UnitInput id="gr-weight" unit="kg" min={1} max={1500} step={0.1} value={weight} onChange={(e) => setWeight(e.target.value)} />
          <FieldError>{errors.weightKg}</FieldError>
        </Field>
        <Field label="Điểm thể trạng BCS" id="gr-bcs">
          <Select id="gr-bcs" value={bcs} onChange={(e) => setBcs(e.target.value)}>
            <option value="">Không chấm</option>
            {BCS_SCALE.map((v) => <option key={v} value={v}>{fmtDec(v)}</option>)}
          </Select>
          <FieldError>{errors.bcs}</FieldError>
        </Field>
      </div>
      <Field label="Ghi chú" id="gr-note" hint="Tối đa 500 ký tự">
        <Textarea id="gr-note" rows={2} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
        <FieldError>{errors.note}</FieldError>
      </Field>
      {errors.form && <NoticeDialog message={errors.form} onClose={() => setErrors(({ form: _form, ...rest }) => rest)} />}
      {largeChange ? (
        <>
          <Note tone="warn">{largeChange}</Note>
          <ModalFooter>
            <ModalButton onClick={() => setLargeChange(null)}>Quay lại</ModalButton>
            <ModalButton variant="primary" disabled={saving} onClick={() => { setLargeChange(null); void submit(true) }}>Vẫn lưu</ModalButton>
          </ModalFooter>
        </>
      ) : (
        <ModalFooter>
          <ModalButton onClick={onClose}>Hủy</ModalButton>
          <ModalButton variant="primary" disabled={saving} onClick={() => void submit()}>Lưu đánh giá</ModalButton>
        </ModalFooter>
      )}
    </Modal>
  )
}
