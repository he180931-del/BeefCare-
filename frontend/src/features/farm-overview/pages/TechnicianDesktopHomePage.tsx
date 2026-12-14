import { useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import Layout from '../../../app/layouts/FarmPlatformLayout'
import { useSession } from '../../../app/session/sessionContext'
import { userFacingError } from '../../../shared/api/userFacingError'
import { Badge, Button, ErrorBlock, Icon, inputCls, LoadingBlock, PageHeader, Panel } from '../../../shared/ui'
import { formatKeyShort, weekdayOf } from '../domain/format'
import { dueLabel } from '../domain/reminderRules'
import { useTechnicianHomeUseCases } from '../hooks/useFarmOverviewUseCases'
import type { ReminderItem } from '../types'

const TITLE = 'Trang chủ'
const URGENCY_BADGE = {
  OVERDUE: { tone: 'err', label: 'Quá hạn', icon: 'alert-triangle' },
  TODAY: { tone: 'info', label: 'Hôm nay', icon: undefined },
  UPCOMING: { tone: 'warn', label: 'Sắp tới', icon: 'clock' },
} as const

function DesktopReminderRow({ item, today }: { item: ReminderItem; today: string }) {
  const badge = URGENCY_BADGE[item.urgency]
  return (
    <Link to={`/nhac-viec?m=chi-tiet&r=${item.id}`} className="flex items-center justify-between gap-3 rounded-xl px-2.5 py-2 text-inherit no-underline hover:bg-white/10">
      <span className="min-w-0">
        <span className="block truncate text-[13px] font-semibold text-white">{item.title}</span>
        <span className="block text-[11px] text-side-text">{[item.code ?? item.group, item.pen].filter(Boolean).join(' · ')}</span>
      </span>
      <Badge tone={badge.tone} icon={badge.icon}>{badge.label}</Badge>
      <span className="sr-only">{dueLabel(item, today)}</span>
    </Link>
  )
}

export default function TechnicianDesktopHomePage() {
  const session = useSession()
  const navigate = useNavigate()
  const [code, setCode] = useState('')
  const { home, unread } = useTechnicianHomeUseCases(session?.fullName ?? '')
  const given = session?.fullName.trim().split(/\s+/).pop() || 'bạn'

  if (home.loading && !home.data) return <Layout title={TITLE} user="technician"><LoadingBlock /></Layout>
  if (home.error || !home.data) {
    return (
      <Layout title={TITLE} user="technician">
        <ErrorBlock message={userFacingError(home.error, 'Không tải được trang chủ.')} onRetry={home.refetch} />
      </Layout>
    )
  }

  const { today, reminders, unrecordedFeedings } = home.data
  const sub = [session?.farmName, `${weekdayOf(today)} ${formatKeyShort(today)}`, 'Chế độ chỉ xem'].filter(Boolean).join(' · ')
  const openCattle = (event: FormEvent) => {
    event.preventDefault()
    if (code.trim()) navigate(`/cattle/${encodeURIComponent(code.trim())}`)
  }

  return (
    <Layout title={TITLE} user="technician">
      <div className="flex flex-col gap-5">
        <PageHeader title={`Chào ${given}`} sub={sub}>
          <Button variant="primary" onClick={() => navigate('/quet-qr')}><Icon name="qrcode" size={16} /> Quét thẻ tai QR</Button>
        </PageHeader>

        <div className="grid grid-cols-1 items-start gap-4 @min-[640px]:grid-cols-8 @min-[1024px]:grid-cols-12 @min-[1024px]:gap-6">
          <div className="flex min-w-0 flex-col gap-4 @min-[640px]:col-span-5 @min-[1024px]:col-span-7 @min-[1024px]:gap-6">
            <Panel
              tone="emphasis"
              title={`Nhắc việc hôm nay (${reminders.length})`}
              actions={<Link to="/nhac-viec" className="text-xs font-semibold text-white no-underline hover:underline">Xem tất cả</Link>}
            >
              {reminders.length ? (
                <div className="flex flex-col gap-1">
                  {reminders.map((item) => <DesktopReminderRow key={item.id} item={item} today={today} />)}
                </div>
              ) : (
                <p className="m-0 text-xs text-side-text">Hôm nay chưa có nhắc việc.</p>
              )}
            </Panel>

            <Panel
              title="Thông báo mới"
              actions={<Link to="/thong-bao" className="text-xs font-semibold text-brand no-underline hover:underline">Xem tất cả</Link>}
            >
              {unread.data?.length ? (
                <div className="flex flex-col gap-2.5">
                  {unread.data.map((announcement) => (
                    <Link key={announcement.id} to={`/thong-bao/${announcement.id}`} className="flex flex-col gap-0.5 rounded-xl border border-field bg-page p-3 text-inherit no-underline hover:bg-surface-soft">
                      <span className="text-[13px] font-semibold text-ink-strong">{announcement.title}</span>
                      <span className="text-[11px] text-muted">{`${announcement.authorName} · ${announcement.publishedLabel}`}</span>
                    </Link>
                  ))}
                </div>
              ) : (
                <p className="m-0 text-xs text-muted">{unread.error ? 'Không tải được thông báo.' : 'Không có thông báo mới.'}</p>
              )}
            </Panel>
          </div>

          <div className="flex min-w-0 flex-col gap-4 @min-[640px]:col-span-3 @min-[1024px]:col-span-5 @min-[1024px]:gap-6">
            <Panel title="Mở nhanh hồ sơ bò" sub="Nhập mã hiển thị hoặc số thẻ tai để mở hồ sơ cá thể.">
              <form onSubmit={openCattle} className="flex flex-wrap items-center gap-2.5">
                <label htmlFor="desktop-open-cattle" className="sr-only">Mở hồ sơ bò</label>
                <input
                  id="desktop-open-cattle"
                  className={`${inputCls} min-w-[205px] flex-1`}
                  value={code}
                  onChange={(event) => setCode(event.target.value)}
                  placeholder="Nhập mã bò hoặc số thẻ tai"
                />
                <Button type="submit" disabled={!code.trim()}>Mở hồ sơ</Button>
              </form>
            </Panel>

            <Panel
              tone={unrecordedFeedings ? 'warn' : 'default'}
              title="Khẩu phần hôm nay"
              actions={<Link to="/thuc-an/hom-nay" className="text-xs font-semibold text-brand no-underline hover:underline">Xem khẩu phần</Link>}
            >
              <p className="m-0 text-[13px] text-ink-strong">
                {unrecordedFeedings ? `${unrecordedFeedings} bữa ăn chưa ghi` : 'Không có bữa ăn chưa ghi.'}
              </p>
              <div>
                <Link to="/thuc-an/nhat-ky?readOnly=1" className="text-xs font-semibold text-brand no-underline hover:underline">
                  Xem nhật ký cho ăn ↗
                </Link>
              </div>
            </Panel>
          </div>
        </div>
      </div>
    </Layout>
  )
}
