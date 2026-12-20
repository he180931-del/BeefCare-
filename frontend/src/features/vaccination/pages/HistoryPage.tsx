import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import Layout from '../../../app/layouts/FarmPlatformLayout'
import { useSession } from '../../../app/session/sessionContext'
import { DateInput, EmptyBlock, ErrorBlock, FilterSelect, LoadingBlock, PageHeader, Pagination, SearchInput, Table, Td, Th } from '../../../shared/ui'
import { userFacingError } from '../../../shared/api/userFacingError'
import { useIsMobileViewport } from '../../../shared/hooks/useIsMobileViewport'
import { SOURCE_LABEL, healthCasePath, profilePath } from '../components/vaccinationParts'
import { fmtDateTime, fmtMonthYear } from '../domain/vaccinationFormat'
import { useVaccinationHistory, useVaccinationOptions } from '../hooks/useVaccinationUseCase'
import type { HistoryRow, VaccinationSource } from '../types'

const TITLE = 'Lịch sử tiêm phòng'

export default function HistoryPage() {
  const session = useSession()
  const isMobile = useIsMobileViewport()
  const isMobileTechnician = session?.role === 'TECHNICIAN' && isMobile
  const [q, setQ] = useState('')
  const [debouncedQ, setDebouncedQ] = useState('')
  const [vaccineId, setVaccine] = useState('')
  const [source, setSource] = useState('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [page, setPage] = useState(1)
  useEffect(() => {
    if (!q) {
      setDebouncedQ('')
      return
    }
    const timer = setTimeout(() => setDebouncedQ(q), 250)
    return () => clearTimeout(timer)
  }, [q])
  const options = useVaccinationOptions({ includeMembers: false, includePens: false })
  const { data, loading, error, refetch } = useVaccinationHistory({ q: debouncedQ, vaccineId: vaccineId ? Number(vaccineId) : undefined, source: (source || undefined) as VaccinationSource | undefined, from: from || undefined, to: to || undefined, page })
  const reset = <T,>(set: (v: T) => void) => (v: T) => { set(v); setPage(1) }

  if (loading && !data) return <Layout title={TITLE}><LoadingBlock /></Layout>
  if (error || !data) return <Layout title={TITLE}><ErrorBlock message={userFacingError(error, 'Không tải được lịch sử tiêm phòng.')} onRetry={refetch} /></Layout>

  const first = data.total === 0 ? 0 : (data.page - 1) * data.size + 1
  return (
    <Layout title={TITLE}>
      <div className="flex flex-col gap-5">
        {!isMobileTechnician && <PageHeader title={TITLE} sub="Mặc định 3 tháng gần nhất" />}
        <div className="flex flex-wrap items-center gap-3">
          <div className="w-full sm:w-[280px]"><SearchInput aria-label="Tìm mã hiển thị, số tai" placeholder="Tìm mã hiển thị, số tai" value={q} onChange={(e) => reset(setQ)(e.target.value)} /></div>
          <FilterSelect size="lg" aria-label="Vắc-xin" value={vaccineId} onChange={(e) => reset(setVaccine)(e.target.value)}>
            <option value="">Vắc-xin: Tất cả</option>
            {options.data?.vaccines.map((v) => <option key={v.id} value={v.id}>{v.name}</option>)}
          </FilterSelect>
          <FilterSelect size="lg" aria-label="Nguồn" value={source} onChange={(e) => reset(setSource)(e.target.value)}>
            <option value="">Nguồn: Tất cả</option>
            <option value="ON_FARM">{SOURCE_LABEL.ON_FARM}</option>
            <option value="HISTORICAL">{SOURCE_LABEL.HISTORICAL}</option>
          </FilterSelect>
          <div className="flex items-center gap-2">
            <DateInput id="vh-from" value={from || data.from} onChange={reset(setFrom)} />
            <span className="text-muted">–</span>
            <DateInput id="vh-to" value={to || data.to} onChange={reset(setTo)} />
          </div>
        </div>
        {data.rows.length === 0 ? (
          <EmptyBlock title="Không có mũi tiêm phù hợp" sub="Thử mở rộng khoảng thời gian hoặc đổi bộ lọc." />
        ) : (
          <div className="flex min-w-0 flex-col gap-3 rounded-2xl border border-field bg-white p-4">
            <Table>
              <thead><tr><Th>Thời điểm ↓</Th><Th>Bò · chuồng</Th><Th>Vắc-xin · mũi</Th><Th>Liều</Th><Th>Nguồn</Th><Th>Người tiêm</Th><Th>Phản ứng</Th></tr></thead>
              <tbody>{data.rows.map((r) => <Row key={r.id} r={r} />)}</tbody>
            </Table>
            <Pagination page={data.page} pageCount={Math.max(1, Math.ceil(data.total / data.size))} onChange={setPage} summary={`Hiển thị ${first}–${first + data.rows.length - 1} / ${data.total} mũi tiêm`} />
          </div>
        )}
      </div>
    </Layout>
  )
}

function Row({ r }: { r: HistoryRow }) {
  const unknown = r.source === 'HISTORICAL'
  return (
    <tr>
      <Td className="font-medium">{r.precision === 'MONTH' ? fmtMonthYear(r.administeredAt) : fmtDateTime(r.administeredAt)}</Td>
      <Td><Link to={profilePath(r.cattleCode)} className="text-inherit no-underline hover:underline">{r.cattleCode}{r.penCode && ` · ${r.penCode}`}</Link></Td>
      <Td>{[r.vaccineLabel, r.doseText?.replace('mũi ', '')].filter(Boolean).join(' · ')}</Td>
      <Td>{r.dose ?? (unknown ? 'Không rõ' : '—')}</Td>
      <Td>{SOURCE_LABEL[r.source]}</Td>
      <Td>{r.vaccinator ?? (unknown ? 'Không rõ' : '—')}</Td>
      <Td>{r.reactionCaseCode ? <Link to={healthCasePath(r.reactionCaseCode)} className="font-semibold text-brand no-underline hover:underline">{r.reactionCaseCode}{r.reactionNote ? ` · ${r.reactionNote}` : ''}</Link> : '—'}</Td>
    </tr>
  )
}
