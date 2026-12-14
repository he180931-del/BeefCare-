import type { ReactNode } from 'react'
import { describe, expect, it, vi, beforeEach } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { SessionContext, type Session } from '../../../src/app/session/sessionContext'
import { initials } from '../../../src/features/platform-support/domain/supportRules'
import LegalPage from '../../../src/features/authentication/pages/LegalPage'
import OverviewTab from '../../../src/features/cattle/components/OverviewTab'
import { mapBackendCattle } from '../../../src/features/cattle/api/cattleMapper'
import InternalRequestRoutes from '../../../src/features/platform-support/pages/InternalRequestRoutes'
import SupportDeskRoutes from '../../../src/features/platform-support/pages/SupportDeskRoutes'
import { supportDemoStore } from '../../../src/features/platform-support/data/supportDemoStore'
import HealthProfileTab from '../../../src/features/health/components/HealthProfileTab'
import { healthApi } from '../../../src/features/health/api/healthApi'
import { createVaccinationBackend } from '../../../src/features/vaccination/api/vaccinationBackend'
import { formatLowFeedSummary } from '../../../src/features/feed-stock/pages/FeedFeedingPage'
import type { BackendTransport } from '../../../src/shared/api/backendTransport'

vi.mock('../../../src/app/layouts/FarmPlatformLayout', () => ({
  default: ({ children }: { children: ReactNode }) => <div>{children}</div>,
}))

const session = (role: Session['role'], id = 1, fullName = 'Phạm Thu Hà'): Session => ({
  id,
  role,
  fullName,
  email: 'u@beefcare.vn',
  farmId: role === 'OWNER' || role === 'MANAGER' || role === 'TECHNICIAN' ? 1 : null,
  farmName: role === 'OWNER' || role === 'MANAGER' || role === 'TECHNICIAN' ? 'Trại Yên Bài' : null,
  logout: async () => undefined,
})

function LocationReadout() {
  const loc = useLocation()
  return <output data-testid="loc">{loc.pathname + loc.search}</output>
}

describe('full-system audit regression fixes', () => {
  beforeEach(async () => {
    await supportDemoStore.reset()
  })

  it('computes CS avatar initials consistently with FarmPlatformLayout (first + last word)', () => {
    expect(initials('Phạm Thu Hà')).toBe('PH')
    expect(initials('Đỗ Minh Quân')).toBe('ĐQ')
    expect(initials('Vũ Hoàng Nam')).toBe('VN')
  })

  it('LegalPage renders a back button when signedIn instead of a dead /dang-nhap link', () => {
    const { rerender } = render(<MemoryRouter><LegalPage kind="terms" signedIn /></MemoryRouter>)
    expect(screen.getByRole('button', { name: 'Quay lại' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Quay lại đăng nhập' })).not.toBeInTheDocument()

    rerender(<MemoryRouter><LegalPage kind="terms" /></MemoryRouter>)
    expect(screen.getByRole('link', { name: 'Quay lại đăng nhập' })).toHaveAttribute('href', '/dang-nhap')
  })

  it('OverviewTab quick actions target live CowProfile modal tabs and hide entry link for Technician', async () => {
    const user = userEvent.setup()
    const cow = mapBackendCattle({ displayCode: 'BC-1', herdStatus: 'ACTIVE', sex: 'FEMALE', canUpdate: true, entry: { id: 91, voucherId: 41, voucherCode: 'PN-2026-0001' } })

    const { unmount } = render(
      <SessionContext.Provider value={session('OWNER')}>
        <MemoryRouter initialEntries={['/cattle/BC-1']}>
          <LocationReadout />
          <OverviewTab cow={cow} canWrite onOpenModal={vi.fn()} />
        </MemoryRouter>
      </SessionContext.Provider>,
    )

    await user.click(screen.getByRole('button', { name: /Ghi cân & BCS/ }))
    expect(screen.getByTestId('loc')).toHaveTextContent('/cattle/BC-1?tab=growth&m=record')

    await user.click(screen.getByRole('button', { name: /Ghi bất thường/ }))
    expect(screen.getByTestId('loc')).toHaveTextContent('/cattle/BC-1?tab=health&m=open-case')
    unmount()

    render(
      <SessionContext.Provider value={session('TECHNICIAN')}>
        <MemoryRouter initialEntries={['/cattle/BC-1']}>
          <OverviewTab cow={cow} canWrite={false} onOpenModal={vi.fn()} />
        </MemoryRouter>
      </SessionContext.Provider>,
    )
    await user.click(screen.getByRole('button', { name: /Xem thêm/ }))
    expect(screen.getByText('PN-2026-0001')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'PN-2026-0001' })).not.toBeInTheDocument()
  })

  it('InternalRequestsPage opens numeric ID URLs and isolates ResultForm state between two open requests', async () => {
    const user = userEvent.setup()
    render(
      <SessionContext.Provider value={session('PM', 21, 'Đỗ Minh Quân')}>
        <MemoryRouter initialEntries={['/nen-tang/yeu-cau/77']}>
          <Routes>
            <Route path="/nen-tang/yeu-cau/*" element={<InternalRequestRoutes />} />
          </Routes>
        </MemoryRouter>
      </SessionContext.Provider>,
    )

    expect(await screen.findByText(/IR-077 ·/)).toBeInTheDocument()
    const noteBox = screen.getByRole('textbox')
    await user.type(noteBox, 'Ghi chú riêng cho IR-077')
    expect(noteBox).toHaveValue('Ghi chú riêng cho IR-077')

    await user.click(screen.getByRole('button', { name: /IR-079/ }))
    expect(await screen.findByText(/IR-079 ·/)).toBeInTheDocument()
    expect(screen.getByRole('textbox')).toHaveValue('')
  })

  it('QueuePage applies ?q= query parameter from topbar search', async () => {
    render(
      <SessionContext.Provider value={session('CS', 1, 'Phạm Thu Hà')}>
        <MemoryRouter initialEntries={['/nen-tang/ho-tro?q=TK-1042']}>
          <Routes>
            <Route path="/nen-tang/ho-tro/*" element={<SupportDeskRoutes />} />
          </Routes>
        </MemoryRouter>
      </SessionContext.Provider>,
    )

    expect(await screen.findByRole('link', { name: 'TK-1042' })).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByRole('link', { name: 'TK-1044' })).not.toBeInTheDocument())
    expect(screen.getByRole('searchbox', { name: 'Tìm kiếm' })).toHaveValue('TK-1042')
  })

  it('skips healthApi.formOptions() for read-only Technician so /members is not called with 403', async () => {
    const spy = vi.spyOn(healthApi, 'formOptions')
    try {
      render(
        <SessionContext.Provider value={session('TECHNICIAN')}>
          <MemoryRouter initialEntries={['/cattle/BC-000203?tab=health']}>
            <HealthProfileTab cattleCode="BC-000203" />
          </MemoryRouter>
        </SessionContext.Provider>,
      )
      expect(await screen.findByText('Tình trạng sức khỏe')).toBeInTheDocument()
      expect(spy).not.toHaveBeenCalled()
    } finally {
      spy.mockRestore()
    }
  })

  it('skips GET /members in vaccinationBackend.options when includeMembers is false', async () => {
    const called: string[] = []
    const transport: BackendTransport = {
      farmPath: (farmId, suffix) => `/api/farms/${farmId}${suffix}`,
      get: async (url) => {
        called.push(url)
        if (url.endsWith('/vaccines')) return [{ id: 1, name: 'LMLM', available: true }]
        if (url.endsWith('/pens')) return { pens: [{ id: 10, code: 'B1', name: 'Chuồng B1' }] }
        throw new Error(`Unexpected GET ${url}`)
      },
      command: async () => ({}),
    }
    const api = createVaccinationBackend({ farmId: 1801, transport, clock: () => new Date('2026-12-14T07:00:00Z') })
    const opts = await api.options({ includeMembers: false })
    expect(called).toEqual(['/api/farms/1801/vaccines', '/api/farms/1801/pens'])
    expect(opts.vaccines).toHaveLength(1)
    expect(opts.pens).toEqual([{ code: 'B1', label: 'Chuồng B1' }])
    expect(opts.members).toEqual([])
  })

  it('formats low-stock feed lists in natural Vietnamese without repeating "và"', () => {
    expect(formatLowFeedSummary([{ name: 'Cỏ voi', status: 'OUT_OF_STOCK', onHandKg: 0 }])).toBe('Cỏ voi đã hết')
    expect(formatLowFeedSummary([
      { name: 'Cỏ voi', status: 'OUT_OF_STOCK', onHandKg: 0 },
      { name: 'Cám bò', status: 'LOW', onHandKg: 5 },
    ])).toBe('Cỏ voi đã hết và Cám bò còn 5 kg (< 1 ngày)')
    expect(formatLowFeedSummary([
      { name: 'Cỏ voi', status: 'OUT_OF_STOCK', onHandKg: 0 },
      { name: 'Rơm khô', status: 'OUT_OF_STOCK', onHandKg: 0 },
      { name: 'Cám bò', status: 'LOW', onHandKg: 5 },
    ])).toBe('Cỏ voi đã hết, Rơm khô đã hết và Cám bò còn 5 kg (< 1 ngày)')
  })
})
