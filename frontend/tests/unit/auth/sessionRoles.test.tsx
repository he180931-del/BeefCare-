import { afterEach, describe, expect, it } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import Layout from '../../../src/app/layouts/FarmPlatformLayout'
import { createMockAuthClient } from '../../../src/features/authentication/data/mockAuthClient'
import { demoUserFor, DEMO_USERS } from '../../../src/features/authentication/data/demoUsers'
import { HomeRedirect, RoleGate, canRecordCare, type AppRole } from '../../../src/features/authorization'
import { markOwnerRegistrationCompleted } from '../../../src/app/session/sessionContext'
import { isStaleFarmSelection } from '../../../src/app/session/SessionProvider'
import { sessionFromProfile } from '../../../src/app/session/sessionProfile'
import { homePathForSession, needsOwnerRegistration } from '../../../src/features/authorization/roles'
import { roleInFarm } from '../../../src/app/session/sessionContext'
import { SessionContext, type Session } from '../../../src/app/session/sessionContext'
import { clearCurrentFarmId, readCurrentFarmId, writeCurrentFarmId } from '../../../src/app/session/currentFarm'

afterEach(() => clearCurrentFarmId())

const sessionFor = (role: AppRole): Session => ({
  role, fullName: 'Nguyễn Văn Hùng', email: 'x@beefcare.local', farmId: 1, farmName: 'Trại thử nghiệm',
  ownerRegistrationCompleted: true, platformRole: null, activeFarmCount: 2,
  farms: [
    { id: 1, name: 'Trại thử nghiệm', role: 'OWNER', serviceStatus: 'ACTIVE' },
    { id: 2, name: 'Trại thứ hai', role: 'MANAGER', serviceStatus: 'ACTIVE' },
  ],
  logout: async () => undefined,
})

const profileForCurrentTab = (value: unknown) => sessionFromProfile(value, readCurrentFarmId())

const withSession = (role: AppRole, path: string, element: React.ReactElement) => render(
  <SessionContext.Provider value={sessionFor(role)}>
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/" element={<HomeRedirect />} />
        <Route path="/tong-quan" element={element} />
        <Route path="/kt" element={<div>Trang kỹ thuật viên</div>} />
        <Route path="/nen-tang/ho-tro" element={<div>Trang CS</div>} />
        <Route path="/nen-tang/dich-vu" element={<div>Trang PM</div>} />
        <Route path="/nen-tang/tai-khoan" element={<div>Trang SA</div>} />
        <Route path="/owner-registration" element={<div>Hoàn tất Owner</div>} />
        <Route path="/chon-trai" element={<div>Chọn trại</div>} />
      </Routes>
    </MemoryRouter>
  </SessionContext.Provider>,
)

describe('session from the backend profile', () => {
  it('keeps the server account id for authorization checks', () => {
    expect(profileForCurrentTab({ id: 47, fullName: 'CS thật', email: 'cs@x', platformRole: 'CS', farms: [] })).toMatchObject({ id: 47, role: 'CS' })
  })

  it('marks the in-memory session complete after owner registration succeeds', () => {
    expect(markOwnerRegistrationCompleted({ ...sessionFor('OWNER'), ownerRegistrationCompleted: false })).toMatchObject({ ownerRegistrationCompleted: true })
  })

  it('prefers the platform role over any farm role', () => {
    const session = profileForCurrentTab({ fullName: 'Đỗ Minh Quân', email: 'pm@x', platformRole: 'PM', farms: [{ farmId: 9, farmName: 'A', role: 'OWNER' }] })
    expect(session.role).toBe('PM')
  })

  it('uses the role in the farm and keeps the numeric farm id', () => {
    const session = profileForCurrentTab({ fullName: 'Mai', email: 'm@x', platformRole: null, farms: [{ farmId: 1, farmName: 'Trại A', role: 'TECHNICIAN' }] })
    expect(session).toMatchObject({ role: 'TECHNICIAN', farmId: 1, farmName: 'Trại A' })
  })

  it('uses the farm selected on this device when the account has several farms', () => {
    writeCurrentFarmId(9)
    const session = profileForCurrentTab({ fullName: 'Mai', email: 'm@x', platformRole: null, farms: [
      { farmId: 1, farmName: 'Trại A', role: 'OWNER', serviceStatus: 'ACTIVE' },
      { farmId: 9, farmName: 'Trại B', role: 'TECHNICIAN', serviceStatus: 'ACTIVE' },
    ] })
    expect(session).toMatchObject({ role: 'TECHNICIAN', farmId: 9, farmName: 'Trại B', activeFarmCount: 2 })
  })

  it('names no farm while the tab has not entered one, and routes by the strongest farm role', () => {
    sessionStorage.clear()
    const session = profileForCurrentTab({ fullName: 'Mai', email: 'm@x', platformRole: null, farms: [
      { farmId: 1, farmName: 'Trại A', role: 'TECHNICIAN', serviceStatus: 'ACTIVE' },
      { farmId: 9, farmName: 'Trại B', role: 'OWNER', serviceStatus: 'ACTIVE' },
    ] })
    expect(session).toMatchObject({ role: 'OWNER', farmId: null, farmName: null, farmCount: 2, activeFarmCount: 2 })
  })

  it('does not send an invited member without a farm in the tab to owner registration (D28)', () => {
    sessionStorage.clear()
    const session = profileForCurrentTab({ fullName: 'Lan', email: 'l@x', ownerRegistrationCompleted: false, platformRole: null, farms: [
      { farmId: 3, farmName: 'Trại C', role: 'MANAGER', serviceStatus: 'SUSPENDED' },
    ] })
    expect(session).toMatchObject({ role: 'MANAGER', farmId: null, farmCount: 1 })
    expect(needsOwnerRegistration(session)).toBe(false)
  })

  it('keeps the role in each farm, so a page naming its farm checks the role there', () => {
    sessionStorage.setItem('beefcare.currentFarmId', '1')
    const session = profileForCurrentTab({ fullName: 'Mai', email: 'm@x', platformRole: null, farms: [
      { farmId: 1, farmName: 'Trại A', role: 'OWNER', serviceStatus: 'ACTIVE' },
      { farmId: 9, farmName: 'Trại B', role: 'MANAGER', serviceStatus: 'SUSPENDED' },
    ] })
    expect(session.farmRoles).toEqual({ 1: 'OWNER', 9: 'MANAGER' })
    expect(roleInFarm(session, 9)).toBe('MANAGER')
    expect(roleInFarm(session, null)).toBe('OWNER')
    expect(roleInFarm(session, 42)).toBe('OWNER')
  })

  it('treats an account with no farm as an owner still onboarding', () => {
    expect(profileForCurrentTab({ fullName: 'Mới', email: 'n@x', platformRole: null, farms: [] })).toMatchObject({ role: 'OWNER', farmId: null, farmName: null })
  })

  it('keeps owner completion and active-farm facts from the server profile', () => {
    const session = profileForCurrentTab({ fullName: 'Mới', email: 'moi@x', ownerRegistrationCompleted: false, platformRole: null, farms: [{ farmId: 8, farmName: 'Chờ thanh toán', role: 'OWNER', serviceStatus: 'PENDING_PAYMENT' }] })
    expect(session).toMatchObject({ ownerRegistrationCompleted: false, activeFarmCount: 0 })
  })

  it('maps a platform role ahead of every farm role while keeping its farm-role map', () => {
    const session = profileForCurrentTab({ fullName: 'Hỗ trợ', email: 'cs@x', platformRole: 'CS', farms: [
      { farmId: 4, farmName: 'Trại A', role: 'OWNER', serviceStatus: 'ACTIVE' },
      { farmId: 8, farmName: 'Trại B', role: 'TECHNICIAN', serviceStatus: 'ACTIVE' },
    ] })

    expect(session).toMatchObject({ role: 'CS', platformRole: 'CS', farmId: null, farmName: null, farmRoles: { 4: 'OWNER', 8: 'TECHNICIAN' } })
  })

  it('maps the selected tab farm, including its role and numeric id, from a multi-farm profile', () => {
    writeCurrentFarmId(8)
    const session = profileForCurrentTab({ fullName: 'Mai', email: 'm@x', platformRole: null, farms: [
      { farmId: 4, farmName: 'Trại A', role: 'OWNER', serviceStatus: 'ACTIVE' },
      { farmId: 8, farmName: 'Trại B', role: 'MANAGER', serviceStatus: 'ACTIVE' },
    ] })

    expect(session).toMatchObject({ role: 'MANAGER', farmId: 8, farmName: 'Trại B', activeFarmCount: 2, farmRoles: { 4: 'OWNER', 8: 'MANAGER' } })
  })

  it('normalizes the explicitly injected selected farm without reading tab storage', () => {
    writeCurrentFarmId(4)
    const session = sessionFromProfile({ fullName: 'Mai', email: 'm@x', platformRole: null, farms: [
      { farmId: 4, farmName: 'Trại A', role: 'OWNER', serviceStatus: 'ACTIVE' },
      { farmId: 8, farmName: 'Trại B', role: 'MANAGER', serviceStatus: 'ACTIVE' },
    ] }, 8)

    expect(session).toMatchObject({ role: 'MANAGER', farmId: 8, farmName: 'Trại B' })
  })

  it('uses strongest farm-role priority without naming a farm until the tab selects one', () => {
    sessionStorage.clear()
    const session = profileForCurrentTab({ fullName: 'Mai', email: 'm@x', platformRole: null, farms: [
      { farmId: 1, farmName: 'Kỹ thuật', role: 'TECHNICIAN', serviceStatus: 'ACTIVE' },
      { farmId: 2, farmName: 'Quản lý', role: 'MANAGER', serviceStatus: 'ACTIVE' },
      { farmId: 3, farmName: 'Chủ trại', role: 'OWNER', serviceStatus: 'ACTIVE' },
    ] })

    expect(session).toMatchObject({ role: 'OWNER', farmId: null, farmName: null, farmRoles: { 1: 'TECHNICIAN', 2: 'MANAGER', 3: 'OWNER' } })
  })

  it('normalizes an explicit null selected farm with the existing strongest-role fallback', () => {
    const session = sessionFromProfile({ fullName: 'Mai', email: 'm@x', platformRole: null, farms: [
      { farmId: 1, farmName: 'Kỹ thuật', role: 'TECHNICIAN', serviceStatus: 'ACTIVE' },
      { farmId: 2, farmName: 'Quản lý', role: 'MANAGER', serviceStatus: 'ACTIVE' },
      { farmId: 3, farmName: 'Chủ trại', role: 'OWNER', serviceStatus: 'ACTIVE' },
    ] }, null)

    expect(session).toMatchObject({ role: 'OWNER', farmId: null, farmName: null })
  })

  it('falls back to owner facts for unknown server roles while preserving profile counts and owner completion', () => {
    const session = sessionFromProfile({
      fullName: 'Mới', email: 'new@x', ownerRegistrationCompleted: true, platformRole: 'UNKNOWN', farms: [
        { farmId: 6, farmName: 'Trại lạ', role: 'UNKNOWN', serviceStatus: 'ACTIVE' },
        { farmId: 7, farmName: 'Trại tạm', role: 'UNKNOWN', serviceStatus: 'SUSPENDED' },
      ],
    }, null)

    expect(session).toMatchObject({
      role: 'OWNER', platformRole: null, farmId: null, farmName: null,
      activeFarmCount: 1, farmCount: 2, ownerRegistrationCompleted: true, farmRoles: {},
    })
  })

  it.each([
    ['MANAGER', '/tong-quan'],
    ['TECHNICIAN', '/kt'],
  ] as const)('keeps an invited %s out of owner onboarding when the profile has a farm', (role, homePath) => {
    const session = profileForCurrentTab({ fullName: 'Được mời', email: 'invite@x', ownerRegistrationCompleted: false, platformRole: null, farms: [
      { farmId: 7, farmName: 'Trại mời', role, serviceStatus: 'ACTIVE' },
    ] })

    expect(needsOwnerRegistration(session)).toBe(false)
    expect(homePathForSession(session)).toBe(homePath)
  })

  it('defaults a farm-less, non-platform account to an owner who must complete onboarding', () => {
    const session = profileForCurrentTab({ fullName: 'Mới', email: 'new@x', ownerRegistrationCompleted: false, platformRole: null, farms: [] })

    expect(session).toMatchObject({ role: 'OWNER', farmId: null, farmName: null, farmCount: 0 })
    expect(needsOwnerRegistration(session)).toBe(true)
    expect(homePathForSession(session)).toBe('/owner-registration')
  })

  it('detects only a selected farm that disappears from the returned profile as stale', () => {
    const profile = { farms: [
      { farmId: 4, farmName: 'Trại A', role: 'OWNER', serviceStatus: 'ACTIVE' },
      { farmId: 8, farmName: 'Trại B', role: 'MANAGER', serviceStatus: 'ACTIVE' },
    ] }

    expect(isStaleFarmSelection(profile, 8)).toBe(false)
    expect(isStaleFarmSelection(profile, 99)).toBe(true)
    expect(isStaleFarmSelection(profile, null)).toBe(false)
  })
})

describe('role navigation', () => {
  // A tab that has not entered a farm yet; the cases about an entered farm write one themselves.
  beforeEach(() => sessionStorage.clear())

  it.each([
    ['OWNER', 'Chọn trại'],
    ['MANAGER', 'Chọn trại'],
    ['TECHNICIAN', 'Chọn trại'],
    ['CS', 'Trang CS'],
    ['PM', 'Trang PM'],
    ['SA', 'Trang SA'],
  ] as const)('sends %s through its correct landing route from /', (role, text) => {
    withSession(role, '/', <div>Trang chủ trại</div>)
    expect(screen.getByText(text)).toBeInTheDocument()
  })

  it.each([
    ['OWNER', 'Trang chủ trại'],
    ['MANAGER', 'Trang chủ trại'],
    ['TECHNICIAN', 'Trang kỹ thuật viên'],
  ] as const)('opens the selected farm home for %s', (role, text) => {
    writeCurrentFarmId(1)
    withSession(role, '/', <div>Trang chủ trại</div>)
    expect(screen.getByText(text)).toBeInTheDocument()
  })

  it('sends an account with no farm and no platform role to owner registration (UC-FE01-02 AF4)', () => {
    const session = { ...sessionFor('OWNER'), farmId: null, farmName: null, activeFarmCount: 0, ownerRegistrationCompleted: false }
    render(<SessionContext.Provider value={session}><MemoryRouter initialEntries={['/']}><Routes><Route path="/" element={<HomeRedirect />} /><Route path="/owner-registration" element={<div>Hoàn tất Owner</div>} /></Routes></MemoryRouter></SessionContext.Provider>)
    expect(screen.getByText('Hoàn tất Owner')).toBeInTheDocument()
  })

  it.each([
    ['MANAGER', 'Trang chủ trại', null],
    ['TECHNICIAN', 'Trang kỹ thuật viên', null],
    ['PM', 'Trang PM', 'PM'],
  ] as const)('lets a %s with an unfinished owner profile reach their own home (D28)', (role, text, platformRole) => {
    writeCurrentFarmId(1)
    const session = { ...sessionFor(role), platformRole, ownerRegistrationCompleted: false }
    render(<SessionContext.Provider value={session}><MemoryRouter initialEntries={['/']}><Routes><Route path="/" element={<HomeRedirect />} /><Route path="/tong-quan" element={<RoleGate allow={['OWNER', 'MANAGER']}><div>Trang chủ trại</div></RoleGate>} /><Route path="/kt" element={<RoleGate allow={['TECHNICIAN']}><div>Trang kỹ thuật viên</div></RoleGate>} /><Route path="/nen-tang/dich-vu" element={<div>Trang PM</div>} /><Route path="/owner-registration" element={<div>Hoàn tất Owner</div>} /></Routes></MemoryRouter></SessionContext.Provider>)
    expect(screen.getByText(text)).toBeInTheDocument()
    expect(screen.queryByText('Hoàn tất Owner')).not.toBeInTheDocument()
  })

  it('keeps an incomplete owner without any farm out of a directly requested farm screen', () => {
    const session = { ...sessionFor('OWNER'), farmId: null, farmName: null, activeFarmCount: 0, ownerRegistrationCompleted: false }
    render(<SessionContext.Provider value={session}><MemoryRouter initialEntries={['/tong-quan']}><Routes><Route path="/tong-quan" element={<RoleGate allow={['OWNER', 'MANAGER']}><div>Bí mật</div></RoleGate>} /><Route path="/owner-registration" element={<div>Hoàn tất Owner</div>} /></Routes></MemoryRouter></SessionContext.Provider>)
    expect(screen.queryByText('Bí mật')).not.toBeInTheDocument()
    expect(screen.getByText('Hoàn tất Owner')).toBeInTheDocument()
  })

  it('opens farm selection when there is not exactly one active farm', () => {
    const session = { ...sessionFor('OWNER'), activeFarmCount: 2 }
    render(<SessionContext.Provider value={session}><MemoryRouter initialEntries={['/']}><Routes><Route path="/" element={<HomeRedirect />} /><Route path="/chon-trai" element={<div>Chọn trại</div>} /></Routes></MemoryRouter></SessionContext.Provider>)
    expect(screen.getByText('Chọn trại')).toBeInTheDocument()
  })

  it.each([
    ['TECHNICIAN', 'Trang kỹ thuật viên'],
    ['PM', 'Trang PM'],
  ] as const)('redirects %s away from a farm desk screen', (role, text) => {
    withSession(role, '/tong-quan', <RoleGate allow={['OWNER', 'MANAGER']}><div>Bí mật</div></RoleGate>)
    expect(screen.queryByText('Bí mật')).not.toBeInTheDocument()
    expect(screen.getByText(text)).toBeInTheDocument()
  })

  it('TC-21-06: a platform role typing another role\'s URL lands on its home with MSG-COM-01', () => {
    render(
      <SessionContext.Provider value={sessionFor('CS')}>
        <MemoryRouter initialEntries={['/nen-tang/bien-nhan']}>
          <Routes>
            <Route path="/nen-tang/bien-nhan" element={<RoleGate allow={['PM']}><div>Biên nhận gói</div></RoleGate>} />
            <Route path="/nen-tang/ho-tro" element={<Layout title="Hàng đợi hỗ trợ"><div>Trang CS</div></Layout>} />
          </Routes>
        </MemoryRouter>
      </SessionContext.Provider>,
    )
    expect(screen.queryByText('Biên nhận gói')).not.toBeInTheDocument()
    expect(screen.getByText('Trang CS')).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('Bạn không có quyền thực hiện thao tác này.')
  })

  it('redirects a platform role to its own home without MSG-COM-01 right after sign-in from a previous session URL', () => {
    render(
      <SessionContext.Provider value={sessionFor('PM')}>
        <MemoryRouter initialEntries={[{ pathname: '/nen-tang/ho-tro/TK-1029', state: { fromSignIn: true } }]}>
          <Routes>
            <Route path="/nen-tang/ho-tro/:id" element={<RoleGate allow={['CS']}><div>Ticket CS</div></RoleGate>} />
            <Route path="/nen-tang/dich-vu" element={<Layout title="Dịch vụ trang trại"><div>Trang PM</div></Layout>} />
          </Routes>
        </MemoryRouter>
      </SessionContext.Provider>,
    )
    expect(screen.queryByText('Ticket CS')).not.toBeInTheDocument()
    expect(screen.getByText('Trang PM')).toBeInTheDocument()
    expect(screen.queryByText('Bạn không có quyền thực hiện thao tác này.')).not.toBeInTheDocument()
  })

  it('keeps the plain redirect, without MSG-COM-01, for a farm role', () => {
    withSession('TECHNICIAN', '/tong-quan', <RoleGate allow={['OWNER', 'MANAGER']}><div>Bí mật</div></RoleGate>)
    expect(screen.getByText('Trang kỹ thuật viên')).toBeInTheDocument()
    expect(screen.queryByText('Bạn không có quyền thực hiện thao tác này.')).not.toBeInTheDocument()
  })

  it('does not restrict a screen rendered outside a session', () => {
    render(<MemoryRouter><RoleGate allow={['SA']}><div>Nội dung</div></RoleGate></MemoryRouter>)
    expect(screen.getByText('Nội dung')).toBeInTheDocument()
  })
})

describe('shell menu by role', () => {
  const shell = (role: AppRole) => withSession(role, '/tong-quan', <Layout title="Tiêu đề"><div>Nội dung</div></Layout>)

  it('shows the owner-only farm items to the owner', () => {
    shell('OWNER')
    expect(screen.getByRole('link', { name: 'Gói dịch vụ' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Thông tin trại' })).toBeInTheDocument()
  })

  it('hides subscription and support from the manager', () => {
    shell('MANAGER')
    expect(screen.queryByRole('link', { name: 'Gói dịch vụ' })).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Thành viên & quyền' })).toBeInTheDocument()
  })

  it('gives platform roles their own menu without a farm selector', () => {
    shell('PM')
    expect(screen.getByRole('link', { name: 'Bảng giá gói' })).toBeInTheDocument()
    expect(screen.getByText('Quản lý nền tảng · PM')).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Đàn bò' })).not.toBeInTheDocument()
    expect(screen.queryByText('Trại thử nghiệm')).not.toBeInTheDocument()
  })

  it('shows the CS role in Vietnamese', () => {
    shell('CS')
    expect(screen.getByText('Nhân viên hỗ trợ · CS')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Nguyễn Văn Hùng, Nhân viên hỗ trợ' })).toBeInTheDocument()
  })

  it('takes the display name and initials from the session', () => {
    shell('OWNER')
    expect(screen.getByText('Nguyễn Văn Hùng')).toBeInTheDocument()
    expect(screen.getByText('NH')).toBeInTheDocument()
    expect(screen.getByText('Trại thử nghiệm')).toBeInTheDocument()
  })

  it('opens the farm switcher with the farms from the session', async () => {
    shell('OWNER')
    const trigger = screen.getByRole('button', { name: 'Trại thử nghiệm' })
    fireEvent.click(trigger)
    expect(screen.getByRole('menu')).toBeInTheDocument()
    expect(screen.getByRole('menuitem', { name: 'Trại thứ hai' })).toBeInTheDocument()
    expect(screen.getByRole('menuitem', { name: 'Quản lý trang trại' })).toHaveAttribute('href', '/chon-trai')
  })
})

describe('mock sign-in', () => {
  it('has one demo account for each role', () => {
    expect(DEMO_USERS.map((user) => user.role).sort()).toEqual(['CS', 'MANAGER', 'OWNER', 'PM', 'SA', 'TECHNICIAN'])
  })

  it.each([
    ['cs@beefcare.local', '/nen-tang/ho-tro'],
    ['pm@beefcare.local', '/nen-tang/dich-vu'],
    ['sa@beefcare.local', '/nen-tang/tai-khoan'],
  ] as const)('never sends platform demo account %s to owner registration', (email, homePath) => {
    const user = demoUserFor(email)
    expect(needsOwnerRegistration(user)).toBe(false)
    expect(homePathForSession(user)).toBe(homePath)
  })

  it('keeps the chosen account across a reload and forgets it on sign-out', async () => {
    await createMockAuthClient().login('pm@beefcare.local', 'mock-demo')
    const afterReload = createMockAuthClient()
    expect(await afterReload.isAuthenticated()).toBe(true)
    expect(demoUserFor(sessionStorage.getItem('beefcare:mock-user')).role).toBe('PM')
    await afterReload.logout()
    expect(await createMockAuthClient().isAuthenticated()).toBe(false)
  })

  it('rejects an empty password', async () => {
    await expect(createMockAuthClient().login('owner@beefcare.local', '')).rejects.toThrow('Email hoặc mật khẩu chưa chính xác.')
  })
})

describe('care recording permission (GBR-08, GBR-102, D41)', () => {
  it('lets the Owner and a Manager record care, never a Technician or platform staff', () => {
    expect((['OWNER', 'MANAGER', 'TECHNICIAN', 'CS', 'PM', 'SA'] as const).map(canRecordCare)).toEqual([true, true, false, false, false, false])
    expect(canRecordCare(undefined)).toBe(false)
  })
})
