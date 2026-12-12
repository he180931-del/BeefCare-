import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, useLocation } from 'react-router-dom'
import AppRoutes from '../../../src/app/routes/AppRoutes'
import { SessionContext, type Session } from '../../../src/app/session/sessionContext'
import { CURRENT_FARM_KEY } from '../../../src/app/session/currentFarm'

function Where() {
  const location = useLocation()
  return <output data-testid="where">{`${location.pathname}${location.search}`}</output>
}

const technicianSession: Session = {
  role: 'TECHNICIAN',
  fullName: 'Hoàng Văn Nam',
  email: 'technician@beefcare.local',
  farmId: 1,
  farmName: 'Trại bò Yên Bài – Ba Vì',
  ownerRegistrationCompleted: true,
  platformRole: null,
  activeFarmCount: 1,
  farms: [{ id: 1, name: 'Trại bò Yên Bài – Ba Vì', role: 'TECHNICIAN', serviceStatus: 'ACTIVE' }],
  farmRoles: { 1: 'TECHNICIAN' },
  logout: async () => undefined,
}

let originalMatchMedia: PropertyDescriptor | undefined

function mockViewport(mobile: boolean) {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    value: (query: string) => ({
      matches: mobile && query.includes('max-width: 1023px'),
      media: query,
      onchange: null,
      addEventListener: () => {},
      removeEventListener: () => {},
      addListener: () => {},
      removeListener: () => {},
      dispatchEvent: () => false,
    }),
  })
}

function renderTechnicianApp(path: string) {
  return render(
    <SessionContext.Provider value={technicianSession}>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes />
        <Where />
      </MemoryRouter>
    </SessionContext.Provider>,
  )
}

beforeEach(() => {
  originalMatchMedia = Object.getOwnPropertyDescriptor(window, 'matchMedia')
  sessionStorage.setItem(CURRENT_FARM_KEY, '1')
})

afterEach(() => {
  sessionStorage.clear()
  if (originalMatchMedia) Object.defineProperty(window, 'matchMedia', originalMatchMedia)
  else Reflect.deleteProperty(window, 'matchMedia')
})

describe('Technician adaptive desktop UI', () => {
  it('renders FarmPlatformLayout sidebar with only permitted links on /kt', async () => {
    mockViewport(false)
    renderTechnicianApp('/kt')

    expect(await screen.findByRole('heading', { name: 'Chào Nam' }, { timeout: 4000 })).toBeInTheDocument()
    const sidebar = document.querySelector('aside')
    expect(sidebar).not.toBeNull()
    const navLinks = within(sidebar as HTMLElement).getAllByRole('link').map((link) => link.getAttribute('href'))
    expect(navLinks).toEqual([
      '/kt',
      '/nhac-viec',
      '/thong-bao',
      '/cattle',
      '/pens',
      '/quet-qr',
      '/can-nang',
      '/tiem-phong',
      '/suc-khoe',
      '/sinh-san',
      '/thuc-an/hom-nay',
      '/danh-muc',
    ])

    expect(within(sidebar as HTMLElement).queryByText('Tổng quan')).not.toBeInTheDocument()
    expect(within(sidebar as HTMLElement).queryByText('Nhập đàn')).not.toBeInTheDocument()
    expect(within(sidebar as HTMLElement).queryByText('Xuất đàn')).not.toBeInTheDocument()
    expect(within(sidebar as HTMLElement).queryByText('Thành viên & quyền')).not.toBeInTheDocument()
    expect(within(sidebar as HTMLElement).queryByText('Gói dịch vụ')).not.toBeInTheDocument()
    expect(screen.queryByRole('navigation', { name: 'Điều hướng chính' })).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Tra cứu nhanh' })).not.toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Mở nhanh hồ sơ bò' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Hoàng Văn Nam, Kỹ thuật viên' })).toBeInTheDocument()
  })

  it('renders 2-column Bento layout on /quet-qr desktop', async () => {
    mockViewport(false)
    renderTechnicianApp('/quet-qr')

    expect(await screen.findByRole('heading', { name: 'Quét thẻ tai QR' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Quét hoặc nhập mã' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Kết quả tra cứu' })).toBeInTheDocument()
  })

  it.each([
    ['/kt/nhac-viec', '/nhac-viec'],
    ['/kt/dan-bo/BC-000125?tab=repro', '/cattle/BC-000125?tab=repro'],
    ['/kt/thong-bao', '/thong-bao'],
    ['/kt/sinh-san', '/sinh-san'],
    ['/kt/thuc-an', '/thuc-an/hom-nay'],
  ])('redirects legacy mobile route %s to shared desktop route %s', async (from, to) => {
    mockViewport(false)
    renderTechnicianApp(from)

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent(to))
    await waitFor(() => expect(document.querySelector('aside')).not.toBeNull(), { timeout: 4000 })
  })

  it('shows read-only rations and only 3 allowed feed tabs on /thuc-an/khau-phan', async () => {
    mockViewport(false)
    renderTechnicianApp('/thuc-an/khau-phan')

    expect(await screen.findByRole('heading', { name: 'Khẩu phần' })).toBeInTheDocument()
    const tablist = screen.getByRole('tablist', { name: 'Các màn hình quản lý thức ăn' })
    const tabLabels = within(tablist).getAllByRole('tab').map((tab) => tab.textContent)
    expect(tabLabels).toEqual(['Khẩu phần hôm nay', 'Khẩu phần', 'Nhật ký cho ăn'])
    expect(screen.queryByRole('button', { name: /Tạo khẩu phần/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^Sửa / })).not.toBeInTheDocument()
  })

  it('shows only received announcements tab on /thong-bao', async () => {
    mockViewport(false)
    renderTechnicianApp('/thong-bao')

    expect(await screen.findByRole('heading', { name: 'Thông báo trại' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Soạn thông báo' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Tôi đã viết/ })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Bản nháp/ })).not.toBeInTheDocument()
  })

  it.each([
    '/tong-quan',
    '/herd-entry',
    '/thanh-vien',
    '/thuc-an',
    '/thuc-an/khau-phan/moi',
  ])('redirects blocked route %s back to /kt for Technician', async (blockedPath) => {
    mockViewport(false)
    renderTechnicianApp(blockedPath)

    await waitFor(() => expect(screen.getByTestId('where')).toHaveTextContent('/kt'))
  })

  it.each([
    ['/thong-bao/moi', 'Bạn không có quyền thực hiện thao tác này.'],
    ['/tiem-phong/quan-ly', /Chỉ Chủ trại và Quản lý mới thực hiện được thao tác này/],
  ])('denies write sub-route %s for Technician with permission message', async (writePath, message) => {
    mockViewport(false)
    renderTechnicianApp(writePath)

    expect(await screen.findByText(message)).toBeInTheDocument()
  })
})

describe('Technician adaptive mobile UI preservation', () => {
  it.each([
    ['/kt', 'Chào Nam'],
    ['/cattle', 'Đàn bò'],
    ['/nhac-viec', 'Nhắc việc'],
    ['/thong-bao', 'Thông báo trại'],
    ['/sinh-san', 'Sinh sản'],
    ['/thuc-an/hom-nay', 'Khẩu phần hôm nay'],
    ['/thuc-an/khau-phan', 'Khẩu phần'],
    ['/thuc-an/nhat-ky', 'Nhật ký cho ăn'],
    ['/can-nang', 'Tăng trưởng & BCS'],
    ['/suc-khoe', 'Sức khỏe & Điều trị'],
    ['/tiem-phong', 'Tiêm phòng'],
    ['/pens', 'Chuồng trại'],
    ['/danh-muc', 'Danh mục trại'],
  ])('renders TechnicianLayout with bottom nav on mobile for %s', async (path, heading) => {
    mockViewport(true)
    renderTechnicianApp(path)

    expect((await screen.findAllByRole('heading', { name: heading })).length).toBeGreaterThan(0)
    expect(screen.getByRole('navigation', { name: 'Điều hướng chính' })).toBeInTheDocument()
    expect(document.querySelector('aside')).toBeNull()
  })
})
