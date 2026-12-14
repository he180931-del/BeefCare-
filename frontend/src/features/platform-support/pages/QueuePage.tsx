import { useEffect, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import Layout from '../../../app/layouts/FarmPlatformLayout'
import { useModalParam } from '../../../shared/hooks/useModalParam'
import { Button, Card, EmptyBlock, ErrorBlock, FilterSelect, LoadingBlock, Metric, Note, PageHeader, Pagination, SearchInput, Segmented, Table, Td, Th } from '../../../shared/ui'
import { useDemoState } from '../../../demo/demoModules'
import { Avatar, PriorityBadge, StatusBadge, errText, useActor, useFlash } from '../components/common'
import { ReasonDialog } from '../components/ReasonDialog'
import { CATEGORY_LABEL, PRIORITY_LABEL, STATUS_LABEL, SupportError } from '../domain/supportRules'
import type { QueueFilters, QueueTab, TicketCategory, TicketPriority } from '../types'
import { useSupportCommands, useSupportQueue, useSupportQueueTarget } from '../hooks/usePlatformSupportUseCase'

const TITLE = 'Hàng đợi hỗ trợ'
const PAGE_SIZE = 50

export default function QueuePage({ initialTab = 'all', title = TITLE }: { initialTab?: QueueTab; title?: string }) {
  const me = useActor()
  const navigate = useNavigate()
  const demo = useDemoState()
  const [m, , closeModal] = useModalParam()
  const [params] = useSearchParams()
  const urlQuery = params.get('q') ?? ''
  const [filters, setFilters] = useState<QueueFilters>({ tab: initialTab, q: urlQuery || undefined, page: 1, size: PAGE_SIZE })
  useEffect(() => {
    setFilters({ tab: initialTab, q: urlQuery || undefined, page: 1, size: PAGE_SIZE })
  }, [initialTab, urlQuery])
  const claimCode = params.get('t')
  const [flash, showFlash] = useFlash()
  const [claimingCode, setClaimingCode] = useState<string | null>(null)
  const { queue, farms: farmsQuery } = useSupportQueue(me, filters, demo)
  const { data, loading, error, refetch } = queue
  const { data: farms } = farmsQuery
  const { data: target } = useSupportQueueTarget(me, m, claimCode)
  const { claim: claimCommand } = useSupportCommands()
  const patch = (next: Partial<QueueFilters>) => setFilters((f) => ({ ...f, page: 1, ...next }))

  if (demo === 'load-error') return <Layout title={title}><ErrorBlock variant="panel" message="Không tải được hàng đợi hỗ trợ." onRetry={refetch} /></Layout>
  if (loading && !data) return <Layout title={title}><LoadingBlock variant="panel" /></Layout>
  if (error || !data) return <Layout title={title}><ErrorBlock variant="panel" message={errText(error, 'Không tải được hàng đợi hỗ trợ.')} onRetry={refetch} /></Layout>

  const claim = async (code: string, expectedVersion: number, reason?: string) => {
    if (claimingCode) return
    setClaimingCode(code)
    try {
      await claimCommand(me, code, { reason, expectedVersion })
      navigate(`/nen-tang/ho-tro/${code}`, { state: { flash: `Bạn đang phụ trách ${code}.` } })
    } catch (e) {
      showFlash(errText(e), 'err')
      void refetch()
    } finally {
      setClaimingCode(null)
    }
  }
  const { counts } = data
  const pageCount = Math.max(1, Math.ceil(data.total / data.size))
  const unavailable = data.items.find((t) => t.assignedCsId !== null && !t.assignedAvailable)
  const tabs: Array<{ value: QueueTab; label: string }> = [
    { value: 'all', label: `Tất cả ${counts.all}` }, { value: 'unassigned', label: `Chưa nhận ${counts.unassigned}` },
    { value: 'mine', label: `Của tôi ${counts.mine}` }, { value: 'waiting', label: `Chờ khách ${counts.waiting}` },
    { value: 'resolved', label: `Đã giải quyết ${counts.resolved}` },
  ]

  return (
    <Layout title={title}>
      <div className="flex flex-col gap-4">
        <PageHeader title={title} />
        <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
          <Metric surface="panel" tone={counts.unassigned > 0 ? 'warn' : 'default'} label="Chưa có người nhận" value={counts.unassigned} note={`${counts.unassignedHigh} ưu tiên cao`} warn={counts.unassigned > 0} />
          <Metric surface="panel" label="Yêu cầu của tôi" value={counts.mine} note={`${me.name} đang phụ trách`} />
          <Metric surface="panel" label="Chờ khách phản hồi" value={counts.waiting} note="Tự nhắc sau 48 giờ" />
          <Metric surface="panel" label="Đã giải quyết – chờ xác nhận" value={counts.resolved} note="Chủ trại xác nhận để đóng" />
        </div>
        <div role="region" aria-label="Bộ lọc hàng đợi" className="flex flex-nowrap items-end gap-2">
          <div className="flex min-w-0 flex-1 flex-col gap-1">
            <label htmlFor="queue-search" className="text-[11px] font-medium text-ink">Tìm kiếm</label>
            <SearchInput id="queue-search" className="w-full [&>input]:!h-[38px] [&>input]:!rounded-md [&>input]:!py-0 [&>input]:!text-xs [&>input]:placeholder:text-[11px]" aria-label="Tìm kiếm" placeholder="Tên khách, mã yêu cầu…" value={filters.q ?? ''} onChange={(e) => patch({ q: e.target.value })} />
          </div>
          <div className="flex min-w-0 flex-1 flex-col gap-1">
            <label htmlFor="queue-farm" className="text-[11px] font-medium text-ink">Trang trại</label>
            <FilterSelect id="queue-farm" aria-label="Trang trại" value={filters.farm ?? 'all'} onChange={(e) => patch({ farm: e.target.value })}>
            <option value="all">Tất cả</option>
            {(farms ?? []).map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
            </FilterSelect>
          </div>
          <div className="flex min-w-0 flex-1 flex-col gap-1">
            <label htmlFor="queue-assignment" className="text-[11px] font-medium text-ink">Người phụ trách</label>
            <FilterSelect id="queue-assignment" aria-label="Nhân viên hỗ trợ phụ trách" value={filters.assignment ?? 'all'} onChange={(e) => patch({ assignment: e.target.value })}>
            <option value="all">Tất cả</option>
            <option value="unassigned">Chưa có người nhận</option>
            <option value="unavailable">Người phụ trách không khả dụng</option>
            </FilterSelect>
          </div>
          <div className="flex min-w-0 flex-1 flex-col gap-1">
            <label htmlFor="queue-category" className="text-[11px] font-medium text-ink">Danh mục</label>
            <FilterSelect id="queue-category" aria-label="Danh mục" value={filters.category ?? 'all'} onChange={(e) => patch({ category: e.target.value })}>
            <option value="all">Tất cả</option>
            {(Object.keys(CATEGORY_LABEL) as TicketCategory[]).map((c) => <option key={c} value={c}>{CATEGORY_LABEL[c]}</option>)}
            </FilterSelect>
          </div>
          <div className="flex min-w-0 flex-1 flex-col gap-1">
            <label htmlFor="queue-priority" className="text-[11px] font-medium text-ink">Ưu tiên</label>
            <FilterSelect id="queue-priority" aria-label="Ưu tiên" value={filters.priority ?? 'all'} onChange={(e) => patch({ priority: e.target.value })}>
            <option value="all">Tất cả</option>
            {(Object.keys(PRIORITY_LABEL) as TicketPriority[]).map((p) => <option key={p} value={p}>{PRIORITY_LABEL[p]}</option>)}
            </FilterSelect>
          </div>
        </div>
        <div><Segmented options={tabs} value={filters.tab ?? 'all'} onChange={(v) => patch({ tab: v as QueueTab })} /></div>
        <Card variant="panel">
          {data.items.length === 0 || demo === 'empty' ? (
            <EmptyBlock variant="panel" title="Không có yêu cầu phù hợp" sub="Thử đổi bộ lọc hoặc tab khác." />
          ) : (
            <Table wide>
              <thead>
                <tr><Th>Yêu cầu</Th><Th>Tiêu đề · người gửi</Th><Th>Danh mục</Th><Th>Ưu tiên</Th><Th>Trạng thái</Th><Th>Phụ trách</Th><Th><span className="sr-only">Thao tác</span></Th></tr>
              </thead>
              <tbody>
                {data.items.map((t) => {
                  const lost = t.assignedCsId !== null && !t.assignedAvailable
                  return (
                    <tr key={t.code}>
                      <Td className="whitespace-nowrap font-semibold text-brand"><Link to={`/nen-tang/ho-tro/${t.code}`}>{t.code}</Link></Td>
                      <Td><div className="font-medium text-ink">{t.subject}</div><div className="text-[11px] text-muted">{t.requester} · {t.farmName}</div></Td>
                      <Td>{CATEGORY_LABEL[t.category]}</Td>
                      <Td><PriorityBadge priority={t.priority} /></Td>
                      <Td><StatusBadge status={t.status} /></Td>
                      <Td>
                        {t.assignedCs === null && <span className="text-warn-fg">Chưa nhận</span>}
                        {t.assignedCs !== null && (
                          <div className="flex flex-col gap-0.5">
                            <span className="flex items-center gap-1.5"><Avatar name={t.assignedCs} /> {t.assignedCs}</span>
                            {lost && <span className="text-[11px] text-err-fg">Không khả dụng</span>}
                          </div>
                        )}
                      </Td>
                      <Td>
                        {t.assignedCsId === null && <Button variant="primary" size="sm" disabled={claimingCode === t.code} onClick={() => void claim(t.code, t.version)}>Nhận</Button>}
                        {lost && <Button size="sm" onClick={() => navigate(`?m=nhan-lai&t=${t.code}`)}>Nhận lại</Button>}
                        {t.assignedCsId !== null && !lost && <Button size="sm" onClick={() => navigate(`/nen-tang/ho-tro/${t.code}`)}>Mở</Button>}
                      </Td>
                    </tr>
                  )
                })}
              </tbody>
            </Table>
          )}
          <Pagination page={data.page} pageCount={pageCount} onChange={(page) => setFilters((f) => ({ ...f, page }))} />
        </Card>
        {unavailable && (
          <Note tone="warn">{unavailable.code} có nhân viên hỗ trợ phụ trách không còn khả dụng: nhân viên đủ quyền có thể "Nhận lại" và giữ nguyên trạng thái {STATUS_LABEL[unavailable.status]}. Khi chưa phụ trách, chỉ xem được yêu cầu.</Note>
        )}
      </div>
      {m === 'nhan-lai' && (
        <ReasonDialog
          title="Nhận yêu cầu chưa có nhân viên hỗ trợ khả dụng" label="Lý do nhận *" placeholder="Tiếp nhận lại để xem xác nhận mới nhất của Chủ trại" submitLabel="Xác nhận nhận yêu cầu"
          readOnly={{ label: 'Yêu cầu / trạng thái hiện tại', value: target ? `${target.code} · ${STATUS_LABEL[target.status]} · nhân viên hỗ trợ cũ không khả dụng` : (claimCode ?? '') }}
          note="Nhận chỉ thay người phụ trách, giữ nguyên trạng thái hiện tại. Không ghi đè một nhân viên hỗ trợ vẫn đang phụ trách hợp lệ."
          onSubmit={async (reason) => {
            if (!target) throw new SupportError('NOT_FOUND', 'Không tìm thấy yêu cầu cần nhận lại.')
            await claimCommand(me, target.code, { reason, expectedVersion: target.version })
            navigate(`/nen-tang/ho-tro/${target.code}`, { state: { flash: `Bạn đang phụ trách ${target.code}.` } })
          }}
          onClose={closeModal}
        />
      )}
      {flash}
    </Layout>
  )
}
