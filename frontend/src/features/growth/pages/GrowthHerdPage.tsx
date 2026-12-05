import { useState, type ReactNode } from 'react'
import { useNavigate } from 'react-router-dom'
import {
  activateTableRow, activateTableRowByKey, Badge, ErrorBlock, Icon, interactiveRowClass, LoadingBlock, PageHeader, Pagination, Panel,
  SearchInput, Select, Table, Tabs, Td, Th,
} from '../../../shared/ui'
import { cx } from '../../../shared/ui/cx'
import Layout from '../../../app/layouts/FarmPlatformLayout'
import { useSession } from '../../../app/session/sessionContext'
import { userFacingError } from '../../../shared/api/userFacingError'
import { useIsMobileViewport } from '../../../shared/hooks/useIsMobileViewport'
import { useCanRecordCare } from '../../authorization'
import { useDemoState } from '../../../demo/demoModules'
import { dayFloat, fmtDate, fmtDec, fmtKg, fmtSignedDec } from '../domain/growthFormat'
import { FLAG_LABEL, NORMAL_LABEL, NOT_WEIGHED_LABEL } from '../domain/growthLabels'
import { useGrowthHerd } from '../hooks/useGrowthUseCase'
import type { GrowthFilters, GrowthHerdFlag, GrowthHerdRow, GrowthWindow } from '../types'

const TITLE = 'Tăng trưởng & BCS'

/** Tab lọc theo tình trạng (D74), theo thứ tự việc gấp; giá trị trùng cờ của API. */
const TABS: { value: GrowthHerdFlag | ''; label: string }[] = [
  { value: '', label: 'Tất cả' }, { value: 'WEIGHING_OVERDUE', label: 'Quá hạn cân' }, { value: 'LOW_BCS', label: 'BCS thấp' }, { value: 'LOW_ADG', label: 'ADG thấp' },
]
/**
 * Đủ các cờ của con bò (một con có thể vừa quá hạn cân vừa BCS thấp). Không có cờ: "Bình thường", trừ bò chưa có lần
 * cân nào (chưa đến hạn) thì ghi "Chưa cân" – không gắn nhãn tốt khi không có số liệu (D93).
 */
function FlagBadges({ r }: { r: GrowthHerdRow }) {
  if (r.flags.length) {
    return <span className="flex flex-wrap gap-1">{r.flags.map((f) => <Badge key={f} tone={f === 'LOW_BCS' ? 'err' : 'warn'}>{FLAG_LABEL[f]}</Badge>)}</span>
  }
  return r.weighedAt ? <Badge tone="ok" icon="circle-check">{NORMAL_LABEL}</Badge> : <Badge>{NOT_WEIGHED_LABEL}</Badge>
}

/** D93: vì sao chưa có ADG trong kỳ, theo số lần cân hợp lệ trong kỳ. */
const adgGapReason = (windowWeighings: number) =>
  windowWeighings === 0 ? 'Chưa cân trong kỳ' : windowWeighings === 1 ? '1 lần cân trong kỳ' : 'Cách nhau dưới 14 ngày'

/** D93: số ngày từ lần cân gần nhất tới hôm nay. */
const sinceText = (weighedAt: string, today: string) => {
  const days = Math.round(dayFloat(today) - dayFloat(weighedAt.slice(0, 10)))
  return days <= 0 ? 'Hôm nay' : `${days} ngày trước`
}

/** Vạch đầu dòng: đỏ khi BCS thấp, vàng khi có cờ khác, không tô khi bình thường. */
const edgeOf = (flags: GrowthHerdFlag[]) => flags.includes('LOW_BCS') ? 'border-l-[#cc6b5c]' : flags.length ? 'border-l-[#d6a34d]' : 'border-l-transparent'

/**
 * Màn theo dõi tăng trưởng cấp đàn (SCR-23, D72) theo Bento như Sức khỏe / Sinh sản: hàng 3 khối (cần cân lại – nổi bật,
 * cần chú ý – chỉ tô màu khi có bò BCS / ADG thấp, đang nuôi), rồi một khối gồm bộ lọc và bảng. Chỉ xem; ghi cân ở hồ sơ bò.
 */
export default function GrowthHerdPage() {
  const navigate = useNavigate()
  const session = useSession()
  const isMobile = useIsMobileViewport()
  const isMobileTechnician = session?.role === 'TECHNICIAN' && isMobile
  const canWrite = useCanRecordCare()
  const demo = useDemoState()
  const [q, setQ] = useState('')
  const [penCode, setPen] = useState('')
  const [herdGroup, setGroup] = useState('')
  const [lifeStage, setStage] = useState('')
  const [windowDays, setWindow] = useState<GrowthWindow>(90)
  const [dir, setDir] = useState<'asc' | 'desc'>('desc')
  const [flag, setFlag] = useState<GrowthHerdFlag | ''>('')
  const [page, setPage] = useState(1)
  const filters: GrowthFilters = { q, penCode, herdGroup, lifeStage, windowDays, dir, flag: flag || undefined, page }
  const { options, herd } = useGrowthHerd(filters, demo)
  const { data, loading, error, refetch } = herd
  const change = <T,>(set: (v: T) => void) => (v: T) => { set(v); setPage(1) }

  if (loading && !data) return <Layout title={TITLE}><LoadingBlock /></Layout>
  if (error || !data) return <Layout title={TITLE}><ErrorBlock message={userFacingError(error, 'Không tải được dữ liệu tăng trưởng.')} onRetry={refetch} /></Layout>

  const { tiles, rows, total, size, scopeCount, weighingIntervalDays: cycle } = data
  const first = total === 0 ? 0 : (data.page - 1) * size + 1
  const weighedShare = scopeCount ? Math.round((tiles.weighedRecently / scopeCount) * 100) : 0
  const attention = tiles.lowBcs + tiles.lowAdg > 0
  const counts: Record<GrowthHerdFlag, number> = { WEIGHING_OVERDUE: tiles.overdue, LOW_BCS: tiles.lowBcs, LOW_ADG: tiles.lowAdg }
  const view = (value: GrowthHerdFlag) => change(setFlag)(value)
  return (
    <Layout title={TITLE}>
      <div className="flex flex-col gap-5 leading-[normal]">
        {!isMobileTechnician && <PageHeader title={TITLE} sub={canWrite ? 'Theo dõi cân nặng và thể trạng của đàn · nhấn một dòng để ghi cân trong hồ sơ bò' : 'Theo dõi cân nặng và thể trạng của đàn · nhấn một dòng để xem trong hồ sơ bò'} />}
        <section aria-label="Chỉ số tăng trưởng" className="@container">
          {/* Bento một hàng 5 + 4 + 3 từ 1.024 px (như Sức khỏe); một cột trên điện thoại theo thứ tự đọc. */}
          <div className="grid gap-4 @min-[640px]:grid-cols-2 @min-[1024px]:grid-cols-12">
            <Panel tone="emphasis" className="justify-between gap-3 @min-[640px]:col-span-2 @min-[1024px]:col-span-5">
              <div className="flex flex-col gap-1">
                <p className="m-0 text-xs text-side-text">Cần cân lại</p>
                <p className="m-0 flex items-baseline gap-3"><span className="text-[40px] font-bold leading-none">{tiles.overdue}</span>
                  <span className="flex-1 text-xs text-side-text">{`bò quá hạn cân (chu kỳ ${cycle} ngày)`}</span>
                  {tiles.overdue > 0 && <button type="button" aria-label="Xem bò quá hạn cân" onClick={() => view('WEIGHING_OVERDUE')} className="cursor-pointer text-xs font-semibold text-white underline-offset-2 hover:underline">Xem</button>}</p>
              </div>
              {/* D93: tiến độ cân của cả phạm vi (số con, không phải số lượt cân). */}
              <p className="m-0 rounded-xl bg-white/8 px-4 py-3 text-[13px] text-white">
                Đã cân <strong>{`${tiles.weighedRecently}/${scopeCount}`}</strong>{` con (${weighedShare}%) trong ${cycle} ngày`}
              </p>
            </Panel>
            <Panel tone={attention ? 'err' : 'ok'} className="gap-3 @min-[1024px]:col-span-4">
              <p className="m-0 flex items-center gap-2 text-sm font-semibold text-ink">
                <Icon name={attention ? 'alert-triangle' : 'circle-check'} size={18} className={attention ? 'text-err-fg' : 'text-ok-fg'} />
                {attention ? 'Cần chú ý' : 'Thể trạng ổn'}
              </p>
              <ul className="m-0 flex list-none flex-col gap-2 p-0 text-[13px]">
                <AttentionLine value={tiles.lowBcs} text="bò BCS dưới 2,5" tone="err" label="Xem bò BCS thấp" onView={() => view('LOW_BCS')} />
                <AttentionLine value={tiles.lowAdg} text="bò ADG dưới TB chuồng" tone="warn" label="Xem bò ADG thấp" onView={() => view('LOW_ADG')} />
              </ul>
            </Panel>
            {/* D93: hiệu suất trung bình của phạm vi đang lọc thay cho chỉ một số đầu con. */}
            <Panel className="justify-between gap-1 @min-[1024px]:col-span-3">
              <p className="m-0 text-xs text-label">{`ADG TB đàn · ${windowDays} ngày`}</p>
              <p className="m-0 whitespace-nowrap text-[32px] font-bold leading-none text-ink">
                {data.averageAdg === undefined ? '—' : <>{fmtSignedDec(data.averageAdg, 2)}<span className="ml-1 text-sm font-semibold">kg/ngày</span></>}
              </p>
              <p className="m-0 text-[11px] text-label">{`${scopeCount} bò · BCS TB ${data.averageBcs === undefined ? '—' : fmtDec(data.averageBcs)}`}</p>
            </Panel>
          </div>
        </section>

        <Panel className="gap-0 overflow-hidden p-0!">
          <div className="flex flex-col gap-3 border-b border-rule px-4 pt-3 @min-[1024px]:px-6">
            <Tabs value={flag} onChange={(value) => change(setFlag)(value as GrowthHerdFlag | '')} tabs={TABS.map((t) => ({ value: t.value, label: t.value ? `${t.label} (${counts[t.value]})` : t.label }))} />
            <div className="flex flex-wrap items-center gap-2.5 pb-4">
            <SearchInput className="w-full sm:w-[240px]" aria-label="Tìm mã hiển thị, số tai" placeholder="Tìm mã hiển thị, số tai" value={q} onChange={(e) => change(setQ)(e.target.value)} />
            <Select className="w-full sm:w-[180px]" aria-label="Chuồng" value={penCode} onChange={(e) => change(setPen)(e.target.value)}>
              <option value="">Chuồng: Tất cả</option>
              {options.data?.pens.map((p) => <option key={p.code} value={p.code}>{p.label}</option>)}
            </Select>
            <Select className="w-full sm:w-[180px]" aria-label="Nhóm đàn" value={herdGroup} onChange={(e) => change(setGroup)(e.target.value)}>
              <option value="">Nhóm đàn: Tất cả</option>
              {options.data?.herdGroups.map((g) => <option key={g.value} value={g.value}>{g.label}</option>)}
            </Select>
            <Select className="w-full sm:w-[180px]" aria-label="Giai đoạn" value={lifeStage} onChange={(e) => change(setStage)(e.target.value)}>
              <option value="">Giai đoạn: Tất cả</option>
              {options.data?.lifeStages.map((s) => <option key={s.value} value={s.value}>{s.label}</option>)}
            </Select>
            <Select className="w-full sm:w-[170px]" aria-label="Kỳ ADG" value={String(windowDays)} onChange={(e) => change(setWindow)(Number(e.target.value) as GrowthWindow)}>
              {[30, 90, 180].map((d) => <option key={d} value={d}>Kỳ ADG: {d} ngày</option>)}
            </Select>
            </div>
          </div>
          {rows.length === 0 ? (
            // Trống nằm ngay trong khối danh sách, không lồng khung viền thứ hai.
            <div className="flex flex-col items-center gap-1 px-4 py-10 text-center">
              <p className="m-0 text-sm font-semibold text-ink">Không có bò phù hợp</p>
              <p className="m-0 text-xs text-muted">Thử đổi bộ lọc hoặc từ khóa tìm kiếm.</p>
            </div>
          ) : (
            <>
              <Table wide bordered={false}>
                <thead>
                  <tr>
                    <Th>Bò</Th><Th>Cân gần nhất</Th>
                    <Th><button type="button" className="font-semibold" onClick={() => change(setDir)(dir === 'desc' ? 'asc' : 'desc')}>Ngày cân {dir === 'desc' ? '↓' : '↑'}</button></Th>
                    <Th>ADG {windowDays} ngày</Th><Th>BCS</Th><Th>Tình trạng</Th><Th />
                  </tr>
                </thead>
                <tbody>
                  {rows.map((r) => <Row key={r.code} r={r} today={data.today} onOpen={() => navigate(`/cattle/${r.code}?tab=growth`)} />)}
                </tbody>
              </Table>
              <div className="border-t border-rule px-4 py-3">
                <Pagination page={data.page} pageCount={Math.max(1, Math.ceil(total / size))} onChange={setPage} summary={`Hiển thị ${first}–${first + rows.length - 1} / ${total} con`} />
              </div>
            </>
          )}
        </Panel>
      </div>
    </Layout>
  )
}

/** Dòng trong khối cần chú ý; số 0 tô xám; "Xem" mở tab tương ứng (D74). */
function AttentionLine({ value, text, tone, label, onView }: { value: number; text: string; tone: 'err' | 'warn'; label: string; onView: () => void }): ReactNode {
  return (
    <li className="flex items-center gap-2 border-t border-black/5 pt-2 first:border-t-0 first:pt-0">
      <strong className={cx('min-w-7 text-xl', value === 0 ? 'text-muted' : tone === 'err' ? 'text-err-fg' : 'text-warn-fg')}>{value}</strong>
      <span className={cx('flex-1', value === 0 ? 'text-muted' : 'text-ink')}>{text}</span>
      {value > 0 && <button type="button" aria-label={label} onClick={onView} className="cursor-pointer text-xs font-semibold text-brand hover:underline">Xem</button>}
    </li>
  )
}

/**
 * Một khối cho nội dung nhiều phần của ô: trên điện thoại bảng thành thẻ (mỗi ô là hàng flex nhãn – giá trị), gói lại
 * để các phần không bị tách ra hai đầu dòng; căn phải như các giá trị một phần.
 */
const Cell = ({ children }: { children: ReactNode }) => <div className="min-w-0 @max-[720px]:text-right">{children}</div>

function Row({ r, today, onOpen }: { r: GrowthHerdRow; today: string; onOpen: () => void }) {
  const overdue = r.flags.includes('WEIGHING_OVERDUE')
  const change = r.changeKg
  return (
    // Cả dòng mở tab Tăng trưởng & BCS của bò: nhận focus bằng Tab, Enter/Space như nhấn chuột (Bento §3).
    <tr tabIndex={0} aria-label={`Mở hồ sơ ${r.code}`} className={interactiveRowClass}
      onClick={(event) => activateTableRow(event, onOpen)} onKeyDown={(event) => activateTableRowByKey(event, onOpen)}>
      <Td className={cx('border-l-4', edgeOf(r.flags))}>
        <Cell>
          <span className="font-medium">{r.name ? `${r.code} · ${r.name}` : r.code}</span>
          <span className="block text-[11px] text-muted">
            {[r.breed, r.sex, r.ageMonths === undefined ? undefined : `${r.ageMonths} tháng`, r.penName].filter(Boolean).join(' · ')}
          </span>
        </Cell>
      </Td>
      {/* D93: cân kèm thay đổi so với lần trước; chỉ ghi cơ sở khi là ước tính (thực tế là mặc định). */}
      <Td className="whitespace-nowrap">
        {r.latestWeightKg === undefined ? '—' : (
          <Cell>
            <span className="font-semibold">{`${fmtKg(r.latestWeightKg)} kg`}</span>
            {change !== undefined && (
              <span className={cx('ml-1.5 text-xs font-medium', change > 0 ? 'text-ok-fg' : change < 0 ? 'text-err-fg' : 'text-muted')}>
                {change === 0 ? '±0 kg' : `${change > 0 ? '+' : '−'}${fmtKg(Math.abs(change))} kg`}
              </span>
            )}
            {r.latestBasis === 'ESTIMATED' && <span className="ml-1.5 text-xs text-muted">ước tính</span>}
          </Cell>
        )}
      </Td>
      <Td className="whitespace-nowrap">
        {r.weighedAt ? (
          <Cell>
            {fmtDate(r.weighedAt)}
            <span className={cx('block text-[11px]', overdue ? 'font-medium text-warn-fg' : 'text-muted')}>{sinceText(r.weighedAt, today)}</span>
          </Cell>
        ) : '—'}
      </Td>
      <Td className="whitespace-nowrap">
        {r.adg !== undefined ? `${fmtSignedDec(r.adg, 2)} kg/ngày` : (
          <Cell>—<span className="block text-[11px] text-muted">{adgGapReason(r.windowWeighings)}</span></Cell>
        )}
      </Td>
      <Td>{r.bcs === undefined ? '—' : fmtDec(r.bcs)}</Td>
      <Td><FlagBadges r={r} /></Td>
      <Td><Icon name="chevron-right" size={14} /></Td>
    </tr>
  )
}
