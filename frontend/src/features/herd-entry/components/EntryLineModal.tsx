import { useState, type ReactNode } from 'react'
import { Button, Field, Modal, ModalButton, ModalFooter, Note, Radio, Select, Table, Td, Textarea, Th, inputCls } from '../../../shared/ui'
import { VoucherCommandError } from '../../../shared/ui/VoucherCommandError'
import { dmy, kg, money } from '../../../shared/lib/format'
import { businessDate } from '../../../shared/lib/date/farmTime'
import { useEntryLineCorrection } from '../hooks/useEntryLineCorrection'
import { herdEntryError } from '../api/herdEntryError'
import type { EntryCattleDetail, EntryLineCommandResult, HerdEntry } from '../types'
import type { EntryLineForm } from '../domain/entryLineCorrection'
import { entryEventLabel } from '../domain/entryEventLabel'
import EntryHistoryEditModal from './EntryHistoryEditModal'
import { entryHistorySummary, unknownEntryHistory, type EntryHistory } from '../domain/entryHistory'

function ChangeRow({ label, current, children }: { label: string; current?: ReactNode; children: ReactNode }) {
  return <tr><Td>{label}</Td><Td>{current || '—'}</Td><Td>{children}</Td></tr>
}
export default function EntryLineModal({ record, line, onSuccess, onClose, onReload }: {
  record: HerdEntry; line: EntryCattleDetail; onSuccess: (result: EntryLineCommandResult) => Promise<void>; onClose: () => void; onReload: () => Promise<void>
}) {
  const s = useEntryLineCorrection(record, line, onSuccess)
  const [historyDraft, setHistoryDraft] = useState<EntryHistory | null>(null)
  const r = s.record, c = s.line
  const female = (s.form.sex || c.sexCode) === 'FEMALE'
  const originalHistory = c.hist ?? unknownEntryHistory()
  const readOnly = <span className="text-muted">Lấy từ lần đẻ</span>
  const input = (key: keyof EntryLineForm, label: string, type = 'text', extra: { max?: string | number; min?: number; step?: string } = {}) =>
    <input className={inputCls} type={type} aria-label={label} value={s.form[key]} onChange={e => s.update(key, e.target.value)} placeholder="Giữ nguyên" disabled={s.saving} {...extra} />
  const select = (key: keyof EntryLineForm, label: string, options: Array<{ value: string; label: string }>) =>
    <Select aria-label={label} value={s.form[key]} onChange={e => s.update(key, e.target.value)} disabled={s.saving}><option value="">Giữ nguyên</option>{options.map(item => <option key={item.value} value={item.value}>{item.label}</option>)}</Select>
  const basis = [{ value: 'MEASURED', label: 'Đã cân' }, { value: 'ESTIMATED', label: 'Ước tính' }]
  const accuracy = [{ value: 'EXACT', label: 'Chính xác' }, { value: 'ESTIMATED', label: 'Ước tính' }, { value: 'UNKNOWN', label: 'Không rõ' }]
  return <><Modal width={840} title={`Sửa / Hủy bản ghi nhập · ${c.code}`} onClose={() => { if (!s.saving) onClose() }}>
    {s.loading && <Note>Đang kiểm tra…</Note>}
    {Boolean(s.loadError) && <><Note tone="err">{herdEntryError(s.loadError)}</Note><Button onClick={() => { void s.retry() }}>Thử lại</Button></>}
    {s.data && <>
      {s.data.check.eventsAfterEntry.length > 0 && <Note>Không thể hủy vì {c.code} đã có sự kiện: {s.data.check.eventsAfterEntry.map(entryEventLabel).join(', ')}.</Note>}
      {!s.data.check.canVoid && !s.data.check.eventsAfterEntry.length && <Note>Không thể hủy bản ghi ở trạng thái hiện tại.</Note>}
    </>}
    {!s.confirming && <fieldset disabled={s.saving} className="m-0 flex flex-wrap gap-4 border-0 p-0"><legend className="mb-2 text-xs font-medium">Hành động</legend>
      <Radio name="entry-line-action" checked={s.action === 'correct'} onChange={() => s.setAction('correct')}>Sửa bản ghi</Radio>
      {s.canVoid && <Radio name="entry-line-action" checked={s.action === 'void'} onChange={() => s.setAction('void')}>Hủy bản ghi</Radio>}
    </fieldset>}
    {s.confirming ? <Note tone="warn">Hủy bản ghi nhập của {c.code}? Bò sẽ bị bỏ khỏi danh sách đang nuôi và tiền của bò bị trừ khỏi tổng phiếu.</Note> : s.action === 'correct' && <>
      <Note>Chỉ nhập thông tin cần sửa của bò này. Để trống để giữ nguyên giá trị hiện tại.</Note>
      <Table variant="panel" scroll stack={false}><thead><tr><Th>Trường</Th><Th>Hiện tại</Th><Th>Mới</Th></tr></thead><tbody>
        <ChangeRow label="Cân nhập" current={kg(c.weight)}>{input('entryWeightKg', 'Cân nhập mới (kg)', 'number', { min: 1, max: 1500, step: '0.01' })}</ChangeRow>
        <ChangeRow label="Cơ sở cân" current={basis.find(item => item.value === c.weightBasis)?.label}>{select('weightBasis', 'Cơ sở cân mới', basis)}</ChangeRow>
        <ChangeRow label={`Đơn giá (${r.pricingBasis === 'PER_HEAD' || r.pricing === 'con' ? 'đ/con' : 'đ/kg'})`} current={s.purchase ? money(c.unitPrice) : 'Không áp dụng'}>{s.purchase ? input('unitPrice', 'Đơn giá mới', 'number', { min: 0, step: '1' }) : readOnly}</ChangeRow>
        <ChangeRow label="Giống" current={c.breed?.split(' · ')[0]}>{s.purchase ? select('breedId', 'Giống mới', (s.data?.breeds ?? []).map(item => ({ value: String(item.id), label: item.name }))) : readOnly}</ChangeRow>
        <ChangeRow label="Giới tính" current={c.sexCode === 'MALE' ? 'Đực' : c.sexCode === 'FEMALE' ? 'Cái' : '—'}>{s.purchase ? select('sex', 'Giới tính mới', [{ value: 'MALE', label: 'Đực' }, { value: 'FEMALE', label: 'Cái' }]) : readOnly}</ChangeRow>
        <ChangeRow label="Ngày sinh" current={dmy(c.birthDate)}>{s.purchase ? input('birthDate', 'Ngày sinh mới', 'date', { max: r.date }) : readOnly}</ChangeRow>
        <ChangeRow label="Độ chính xác ngày sinh" current={accuracy.find(item => item.value === c.birthDateAccuracy)?.label}>{s.purchase ? select('birthDateAccuracy', 'Độ chính xác ngày sinh mới', accuracy) : readOnly}</ChangeRow>
        {!s.purchase && <><ChangeRow label="Bò mẹ" current={c.damCode}>{readOnly}</ChangeRow><ChangeRow label="Bò bố" current={c.sireCode}>{readOnly}</ChangeRow></>}
        {s.purchase && <ChangeRow label="Khai báo lịch sử" current={entryHistorySummary(originalHistory, c.sexCode === 'FEMALE')}>
          {s.history && <p className="text-xs">{entryHistorySummary(s.history, female)}</p>}
          <Button disabled={s.saving} aria-label="Sửa khai báo lịch sử" onClick={() => {
            setHistoryDraft(structuredClone(s.history ?? originalHistory))
          }}>Sửa</Button>
          {s.form.sex === 'MALE' && <p className="text-xs text-muted">Khai báo sinh sản sẽ bị bỏ vì bò là đực.</p>}
        </ChangeRow>}
      </tbody></Table>
      {s.validationError && <Note tone="err">{s.validationError}</Note>}
    </>}
    <Field label={<span>Lý do <span aria-hidden="true">*</span></span>} id="entry-line-reason" hint="Tối đa 500 ký tự"><Textarea id="entry-line-reason" aria-label="Lý do" value={s.reason} onChange={e => s.setReason(e.target.value)} maxLength={500} required disabled={s.saving} /></Field>
    <VoucherCommandError error={s.error} onReload={onReload} formatError={herdEntryError} />
    <ModalFooter>
      {s.confirming ? <><ModalButton disabled={s.saving} onClick={s.back}>Quay lại</ModalButton><ModalButton variant="danger" disabled={!s.canSave} onClick={() => { void s.submit() }}>Xác nhận hủy</ModalButton></> : <>
        <ModalButton disabled={s.saving} onClick={onClose}>Đóng</ModalButton><ModalButton variant="primary" disabled={!s.canSave} onClick={() => { void s.submit() }}>{s.saving ? 'Đang lưu…' : 'Lưu'}</ModalButton>
      </>}
    </ModalFooter>
  </Modal>
  {historyDraft && <EntryHistoryEditModal initial={historyDraft} female={female} date={r.date || businessDate()}
    vaccines={s.data?.vaccines ?? []} onClose={() => setHistoryDraft(null)} onApply={value => { s.setHistory(value); setHistoryDraft(null) }} />}
  </>
}
