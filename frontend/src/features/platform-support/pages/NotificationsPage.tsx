import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import Layout from '../../../app/layouts/FarmPlatformLayout'
import { Button, Card, EmptyBlock, ErrorBlock, Icon, LoadingBlock, PageHeader, Pagination, Segmented } from '../../../shared/ui'
import { errText } from '../components/common'
import { useSupportCommands, useSupportNotifications } from '../hooks/usePlatformSupportUseCase'

const TITLE = 'Thông báo hỗ trợ'
const PAGE_SIZE = 50

export default function NotificationsPage() {
  const navigate = useNavigate()
  const [tab, setTab] = useState('all')
  const [page, setPage] = useState(1)
  const [markingAll, setMarkingAll] = useState(false)
  const { data, loading, error, refetch } = useSupportNotifications()
  const { markNotificationRead, markAllNotificationsRead } = useSupportCommands()
  if (loading && !data) return <Layout title={TITLE}><LoadingBlock variant="panel" /></Layout>
  if (error || !data) return <Layout title={TITLE}><ErrorBlock variant="panel" message={errText(error, 'Không tải được thông báo.')} onRetry={refetch} /></Layout>
  const unread = data.filter((n) => !n.read).length
  const items = tab === 'unread' ? data.filter((n) => !n.read) : data
  const pageCount = Math.max(1, Math.ceil(items.length / PAGE_SIZE))
  const safePage = Math.min(page, pageCount)
  const pageItems = items.slice((safePage - 1) * PAGE_SIZE, safePage * PAGE_SIZE)
  const open = async (id: number, ticketCode: string, targetType?: string, targetId?: number) => {
    try { await markNotificationRead(id) } catch { /* Điều hướng tới mục đích ngay cả khi đánh dấu đã đọc gặp lỗi tạm thời. */ }
    navigate(targetType === 'INTERNAL_REQUEST' ? `/nen-tang/yeu-cau/${targetId ?? ticketCode}` : `/nen-tang/ho-tro/${ticketCode}`) // màn đích kiểm tra lại quyền khi mở
  }
  const markAll = async () => {
    if (markingAll || unread === 0) return
    setMarkingAll(true)
    try {
      await markAllNotificationsRead()
      await refetch()
    } catch {
      void refetch()
    } finally {
      setMarkingAll(false)
    }
  }
  return (
    <Layout title={TITLE}>
      <div className="flex flex-col gap-4">
        <PageHeader title={TITLE}>
          <Button disabled={unread === 0 || markingAll} onClick={() => void markAll()}><Icon name="checks" size={16} /> Đánh dấu đã đọc tất cả</Button>
        </PageHeader>
        <div><Segmented options={[{ value: 'all', label: 'Tất cả' }, { value: 'unread', label: `Chưa đọc ${unread}` }]} value={tab} onChange={(value) => { setTab(value); setPage(1) }} /></div>
        <Card variant="panel">
          {items.length === 0 ? <EmptyBlock variant="panel" title="Không có thông báo" sub="Bạn đã đọc hết thông báo hỗ trợ." /> : (
            <ul className="m-0 flex list-none flex-col p-0">
              {pageItems.map((n) => (
                <li key={n.id} className={`flex items-center gap-3 border-b border-rule px-3 py-3 last:border-b-0 ${n.read ? 'bg-white' : 'bg-surface-soft'}`}>
                  <span aria-hidden className={`size-2 shrink-0 rounded-full ${n.read ? '' : 'bg-brand'}`} />
                  <div className="min-w-0 flex-1">
                    <p className={`m-0 text-[13px] text-ink ${n.read ? 'font-medium' : 'font-semibold'}`}>{n.title}</p>
                    <p className="m-0 text-xs text-muted">{n.body}</p>
                  </div>
                  <span className="shrink-0 text-[11px] text-muted">{n.at}</span>
                  <Button variant="link" size="sm" onClick={() => void open(n.id, n.ticketCode, n.targetType, n.targetId)}>{n.actionLabel}</Button>
                </li>
              ))}
            </ul>
          )}
          {pageCount > 1 && <Pagination page={safePage} pageCount={pageCount} onChange={setPage} summary={`Hiển thị ${pageItems.length} / ${items.length} thông báo`} />}
        </Card>
      </div>
    </Layout>
  )
}
