import { createContext, lazy, Suspense, useCallback, useContext, useEffect, useMemo, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { ACCESS_DENIED_MESSAGE, isAccessDeniedState, type AppRole } from '../../features/authorization'
import { useIsMobileViewport } from '../../shared/hooks/useIsMobileViewport'
import { useSession } from '../session/sessionContext'

const TechnicianLayout = lazy(() => import('./TechnicianLayout'))
import { pageLoader, writeCurrentFarmId } from '../session/currentFarm'
import type { SessionFarm } from '../session/sessionTypes'
import logo from '../../shared/assets/logo.png'
import farm from '../../shared/assets/farm.webp'
import wave from '../../shared/assets/wave.webp'
import { Icon, LoadingBlock, TopbarTitleContext, handleMenuArrowKey, type IconName } from '../../shared/ui'
import { AccountMenu } from '../../features/account'
import { demoSessionUser } from '../../demo/demoModules'

// Menu theo Figma Redesign. Quản lý (manager) không có "Thông tin trại / Gói dịch vụ / Hỗ trợ".
const item = (name: string, to: string, icon: IconName) => ({ name, to, icon })
const NAV_COMMON = [
  { label: 'VẬN HÀNH', items: [item('Tổng quan', '/tong-quan', 'layout-dashboard'), item('Nhắc việc', '/nhac-viec', 'alarm'), item('Thông báo trại', '/thong-bao', 'speakerphone')] },
  { label: 'ĐÀN BÒ', items: [item('Đàn bò', '/cattle', 'zebu-silhouette'), item('Nhập đàn', '/herd-entry', 'file-import'), item('Chuồng trại', '/pens', 'fence'), item('Xuất đàn', '/herd-exit', 'file-export')] },
  {
    label: 'CHĂM SÓC',
    items: [item('Cân nặng & thể trạng', '/can-nang', 'scale'), item('Tiêm phòng', '/tiem-phong', 'vaccine'), item('Sức khỏe & Điều trị', '/suc-khoe', 'stethoscope'), item('Sinh sản', '/sinh-san', 'dna'), item('Thức ăn', '/thuc-an', 'grain')],
  },
  { label: 'QUẢN TRỊ', items: [item('Báo cáo quản lý', '/bao-cao', 'report-analytics'), item('Báo cáo thu chi', '/bao-cao-thu-chi', 'cash'), item('Danh mục & Tham số', '/danh-muc', 'adjustments')] },
]
const FARM_MANAGER = { label: 'TRANG TRẠI', items: [item('Thành viên & quyền', '/thanh-vien', 'users')] }
const FARM_OWNER = {
  label: 'TRANG TRẠI',
  items: [item('Thông tin trại', '/thong-tin-trai', 'building-warehouse'), item('Thành viên & quyền', '/thanh-vien', 'users'), item('Gói dịch vụ', '/goi-dich-vu', 'credit-card'), item('Hỗ trợ', '/ho-tro', 'lifebuoy')],
}
const NAV_TECHNICIAN = [
  { label: 'VẬN HÀNH', items: [item('Trang chủ', '/kt', 'home'), item('Nhắc việc', '/nhac-viec', 'alarm'), item('Thông báo trại', '/thong-bao', 'speakerphone')] },
  { label: 'ĐÀN BÒ', items: [item('Đàn bò', '/cattle', 'zebu-silhouette'), item('Chuồng trại', '/pens', 'fence'), item('Quét QR', '/quet-qr', 'qrcode')] },
  {
    label: 'CHĂM SÓC',
    items: [item('Cân nặng & thể trạng', '/can-nang', 'scale'), item('Tiêm phòng', '/tiem-phong', 'vaccine'), item('Sức khỏe & Điều trị', '/suc-khoe', 'stethoscope'), item('Sinh sản', '/sinh-san', 'dna'), item('Thức ăn', '/thuc-an/hom-nay', 'grain')],
  },
  { label: 'QUẢN TRỊ', items: [item('Danh mục & Tham số', '/danh-muc', 'adjustments')] },
]
export const NAV_GROUPS = [...NAV_COMMON, FARM_OWNER]
export const pageName = (path: string) => NAV_GROUPS.flatMap((g) => g.items).find((i) => i.to === path)?.name

type Shell = {
  initials: string; name: string; role: string; groups: typeof NAV_COMMON; gap: string
  platformRole?: string; search: string; searchTo: string; notifications: string; profile: string
}

const FARM_SEARCH = { search: 'Tìm hồ sơ bò hoặc mã QR...', searchTo: '/cattle', profile: '/tai-khoan' }
const USERS = {
  manager: { initials: '', name: '', role: 'Quản lý', groups: [...NAV_COMMON, FARM_MANAGER], gap: 'mt-[2px]', notifications: '/thong-bao', ...FARM_SEARCH },
  owner: { initials: '', name: '', role: 'Chủ trại', groups: [...NAV_COMMON, FARM_OWNER], gap: 'mt-[3px]', notifications: '/thong-bao-cua-toi', ...FARM_SEARCH },
  technician: { initials: '', name: '', role: 'Kỹ thuật viên', groups: NAV_TECHNICIAN, gap: 'mt-[2px]', notifications: '/thong-bao', ...FARM_SEARCH },
} satisfies Record<string, Shell>

const PLATFORM_PROFILE = '/tai-khoan'
const PLATFORM: Partial<Record<AppRole, Shell>> = {
  CS: {
    initials: '', name: '', role: 'Nhân viên hỗ trợ', gap: 'mt-[3px]', platformRole: 'Nhân viên hỗ trợ · CS',
    search: 'Tìm yêu cầu hỗ trợ, trang trại, người dùng…', searchTo: '/nen-tang/ho-tro', notifications: '/nen-tang/ho-tro/thong-bao', profile: PLATFORM_PROFILE,
    groups: [
      { label: 'HỖ TRỢ', items: [item('Hàng đợi hỗ trợ', '/nen-tang/ho-tro', 'inbox'), item('Yêu cầu được giao', '/nen-tang/ho-tro/duoc-giao', 'ticket'), item('Thông báo hỗ trợ', '/nen-tang/ho-tro/thong-bao', 'bell')] },
    ],
  },
  PM: {
    initials: '', name: '', role: 'Quản lý nền tảng', gap: 'mt-[3px]', platformRole: 'Quản lý nền tảng · PM',
    search: 'Tìm trại, chủ trại, mã đăng ký…', searchTo: '/nen-tang/dich-vu', notifications: '/nen-tang/thong-bao-doi-soat', profile: PLATFORM_PROFILE,
    groups: [
      { label: 'DỊCH VỤ', items: [item('Dịch vụ trang trại', '/nen-tang/dich-vu', 'building-community'), item('Gói đăng ký', '/nen-tang/goi-dang-ky', 'calendar-dollar'), item('Thanh toán & đối soát', '/nen-tang/thanh-toan', 'arrows-exchange'), item('Bảng giá gói', '/nen-tang/bang-gia', 'currency-dong'), item('Yêu cầu nội bộ', '/nen-tang/yeu-cau', 'message-forward')] },
      { label: 'TÀI CHÍNH NỀN TẢNG', items: [item('Biên nhận gói', '/nen-tang/bien-nhan', 'receipt'), item('Thu chi khác', '/nen-tang/thu-chi', 'cash'), item('Báo cáo dòng tiền', '/nen-tang/bao-cao-dong-tien', 'chart-line')] },
      { label: 'KHÁC', items: [item('Thông báo đối soát', '/nen-tang/thong-bao-doi-soat', 'bell'), item('Thông báo hỗ trợ', '/nen-tang/thong-bao-ho-tro', 'bell')] },
    ],
  },
  SA: {
    initials: '', name: '', role: 'Quản trị hệ thống', gap: 'mt-[3px]', platformRole: 'Quản trị hệ thống · SA',
    search: 'Tìm tên, Gmail…', searchTo: '/nen-tang/tai-khoan', notifications: '/nen-tang/thong-bao', profile: PLATFORM_PROFILE,
    groups: [
      { label: 'QUẢN TRỊ HỆ THỐNG', items: [item('Tài khoản người dùng', '/nen-tang/tai-khoan', 'user-cog'), item('Lịch sử audit', '/nen-tang/audit', 'history'), item('Yêu cầu nội bộ', '/nen-tang/yeu-cau', 'message-forward')] },
      { label: 'KHÁC', items: [item('Thông báo', '/nen-tang/thong-bao', 'bell')] },
    ],
  },
}

const initialsOf = (fullName: string) => {
  const words = fullName.trim().split(/\s+/).filter(Boolean)
  if (!words.length) return ''
  const first = words[0].charAt(0)
  return (words.length > 1 ? first + words[words.length - 1].charAt(0) : first).toLocaleUpperCase('vi')
}

// Tab chăm sóc trong hồ sơ bò sáng mục chăm sóc tương ứng thay vì "Đàn bò".
const CARE_TAB_NAV: Record<string, string> = { growth: '/can-nang', vaccine: '/tiem-phong', health: '/suc-khoe', repro: '/sinh-san' }

const EXTRA_ROUTE_TITLES: Record<string, string> = {
  '/thong-bao-cua-toi': 'Thông báo của tôi',
  '/loi-moi': 'Lời mời của trại',
}

function routeDefaultTitle(pathname: string, role?: AppRole) {
  if (EXTRA_ROUTE_TITLES[pathname]) return EXTRA_ROUTE_TITLES[pathname]
  const groups = role && PLATFORM[role]
    ? PLATFORM[role]!.groups
    : role === 'TECHNICIAN'
      ? NAV_TECHNICIAN
      : NAV_GROUPS
  const matched = groups
    .flatMap((g) => g.items)
    .filter((it) => pathname === it.to || pathname.startsWith(`${it.to}/`))
    .sort((a, b) => b.to.length - a.to.length)[0]
  return matched?.name ?? pageName(pathname) ?? ''
}

type PersistentShellHandle = {
  setTitle: (title: string) => void
}

const PersistentShellContext = createContext<PersistentShellHandle | null>(null)

const NAV = 'mx-3.5 mb-px flex h-7 items-center gap-2.5 rounded-xl px-2.5 text-[13px]'

/**
 * Khung trang. Khi chạy trong `PersistentAppShell` (điều hướng thực tế), `<Layout>` chỉ đồng bộ tiêu đề lên shell cố định
 * và render thẳng `{children}` để sidebar + topbar không bao giờ unmount / tải lại. Khi render độc lập (unit test hoặc route
 * ngoài shell), `<Layout>` tự vẽ đầy đủ khung như trước.
 */
export default function Layout({ title, user = 'owner', children }: { title: string; user?: keyof typeof USERS; children: ReactNode }) {
  const shell = useContext(PersistentShellContext)
  const { pathname } = useLocation()
  useEffect(() => {
    if (shell) shell.setTitle(title)
  }, [shell, title, pathname])
  if (shell) return <>{children}</>
  return <FarmPlatformShell title={title} user={user}>{children}</FarmPlatformShell>
}

/**
 * Layout route giữ cố định sidebar + topbar xuyên suốt quá trình chuyển trang; chỉ phần nội dung trong `<main>`
 * (Suspense + Outlet) tải lại khi chuyển route. Trang onboarding transfer và giao diện điện thoại KTV đi thẳng ra `<Outlet />`.
 */
export function PersistentAppShell({ onPreloadRoute }: { onPreloadRoute?: (path: string) => void } = {}) {
  const session = useSession()
  const isMobile = useIsMobileViewport()
  const location = useLocation()
  const pathnameRef = useRef(location.pathname)
  pathnameRef.current = location.pathname
  const [pageTitleState, setPageTitleState] = useState<{ pathname: string; text: string }>({ pathname: '', text: '' })

  const setTitle = useCallback((text: string) => {
    setPageTitleState((prev) => (prev.pathname === pathnameRef.current && prev.text === text ? prev : { pathname: pathnameRef.current, text }))
  }, [])
  const shellHandle = useMemo<PersistentShellHandle>(() => ({ setTitle }), [setTitle])

  const onboardingTransfer = location.pathname.startsWith('/goi-dich-vu/chuyen-khoan/')
    && new URLSearchParams(location.search).get('from') === 'onboarding'
  if ((session?.role === 'TECHNICIAN' && isMobile) || onboardingTransfer) {
    return (
      <Suspense fallback={<div className="p-6"><LoadingBlock /></div>}>
        <Outlet />
      </Suspense>
    )
  }

  const title = pageTitleState.pathname === location.pathname && pageTitleState.text
    ? pageTitleState.text
    : routeDefaultTitle(location.pathname, session?.role)

  return (
    <FarmPlatformShell title={title} onPreloadRoute={onPreloadRoute}>
      <PersistentShellContext.Provider value={shellHandle}>
        <Suspense fallback={<LoadingBlock variant="panel" />}>
          <Outlet />
        </Suspense>
      </PersistentShellContext.Provider>
    </FarmPlatformShell>
  )
}

function FarmPlatformShell({ title, user = 'owner', onPreloadRoute, children }: { title: string; user?: keyof typeof USERS; onPreloadRoute?: (path: string) => void; children: ReactNode }) {
  const session = useSession()
  const isMobile = useIsMobileViewport()
  const navigate = useNavigate()
  const location = useLocation()
  const pathnameRef = useRef(location.pathname)
  pathnameRef.current = location.pathname
  const base: Shell = (session && PLATFORM[session.role]) ?? (session ? USERS[session.role === 'OWNER' ? 'owner' : session.role === 'TECHNICIAN' ? 'technician' : 'manager'] : USERS[user])
  // Outside a session (a page rendered on its own in tests) the demo user of that role stands in; production has none.
  const person = session ?? demoSessionUser(user === 'owner' ? 'OWNER' : user === 'technician' ? 'TECHNICIAN' : 'MANAGER')
  const u: Shell = person ? { ...base, name: person.fullName, initials: initialsOf(person.fullName), role: person.role === 'OWNER' ? 'Chủ trại' : person.role === 'MANAGER' ? 'Quản lý' : person.role === 'TECHNICIAN' ? 'Kỹ thuật viên' : base.role } : base
  const platform = Boolean(u.platformRole)
  const [open, setOpen] = useState(false)
  const [farmMenu, setFarmMenu] = useState(false)
  const farmMenuRef = useRef<HTMLDivElement>(null)
  const farmMenuTriggerRef = useRef<HTMLButtonElement>(null)
  const drawerTriggerRef = useRef<HTMLButtonElement>(null)
  const searchInputRef = useRef<HTMLInputElement>(null)
  const [query, setQuery] = useState('')
  const [overrideState, setOverrideState] = useState<{ pathname: string; text: string | null }>({ pathname: '', text: null })
  const setOverride = useCallback((next: string | null) => {
    setOverrideState({ pathname: pathnameRef.current, text: next })
  }, [])
  const override = overrideState.pathname === location.pathname ? overrideState.text : null
  useEffect(() => {
    const onGlobalKey = (event: KeyboardEvent) => {
      if (event.key !== '/' || event.ctrlKey || event.metaKey || event.altKey) return
      const target = event.target as HTMLElement | null
      if (target && (['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName) || target.isContentEditable)) return
      if (document.querySelector('[role="dialog"]')) return
      const input = searchInputRef.current
      if (!input || input.offsetParent === null) return
      event.preventDefault()
      input.focus()
      input.select()
    }
    window.addEventListener('keydown', onGlobalKey)
    return () => window.removeEventListener('keydown', onGlobalKey)
  }, [])
  useEffect(() => {
    if (!open && !farmMenu) return
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return
      if (farmMenu) {
        setFarmMenu(false)
        farmMenuTriggerRef.current?.focus()
      }
      if (open) {
        setOpen(false)
        drawerTriggerRef.current?.focus()
      }
    }
    const onPointerDown = (event: MouseEvent) => {
      if (farmMenu && farmMenuRef.current && !farmMenuRef.current.contains(event.target as Node)) {
        setFarmMenu(false)
      }
    }
    window.addEventListener('keydown', onKey)
    window.addEventListener('mousedown', onPointerDown)
    return () => {
      window.removeEventListener('keydown', onKey)
      window.removeEventListener('mousedown', onPointerDown)
    }
  }, [open, farmMenu])
  const careNav = !location.pathname.startsWith('/cattle/') ? undefined : location.pathname.includes('/sinh-san/') ? '/sinh-san' : CARE_TAB_NAV[new URLSearchParams(location.search).get('tab') ?? '']
  const lit = (to: string, isActive: boolean) => {
    if (careNav) return to === careNav
    if (session?.role === 'TECHNICIAN' && to === '/thuc-an/hom-nay' && location.pathname.startsWith('/thuc-an')) return true
    return isActive
  }
  const search = (event: FormEvent) => {
    event.preventDefault()
    const text = query.trim()
    navigate(text ? `${u.searchTo}?q=${encodeURIComponent(text)}` : u.searchTo)
  }
  if (session?.role === 'TECHNICIAN' && isMobile) {
    const rawTitle = override ?? title
    const mobileTitle = rawTitle.includes('›') ? rawTitle.split('›').pop()!.trim() : rawTitle
    const mobileBack = location.pathname.startsWith('/thuc-an/')
      ? '/kt/thuc-an'
      : location.pathname.startsWith('/tiem-phong/')
        ? '/tiem-phong'
        : '/kt'
    return (
      <TopbarTitleContext.Provider value={setOverride}>
        <Suspense fallback={<LoadingBlock />}>
          <TechnicianLayout title={mobileTitle} back={mobileBack} wide>
            {children}
          </TechnicianLayout>
        </Suspense>
      </TopbarTitleContext.Provider>
    )
  }
  const switchFarm = (farm: SessionFarm) => {
    setFarmMenu(false)
    if (farm.id === person?.farmId) return
    if (farm.serviceStatus !== 'ACTIVE') {
      navigate('/chon-trai')
      return
    }
    if (!writeCurrentFarmId(farm.id)) {
      navigate('/chon-trai')
      return
    }
    pageLoader.load(farm.role === 'TECHNICIAN' ? '/kt' : '/tong-quan')
  }
  return (
    <TopbarTitleContext.Provider value={setOverride}>
      <div className="min-h-screen overflow-x-clip">
        {open && <div aria-hidden="true" className="fixed inset-0 z-20 bg-black/40 lg:hidden print:hidden" onClick={() => setOpen(false)} />}
        <aside
          aria-label="Thanh điều hướng"
          className={`fixed inset-y-0 left-0 z-30 w-[264px] overflow-hidden bg-side transition-transform motion-reduce:transition-none lg:translate-x-0 print:hidden ${open ? 'translate-x-0' : '-translate-x-full'}`}
        >
          <div className="absolute left-[22px] top-5 flex items-center gap-2.5 text-[19px] font-bold text-white">
            <img src={logo} alt="" className="size-[38px] rounded-[10px] object-cover" />
            BeefCare
          </div>
          {platform && <div className="absolute left-[70px] top-[52px] text-[11px] leading-[14px] text-side-text">Bảng điều khiển nền tảng</div>}
          <nav className="absolute inset-x-0 bottom-0 top-[82px] z-10 overflow-y-auto pb-6">
            {platform && (
              <div className="mb-[18px]">
                <div className="mb-1 h-3.5 px-6 text-[10px] font-semibold leading-[14px] text-side-label">VAI TRÒ NỀN TẢNG</div>
                <div className="mx-3.5 flex h-[29px] items-center rounded-md bg-white/10 px-2.5 text-xs font-semibold text-white">{u.platformRole}</div>
              </div>
            )}
            {u.groups.map((g, i) => (
              <div key={g.label} className={i ? u.gap : ''}>
                <div className="mb-1 h-3.5 px-6 text-[10px] font-semibold leading-[14px] text-side-label">{g.label}</div>
                {g.items.map((it) => (
                  <NavLink
                    key={it.to}
                    to={it.to}
                    // Mục cha cùng tiền tố với mục con (Hàng đợi / Ticket được giao) không được sáng cùng lúc.
                    end={it.to === '/kt' || g.items.some((other) => other !== it && other.to.startsWith(`${it.to}/`))}
                    onMouseEnter={() => onPreloadRoute?.(it.to)}
                    onFocus={() => onPreloadRoute?.(it.to)}
                    onClick={() => setOpen(false)}
                    className={({ isActive }) => `${NAV} ${lit(it.to, isActive) ? 'bg-side-active font-semibold text-white' : 'text-side-text'}`}
                  >
                    {({ isActive }) => (
                      <>
                        <span className={`grid h-5 w-3.5 shrink-0 place-items-center rounded-[7px] ${lit(it.to, isActive) ? 'bg-[#cde9d8] text-side-active' : 'bg-side-item text-[#cde9d8]'}`}>
                          <Icon name={it.icon} size={14} />
                        </span>
                        {it.name}
                      </>
                    )}
                  </NavLink>
                ))}
              </div>
            ))}
          </nav>
          <img src={farm} alt="" className="pointer-events-none absolute bottom-0 left-0 h-[234px] w-[264px] object-cover opacity-[0.72]" />
        </aside>

        <div className="min-h-screen min-w-0 bg-page bg-cover bg-center bg-no-repeat lg:ml-[264px] print:ml-0 print:bg-none! print:bg-white" style={{ backgroundImage: `url(${wave})` }}>
          <header className="flex min-h-[72px] items-center gap-2 bg-white px-4 py-2 lg:gap-3 lg:px-6 xl:gap-4 xl:pl-8 xl:pr-[30px] print:hidden">
            <button ref={drawerTriggerRef} type="button" aria-label="Mở menu" aria-expanded={open} onClick={() => setOpen(true)} className="mr-1 grid size-11 shrink-0 cursor-pointer place-items-center rounded-lg border border-field text-brand-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand lg:hidden">
              <span aria-hidden="true" className="flex flex-col gap-[5px]"><span className="h-0.5 w-5 rounded bg-current" /><span className="h-0.5 w-5 rounded bg-current" /><span className="h-0.5 w-5 rounded bg-current" /></span>
            </button>
            <div title={override || title} className="min-w-0 flex-1 wrap-anywhere text-sm font-bold leading-tight text-ink lg:truncate lg:wrap-normal">{override || title}</div>
            {!platform && (
              <div ref={farmMenuRef} className="relative shrink-0">
                <button
                  ref={farmMenuTriggerRef}
                  type="button"
                  aria-haspopup="menu"
                  aria-expanded={farmMenu}
                  title={person?.farmName ?? 'Chọn trại'}
                  onClick={() => setFarmMenu((value) => !value)}
                  onKeyDown={(event) => {
                    if (event.key === 'ArrowDown' && !farmMenu) {
                      event.preventDefault()
                      setFarmMenu(true)
                      requestAnimationFrame(() => farmMenuRef.current?.querySelector<HTMLElement>('[role="menuitem"]')?.focus())
                    }
                  }}
                  className="flex h-[46px] w-[132px] cursor-pointer items-center gap-1 rounded-xl border border-field bg-white px-[13px] text-left text-[13px] font-bold text-brand-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand sm:w-[175px] lg:w-[195px] xl:w-[210px]"
                >
                  <span className="min-w-0 flex-1 truncate">{person?.farmName ?? 'Chọn trại'}</span>
                  <Icon name="chevron-down" size={14} />
                </button>
                {farmMenu && (
                  <div role="menu" onKeyDown={handleMenuArrowKey} className="absolute right-0 top-[52px] z-40 w-[260px] rounded-xl border border-field bg-white py-1 shadow-lg">
                    {session?.farms?.map((farm) => (
                      <button
                        key={farm.id}
                        type="button"
                        role="menuitem"
                        onClick={() => switchFarm(farm)}
                        className={`flex w-full items-center justify-between px-3 py-2 text-left text-sm hover:bg-page ${farm.id === person?.farmId ? 'bg-page font-semibold text-brand-dark' : 'text-ink'}`}
                      >
                        <span className="min-w-0 truncate">{farm.name}</span>
                        {farm.id === person?.farmId && <span className="ml-2 shrink-0 text-xs text-brand">Đang chọn</span>}
                      </button>
                    ))}
                    <Link
                      to="/chon-trai"
                      role="menuitem"
                      onClick={() => setFarmMenu(false)}
                      className="block border-t border-field px-3 py-2 text-sm font-semibold text-brand no-underline hover:bg-page"
                    >
                      Quản lý trang trại
                    </Link>
                  </div>
                )}
              </div>
            )}
            <form role="search" onSubmit={search} className={`hidden h-[46px] shrink-0 items-center gap-2 rounded-xl border border-field bg-page px-[13px] text-[13px] text-subtle focus-within:border-brand focus-within:ring-2 focus-within:ring-brand/25 lg:flex ${platform ? 'w-[320px] xl:w-[500px]' : 'w-[225px] xl:w-[278px]'}`}>
              <Icon name="search" />
              <input ref={searchInputRef} aria-label={u.search} aria-keyshortcuts="/" value={query} onChange={(event) => setQuery(event.target.value)} placeholder={u.search} className="min-w-0 flex-1 bg-transparent text-ink outline-none placeholder:text-subtle" />
            </form>
            <Link to={u.notifications} aria-label="Thông báo" className="grid size-9 shrink-0 place-items-center rounded-full bg-surface-soft text-brand focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand">
              <Icon name="bell" size={18} />
            </Link>
            <AccountMenu fallbackName={u.name} fallbackInitials={u.initials} fallbackRole={u.role} />
          </header>
          {/* @container: lưới Bento đo theo vùng nội dung sau sidebar (docs/BeefCare-Bento-Grid.md §2), không theo màn hình. */}
          <main className="@container flex w-full min-w-0 flex-col gap-5 px-4 pb-10 pt-6 sm:px-6 lg:px-8">{isAccessDeniedState(location.state) && <div role="alert" data-code="MSG-COM-01" className="rounded-xl bg-err-bg px-4 py-3 text-[13px] text-err-fg">{ACCESS_DENIED_MESSAGE}</div>}{children}</main>
        </div>
      </div>
    </TopbarTitleContext.Provider>
  )
}
