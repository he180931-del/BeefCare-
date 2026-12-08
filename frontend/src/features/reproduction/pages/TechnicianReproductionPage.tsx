import { useMemo, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import TechnicianLayout from '../../../app/layouts/TechnicianLayout'
import { Badge, EmptyBlock, ErrorBlock, Foot, Icon, LoadingBlock, Segmented } from '../../../shared/ui'
import { reproductionError } from '../api/reproductionError'
import { useSession } from '../../../app/session/sessionContext'
import { filterWorklist, tabCounts, technicianRowInfo, type WorklistTab } from '../domain/reproductionRules'
import { useReproductionUseCases } from '../hooks/useReproductionUseCases'

const TABS: Array<{ value: WorklistTab; label: string }> = [
  { value: 'IN_ESTRUS', label: 'Động dục' },
  { value: 'BRED', label: 'Đã phối – chờ khám thai' },
  { value: 'PREGNANT', label: 'Mang thai' },
]

export default function TechnicianReproductionPage() {
  const navigate = useNavigate()
  const [tab, setTab] = useState<WorklistTab>('IN_ESTRUS')
  const [query, setQuery] = useState('')
  const session = useSession()
  const { rows: data, worklistLoading: loading, worklistError: error, refetchWorklist: refetch, now } = useReproductionUseCases({ scope: 'worklist' })
  const rows = useMemo(() => data ?? [], [data])
  const counts = useMemo(() => tabCounts(rows, now()), [rows, now])
  const shown = useMemo(() => filterWorklist(rows, { status: tab, query }, now()), [rows, tab, query, now])

  return (
    <TechnicianLayout title="Sinh sản" sub={session?.farmName ?? undefined}>
      <div className="flex flex-col gap-3">
        <input aria-label="Tìm bò" className="h-11 w-full rounded-xl border border-field bg-white px-3 text-sm focus:outline-none focus:border-brand focus:ring-2 focus:ring-brand/25" placeholder="Tìm mã bò, số tai" value={query} onChange={(event) => setQuery(event.target.value)} />
        <div className="no-scrollbar max-w-full overflow-x-auto">
          <Segmented value={tab} onChange={(value) => setTab(value as WorklistTab)} className="w-max max-w-none! flex-nowrap! [&>button]:min-h-9" options={TABS.map((item) => ({ value: item.value, label: `${item.label} (${counts[item.value]})` }))} />
        </div>
        {loading && !data ? <LoadingBlock /> : error ? <ErrorBlock message={reproductionError(error, 'Không tải được danh sách sinh sản.')} onRetry={refetch} /> : shown.length === 0 ? <EmptyBlock title="Không có bò nào" sub="Đổi tab hoặc từ khóa tìm kiếm." /> : shown.map((row) => {
          const info = technicianRowInfo(row, now())
          return (
            <button key={row.cattleCode} type="button" onClick={() => navigate(`/kt/dan-bo/${encodeURIComponent(row.cattleCode)}?tab=repro`)} className="flex w-full cursor-pointer items-center gap-2 rounded-2xl border border-field bg-white p-4 text-left hover:bg-surface-hover focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand">
              <span className="flex min-w-0 flex-1 flex-col gap-1">
                <span className="text-sm font-semibold text-ink">{row.cattleCode}</span>
                <span className="text-[11px] text-muted">{info.subtitle}</span>
                <span><Badge tone={info.badge.tone}>{info.badge.label}</Badge></span>
              </span>
              <Icon name="chevron-right" size={18} className="text-muted" />
            </button>
          )
        })}
        <Foot>Kỹ thuật viên chỉ xem; báo Quản lý để ghi nhận.</Foot>
      </div>
    </TechnicianLayout>
  )
}
