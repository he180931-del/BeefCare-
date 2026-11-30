import { parseBusinessTime } from '../../../shared/lib/date/farmTime'
import { useState, type ReactNode } from 'react'
import { Badge, Checkbox, Field, inputCls, Modal, ModalButton, ModalFooter, Note, NoticeDialog, Select, Textarea } from '../../../shared/ui'
import { useSession } from '../../../app/session/sessionContext'
import { ReproductionDuplicateError } from '../api/reproductionBackend'
import { ReproductionValidationError } from '../domain/reproductionRules'
import {
  METHOD_TEXT, addDaysText, eligibilityScore, expectedCalvingDate, findNearbyEvent, formatDate, formatDateTime,
} from '../domain/reproductionRules'
import type { CheckMethod, DataSource, ReproductionCommand, ReproductionFemale } from '../types'
import {
  CHECK_METHOD_OPTIONS, DateTimeField, FieldMessage, PersonSelect, RECORD_RESULT_OPTIONS, RadioField, ReadOnlyField, SIGNS,
  UPDATE_TYPE_OPTIONS, nowLocal, parseIntegerText,
} from './reproductionFields'
import { useReproductionOptions } from './reproductionOptions'

export type RecordAction = 'RECORD_ESTRUS' | 'RECORD_BREEDING' | 'RECORD_PREGNANCY_CHECK' | 'RECORD_PREGNANCY_UPDATE'
interface Props { profile: ReproductionFemale; onClose: () => void; onRecord: (command: ReproductionCommand) => Promise<void> }
interface Confirm { text: string; yes: string; no: string }

/** Dòng phụ dưới tiêu đề popup: đủ để nhận ra con bò, nên không cần ô "Bò cái" chỉ đọc lặp lại (D71). */
const subOf = (profile: ReproductionFemale) => `${profile.cattleCode} · Số tai ${profile.earTag || '—'} · ${profile.breed} · Chuồng ${profile.penCode}`

/**
 * Lưu một sự kiện: lỗi nhập liệu (có ô) hiện dưới ô qua {@code fieldErrors}; lỗi điều kiện hiện popup qua {@code error}
 * (D51); trùng sự kiện gần nhau thì hỏi lại (MSG-FE11-03).
 */
/** D70: nguồn dữ liệu không hiện ở giao diện; mọi bản ghi lưu "Quan sát trực tiếp". */
const SOURCE: DataSource = 'DIRECT_OBSERVATION'

function useRecordSubmit(onRecord: Props['onRecord'], onClose: () => void) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})
  const [confirm, setConfirm] = useState<Confirm | null>(null)
  const send = async (command: ReproductionCommand, localErrors: Record<string, string> = {}) => {
    setError(''); setConfirm(null)
    setFieldErrors(localErrors)
    if (Object.keys(localErrors).length) return
    setBusy(true)
    try { await onRecord(command); onClose() }
    catch (cause) {
      // MSG-FE11-03 từ backend: hỏi lại như kiểm tra trên máy, lần lưu sau gửi confirmDuplicate.
      if (cause instanceof ReproductionDuplicateError) setConfirm({ text: cause.message, yes: 'Vẫn lưu', no: 'Không' })
      else if (cause instanceof ReproductionValidationError) {
        const byField: Record<string, string> = {}
        const general: string[] = []
        for (const issue of cause.issues) {
          if (issue.field && !byField[issue.field]) byField[issue.field] = issue.message
          else if (!issue.field) general.push(issue.message)
        }
        setFieldErrors(byField)
        if (general.length) setError(general.join(' '))
      } else setError(cause instanceof Error ? cause.message : 'Không lưu được sự kiện sinh sản.')
    }
    finally { setBusy(false) }
  }
  return { busy, error, clearError: () => setError(''), fieldErrors, confirm, setConfirm, send }
}

function Shell({ title, sub, width, saveLabel, onClose, onSave, state, children }: {
  title: string; sub: string; width: number; saveLabel: string; onClose: () => void; onSave: () => void
  state: ReturnType<typeof useRecordSubmit>; children: ReactNode
}) {
  const { busy, error, clearError, confirm, setConfirm } = state
  return (
    <Modal width={width} title={title} sub={sub} onClose={onClose}>
      {error && <NoticeDialog title="Chưa ghi được sự kiện" message={error} onClose={clearError} />}
      {confirm && (
        <Note tone="warn">
          <div className="flex flex-wrap items-center gap-2"><span className="flex-1">{confirm.text}</span>
            <ModalButton variant="primary" onClick={() => onSave()}>{confirm.yes}</ModalButton>
            <ModalButton onClick={() => setConfirm(null)}>{confirm.no}</ModalButton>
          </div>
        </Note>
      )}
      {children}
      <ModalFooter>
        <ModalButton disabled={busy} onClick={onClose}>Hủy</ModalButton>
        <ModalButton variant="primary" disabled={busy || !!confirm} onClick={() => onSave()}>{busy ? 'Đang lưu…' : saveLabel}</ModalButton>
      </ModalFooter>
    </Modal>
  )
}


export function EstrusDialog({ profile, onClose, onRecord }: Props) {
  const session = useSession()
  const { members } = useReproductionOptions()
  const [occurredAt, setOccurredAt] = useState(nowLocal)
  // P1: người quan sát mặc định là người ghi.
  const [observer, setObserver] = useState(() => members.find((member) => member.name === session?.fullName)?.name ?? session?.fullName ?? '')
  const [signs, setSigns] = useState<string[]>([])
  const [description, setDescription] = useState('')
  const state = useRecordSubmit(onRecord, onClose)
  const save = () => {
    const near = state.confirm ? null : findNearbyEvent(profile, 'ESTRUS', occurredAt)
    if (near) {
      state.setConfirm({ text: `Đã có bản ghi động dục của ${profile.cattleCode} lúc ${formatDateTime(near.occurredAt)}. Vẫn lưu?`, yes: 'Vẫn lưu', no: 'Không' })
      return
    }
    void state.send({ type: 'ESTRUS', occurredAt, observer, signs: SIGNS.filter((sign) => signs.includes(sign)), description, dataSource: SOURCE, confirmDuplicate: !!state.confirm })
  }
  return (
    <Shell title="Ghi động dục" sub={subOf(profile)} width={560} saveLabel="Lưu động dục" onClose={onClose} onSave={save} state={state}>
      <div className="flex flex-col gap-3">
        <DateTimeField label="Thời điểm quan sát *" value={occurredAt} onChange={setOccurredAt} error={state.fieldErrors.occurredAt} />
        <Field label="Người quan sát" id="repro-observer"><MemberSelectField value={observer} onChange={setObserver} /></Field>
        <Field label="Dấu hiệu">
          <div className="flex flex-wrap gap-x-4 gap-y-2 rounded-xl border border-field px-3.5 py-3 text-[13px]">
            {SIGNS.map((sign) => (
              <Checkbox key={sign} aria-label={sign} checked={signs.includes(sign)} onChange={(event) => setSigns((current) => event.target.checked ? [...current, sign] : current.filter((item) => item !== sign))}>{sign}</Checkbox>
            ))}
          </div>
        </Field>
        <Field label="Mô tả" id="repro-description" hint="Tối đa 1.000 ký tự">
          <Textarea id="repro-description" aria-label="Mô tả" rows={2} maxLength={1000} value={description} onChange={(event) => setDescription(event.target.value)} />
          <FieldMessage>{state.fieldErrors.description}</FieldMessage>
        </Field>
      </div>
    </Shell>
  )
}

function MemberSelectField({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  const { members } = useReproductionOptions()
  return (
    <Select id="repro-observer" aria-label="Người quan sát" value={value} onChange={(event) => onChange(event.target.value)}>
      <option value="">Chọn người</option>
      {value && !members.some((member) => member.name === value) && <option value={value}>{value}</option>}
      {members.map((member) => <option key={member.id} value={member.name}>{`${member.name} · ${member.role}`}</option>)}
    </Select>
  )
}

export function BreedingDialog({ profile, onClose, onRecord }: Props) {
  const [occurredAt, setOccurredAt] = useState(nowLocal)
  const [linked, setLinked] = useState<string | null>(null)
  const [method, setMethod] = useState<'NATURAL_SERVICE' | 'ARTIFICIAL_INSEMINATION'>('NATURAL_SERVICE')
  const [sireSource, setSireSource] = useState<'FARM' | 'EXTERNAL'>('FARM')
  const [farmSireId, setFarmSireId] = useState('')
  const [breed, setBreed] = useState('')
  const [semenCode, setSemenCode] = useState('')
  const [supplier, setSupplier] = useState('')
  const session = useSession()
  // Người thực hiện / người khám mặc định là người đang đăng nhập; vẫn đổi được sang thành viên khác hoặc tên người ngoài.
  const [performer, setPerformer] = useState(session?.fullName ?? '')
  const [note, setNote] = useState('')
  const state = useRecordSubmit(onRecord, onClose)
  const options = useReproductionOptions()
  const hours72 = 72 * 3_600_000
  const estrusOptions = profile.events
    .filter((event) => event.type === 'ESTRUS' && event.status === 'VALID' && event.occurredAt <= occurredAt && parseBusinessTime(occurredAt) - parseBusinessTime(event.occurredAt) <= hours72)
    .sort((a, b) => b.occurredAt.localeCompare(a.occurredAt))
  const linkedEstrusId = linked ?? estrusOptions[0]?.id ?? ''
  const score = profile.eligibility ? eligibilityScore(profile.eligibility) : null
  const insemination = method === 'ARTIFICIAL_INSEMINATION'
  // D95: chỉ phối tự nhiên mới chọn nguồn đực giống; thụ tinh nhân tạo luôn là tinh từ ngoài trại.
  const farmSire = !insemination && sireSource === 'FARM'
  const save = () => {
    const near = state.confirm ? null : findNearbyEvent(profile, 'BREEDING', occurredAt)
    // P2: phối cùng động dục liên kết với lần phối trước là phối lần hai có chủ ý, không hỏi trùng.
    if (near && !(linkedEstrusId && near.linkedEstrusId === linkedEstrusId)) {
      state.setConfirm({ text: `Đã có bản ghi phối giống của ${profile.cattleCode} lúc ${formatDateTime(near.occurredAt)}. Vẫn lưu?`, yes: 'Vẫn lưu', no: 'Không' })
      return
    }
    // Chỉ gửi các trường đang hiện; trường bị ẩn khi đổi phương pháp / nguồn không đi theo lệnh.
    void state.send({
      type: 'BREEDING', occurredAt, linkedEstrusId: linkedEstrusId || null, dataSource: SOURCE, method,
      sireSource: insemination ? 'EXTERNAL' : sireSource, farmSireId: farmSire ? farmSireId : '', externalSireBreed: farmSire ? '' : breed,
      semenCode: insemination ? semenCode : '', semenSupplier: insemination ? supplier : '', performer, note, confirmDuplicate: !!state.confirm,
    })
  }
  return (
    <Shell title={`Ghi phối giống – lần phối ${profile.servicesInCurrentCycle + 1}`} sub={subOf(profile)} width={760} saveLabel="Lưu phối giống" onClose={onClose} onSave={save} state={state}>
      {score && score.met < 3 && <Note tone="warn">Chưa đạt điều kiện phối: {profile.eligibility?.failedConditions.join(' ') || score.failed.join(', ')} Bạn vẫn có thể ghi lần phối đã xảy ra.</Note>}
      <div className="grid gap-x-4 gap-y-3 sm:grid-cols-2">
        {score ? <Field label="Điều kiện xét phối"><div className="flex min-h-[44px] items-center"><Badge tone={score.met === 3 ? 'ok' : 'warn'}>{score.badge}</Badge></div></Field> : <div />}
        <Field label="Liên kết động dục" id="repro-linked-estrus" hint="Động dục trong 72 giờ gần nhất">
          <Select id="repro-linked-estrus" aria-label="Liên kết động dục" value={linkedEstrusId} onChange={(event) => setLinked(event.target.value)}>
            <option value="">Không liên kết</option>
            {estrusOptions.map((event) => <option key={event.id} value={event.id}>{formatDateTime(event.occurredAt)} · Động dục</option>)}
          </Select>
        </Field>
        <DateTimeField label="Thời điểm phối *" value={occurredAt} onChange={setOccurredAt} hint="Không trước lúc động dục" error={state.fieldErrors.occurredAt} />
        <RadioField label="Phương pháp *" name="Phương pháp" value={method} onChange={(value) => setMethod(value as typeof method)} options={Object.entries(METHOD_TEXT)} />
        {!insemination && (
          <>
            <RadioField label="Nguồn đực giống *" name="Nguồn đực giống" value={sireSource} onChange={(value) => setSireSource(value as typeof sireSource)} options={[['FARM', 'Trong trại'], ['EXTERNAL', 'Ngoài trại']]} />
            {farmSire ? (
              <Field label="Đực giống trong trại *" id="repro-sire">
                <Select id="repro-sire" aria-label="Đực giống trong trại" value={farmSireId} onChange={(event) => setFarmSireId(event.target.value)}>
                  <option value="">Chọn mã bò đực</option>
                  {options.sires.map((sire) => <option key={sire.id} value={sire.id}>{sire.label}</option>)}
                </Select>
                <FieldMessage>{state.fieldErrors.sireCattleId}</FieldMessage>
              </Field>
            ) : <BreedField label="Giống đực giống *" value={breed} onChange={setBreed} breeds={options.breeds} error={state.fieldErrors.sireBreed} />}
          </>
        )}
        {insemination && (
          <>
            <BreedField label="Giống tinh *" value={breed} onChange={setBreed} breeds={options.breeds} error={state.fieldErrors.sireBreed} />
            <Field label="Mã ống tinh / lô tinh" id="repro-semen">
              <input id="repro-semen" aria-label="Mã ống tinh / lô tinh" maxLength={50} className={inputCls} value={semenCode} onChange={(event) => setSemenCode(event.target.value)} />
              <FieldMessage>{state.fieldErrors.semenCode}</FieldMessage>
            </Field>
            <Field label="Nhà cung cấp tinh" id="repro-supplier">
              <input id="repro-supplier" aria-label="Nhà cung cấp tinh" maxLength={100} className={inputCls} value={supplier} onChange={(event) => setSupplier(event.target.value)} />
              <FieldMessage>{state.fieldErrors.semenSupplier}</FieldMessage>
            </Field>
          </>
        )}
        <Field label="Người thực hiện" id="repro-performer">
          <PersonSelect id="repro-performer" label="Người thực hiện" value={performer} onChange={setPerformer} />
          <FieldMessage>{state.fieldErrors.performerName}</FieldMessage>
        </Field>
        <ReadOnlyField label="Ngày dự kiến đẻ (tạm tính)" value={formatDate(expectedCalvingDate(occurredAt))} hint="Thời điểm phối + 283 ngày" />
        {/* Ghi chú cùng kiểu với các popup khác: ô nhiều dòng, ghi giới hạn ký tự, trải hết chiều ngang. */}
        <div className="sm:col-span-2">
          <Field label="Ghi chú" id="repro-note" hint="Tối đa 500 ký tự">
            <Textarea id="repro-note" aria-label="Ghi chú" rows={2} maxLength={500} value={note} onChange={(event) => setNote(event.target.value)} />
            <FieldMessage>{state.fieldErrors.note}</FieldMessage>
          </Field>
        </div>
      </div>
    </Shell>
  )
}

/** Ô chọn giống của lần phối: "Giống tinh" (thụ tinh nhân tạo) hoặc "Giống đực giống" (bò đực ngoài trại) – D95. */
function BreedField({ label, value, onChange, breeds, error }: { label: string; value: string; onChange: (value: string) => void; breeds: string[]; error?: string }) {
  return (
    <Field label={label} id="repro-sire-breed">
      <Select id="repro-sire-breed" aria-label={label.replace(' *', '')} value={value} onChange={(event) => onChange(event.target.value)}>
        <option value="">Chọn giống</option>
        {breeds.map((item) => <option key={item} value={item}>{item}</option>)}
      </Select>
      <FieldMessage>{error}</FieldMessage>
    </Field>
  )
}

/** {@code observed}: mở từ nút "Xác nhận có thai (quan sát)" – điền sẵn Có thai, phương pháp Quan sát, liên kết lần phối gần nhất (D67). */
export function PregnancyCheckDialog({ profile, onClose, onRecord, observed = false }: Props & { observed?: boolean }) {
  const [occurredAt, setOccurredAt] = useState(nowLocal)
  const [result, setResult] = useState<'PREGNANT' | 'NOT_PREGNANT'>('PREGNANT')
  const [method, setMethod] = useState<CheckMethod>(observed ? 'OBSERVATION' : 'ULTRASOUND')
  const session = useSession()
  const [examiner, setExaminer] = useState(session?.fullName ?? '')
  const [months, setMonths] = useState('')
  const [linked, setLinked] = useState<string | null>(null)
  const [note, setNote] = useState('')
  const state = useRecordSubmit(onRecord, onClose)
  const breedings = profile.events
    .filter((event) => event.type === 'BREEDING' && event.status === 'VALID' && (!profile.lastCalvingAt || event.occurredAt > profile.lastCalvingAt))
    .sort((a, b) => b.occurredAt.localeCompare(a.occurredAt))
  const linkedBreeding = breedings.find((event) => event.id === (linked ?? breedings[0]?.id))
  // D51: gõ sai số tháng (chữ, số thập phân) thành NaN để báo dưới ô, không coi như chưa nhập.
  const monthCount = parseIntegerText(months)
  const expected = result !== 'PREGNANT' ? null
    : linkedBreeding ? { date: expectedCalvingDate(linkedBreeding.occurredAt), hint: 'Theo lần phối liên kết + 283 ngày' }
      : monthCount != null && Number.isInteger(monthCount) && monthCount >= 1 && monthCount <= 9 ? { date: addDaysText(occurredAt, 283 - monthCount * 30), hint: 'Ngày khám + 283 ngày − số tháng × 30' }
        : null
  const save = () => void state.send({
    type: 'PREGNANCY_CHECK', occurredAt, linkedBreedingId: linkedBreeding?.id ?? null, dataSource: SOURCE, result, method,
    estimatedMonths: result === 'PREGNANT' ? monthCount : null, examiner, note,
  })
  return (
    <Shell title="Ghi khám thai" sub={subOf(profile)} width={640} saveLabel="Lưu kết quả khám" onClose={onClose} onSave={save} state={state}>
      <div className="grid gap-x-4 gap-y-3 sm:grid-cols-2">
        <div className="sm:col-span-2">
          <Field label="Lần phối liên kết" id="repro-linked-breeding">
            <Select id="repro-linked-breeding" aria-label="Lần phối liên kết" value={linkedBreeding?.id ?? ''} onChange={(event) => setLinked(event.target.value)}>
              <option value="">Không liên kết</option>
              {breedings.map((event) => <option key={event.id} value={event.id}>{`${formatDateTime(event.occurredAt)} · ${event.method ? METHOD_TEXT[event.method as keyof typeof METHOD_TEXT] : 'Phối giống'}${event.semenCode ? ` · ${event.semenCode}` : ''}`}</option>)}
            </Select>
          </Field>
        </div>
        <DateTimeField label="Thời điểm khám *" value={occurredAt} onChange={setOccurredAt} error={state.fieldErrors.occurredAt} />
        <div className="sm:col-span-2"><RadioField label="Kết quả *" name="Kết quả" value={result} onChange={(value) => setResult(value as typeof result)} options={RECORD_RESULT_OPTIONS} /></div>
        <Field label="Phương pháp" id="repro-check-method">
          <Select id="repro-check-method" aria-label="Phương pháp" value={method} onChange={(event) => setMethod(event.target.value as typeof method)}>
            {CHECK_METHOD_OPTIONS.map(([key, label]) => <option key={key} value={key}>{label}</option>)}
          </Select>
        </Field>
        {/* D95: người khám là ô chọn, mặc định tài khoản đang đăng nhập; "Khác" để nhập tên người ngoài. */}
        <Field label="Người khám" id="repro-examiner">
          <PersonSelect id="repro-examiner" label="Người khám" value={examiner} onChange={setExaminer} />
          <FieldMessage>{state.fieldErrors.examinerName}</FieldMessage>
        </Field>
        {/* D95: bỏ ô "Cơ sở ngày dự kiến đẻ" – cơ sở đã ghi ở dòng phụ của Ngày dự kiến đẻ; chỉ hiện khi có thai. */}
        {result === 'PREGNANT' && (
          <>
            <Field label="Số tháng chửa (ước tính)" id="repro-months" hint="1 – 9">
              <input id="repro-months" aria-label="Số tháng chửa" type="text" inputMode="numeric" className={inputCls} value={months} onChange={(event) => setMonths(event.target.value)} />
              <FieldMessage>{state.fieldErrors.estimatedMonths}</FieldMessage>
            </Field>
            <ReadOnlyField label="Ngày dự kiến đẻ" value={expected ? formatDate(expected.date) : '—'} hint={expected?.hint ?? 'Cần lần phối liên kết hoặc số tháng chửa'} />
          </>
        )}
        <div className="sm:col-span-2">
          <Field label="Ghi chú" id="repro-check-note" hint="Tối đa 500 ký tự">
            <Textarea id="repro-check-note" aria-label="Ghi chú" rows={2} maxLength={500} value={note} onChange={(event) => setNote(event.target.value)} />
            <FieldMessage>{state.fieldErrors.note}</FieldMessage>
          </Field>
        </div>
      </div>
    </Shell>
  )
}

export function PregnancyUpdateDialog({ profile, onClose, onRecord }: Props) {
  const preg = profile.openPregnancy
  const [updateType, setUpdateType] = useState<'OBSERVATION' | 'COMPLICATION' | 'LOSS'>('OBSERVATION')
  const [occurredAt, setOccurredAt] = useState(nowLocal)
  const [details, setDetails] = useState('')
  const [caseId, setCaseId] = useState('')
  const state = useRecordSubmit(onRecord, onClose)
  const cases = useReproductionOptions().healthCases
  const expectedText = preg ? formatDate(preg.expectedCalvingAt) : '—'
  const save = () => {
    if (updateType === 'LOSS' && !state.confirm) {
      state.setConfirm({ text: 'Sẩy thai sẽ kết thúc thai kỳ và đưa bò về trạng thái Chờ phối. Xác nhận lưu?', yes: 'Xác nhận', no: 'Quay lại' })
      return
    }
    void state.send({ type: 'PREGNANCY_UPDATE', occurredAt, dataSource: SOURCE, updateType, details, linkedHealthCaseId: updateType === 'COMPLICATION' && caseId ? caseId : null })
  }
  return (
    <Shell title="Ghi diễn biến thai" sub={`${profile.cattleCode} · Thai kỳ ${preg?.pregnancyNumber ?? '—'} · dự kiến đẻ ${expectedText}`} width={620} saveLabel="Lưu diễn biến" onClose={onClose} onSave={save} state={state}>
      <div className="flex flex-col gap-3">
        <ReadOnlyField label="Thai kỳ" value={`${profile.cattleCode} · Thai kỳ ${preg?.pregnancyNumber ?? '—'} · Đang mang thai · DK đẻ ${expectedText}`} />
        <RadioField label="Loại cập nhật *" name="Loại cập nhật" value={updateType} onChange={(value) => setUpdateType(value as typeof updateType)} options={UPDATE_TYPE_OPTIONS} />
        <div className="grid gap-x-4 gap-y-3 sm:grid-cols-2">
          <DateTimeField label="Thời điểm *" value={occurredAt} onChange={setOccurredAt} hint="Không trước ngày khám xác nhận" error={state.fieldErrors.occurredAt} />
        </div>
        <Field label="Chi tiết *" id="repro-update-details" hint="Tối đa 1.000 ký tự">
          <Textarea id="repro-update-details" aria-label="Chi tiết" rows={2} maxLength={1000} value={details} onChange={(event) => setDetails(event.target.value)} />
          <FieldMessage>{state.fieldErrors.details}</FieldMessage>
        </Field>
        {updateType === 'COMPLICATION' && (
          <Field label="Liên kết ca bệnh" id="repro-case" hint="Chỉ với Biến chứng">
            <Select id="repro-case" aria-label="Liên kết ca bệnh" value={caseId} onChange={(event) => setCaseId(event.target.value)}>
              <option value="">Không liên kết</option>
              {cases.map((item) => <option key={item.id} value={item.id}>{item.label}</option>)}
            </Select>
            <FieldMessage>{state.fieldErrors.healthCaseId}</FieldMessage>
          </Field>
        )}
      </div>
    </Shell>
  )
}

export default function RecordDialog({ action, observed, ...props }: Props & { action: RecordAction; observed?: boolean }) {
  if (action === 'RECORD_ESTRUS') return <EstrusDialog {...props} />
  if (action === 'RECORD_BREEDING') return <BreedingDialog {...props} />
  if (action === 'RECORD_PREGNANCY_CHECK') return <PregnancyCheckDialog {...props} observed={observed} />
  return <PregnancyUpdateDialog {...props} />
}
