import { useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import Layout from '../../../app/layouts/FarmPlatformLayout'
import { Badge, Button, Card, DateInput, ErrorBlock, Field, Icon, Info, inputCls, LoadingBlock, Modal, ModalButton, ModalFooter, Note, NoticeDialog, PageHeader, Select, Table, Td, Textarea, Th } from '../../../shared/ui'
import { useModalParam } from '../../../shared/hooks/useModalParam'
import { userFacingError } from '../../../shared/api/userFacingError'
import MultiSelect from '../components/MultiSelect'
import { CareWriterOnly, FieldError, parseIntField, ROUTE_LABEL } from '../components/vaccinationParts'
import { fmtDate } from '../domain/vaccinationFormat'
import { VaccinationValidationError, type FieldErrors } from '../domain/vaccinationRules'
import { useVaccinationCommands, useVaccinationOptions, useVaccinationPlan, useVaccinationScheduleDetail, useVaccinationSchedules, useVaccinationTargetPreview } from '../hooks/useVaccinationUseCase'
import type { ScheduleCard, ScheduleCommand, ScheduleDetail, ScheduleTarget, VaccinationOptions } from '../types'

const TITLE = 'Quản lý lịch tiêm'
const EMPTY_TARGET: ScheduleTarget = { penCodes: [], herdGroups: [], lifeStages: [], excluded: [], added: [] }

export default function ManageSchedulePage() {
  return <CareWriterOnly title={TITLE}><Layout title={TITLE}><Loader /></Layout></CareWriterOnly>
}

function Loader() {
  const [params, setParams] = useSearchParams()
  const cards = useVaccinationSchedules()
  const options = useVaccinationOptions({ includeMembers: false })
  const idParam = params.get('id')
  const id: number | 'new' | undefined = idParam === 'new' ? 'new' : Number(idParam) || cards.data?.find((c) => !c.schedule.completed)?.schedule.id || (cards.data ? 'new' : undefined)
  const detail = useVaccinationScheduleDetail(id)

  const failed = cards.error ?? options.error ?? detail.error
  if (failed) return <ErrorBlock message={userFacingError(failed, 'Không tải được lịch tiêm.')} onRetry={() => { cards.refetch(); options.refetch(); detail.refetch() }} />
  // detail còn giữ kết quả của lịch trước (hoặc null) trong một nhịp sau khi đổi id: chỉ vào form khi đã đúng lịch.
  if (!cards.data || !options.data || id === undefined || (id !== 'new' && detail.data?.schedule.id !== id)) return <LoadingBlock />
  const select = (value: string) => { const next = new URLSearchParams(params); next.set('id', value); next.delete('m'); setParams(next) }
  return <Editor key={String(id)} detail={id === 'new' ? null : detail.data} options={options.data} cards={cards.data} selectedId={id} onSelect={select} />
}

function Editor({ detail, options, cards, selectedId, onSelect }: { detail: ScheduleDetail | null; options: VaccinationOptions; cards: ScheduleCard[]; selectedId: number | 'new'; onSelect: (id: string) => void }) {
  const navigate = useNavigate()
  const [modal, openModal, closeModal] = useModalParam()
  const s = detail?.schedule
  // D46: lịch đã tiêm xong hết thì khóa toàn bộ; lịch đã có mũi tiêm thì khóa vắc-xin, ngày tiêm, khoảng cách giữa mũi.
  const locked = s?.completed === true
  const running = cards.filter((c) => !c.schedule.completed)
  const finished = cards.filter((c) => c.schedule.completed)
  const started = detail?.hasDoneDoses === true
  const [name, setName] = useState(s?.name ?? '')
  const [vaccineId, setVaccineId] = useState(String(s?.vaccineId ?? options.vaccines[0]?.id ?? ''))
  const [firstDue, setFirstDue] = useState(s?.firstDueDate ?? options.now.slice(0, 10))
  const [doseCount, setDoseCount] = useState(String(s?.doseCount ?? 1))
  const [interval, setInterval] = useState(s?.intervalDays ? String(s.intervalDays) : '')
  const [booster, setBooster] = useState(s?.boosterIntervalMonths ? String(s.boosterIntervalMonths) : '')
  const [target, setTarget] = useState<ScheduleTarget>(s?.target ?? EMPTY_TARGET)
  const [errors, setErrors] = useState<FieldErrors>({})
  const [saving, setSaving] = useState(false)
  const [showAll, setShowAll] = useState(false)
  const [adding, setAdding] = useState<string | null>(null)
  const [addBusy, setAddBusy] = useState(false)
  const [addError, setAddError] = useState('')

  const preview = useVaccinationTargetPreview(target)
  const matches = preview.data ?? []
  const command: ScheduleCommand = { name, vaccineId: Number(vaccineId), firstDueDate: firstDue, doseCount: parseIntField(doseCount), intervalDays: parseIntField(interval), boosterIntervalMonths: parseIntField(booster), target, expectedVersion: s?.version }
  const plan = useVaccinationPlan(detail, command, matches.length)
  const commands = useVaccinationCommands()
  const vaccine = options.vaccines.find((v) => String(v.id) === vaccineId)
  const groupLabel = (v: string) => options.herdGroups.find((g) => g.value === v)?.label ?? v
  const shown = showAll ? matches : matches.slice(0, 3)

  const set = <K extends keyof ScheduleTarget>(key: K, value: ScheduleTarget[K]) => setTarget({ ...target, [key]: value })
  const remove = (code: string) => setTarget({ ...target, excluded: [...target.excluded, code], added: target.added.filter((c) => c !== code) })
  const add = async () => {
    if (addBusy) return
    const code = (adding ?? '').trim().toUpperCase()
    if (!code) return setAddError('Vui lòng nhập mã bò.')
    setAddBusy(true)
    setAddError('')
    try {
      const found = (await commands.previewTarget({ ...EMPTY_TARGET, penCodes: ['__none'], added: [code] })).find((c) => c.code === code)
      if (!found) return setAddError('Không tìm thấy bò đang nuôi có mã này.')
      setTarget({ ...target, added: target.added.includes(code) ? target.added : [...target.added, code], excluded: target.excluded.filter((c) => c !== code) })
      setAdding(null)
    } catch (error) {
      setAddError(userFacingError(error, 'Không tìm được bò. Vui lòng thử lại.'))
    } finally {
      setAddBusy(false)
    }
  }

  const save = async () => {
    setSaving(true)
    setErrors({})
    try {
      const result = s ? await commands.updateSchedule(s.id, command) : await commands.createSchedule(command)
      navigate('/tiem-phong', { state: { notice: result.message } })
    } catch (error) {
      if (error instanceof VaccinationValidationError) setErrors(error.fields)
      else setErrors({ form: userFacingError(error, 'Không lưu được lịch tiêm. Vui lòng thử lại.') })
    } finally {
      setSaving(false)
    }
  }

  return (
    <div className="flex flex-col gap-5">
      {/* D48: tiêu đề và nút lưu theo thao tác – tạo mới "Lưu lịch", sửa "Lưu thay đổi", lịch đã hoàn thành chỉ xem. */}
      <PageHeader title={s ? TITLE : 'Tạo lịch tiêm'} sub={s ? (locked ? 'Đã hoàn thành' : 'Đang chạy') : undefined}>
        {s && !locked && <Button onClick={() => openModal('stop')}>Dừng lịch</Button>}
        {!locked && <Button variant="primary" disabled={saving} onClick={() => void save()}>{s ? 'Lưu thay đổi' : 'Lưu lịch'}</Button>}
      </PageHeader>
      {/* Hai thao tác thường dùng trên cùng một hàng: mở lịch có sẵn và tạo lịch mới. */}
      <div className="flex flex-wrap items-end gap-3">
        <Field label="Lịch tiêm" id="ms-pick">
          <Select id="ms-pick" className="w-[320px] max-w-full" value={s ? String(selectedId) : ''} onChange={(e) => e.target.value && onSelect(e.target.value)}>
            {!s && <option value="">Chọn lịch tiêm</option>}
            {/* Chỉ hiện nhóm có lịch: đang chạy trước, đã hoàn thành (chỉ xem) sau. */}
            {running.length > 0 && (
              <optgroup label="Đang chạy">
                {running.map((c) => <option key={c.schedule.id} value={c.schedule.id}>{c.schedule.name}</option>)}
              </optgroup>
            )}
            {finished.length > 0 && (
              <optgroup label="Đã hoàn thành">
                {finished.map((c) => <option key={c.schedule.id} value={c.schedule.id}>{c.schedule.name}</option>)}
              </optgroup>
            )}
          </Select>
        </Field>
        {/* Cùng cỡ ô chọn (46 px, bo 12 px) để hai thao tác thẳng hàng. */}
        <Button size="lg" onClick={() => onSelect('new')}><Icon name="circle-plus" />Tạo lịch mới</Button>
      </div>
      {errors.form && <NoticeDialog message={errors.form} onClose={() => setErrors(({ form: _form, ...rest }) => rest)} />}
      {locked && <Note tone="info">Lịch đã hoàn thành, chỉ xem.</Note>}
      {!locked && started && <Note tone="info">Lịch đã bắt đầu tiêm: không đổi được vắc-xin, ngày tiêm, cách giữa mũi.</Note>}
      <div className="grid items-start gap-4 @min-[880px]:grid-cols-[minmax(0,5fr)_minmax(0,3fr)] @min-[1024px]:grid-cols-[minmax(0,8fr)_minmax(0,4fr)] @min-[1024px]:gap-6">
        {/* fieldset disabled khóa mọi ô và nút bên trong khi lịch đã hoàn thành (D46). */}
        <fieldset disabled={locked} className="m-0 flex min-w-0 flex-col gap-4 border-0 p-0">
          <Card variant="panel" title={<span className="inline-flex items-center gap-2">Thông tin lịch{locked && <Badge tone="ok">Đã hoàn thành</Badge>}</span>}>
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Tên lịch *" id="ms-name"><input id="ms-name" className={inputCls} maxLength={100} value={name} onChange={(e) => setName(e.target.value)} /><FieldError>{errors.name}</FieldError></Field>
              <Field label="Vắc-xin (danh mục trại) *" id="ms-vaccine">
                <Select id="ms-vaccine" disabled={started} value={vaccineId} onChange={(e) => setVaccineId(e.target.value)}>{options.vaccines.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}</Select>
                <FieldError>{errors.vaccineId}</FieldError>
              </Field>
            </div>
            <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
              <Field label="Ngày tiêm *" id="ms-first"><DateInput id="ms-first" value={firstDue} readOnly={locked || started} onChange={locked || started ? undefined : setFirstDue} /><FieldError>{errors.firstDueDate}</FieldError></Field>
              <Field label="Số mũi *" id="ms-count" hint="1 – 10"><input id="ms-count" type="text" inputMode="numeric" className={inputCls} value={doseCount} onChange={(e) => setDoseCount(e.target.value)} /><FieldError>{errors.doseCount}</FieldError></Field>
              <Field label="Cách giữa mũi" id="ms-gap" hint={(parseIntField(doseCount) ?? 0) > 1 ? 'ngày · bắt buộc khi từ 2 mũi' : 'ngày'}><input id="ms-gap" type="text" inputMode="numeric" disabled={started} className={inputCls} value={interval} onChange={(e) => setInterval(e.target.value)} /><FieldError>{errors.intervalDays}</FieldError></Field>
              <Field label="Nhắc lại sau" id="ms-booster" hint="tháng"><input id="ms-booster" type="text" inputMode="numeric" className={inputCls} value={booster} onChange={(e) => setBooster(e.target.value)} /><FieldError>{errors.boosterIntervalMonths}</FieldError></Field>
            </div>
          </Card>
          <Card variant="panel" title="Nhóm bò áp dụng" actions={<Badge tone={matches.length ? 'ok' : 'err'}>{matches.length} con khớp</Badge>}>
            <div className="grid gap-4 sm:grid-cols-3">
              <Field label="Chuồng" id="ms-pens"><MultiSelect id="ms-pens" label="Chuồng" options={options.pens.map((p) => ({ value: p.code, label: p.label }))} value={target.penCodes} onChange={(v) => set('penCodes', v)} /></Field>
              <Field label="Nhóm đàn" id="ms-groups"><MultiSelect id="ms-groups" label="Nhóm đàn" options={options.herdGroups} value={target.herdGroups} onChange={(v) => set('herdGroups', v)} /></Field>
              <Field label="Giai đoạn" id="ms-stages"><MultiSelect id="ms-stages" label="Giai đoạn" options={options.lifeStages} value={target.lifeStages} onChange={(v) => set('lifeStages', v)} /></Field>
            </div>
            {matches.length === 0 ? (
              <Note tone="warn">Không có bò đang nuôi nào khớp với nhóm đã chọn.</Note>
            ) : (
              <Table stack={false} scroll>
                <thead><tr><Th>Bò</Th><Th>Chuồng</Th><Th>Nhóm đàn</Th><Th>{''}</Th></tr></thead>
                <tbody>
                  {shown.map((c) => (
                    <tr key={c.code}>
                      <Td><span className="font-medium">{c.code}</span><span className="block text-[11px] text-muted">{c.breed} · {c.sex}</span></Td>
                      <Td>{c.penName}</Td>
                      <Td>{groupLabel(c.herdGroup)}</Td>
                      <Td><Button variant="link" aria-label={`Bỏ ${c.code} ra`} onClick={() => remove(c.code)}>Bỏ ra</Button></Td>
                    </tr>
                  ))}
                </tbody>
              </Table>
            )}
            <div className="flex flex-wrap items-center gap-3">
              {matches.length > 3 && <Button variant="link" onClick={() => setShowAll(!showAll)}>{showAll ? 'Thu gọn' : `Xem tất cả ${matches.length} con →`}</Button>}
              <div className="flex-1" />
              {adding === null ? (
                <Button size="sm" onClick={() => setAdding('')}>+ Thêm bò</Button>
              ) : (
                <div className="flex flex-wrap items-center gap-2">
                  <input aria-label="Mã bò cần thêm" placeholder="VD: BC-000150" className={`${inputCls} !h-9 w-40`} value={adding} onChange={(e) => { setAdding(e.target.value); setAddError('') }} />
                  <Button size="sm" disabled={addBusy} onClick={() => void add()}>Thêm</Button>
                  <Button size="sm" variant="link" onClick={() => { setAdding(null); setAddError('') }}>Hủy</Button>
                  <FieldError>{addError}</FieldError>
                </div>
              )}
            </div>
          </Card>
        </fieldset>
        <div className="flex min-w-0 flex-col gap-4">
          <Card variant="panel" title="Vắc-xin tham chiếu" sub="Chỉ xem">
            <Info cols={2} items={[['Phòng bệnh', vaccine?.disease ?? '—'], ['Liều tham chiếu', vaccine ? `${vaccine.referenceDose} ${vaccine.doseUnit}` : '—'], ['Đường tiêm', vaccine ? ROUTE_LABEL[vaccine.route] : '—'], ['Ngưng sử dụng thịt', vaccine ? `${vaccine.withdrawalDays} ngày` : '—']]} />
          </Card>
          <Card variant="panel" title="Các mũi theo lịch">
            <div className="flex flex-col gap-2">
              {(plan.data ?? []).map((r) => (
                <div key={r.label} className="flex items-center justify-between gap-2 rounded-xl border border-field p-3">
                  <div><div className="text-[13px] font-semibold">{r.label}</div><div className="text-xs text-muted">{fmtDate(r.date)} · {r.count} con</div></div>
                  <Badge tone={r.tone} icon={r.tone === 'warn' ? 'alert-triangle' : undefined}>{r.badge}</Badge>
                </div>
              ))}
            </div>
            <Note tone="info">Thay đổi chỉ áp dụng cho mũi chưa tiêm; bò thêm mới tiêm mũi 1 từ hôm nay.</Note>
          </Card>
        </div>
      </div>
      {modal === 'stop' && s && <StopModal scheduleId={s.id} name={s.name} version={s.version} onClose={closeModal} />}
    </div>
  )
}

function StopModal({ scheduleId, name, version, onClose }: { scheduleId: number; name: string; version: number; onClose: () => void }) {
  const navigate = useNavigate()
  const [reason, setReason] = useState('')
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<FieldErrors>({})
  const { stopSchedule } = useVaccinationCommands()
  const submit = async () => {
    if (saving) return
    setSaving(true)
    setError({})
    try {
      const result = await stopSchedule(scheduleId, { reason, expectedVersion: version })
      navigate('/tiem-phong', { state: { notice: result.message } })
    } catch (e) {
      setError(e instanceof VaccinationValidationError ? e.fields : { form: userFacingError(e, 'Không dừng được lịch. Vui lòng thử lại.') })
    } finally {
      setSaving(false)
    }
  }
  return (
    <Modal title="Dừng lịch tiêm" sub={name} width={560} onClose={() => { if (!saving) onClose() }}>
      <Note tone="warn">Dừng lịch {name}? Các mũi chưa tiêm sẽ bị hủy. Các mũi đã tiêm vẫn được giữ.</Note>
      <Field label="Lý do *" id="st-reason" hint="Tối đa 500 ký tự">
        <Textarea id="st-reason" rows={2} maxLength={500} value={reason} disabled={saving} onChange={(e) => setReason(e.target.value)} />
        <FieldError>{error.reason}</FieldError>
      </Field>
      {error.form && <Note tone="err">{error.form}</Note>}
      <ModalFooter>
        <ModalButton onClick={onClose} disabled={saving}>Hủy</ModalButton>
        <ModalButton variant="danger" disabled={saving} onClick={() => void submit()}>{saving ? 'Đang dừng…' : 'Dừng lịch'}</ModalButton>
      </ModalFooter>
    </Modal>
  )
}
