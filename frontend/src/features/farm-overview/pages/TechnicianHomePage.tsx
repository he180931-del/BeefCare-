import { useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { userFacingError } from '../../../shared/api/userFacingError'
import { Badge, Button, ErrorBlock, Field, Icon, inputCls, LoadingBlock } from '../../../shared/ui'
import TechnicianLayout from '../../../app/layouts/TechnicianLayout'
import { useSession } from '../../../app/session/sessionContext'
import { useTechnicianHomeUseCases } from '../hooks/useFarmOverviewUseCases'
import { dueLabel } from '../domain/reminderRules'
import { formatKeyShort, weekdayOf } from '../domain/format'
import type { ReminderItem } from '../types'

const URGENCY_BADGE = {
  OVERDUE: { tone: 'err', label: 'Quá hạn', icon: 'alert-triangle' },
  TODAY: { tone: 'info', label: 'Hôm nay', icon: undefined },
  UPCOMING: { tone: 'warn', label: 'Sắp tới', icon: 'clock' },
} as const

const card = 'flex flex-col gap-2 rounded-2xl border border-field bg-white p-4'
// Bento (Figma Tab 15 ④b): nhắc việc hôm nay là khối nổi bật xanh đậm của trang chủ Kỹ thuật viên.
const darkCard = 'flex flex-col gap-2.5 rounded-2xl border border-brand-dark bg-brand-dark p-4 text-white'
// -my/py mở vùng chạm của liên kết lên ~40 px mà không đổi chiều cao khối (§3).
const cardHead = (title: string, to: string, link: string, dark = false) => (
  <div className="flex items-center justify-between gap-2">
    <h2 className={`m-0 text-sm font-semibold ${dark ? 'text-white' : 'text-ink-strong'}`}>{title}</h2>
    <Link to={to} className={`-my-3 py-3 text-[11px] font-semibold no-underline ${dark ? 'text-white' : 'text-brand'}`}>{link}</Link>
  </div>
)

function ReminderLine({ item, today }: { item: ReminderItem; today: string }) {
  const badge = URGENCY_BADGE[item.urgency]
  return (
    <Link to={`/kt/nhac-viec?m=chi-tiet&r=${item.id}`} className="flex items-center justify-between gap-2 text-inherit no-underline">
      <span className="min-w-0">
        <span className="block truncate text-xs font-semibold text-white">{item.title}</span>
        <span className="block text-[10px] text-side-text">{[item.code ?? item.group, item.pen].filter(Boolean).join(' · ')}</span>
      </span>
      <Badge tone={badge.tone} icon={badge.icon}>{badge.label}</Badge>
      <span className="sr-only">{dueLabel(item, today)}</span>
    </Link>
  )
}

export default function TechnicianHomePage() {
  const session = useSession()
  const navigate = useNavigate()
  const [code, setCode] = useState('')
  const { home, unread } = useTechnicianHomeUseCases(session?.fullName ?? '')
  const given = session?.fullName.trim().split(/\s+/).pop() || 'bạn'

  if (home.loading && !home.data) return <TechnicianLayout title={`Chào ${given}`} hero><LoadingBlock /></TechnicianLayout>
  if (home.error || !home.data) return <TechnicianLayout title={`Chào ${given}`} hero><ErrorBlock message={userFacingError(home.error, 'Không tải được trang chủ.')} onRetry={home.refetch} /></TechnicianLayout>

  const { today, reminders, unrecordedFeedings } = home.data
  const sub = [session?.farmName, `${weekdayOf(today)} ${formatKeyShort(today)}`].filter(Boolean).join(' · ')
  const open = (e: FormEvent) => { e.preventDefault(); if (code.trim()) navigate(`/kt/dan-bo/${encodeURIComponent(code.trim())}`) }

  return (
    <TechnicianLayout title={`Chào ${given}`} sub={sub} hero>
      <Button variant="primary" size="bento" block onClick={() => navigate('/kt/quet-qr')}><Icon name="qrcode" size={16} /> Quét thẻ tai QR</Button>
      <form onSubmit={open}>
        <Field label="Mở hồ sơ bò" id="open-cattle">
          <div className="flex gap-2">
            <input id="open-cattle" className={`${inputCls} min-w-0 flex-1`} value={code} onChange={(e) => setCode(e.target.value)} placeholder="Nhập mã bò hoặc số thẻ tai" enterKeyHint="go" />
            <Button type="submit" size="bento" disabled={!code.trim()}>Mở</Button>
          </div>
        </Field>
      </form>
      <section className={`${card} gap-0 divide-y divide-field py-2`} aria-label="Tra cứu trại">
        <Link to="/pens" className="flex min-h-11 items-center justify-between gap-2 text-sm font-semibold text-ink-strong no-underline">
          <span>Chuồng trại</span>
          <span className="inline-flex items-center gap-1 text-xs font-semibold text-brand">Xem chuồng<Icon name="chevron-right" size={15} /></span>
        </Link>
        <Link to="/danh-muc" className="flex min-h-11 items-center justify-between gap-2 text-sm font-semibold text-ink-strong no-underline">
          <span>Danh mục trại</span>
          <span className="inline-flex items-center gap-1 text-xs font-semibold text-brand">Xem danh mục<Icon name="chevron-right" size={15} /></span>
        </Link>
      </section>

      <section className={card} aria-label="Thông báo mới">
        {cardHead('Thông báo mới', '/kt/thong-bao', 'Xem tất cả')}
        {unread.data?.length ? unread.data.map((a) => (
          <Link key={a.id} to={`/kt/thong-bao/${a.id}`} className="flex flex-col gap-0.5 text-inherit no-underline">
            <span className="text-[13px] font-semibold text-ink-strong">{a.title}</span>
            <span className="text-[11px] text-muted">{`${a.authorName} · ${a.publishedLabel}`}</span>
          </Link>
        )) : <p className="m-0 text-xs text-muted">{unread.error ? 'Không tải được thông báo.' : 'Không có thông báo mới.'}</p>}
      </section>

      <section className={darkCard} aria-label="Nhắc việc hôm nay">
        {cardHead(`Nhắc việc hôm nay (${reminders.length})`, '/kt/nhac-viec', 'Xem tất cả', true)}
        {reminders.length ? reminders.map((r) => <ReminderLine key={r.id} item={r} today={today} />) : <p className="m-0 text-xs text-side-text">Hôm nay chưa có nhắc việc.</p>}
      </section>

      <section className={card} aria-label="Khẩu phần hôm nay">
        {cardHead('Khẩu phần hôm nay', '/kt/thuc-an', 'Xem khẩu phần')}
        <p className="m-0 text-xs text-ink-strong">{unrecordedFeedings ? `${unrecordedFeedings} bữa ăn chưa ghi` : 'Không có bữa ăn chưa ghi.'}</p>
      </section>
    </TechnicianLayout>
  )
}
