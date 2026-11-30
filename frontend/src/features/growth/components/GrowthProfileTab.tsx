import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useModalParam } from '../../../shared/hooks/useModalParam'
import { Badge, Button, EmptyBlock, ErrorBlock, LoadingBlock, Metric, Note, Panel, Table, Td, Th, type MetricTone } from '../../../shared/ui'
import { userFacingError } from '../../../shared/api/userFacingError'
import { useCanRecordCare } from '../../authorization'
import { addDays, byMeasuredAt, dayFloat, fmtDate, fmtDayMonth, fmtDec, fmtKg, fmtMeasuredAt, fmtSignedDec } from '../domain/growthFormat'
import { BASIS_LABEL, ENTRY_WEIGHING_LABEL, ENTRY_WEIGHING_LOCKED, METHOD_LABEL } from '../domain/growthLabels'
import { adgBasis, adgBasisText, finishingProgress, isNotGaining, projectionMessage, validWeights, weightAtNextWeighing, type FinishingProgress, type WeightChange } from '../domain/growthRules'
import { useGrowthProfile } from '../hooks/useGrowthUseCase'
import type { GrowthProfile, GrowthProjection, GrowthRecord } from '../types'
import GrowthChart, { ChartLegend } from './GrowthChart'
import GrowthCorrectModal from './GrowthCorrectModal'
import GrowthDeleteModal from './GrowthDeleteModal'
import GrowthRecordModal from './GrowthRecordModal'

const HISTORY_ROWS = 5

export default function GrowthProfileTab({ cattleCode }: { cattleCode: string }) {
  const canWrite = useCanRecordCare()
  const [modal, , closeModal] = useModalParam()
  const [params, setParams] = useSearchParams()
  const [notice, setNotice] = useState<string | null>(null)
  const { data, loading, error, refetch } = useGrowthProfile(cattleCode)

  if (loading && !data) return <LoadingBlock />
  if (error || !data) return <ErrorBlock message={userFacingError(error, 'Không tải được dữ liệu tăng trưởng.')} onRetry={refetch} />

  const closeAll = () => {
    const next = new URLSearchParams(params)
    next.delete('m')
    next.delete('r')
    setParams(next)
  }
  /** Mở popup Sửa ('correct') hoặc Xóa ('delete') cho một lần đo; giữ trên URL để mở lại được từ dòng thời gian. */
  const openRecordModal = (kind: 'correct' | 'delete', id: number) => {
    const next = new URLSearchParams(params)
    next.set('m', kind)
    next.set('r', String(id))
    setParams(next)
  }
  const saved = (message: string) => {
    if (params.get('from') === 'timeline') return setParams({ tab: 'timeline' })
    setNotice(message); closeAll(); refetch()
  }
  const recordId = params.get('r')
  const selectedRecord = recordId == null ? undefined : data.records.find((record) => String(record.id) === recordId)
  // With ?r= (e.g. opened from the timeline) only that record opens; never fall back to another one.
  // R-08-10 / MSG-COM-17: bò trên phiếu chết / mất PENDING không ghi mới nhưng vẫn sửa / loại trừ bản ghi cũ.
  const exitPending = data.cattle.status === 'ACTIVE' && data.cattle.exitPending === true
  // D92: "Cân lúc nhập" chỉ sửa / xóa qua phiếu nhập nên không mở popup Sửa / Xóa cho bản ghi đó.
  const correctTarget = modal === 'correct'
    ? (params.get('r') ? data.records.find((r) => String(r.id) === params.get('r')) : data.records.find((r) => r.status === 'VALID' && !isEntryWeighing(r)))
    : undefined
  const deleteTarget = modal === 'delete' ? data.records.find((r) => String(r.id) === params.get('r') && r.status === 'VALID') : undefined
  const lockedTarget = [correctTarget, deleteTarget].find((r) => r && isEntryWeighing(r))

  const { projection } = data
  return (
    <div className="@container">
      {/*
        Lưới Bento (docs/BeefCare-Bento-Grid.md §2, Figma Tab 17). Vùng nội dung từ 1.024 px: dự kiến 6 + tiến độ 3 + thẻ 3,
        biểu đồ 8 + thẻ 4. Từ 880 px (laptop 1.280 px có sidebar): dự kiến 5 + tiến độ 3 trên lưới 8 cột.
        Thứ tự DOM là thứ tự đọc trên điện thoại: trạng thái → việc tiếp theo → biểu đồ → chỉ số phụ → lịch sử.
      */}
      <div className="grid grid-cols-4 gap-4 @min-[640px]:grid-cols-8 @min-[1024px]:grid-cols-12 @min-[1024px]:gap-6">
        {notice && <div className="col-span-full"><Note tone="ok">{notice}</Note></div>}
        {exitPending && (
          <div className="col-span-full">
            <Note tone="warn">
              {`Chờ xác nhận chết / mất: ${data.cattle.code} không ghi được lần cân mới cho đến khi Chủ trại xác nhận hoặc bỏ qua phiếu xuất.`}
              {canWrite && ' Vẫn sửa hoặc xóa được các bản ghi cân đã có.'}
            </Note>
          </div>
        )}
        {projection ? <FinishingBlocks profile={data} projection={projection} /> : <WeighingSummary profile={data} />}
        <Panel
          title="Cân nặng theo thời gian"

          actions={<ChartLegend />}
          className={`col-span-full ${projection ? '@min-[1024px]:col-span-8' : '@min-[880px]:col-span-4 @min-[1024px]:col-span-7'}`}
        >
          <GrowthChart points={data.chart} />
        </Panel>
        {projection && (
          <section aria-label="Thể trạng và số lần đo" className="col-span-full grid min-w-0 grid-cols-2 content-start gap-4 @min-[1024px]:col-span-4 @min-[1024px]:grid-cols-1 @min-[1024px]:gap-6">
            <BcsMetric profile={data} />
            <CountMetric profile={data} />
          </section>
        )}
        {!modal && recordId != null && !selectedRecord && <div className="col-span-full"><Note tone="warn">Không tìm thấy bản ghi tăng trưởng này.</Note></div>}
        {lockedTarget && <div className="col-span-full"><Note tone="warn">{ENTRY_WEIGHING_LOCKED}</Note></div>}
        <History
          profile={data}
          selectedRecord={!modal ? selectedRecord : undefined}
          canWrite={canWrite}
          onCorrect={(id) => openRecordModal('correct', id)}
          onDelete={(id) => openRecordModal('delete', id)}
        />
      </div>
      {canWrite && !exitPending && modal === 'record' && <GrowthRecordModal cattleCode={cattleCode} onClose={closeModal} onSaved={saved} />}
      {canWrite && correctTarget && !lockedTarget && <GrowthCorrectModal key={correctTarget.id} record={correctTarget} onClose={closeAll} onSaved={saved} />}
      {canWrite && deleteTarget && !lockedTarget && <GrowthDeleteModal key={deleteTarget.id} record={deleteTarget} onClose={closeAll} onDeleted={saved} />}
    </div>
  )
}

/** Dòng phụ ô "Cân tới": vì sao có / không có số cân ước tính. */
function nextWeightNote(nextKg: number | undefined, adg60: number | undefined): string {
  if (nextKg !== undefined) return 'Ước tính nếu giữ ADG hiện tại'
  return isNotGaining(adg60) ? 'Cân không tăng nên không ước tính' : 'Chưa đủ dữ liệu ADG để ước tính cân'
}

const adgValue = (adg: number | undefined) => (adg === undefined ? '—' : `${fmtSignedDec(adg, 2)} kg/ngày`)

/** Giải thích ADG theo các lần cân thật trong kỳ (không ghi cứng "60/90 ngày" khi dữ liệu ngắn hơn). */
const adgSub = (profile: GrowthProfile, adg: number | undefined, windowDays: number) =>
  adgBasisText(adg, adgBasis(validWeights(profile.records), windowDays, profile.today), windowDays)

/**
 * Lần cân tới (D72): đỏ khi đã quá ngày, vàng khi còn ≤ 7 ngày, không tô khi còn xa – màu chỉ bật khi có việc;
 * luôn kèm chữ (docs/BeefCare-Bento-Grid.md §3).
 */
function nextWeighing(profile: GrowthProfile): { tone: MetricTone; status?: string } {
  const { nextWeighingDate, today } = profile
  if (!nextWeighingDate) return { tone: 'default' }
  const late = Math.round(dayFloat(today) - dayFloat(nextWeighingDate))
  if (late > 0) return { tone: 'err', status: `Quá hạn ${late} ngày` }
  return late >= -7 ? { tone: 'warn', status: late === 0 ? 'Hôm nay' : `Còn ${-late} ngày` } : { tone: 'default' }
}

const BcsMetric = ({ profile: { latestBcs } }: { profile: GrowthProfile }) => (
  <Metric surface="panel" compact label="BCS gần nhất" value={latestBcs === undefined ? '—' : `${fmtDec(latestBcs)} / 5`} sub={latestBcs === undefined ? 'Chưa có điểm thể trạng' : 'Điểm thể trạng'} />
)

const CountMetric = ({ profile: { count, correctedCount } }: { profile: GrowthProfile }) => (
  <Metric surface="panel" compact label="Số lần đo" value={`${count} lần`} sub={correctedCount ? `${correctedCount} bản ghi đã sửa` : 'Chưa có bản ghi sửa'} />
)

/**
 * Bò không có dự kiến xuất bán (không Vỗ béo hoặc trại chưa đặt cân mục tiêu): một khối nổi bật "Hiện tại" đặt cạnh
 * biểu đồ (D72) – cân gần nhất lớn, rồi tăng cân, thể trạng và lần cân tới; thay cho 5 ô ngang nhau.
 */
function WeighingSummary({ profile }: { profile: GrowthProfile }) {
  const { latest, adg90, latestBcs, nextWeighingDate } = profile
  const next = nextWeighing(profile)
  const nextBadge = next.tone === 'err' ? 'bg-err-bg text-err-fg' : next.tone === 'warn' ? 'bg-warn-bg text-warn-fg' : ''
  return (
    <Panel tone="emphasis" className="col-span-full justify-between gap-4 @min-[880px]:col-span-4 @min-[1024px]:col-span-5">
      <div className="flex flex-col gap-1">
        <h2 className="m-0 text-xs font-normal text-side-text">Cân gần nhất</h2>
        <p className="m-0 text-[40px] font-bold leading-none tabular-nums">{latest ? `${fmtKg(latest.kg)} kg` : '—'}</p>
        <p className="m-0 text-xs text-side-text">{latest ? `${fmtDayMonth(latest.at)} · ${BASIS_LABEL[latest.basis]}` : 'Chưa có lần cân'}</p>
      </div>
      <dl className="m-0 grid grid-cols-2 gap-3 rounded-xl bg-white/8 px-4 py-3">
        <div><dt className="text-[11px] text-side-text">Tăng cân bình quân · 90 ngày</dt><dd className="m-0 mt-0.5 text-sm font-semibold">{adgValue(adg90)}</dd><dd className="m-0 whitespace-pre-line text-[11px] text-side-text">{adgSub(profile, adg90, 90)}</dd></div>
        <div><dt className="text-[11px] text-side-text">Thể trạng (BCS)</dt><dd className="m-0 mt-0.5 text-sm font-semibold">{latestBcs === undefined ? '—' : `${fmtDec(latestBcs)} / 5`}</dd></div>
      </dl>
      <p className="m-0 flex flex-wrap items-center gap-2 text-[13px]">
        Lần cân tới: <strong>{nextWeighingDate ? fmtDate(nextWeighingDate) : 'chưa có lịch'}</strong>
        {next.status && <span className={`rounded-full px-2 py-0.5 text-[11px] font-semibold ${nextBadge}`}>{next.status}</span>}
      </p>
    </Panel>
  )
}

/** Bò Vỗ béo có cân mục tiêu: dự kiến xuất bán (khối nổi bật), tiến độ vỗ béo, tăng cân và lần cân tới. */
function FinishingBlocks({ profile, projection }: { profile: GrowthProfile; projection: GrowthProjection }) {
  const progress = finishingProgress(profile.records, projection.targetKg)
  const { adg60 } = projection
  const next = nextWeighing(profile)
  const nextKg = progress && weightAtNextWeighing(progress.currentKg, progress.currentAt, profile.nextWeighingDate, adg60)
  return (
    <>
      <Projection projection={projection} />
      <Progress progress={progress} />
      <section aria-label="Tăng cân và lần cân tới" className="col-span-full grid min-w-0 grid-cols-2 gap-4 @min-[640px]:col-span-4 @min-[640px]:grid-cols-1 @min-[880px]:col-span-full @min-[880px]:grid-cols-2 @min-[1024px]:col-span-3 @min-[1024px]:grid-cols-1 @min-[1024px]:gap-6">
        <Metric
          surface="panel"
          tone={adg60 === undefined ? 'default' : adg60 > 0 ? 'ok' : 'warn'}
          compact
          label="Tăng cân bình quân (ADG) · 60 ngày"
          value={adgValue(adg60)}
          // D91: dòng phụ chỉ ghi hai lần cân dùng để tính; bỏ quy đổi kg/tháng cho gọn.
          sub={<span className="whitespace-pre-line">{adgSub(profile, adg60, 60)}</span>}
        />
        <Metric
          surface="panel"
          tone={next.tone}
          compact
          label={profile.nextWeighingDate ? `Cân tới · ${fmtDate(profile.nextWeighingDate)}` : 'Lần cân tới'}
          value={nextKg === undefined ? (profile.nextWeighingDate ? '—' : 'Chưa có lịch') : `≈ ${fmtKg(Math.round(nextKg))} kg`}
          // Số "≈ kg" luôn đi kèm chữ "ước tính" (docs/BeefCare-Bento-Grid.md §4), kể cả khi lần cân đã quá hạn.
          sub={[next.status, nextWeightNote(nextKg, adg60)].filter(Boolean).join(' · ')}
        />
      </section>
    </>
  )
}

function Projection({ projection }: { projection: GrowthProjection }) {
  const { state, targetKg, missingKg, adg60, days, projectedDate } = projection
  const projected = state === 'PROJECTED'
  const baseDate = projectedDate && days !== undefined ? addDays(projectedDate, -days) : undefined
  return (
    <Panel
      tone="emphasis"
      title="Dự kiến xuất bán"
      actions={projected && <Badge tone="ok">Ước tính</Badge>}
      className="col-span-full @min-[880px]:col-span-5 @min-[1024px]:col-span-6"
    >
      {projected ? (
        <div>
          <p className="m-0 text-sm text-side-text">{`Đủ ${fmtKg(targetKg)} kg vào khoảng`}</p>
          <p className="m-0 mt-1 text-4xl font-bold tabular-nums @min-[1024px]:text-5xl">{projectedDate ? fmtDate(projectedDate) : 'Chưa có ngày dự kiến'}</p>
          {days !== undefined && (
            <p className="mb-0 mt-3 inline-flex rounded-full bg-white px-3 py-1 text-sm font-semibold text-brand-dark">
              {baseDate ? `${days} ngày sau lần cân ${fmtDayMonth(baseDate)}` : `${days} ngày sau lần cân gần nhất`}
            </p>
          )}
        </div>
      ) : (
        <p className="m-0 text-base font-semibold">
          {projectionMessage(projection)}
        </p>
      )}
      <dl className="m-0 mt-auto grid grid-cols-2 gap-3 border-t border-white/25 pt-3 @min-[640px]:grid-cols-3">
        <div><dt className="text-xs text-side-text">Mục tiêu</dt><dd className="m-0 mt-1 font-semibold">{`≥ ${fmtKg(targetKg)} kg`}</dd></div>
        <div><dt className="text-xs text-side-text">Còn thiếu</dt><dd className="m-0 mt-1 font-semibold">{`${fmtKg(missingKg)} kg`}</dd></div>
        {/* D91: chỉ một con số trên một dòng; căn cứ (hai lần cân, số ngày) đã ghi ở ô ADG bên cạnh. */}
        <div><dt className="text-xs text-side-text">Tính theo ADG</dt><dd className="m-0 mt-1 whitespace-nowrap font-semibold tabular-nums">{adg60 === undefined ? '—' : `${fmtSignedDec(adg60, 2)} kg/ngày`}</dd></div>
      </dl>
    </Panel>
  )
}

/** Vòng tiến độ vỗ béo (cân hiện tại so với cân mục tiêu); số % và câu giải thích là chữ, vòng chỉ để nhìn nhanh. */
function Progress({ progress }: { progress?: FinishingProgress }) {
  const radius = 44
  const circumference = 2 * Math.PI * radius
  return (
    <Panel title="Tiến độ vỗ béo" className="col-span-full @min-[640px]:col-span-4 @min-[880px]:col-span-3">
      {progress ? (
        <div className="flex flex-col items-center gap-2 text-center">
          <div className="relative grid size-28 place-items-center">
            <svg viewBox="0 0 100 100" aria-hidden="true" className="absolute inset-0 size-full -rotate-90">
              <circle cx="50" cy="50" r={radius} fill="none" stroke="#e5f3e9" strokeWidth="8" />
              <circle cx="50" cy="50" r={radius} fill="none" stroke="#08734e" strokeWidth="8" strokeLinecap="round" strokeDasharray={`${(progress.percent / 100) * circumference} ${circumference}`} />
            </svg>
            <p className="relative m-0 leading-tight"><span className="block text-2xl font-bold tabular-nums">{`${progress.percent}%`}</span><span className="text-[11px] text-muted">cân mục tiêu</span></p>
          </div>
          <p className="m-0 text-lg font-bold tabular-nums">{`${fmtKg(progress.currentKg)} / ${fmtKg(progress.targetKg)} kg`}</p>
          <p className="m-0 text-xs text-muted">{`Cân ${fmtDayMonth(progress.currentAt)} · ${BASIS_LABEL[progress.currentBasis]}`}</p>
          {/* Sụt cân dùng màu cảnh báo, không tô xanh như đang tiến triển tốt (D91). */}
          <p className={`m-0 rounded-full px-3 py-1 text-xs font-semibold ${progress.gainedKg >= 0 ? 'bg-ok-bg text-ok-fg' : 'bg-warn-bg text-warn-fg'}`}>
            {progress.gainedKg >= 0
              ? `Đã tăng ${fmtKg(progress.gainedKg)} kg từ ${fmtDayMonth(progress.since)}`
              : `Giảm ${fmtKg(-progress.gainedKg)} kg so với ${fmtDayMonth(progress.since)}`}
          </p>
        </div>
      ) : <p className="m-0 text-sm text-muted">Chưa có lần cân hợp lệ để tính tiến độ.</p>}
    </Panel>
  )
}

interface RowActions { canWrite: boolean; onCorrect: (id: number) => void; onDelete: (id: number) => void }

function History({ profile, selectedRecord, canWrite, onCorrect, onDelete }: RowActions & { profile: GrowthProfile; selectedRecord?: GrowthRecord }) {
  const [dir, setDir] = useState<'desc' | 'asc'>('desc')
  const [all, setAll] = useState(false)
  // Lần đo đã xóa (EXCLUDED) không hiện trong lịch sử đo; chỉ còn xem được khi mở đúng bản ghi đó từ dòng thời gian.
  const visible = profile.records.filter((r) => r.status === 'VALID')
  const rows = selectedRecord ? [selectedRecord] : [...visible].sort((a, b) => (dir === 'desc' ? byMeasuredAt(b, a) : byMeasuredAt(a, b)))
  const shown = all ? rows : rows.slice(0, HISTORY_ROWS)
  return (
    <Panel
      title={selectedRecord ? 'Bản ghi tăng trưởng đã chọn' : `Lịch sử đo (${visible.length})`}
      className="col-span-full"
    >
      {rows.length === 0 ? (
        <EmptyBlock title="Chưa có lần đo nào"  />
      ) : (
        <Table>
          <thead>
            <tr>
              <Th aria-sort={dir === 'desc' ? 'descending' : 'ascending'}><button type="button" className="cursor-pointer rounded font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand" onClick={() => setDir(dir === 'desc' ? 'asc' : 'desc')}>Thời điểm đo {dir === 'desc' ? '↓' : '↑'}</button></Th>
              <Th>Cân nặng</Th><Th>Phương pháp · cơ sở</Th><Th>BCS</Th><Th>Thay đổi</Th><Th>Người đo</Th>{canWrite && <Th>Thao tác</Th>}
            </tr>
          </thead>
          <tbody>
            {shown.map((r) => <HistoryRow key={r.id} r={r} change={profile.rowChange[r.id]} canWrite={canWrite} onCorrect={onCorrect} onDelete={onDelete} />)}
          </tbody>
        </Table>
      )}
      {rows.length > HISTORY_ROWS && (
        <div><Button variant="link" onClick={() => setAll(!all)}>{all ? 'Thu gọn' : `Xem tất cả ${rows.length} bản ghi →`}</Button></div>
      )}
    </Panel>
  )
}

function HistoryRow({ r, change, canWrite, onCorrect, onDelete }: RowActions & { r: GrowthRecord; change?: WeightChange }) {
  const excluded = r.status !== 'VALID'
  const entry = isEntryWeighing(r)
  const basis = r.basis ? BASIS_LABEL[r.basis] : ''
  // D92: "Cân lúc nhập" ghi nguồn thay cho phương pháp – số cân lấy từ phiếu nhập.
  const method = entry ? `${ENTRY_WEIGHING_LABEL} · ${basis}` : r.method ? `${METHOD_LABEL[r.method]} · ${basis}` : '—'
  return (
    <tr className={excluded ? 'text-faint' : undefined}>
      <Td className="font-medium">
        {/* D94: lần đo chỉ có ngày (kể cả "Cân lúc nhập") không hiện giờ 00:00; bản ghi cũ có giờ vẫn hiện giờ. */}
        <span className="whitespace-nowrap">{fmtMeasuredAt(r.measuredAt)}</span>
        {r.status === 'EXCLUDED' ? <Badge tone="outline" className="ml-2">Đã xóa</Badge> : r.corrected && <Badge tone="info" className="ml-2">Đã sửa</Badge>}
      </Td>
      <Td>{r.weightKg === undefined ? '—' : `${fmtKg(r.weightKg)} kg`}</Td>
      <Td>
        {method}
        {r.method === 'TAPE' && r.heartGirthCm !== undefined && r.bodyLengthCm !== undefined && <span className="block text-[11px] text-muted">{`VN ${r.heartGirthCm} × DTC ${r.bodyLengthCm} cm`}</span>}
      </Td>
      <Td>{r.bcs === undefined ? '—' : fmtDec(r.bcs)}</Td>
      <Td><ChangeCell record={r} change={excluded ? undefined : change} /></Td>
      <Td>{r.measuredByName}</Td>
      {canWrite && (
        <Td>
          {excluded ? '—' : entry ? <span className="text-xs text-muted">Sửa qua phiếu nhập</span> : (
            <span className="inline-flex gap-3">
              <Button variant="link" onClick={() => onCorrect(r.id)}>Sửa</Button>
              <Button variant="link" className="text-err-fg" onClick={() => onDelete(r.id)}>Xóa</Button>
            </span>
          )}
        </Td>
      )}
    </tr>
  )
}

/**
 * Cột "Thay đổi" của lịch sử đo (D91): chênh lệch kg so với lần cân hợp lệ trước, kèm mốc so sánh (giờ nếu cùng ngày,
 * ngày nếu khác ngày). Lần cân đầu tiên ghi "Lần cân đầu"; lần chỉ chấm BCS hoặc đã xóa để "—".
 */
function ChangeCell({ record, change }: { record: GrowthRecord; change?: WeightChange }) {
  if (record.status !== 'VALID' || record.weightKg === undefined) return <>—</>
  if (!change) return <span className="text-muted">Lần cân đầu</span>
  const { deltaKg, previousAt } = change
  const amount = deltaKg === 0 ? '0 kg' : `${deltaKg > 0 ? '+' : '−'}${fmtKg(Math.abs(deltaKg))} kg`
  const sameDay = previousAt.slice(0, 10) === record.measuredAt.slice(0, 10)
  // D94: lần trước cùng ngày có giờ thì so theo giờ; lần đo chỉ có ngày (00:00) thì ghi "lần trước cùng ngày".
  const previousTime = previousAt.slice(11, 16)
  const against = !sameDay ? fmtDayMonth(previousAt) : previousTime && previousTime !== '00:00' ? previousTime : 'lần trước cùng ngày'
  return (
    <>
      <span className={`whitespace-nowrap font-medium tabular-nums ${deltaKg < 0 ? 'text-err-fg' : ''}`}>{amount}</span>
      <span className="block whitespace-nowrap text-[11px] text-muted">{`so với ${against}`}</span>
    </>
  )
}

/** D92: bản ghi "Cân lúc nhập" do phiếu nhập sinh ra. */
const isEntryWeighing = (record: GrowthRecord) => record.source === 'HERD_ENTRY'
