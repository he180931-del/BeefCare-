import { useEffect, type ReactNode } from 'react'
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom'
import logo from '../../shared/assets/logo.png'
import { Icon, type IconName } from '../../shared/ui'
import { useAccountDialog } from '../../features/account'

// Figma vẽ tạm ký tự ở thanh dưới; dùng icon của bộ tab 00 theo đúng nhãn.
const NAV_TABS: ReadonlyArray<{ label: string; to: string; icon: IconName; end?: boolean; altPrefix?: string }> = [
  { label: 'Trang chủ', to: '/kt', icon: 'home', end: true },
  { label: 'Đàn bò', to: '/kt/dan-bo', icon: 'zebu-silhouette', altPrefix: '/cattle' },
  { label: 'Quét QR', to: '/kt/quet-qr', icon: 'qrcode', altPrefix: '/quet-qr' },
  { label: 'Sinh sản', to: '/kt/sinh-san', icon: 'dna', altPrefix: '/sinh-san' },
  { label: 'Thức ăn', to: '/kt/thuc-an', icon: 'grain', altPrefix: '/thuc-an' },
]

/**
 * Khung điện thoại của Kỹ thuật viên (frame 390 x 844, bỏ thanh trạng thái của máy).
 * `hero`: thanh xanh có logo của trang chủ; còn lại là thanh trắng, `back` là đường dẫn quay lại (true = trang trước).
 */
export default function TechnicianLayout({ title, sub, hero = false, back, actions, children, wide = false }: {
  title: string; sub?: ReactNode; hero?: boolean; back?: string | true; actions?: ReactNode; children: ReactNode; wide?: boolean
}) {
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const { isOpen: isAccountOpen, openAccountDialog, closeAccountDialog, registerMobileShell } = useAccountDialog()
  useEffect(() => registerMobileShell(), [registerMobileShell])
  const backIcon = <Icon name="chevron-left" size={22} label="Quay lại" />
  // Cùng đích và nhãn với mục cuối menu chọn trại của Chủ trại / Quản lý (FarmPlatformLayout).
  const farmList = (className: string, content: ReactNode) => (
    <Link to="/chon-trai" aria-label="Quản lý trang trại" title="Quản lý trang trại" className={`shrink-0 rounded-xl border no-underline ${className}`}>{content}</Link>
  )
  return (
    <div className={`mx-auto flex min-h-screen w-full max-w-[430px] flex-col bg-page ${wide ? 'sm:max-w-[1240px]' : ''}`}>
      {hero ? (
        <header className="sticky top-0 z-10 flex items-center gap-2.5 bg-side px-4 py-3.5 shadow-xs">
          <img src={logo} alt="" className="size-[38px] shrink-0 rounded-[10px] object-cover" />
          <div className="min-w-0 flex-1">
            <h1 className="m-0 truncate text-xl font-bold leading-[25px] text-white">{title}</h1>
            {sub && <p className="m-0 mt-0.5 truncate text-[11px] leading-[14px] text-[#c7ded1]">{sub}</p>}
          </div>
          {farmList('flex h-9 items-center gap-1.5 border-white/30 px-2.5 text-[11px] font-semibold text-white', <><Icon name="building-warehouse" size={16} />Đổi trại</>)}
        </header>
      ) : (
        <header className="sticky top-0 z-10 flex min-h-[54px] items-center gap-2.5 border-b border-field bg-white/95 px-4 py-2.5 backdrop-blur-xs">
          {typeof back === 'string' && <Link to={back} className="-ml-1.5 grid size-10 shrink-0 place-items-center rounded-xl text-brand-dark hover:bg-page">{backIcon}</Link>}
          {back === true && <button type="button" onClick={() => navigate(-1)} className="-ml-1.5 grid size-10 shrink-0 cursor-pointer place-items-center rounded-xl text-brand-dark hover:bg-page">{backIcon}</button>}
          <div className="min-w-0 flex-1">
            <h1 className="m-0 truncate text-sm font-semibold leading-[18px] text-ink-strong">{title}</h1>
            {sub && <p className="m-0 mt-0.5 truncate text-[11px] leading-[14px] text-muted">{sub}</p>}
          </div>
          {actions}
          {farmList('grid size-9 place-items-center border-field text-brand-dark', <Icon name="building-warehouse" size={18} />)}
        </header>
      )}
      <main className="flex min-w-0 flex-1 flex-col gap-3 px-4 pb-[76px] pt-3">{children}</main>
      <nav aria-label="Điều hướng chính" className="fixed bottom-0 left-1/2 z-30 flex h-[58px] w-full max-w-[430px] -translate-x-1/2 items-center justify-between border-t border-field bg-white px-1.5 pb-[env(safe-area-inset-bottom,0px)] shadow-[0_-1px_6px_rgba(11,86,60,0.06)]">
        {NAV_TABS.map((tab) => (
          <NavLink
            key={tab.to}
            to={tab.to}
            end={tab.end}
            onClick={closeAccountDialog}
            className={({ isActive }) => {
              const active = !isAccountOpen && (isActive || (tab.altPrefix != null && pathname.startsWith(tab.altPrefix)))
              return `flex min-h-11 flex-1 flex-col items-center justify-center gap-0.5 rounded-xl text-[10px] leading-[12px] no-underline ${active ? 'font-semibold text-brand' : 'text-muted'}`
            }}
          >
            <Icon name={tab.icon} size={18} />
            {tab.label}
          </NavLink>
        ))}
        <button
          type="button"
          data-account-menu-trigger="true"
          aria-current={isAccountOpen ? 'page' : undefined}
          onClick={() => openAccountDialog('profile')}
          className={`flex min-h-11 flex-1 cursor-pointer flex-col items-center justify-center gap-0.5 rounded-xl border-0 bg-transparent p-0 text-[10px] leading-[12px] ${isAccountOpen ? 'font-semibold text-brand' : 'text-muted'}`}
        >
          <Icon name="user-circle" size={18} />
          Tài khoản
        </button>
      </nav>
    </div>
  )
}
