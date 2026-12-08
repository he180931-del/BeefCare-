import { Link, useLocation } from 'react-router-dom'
import { useSession } from '../../../app/session/sessionContext'

const TABS = [
  { label: 'Tồn kho', to: '/thuc-an' },
  { label: 'Phiếu nhập kho', to: '/thuc-an/phieu-nhap' },
  { label: 'Kiểm kê', to: '/thuc-an/kiem-ke' },
  { label: 'Khẩu phần', to: '/thuc-an/khau-phan' },
  { label: 'Nhật ký cho ăn', to: '/thuc-an/nhat-ky' },
  { label: 'Danh mục', to: '/thuc-an/danh-muc' },
  { label: 'Báo cáo', to: '/thuc-an/bao-cao' },
] as const

const TECHNICIAN_TABS = [
  { label: 'Khẩu phần hôm nay', to: '/thuc-an/hom-nay' },
  { label: 'Khẩu phần', to: '/thuc-an/khau-phan' },
  { label: 'Nhật ký cho ăn', to: '/thuc-an/nhat-ky' },
] as const

/** Pill tabs of the feed module (same look as Segmented, but real links so each tab has a URL). */
export default function FeedManagementTabs() {
  const { pathname } = useLocation()
  const isTechnician = useSession()?.role === 'TECHNICIAN'
  const tabs = isTechnician ? TECHNICIAN_TABS : TABS
  return (
    <nav role="tablist" aria-label="Các màn hình quản lý thức ăn" className={`no-scrollbar flex max-w-full gap-[3px] overflow-x-auto rounded-lg bg-chip p-[3px] ${isTechnician ? 'w-full sm:w-fit' : 'inline-flex self-start'}`}>
      {tabs.map((tab) => {
        const active = tab.to === '/thuc-an'
          ? pathname === '/thuc-an'
          : tab.to === '/thuc-an/hom-nay'
            ? pathname === '/thuc-an/hom-nay' || pathname === '/kt/thuc-an'
            : pathname.startsWith(tab.to)
        return (
          <Link
            key={tab.label}
            to={tab.to}
            role="tab"
            aria-selected={active}
            className={`flex min-h-9 items-center justify-center whitespace-nowrap rounded-md border px-2.5 py-[7px] text-xs no-underline sm:px-3.5 ${isTechnician ? 'flex-1 sm:flex-none' : ''} ${active ? 'border-faint bg-white font-semibold text-ink-strong' : 'border-transparent text-muted'}`}
          >
            {tab.label}
          </Link>
        )
      })}
    </nav>
  )
}
