import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import Layout from '../../../app/layouts/FarmPlatformLayout'
import { Button, Card, Field, Foot, Icon, inputCls, Note, NoticeDialog, PageHeader, Select } from '../../../shared/ui'
import { canRecordCare } from '../../authorization'
import { useSession } from '../../../app/session/sessionContext'
import { ReproductionValidationError, calvingIssues, formatDate } from '../domain/reproductionRules'
import type { CalvingCommand, DataSource, ReproductionFemale, ReproductionFormOptions, ReproductionIssue, ReproductionRole } from '../types'
import { DateTimeField, PersonSelect, RadioField, RadioRow, ReadOnlyField, nowLocal, parseDecimalText } from '../components/reproductionFields'
import { ReproductionOptionsProvider, useReproductionOptions } from '../components/reproductionOptions'
import { useReproductionUseCases } from '../hooks/useReproductionUseCases'

interface CalfForm {
  outcome: 'LIVE' | 'STILLBORN'
  sex: 'MALE' | 'FEMALE' | 'UNKNOWN'
  weightText: string
  earTag: string
  penId: string
  breed: string
  registration: 'DRAFT' | 'REGISTER_NOW'
  purpose: string
}

const blankCalf = (profile: ReproductionFemale): CalfForm => ({
  outcome: 'LIVE', sex: 'FEMALE', weightText: '', earTag: '', penId: profile.penId, breed: profile.breed, registration: 'DRAFT', purpose: '',
})
/** Mục đích của bê: chỉ chọn trong các mục đích phù hợp giới tính, mặc định mục đích ACTIVE đầu tiên loại UNDECIDED (SCR-40 dòng 17). */
const purposesForSex = (sex: CalfForm['sex'], purposes: ReproductionFormOptions['purposes']) =>
  purposes.filter((item) => !(item.type === 'SIRE' && sex === 'FEMALE') && !(item.type === 'BREEDING' && sex === 'MALE'))
const purposeOf = (calf: CalfForm, options: ReproductionFormOptions) => {
  const allowed = purposesForSex(calf.sex, options.purposes)
  return allowed.some((item) => item.value === calf.purpose) ? calf.purpose : allowed.find((item) => item.type === 'UNDECIDED')?.value ?? allowed[0]?.value ?? ''
}
const backLink = 'inline-flex items-center justify-center gap-1.5 whitespace-nowrap rounded border border-edge bg-white px-4 py-[9px] text-[13px] font-semibold text-ink-strong no-underline'

/**
 * D95: trang chỉ còn thời điểm đẻ, thai kỳ liên kết, người đỡ đẻ và kết quả bê; không còn kiểu đẻ, tình trạng bò mẹ, sót
 * nhau. Cân sơ sinh luôn là cân thực tế (không chọn cơ sở cân).
 */
function toCommand(form: { birthAt: string; pregnancyId: string; dataSource: DataSource; attendant: string }, calves: CalfForm[], profile: ReproductionFemale, options: ReproductionFormOptions): CalvingCommand {
  return {
    birthAt: form.birthAt, pregnancyId: form.pregnancyId || null, dataSource: form.dataSource, attendant: form.attendant,
    calves: calves.map((calf): CalvingCommand['calves'][number] => {
      // D51: gõ sai cân sơ sinh thành NaN để calvingIssues báo dưới ô, không coi như chưa cân.
      const weight = parseDecimalText(calf.weightText)
      const base = { outcome: calf.outcome, sex: calf.sex, weightKg: weight, weightBasis: weight == null ? null : 'MEASURED' as const }
      if (calf.outcome === 'STILLBORN') return base
      const pen = options.pens.find((item) => item.id === calf.penId)
      return { ...base, earTag: calf.earTag.trim(), penId: calf.penId, penCode: pen?.code ?? profile.penCode, breed: calf.breed, registration: calf.registration, productionPurpose: calf.registration === 'REGISTER_NOW' ? purposeOf(calf, options) : undefined }
    }),
  }
}

export default function CalvingPage({ role }: { role?: ReproductionRole }) {
  const { code = '' } = useParams()
  return <ReproductionOptionsProvider cattleCode={code}><CalvingForm code={code} role={role} /></ReproductionOptionsProvider>
}

function CalvingForm({ code, role: roleProp }: { code: string; role?: ReproductionRole }) {
  const options = useReproductionOptions()
  const navigate = useNavigate()
  const session = useSession()
  const role: ReproductionRole = roleProp ?? (session?.role === 'OWNER' || session?.role === 'MANAGER' ? session.role : 'TECHNICIAN')
  const [saving, setSaving] = useState(false)
  const [issues, setIssues] = useState<ReproductionIssue[]>([])
  const [form, setForm] = useState({ birthAt: nowLocal(), pregnancyId: '', dataSource: 'DIRECT_OBSERVATION' as DataSource, attendant: session?.fullName ?? '' })
  const [calves, setCalves] = useState<CalfForm[]>([])

  const { profile, profileLoading: loading, profileError, recordCalving } = useReproductionUseCases({ cattleCode: code, role, scope: 'profile' })
  const loadError = profileError instanceof Error ? profileError.message : profileError ? 'Không tải được hồ sơ bò.' : ''

  // Initialise form defaults once the profile query resolves. The API query
  // remains in the feature hook; this page only owns editable form state.
  const [initialisedCode, setInitialisedCode] = useState('')
  useEffect(() => {
    if (!profile) return
    const key = `${code}:${profile.openPregnancy?.id ?? ''}`
    if (initialisedCode === key) return
    setInitialisedCode(key)
    setForm((current) => ({ ...current, pregnancyId: profile.openPregnancy?.id ?? '' }))
    setCalves([blankCalf(profile)])
  }, [code, profile, initialisedCode])

  const back = `/cattle/${encodeURIComponent(code)}?tab=repro`
  const canManage = canRecordCare(role) // GBR-08, D41: the Owner or a Manager records the calving
  const patchForm = <K extends keyof typeof form>(key: K, value: (typeof form)[K]) => setForm((current) => ({ ...current, [key]: value }))
  const patchCalf = (index: number, patch: Partial<CalfForm>) => setCalves((current) => current.map((calf, i) => i === index ? { ...calf, ...patch } : calf))
  const issueOf = (field: string, calf?: number) => issues.find((item) => item.field === field && item.calf === calf)?.message

  // D51: lỗi có ô đã hiện đỏ dưới ô; chỉ lỗi điều kiện (không gắn ô nào) hiện popup.
  const general = issues.filter((item) => !item.field).map((item) => item.message).join(' ')
  const dismissGeneral = () => setIssues((current) => current.filter((item) => item.field))

  const submit = async () => {
    if (!profile || !canManage) return
    const command = toCommand(form, calves, profile, options)
    const local = calvingIssues(command, { today: nowLocal(), existingEarTags: [], openPregnancyId: profile.openPregnancy?.id, openPregnancyConfirmedAt: profile.openPregnancy?.confirmedAt })
    if (local.length) { setIssues(local); return }
    setIssues([]); setSaving(true)
    try {
      const saved = await recordCalving(command)
      const record = saved.calvings[0]
      const drafts = record?.calves.filter((calf) => calf.registrationStatus === 'PENDING_CONFIRMATION').length ?? 0
      const registered = record?.calves.filter((calf) => calf.registrationStatus === 'REGISTERED').map((calf) => calf.cattleCode || calf.earTag).filter(Boolean) ?? []
      const notice = [
        `Đã ghi sự kiện đẻ của ${code} với ${record?.calves.length ?? 0} kết quả bê.`,
        drafts ? `${drafts} bê sống lưu nháp: Chủ trại hoặc Quản lý đăng ký ở phiếu nhập bê sinh tại trại.` : '',
        registered.length ? `Bê ${registered.join(', ')} đã được đăng ký vào đàn.` : '',
      ].filter(Boolean).join(' ')
      navigate(back, { state: { reproductionNotice: notice } })
    } catch (cause) {
      if (cause instanceof ReproductionValidationError) setIssues(cause.issues)
      else setIssues([{ message: cause instanceof Error ? cause.message : 'Không lưu được sự kiện đẻ.' }])
    } finally { setSaving(false) }
  }

  const preg = profile?.openPregnancy
  const subtitle = profile ? `${profile.cattleCode}${profile.name !== '—' ? ` “${profile.name}”` : ''} · ${profile.breed} · ${profile.penName}${preg ? ` · thai kỳ ${preg.pregnancyNumber}` : ''}` : undefined
  const errText = (message?: string) => message && <span className="text-[11px] text-err-fg">{message}</span>
  const invalid = (message?: string) => (message ? 'border-err-fg' : '')

  return (
    <Layout title="Hồ sơ bò › Ghi sự kiện đẻ" user={role === 'OWNER' ? 'owner' : 'manager'}>
      <div className="flex flex-col gap-4 leading-[normal]">
        <PageHeader title="Ghi sự kiện đẻ" sub={subtitle}>
          <Link className={backLink} to={back}><Icon name="arrow-left" size={16} />Quay lại hồ sơ</Link>
        </PageHeader>
        {!canManage && <Note tone="info">Chế độ chỉ xem.</Note>}
        {general && <NoticeDialog title="Chưa ghi được sự kiện đẻ" message={general} onClose={dismissGeneral} />}
        {loadError && <Note tone="err">{loadError}</Note>}
        {loading && <Card variant="panel"><p className="m-0 text-sm text-muted">Đang tải hồ sơ bò…</p></Card>}
        {profile && (
          <fieldset disabled={!canManage} className="m-0 flex min-w-0 flex-col gap-4 border-0 p-0">
            <Card variant="panel" title="Thông tin sự kiện đẻ">
              {/* D95: một hàng 4 ô trên màn rộng – bò mẹ, thai kỳ, thời điểm đẻ, người đỡ đẻ. */}
              <div className="grid gap-x-4 gap-y-3 md:grid-cols-2 xl:grid-cols-4">
                <ReadOnlyField label="Bò mẹ" value={`${profile.cattleCode} · ${profile.breed} · ${profile.penCode}`} />
                <Field label="Thai kỳ liên kết" id="calving-pregnancy">
                  <Select id="calving-pregnancy" aria-label="Thai kỳ liên kết" value={form.pregnancyId} onChange={(event) => patchForm('pregnancyId', event.target.value)}>
                    {preg && <option value={preg.id}>Thai kỳ {preg.pregnancyNumber} · DK đẻ {formatDate(preg.expectedCalvingAt)}</option>}
                    <option value="">Không có thai được theo dõi</option>
                  </Select>
                </Field>
                <div className="flex flex-col gap-1.5">
                  <DateTimeField label="Thời điểm đẻ *" value={form.birthAt} onChange={(value) => patchForm('birthAt', value)} />
                  {errText(issueOf('birthAt'))}
                </div>
                <Field label="Người đỡ đẻ" id="calving-attendant">
                  <PersonSelect id="calving-attendant" label="Người đỡ đẻ" value={form.attendant} onChange={(value) => patchForm('attendant', value)} />
                </Field>
              </div>
            </Card>

            <Card variant="panel"
              title={`Kết quả bê (${calves.length})`}

              actions={<Button disabled={calves.length >= 4} onClick={() => setCalves((current) => [...current, blankCalf(profile)])}><Icon name="circle-plus" size={16} />Thêm bê</Button>}
            >
              <div className="flex flex-col gap-3">
                {calves.map((calf, index) => {
                  const label = `Bê số ${index + 1}`
                  const live = calf.outcome === 'LIVE'
                  const tagError = issueOf('earTag', index)
                  const weightError = issueOf('weight', index)
                  const purposes = options.purposes.filter((item) => !(item.type === 'SIRE' && calf.sex === 'FEMALE') && !(item.type === 'BREEDING' && calf.sex === 'MALE'))
                  return (
                    <section key={index} role="group" aria-label={label} className="flex flex-col gap-3 rounded-xl border border-field p-4">
                      <div className="flex items-center gap-2">
                        <h4 className="m-0 flex-1 text-[13px] font-semibold">{label}</h4>
                        {calves.length > 1 && <button type="button" className="cursor-pointer text-xs font-semibold text-err-fg" onClick={() => setCalves((current) => current.filter((_, i) => i !== index))}>Xóa bê</button>}
                      </div>
                      {/* D95: hàng 1 – kết quả, giới tính, cân sơ sinh, hình thức đăng ký; hàng 2 (bê sống) – mã thẻ, chuồng, giống, mục đích. */}
                      <div className="grid gap-x-4 gap-y-3 sm:grid-cols-2 xl:grid-cols-4">
                        <RadioField label="Kết quả *" name={`${label} – Kết quả`} value={calf.outcome} options={[['LIVE', 'Sống'], ['STILLBORN', 'Chết lúc sinh']]}
                          onChange={(value) => patchCalf(index, value === 'LIVE' ? { outcome: 'LIVE', sex: calf.sex === 'UNKNOWN' ? 'FEMALE' : calf.sex } : { outcome: 'STILLBORN' })} />
                        <Field label="Giới tính">
                          <RadioRow name={`${label} – Giới tính`} value={calf.sex} onChange={(value) => {
                            const type = options.purposes.find((item) => item.value === calf.purpose)?.type
                            patchCalf(index, { sex: value as CalfForm['sex'], purpose: (value === 'FEMALE' && type === 'SIRE') || (value === 'MALE' && type === 'BREEDING') ? '' : calf.purpose })
                          }}
                            options={[['MALE', 'Đực'], ['FEMALE', 'Cái'], ...(live ? [] : [['UNKNOWN', 'Không rõ'] as [string, string]])]} />
                          {errText(issueOf('sex', index))}
                        </Field>
                        <Field label="Cân sơ sinh" id={`calf-${index}-weight`}>
                          <div className="relative">
                            <input id={`calf-${index}-weight`} aria-label="Cân sơ sinh" type="text" inputMode="decimal" aria-invalid={!!weightError} className={`${inputCls} pr-9 ${invalid(weightError)}`} value={calf.weightText} onChange={(event) => patchCalf(index, { weightText: event.target.value })} />
                            <span className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-xs text-muted">kg</span>
                          </div>
                          {weightError ? errText(weightError) : <span className="text-[11px] text-muted">1 – 80 kg</span>}
                        </Field>
                        {live && (
                          <Field label="Hình thức đăng ký *">
                            <RadioRow name={`${label} – Hình thức đăng ký`} value={calf.registration} onChange={(value) => patchCalf(index, { registration: value as CalfForm['registration'] })} options={[['DRAFT', 'Lưu bê nháp'], ['REGISTER_NOW', 'Đăng ký ngay']]} />
                            {errText(issueOf('registration', index))}
                          </Field>
                        )}
                      </div>
                      {live && (
                        <>
                          <div className="grid gap-x-4 gap-y-3 sm:grid-cols-2 xl:grid-cols-4">
                            <Field label="Số thẻ tai" id={`calf-${index}-tag`}>
                              <input id={`calf-${index}-tag`} aria-label="Số thẻ tai" aria-invalid={!!tagError} maxLength={50} className={`${inputCls} ${invalid(tagError)}`} value={calf.earTag} onChange={(event) => patchCalf(index, { earTag: event.target.value })} placeholder="Không bắt buộc" />
                              {/* FE-12 Q5 / D36: không bắt buộc kể cả khi Đăng ký ngay. */}
                              {errText(tagError)}
                            </Field>
                            <Field label="Chuồng ban đầu *" id={`calf-${index}-pen`}>
                              <Select id={`calf-${index}-pen`} aria-label="Chuồng ban đầu" value={calf.penId} onChange={(event) => patchCalf(index, { penId: event.target.value })}>
                                <option value="">Chọn chuồng</option>
                                {options.pens.map((pen) => <option key={pen.id} value={pen.id}>{pen.label}</option>)}
                              </Select>
                              {errText(issueOf('penId', index))}
                            </Field>
                            <Field label="Giống" id={`calf-${index}-breed`}>
                              <Select id={`calf-${index}-breed`} aria-label="Giống" value={calf.breed} onChange={(event) => patchCalf(index, { breed: event.target.value })}>
                                {calf.breed && !options.breeds.includes(calf.breed) && <option value={calf.breed}>{calf.breed}</option>}
                                {options.breeds.map((breed) => <option key={breed} value={breed}>{breed}</option>)}
                              </Select>
                            </Field>
                            {calf.registration === 'REGISTER_NOW' && (
                              <Field label="Mục đích nuôi *" id={`calf-${index}-purpose`}>
                                <Select id={`calf-${index}-purpose`} aria-label="Mục đích nuôi" value={purposes.some((item) => item.value === calf.purpose) ? calf.purpose : purposeOf({ ...calf, purpose: '' }, { ...options, purposes })} onChange={(event) => patchCalf(index, { purpose: event.target.value })}>
                                  {purposes.map((item) => <option key={item.value} value={item.value}>{item.label}</option>)}
                                </Select>
                                {errText(issueOf('purpose', index))}
                              </Field>
                            )}
                          </div>
                        </>
                      )}
                    </section>
                  )
                })}
              </div>
            </Card>
          </fieldset>
        )}
        <div className="flex flex-wrap items-center justify-end gap-2.5">
          <Button onClick={() => navigate(back)}>Hủy</Button>
          <Button variant="primary" disabled={!canManage || !profile || saving} onClick={() => void submit()}>{saving ? 'Đang lưu…' : 'Lưu sự kiện đẻ'}</Button>
        </div>
        <Foot>Bê sống mặc định "Lưu bê nháp" để đăng ký sau ở phiếu nhập bê sinh tại trại; "Đăng ký ngay" cần chuồng và mục đích nuôi.</Foot>
      </div>
    </Layout>
  )
}
