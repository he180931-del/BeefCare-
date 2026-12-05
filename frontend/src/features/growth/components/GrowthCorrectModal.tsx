import { useState } from 'react'
import { Field, inputCls, Modal, ModalButton, ModalFooter, NoticeDialog, Select, Table, Td, Textarea, Th } from '../../../shared/ui'
import { userFacingError } from '../../../shared/api/userFacingError'
import { fmtDec, fmtKg, fmtMeasuredAt, startOfDay } from '../domain/growthFormat'
import { BCS_SCALE, GrowthValidationError, type GrowthFieldErrors } from '../domain/growthRules'
import type { GrowthRecord } from '../types'
import { useGrowthCommands } from '../hooks/useGrowthUseCase'
import { FieldError, UnitInput, parseNum } from './growthParts'

/** Ghi chú của lần sửa gần nhất (D43): điền sẵn khi mở lại popup để người dùng không phải gõ lại. */
export function latestCorrectionNote(record: GrowthRecord): string {
  const last = [...record.revisions].reverse().find((r) => r.action === 'CORRECT' && r.reason)
  return last?.reason ?? ''
}

/** Popup Sửa bản ghi cân: chỉ để sửa giá trị; ghi chú không bắt buộc (D43). Xóa dùng GrowthDeleteModal. */
export default function GrowthCorrectModal({ record, onClose, onSaved }: { record: GrowthRecord; onClose: () => void; onSaved: (message: string) => void }) {
  const { correct } = useGrowthCommands()
  const [weight, setWeight] = useState(record.weightKg === undefined ? '' : String(record.weightKg))
  const [bcs, setBcs] = useState(record.bcs === undefined ? '' : String(record.bcs))
  const [measuredOn, setMeasuredOn] = useState(record.measuredAt.slice(0, 10))
  const [note, setNote] = useState(() => latestCorrectionNote(record))
  const [errors, setErrors] = useState<GrowthFieldErrors>({})
  const [saving, setSaving] = useState(false)

  const submit = async () => {
    setSaving(true)
    setErrors({})
    try {
      await correct(record.cattleCode, record.id, {
        action: 'CORRECT',
        reason: note,
        expectedVersion: record.version,
        // D94: không sửa phương pháp; đổi số cân thì backend ghi là cân điện tử, giữ nguyên khi chỉ sửa BCS / thời điểm.
        // D94: chỉ sửa ngày đo; giữ nguyên thời điểm cũ khi ngày không đổi, đổi ngày thì lấy đầu ngày.
        values: { measuredAt: measuredOn === record.measuredAt.slice(0, 10) ? record.measuredAt : startOfDay(measuredOn), weightKg: parseNum(weight), bcs: parseNum(bcs) },
      })
      onSaved('Đã sửa bản ghi cân. Giá trị trước khi sửa vẫn được lưu trong lịch sử.')
    } catch (error) {
      if (error instanceof GrowthValidationError) setErrors(error.fields)
      else setErrors({ form: userFacingError(error, 'Không lưu được dữ liệu. Vui lòng thử lại.') })
    } finally {
      setSaving(false)
    }
  }

  return (
    <Modal title="Sửa bản ghi cân" sub={`${record.cattleCode} · bản ghi ${fmtMeasuredAt(record.measuredAt)}`} width={700} onClose={onClose}>
      <Table variant="panel" stack={false}>
        <thead><tr><Th>Trường thông tin</Th><Th>Giá trị hiện tại</Th><Th>Giá trị mới</Th></tr></thead>
        <tbody>
          <tr>
            <Td className="font-medium">Cân nặng</Td><Td>{record.weightKg === undefined ? '—' : `${fmtKg(record.weightKg)} kg`}</Td>
            <Td><UnitInput aria-label="Cân nặng mới" unit="kg" min={1} max={1500} step={0.1} value={weight} onChange={(e) => setWeight(e.target.value)} /><FieldError>{errors.weightKg}</FieldError></Td>
          </tr>
          <tr>
            <Td className="font-medium">BCS</Td><Td>{record.bcs === undefined ? '—' : fmtDec(record.bcs)}</Td>
            <Td>
              <Select aria-label="BCS mới" value={bcs} onChange={(e) => setBcs(e.target.value)}>
                <option value="">—</option>
                {BCS_SCALE.map((v) => <option key={v} value={v}>{fmtDec(v)}</option>)}
              </Select>
              <FieldError>{errors.bcs}</FieldError>
            </Td>
          </tr>
          <tr>
            <Td className="font-medium">Ngày đo</Td><Td>{fmtMeasuredAt(record.measuredAt)}</Td>
            <Td><input aria-label="Ngày đo mới" type="date" value={measuredOn} onChange={(e) => setMeasuredOn(e.target.value)} className={inputCls} /><FieldError>{errors.measuredAt}</FieldError></Td>
          </tr>
        </tbody>
      </Table>
      <Field label="Ghi chú" id="gc-note">
        <Textarea id="gc-note" rows={2} maxLength={500} value={note} onChange={(e) => setNote(e.target.value)} />
        <FieldError>{errors.reason}</FieldError>
      </Field>
      {errors.form && <NoticeDialog message={errors.form} onClose={() => setErrors(({ form: _form, ...rest }) => rest)} />}
      <ModalFooter>
        <ModalButton onClick={onClose}>Hủy</ModalButton>
        <ModalButton variant="primary" disabled={saving} onClick={() => void submit()}>Lưu chỉnh sửa</ModalButton>
      </ModalFooter>
    </Modal>
  )
}
