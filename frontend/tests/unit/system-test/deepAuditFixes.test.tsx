import { describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { validateEntryForPost } from '../../../src/features/herd-entry/validation/entryFormValidation'
import { createSupportApi } from '../../../src/features/support/api/supportApi'
import { createSupportApi as createPlatformSupportApi } from '../../../src/features/platform-support/api/supportApi'
import type { EntryCow } from '../../../src/features/herd-entry/types'
import { supportDemoStore } from '../../../src/features/platform-support/data/supportDemoStore'
import { mapPen } from '../../../src/features/cattle/api/cattleMapper'
import { createHerdExitBackendApi } from '../../../src/features/herd-exit/api/herdExitBackendApi'
import { createFinanceBackendApi } from '../../../src/features/platform-finance/api/financeBackendApi'
import { GuestAuthFlow } from '../../../src/features/authentication/pages/GuestAuthFlow'
import { RequireFarm } from '../../../src/app/routes/RequireFarm'
import { BackendError } from '../../../src/shared/api/backendClient'
import type { BackendTransport } from '../../../src/shared/api/backendTransport'
import type { AuthClient } from '../../../src/features/authentication/types'

function Where() {
  const loc = useLocation()
  return <output data-testid="where" data-return-to={(loc.state as { returnTo?: string } | null)?.returnTo ?? ''}>{loc.pathname}</output>
}

describe('deep audit cross-layer regression fixes', () => {
  it('allows posting farm-born calves with null/zero birth weight while still enforcing weight on external purchases', () => {
    const farmBornErr = validateEntryForPost({
      date: '2026-12-14',
      type: 'Bê sinh tại trại',
      pricing: 'kg',
      cows: [{ breed: 'Bê cái', sex: 'Cái', purpose: 'Chưa xác định', stage: 'Bê', barn: 'A1', weight: 0 } as EntryCow],
    })
    expect(farmBornErr).toBeNull()

    const purchaseErr = validateEntryForPost({
      date: '2026-12-14',
      type: 'Mua ngoài',
      sourceId: 's1',
      pricing: 'kg',
      cows: [{ breed: 'Zebu', sex: 'Cái', purpose: 'Vỗ béo', stage: 'Vỗ béo', barn: 'A1', weight: 0, unitPrice: 100000 } as EntryCow],
    })
    expect(purchaseErr).toContain('cân nhập phải lớn hơn 0 kg')
  })

  it('translates WAITING_CUSTOMER to WAITING and uses +07:00 date boundaries in owner supportApi', async () => {
    const urls: string[] = []
    const transport: BackendTransport = {
      farmPath: (farmId, suffix) => `/api/farms/${farmId}${suffix}`,
      get: async (url) => {
        urls.push(url)
        return { items: [], total: 0, page: 0, size: 50, counts: { ALL: 1, WAITING: 1 } }
      },
      command: async () => ({}),
    }
    const api = createSupportApi({ mode: 'backend', farmId: 1801, transport, store: {} as never })
    const result = await api.listTickets({ tab: 'WAITING_CUSTOMER', from: '2026-12-01', to: '2026-12-14' })
    expect(urls[0]).toContain('tab=WAITING')
    expect(urls[0]).not.toContain('WAITING_CUSTOMER')
    expect(urls[0]).toContain(encodeURIComponent('2026-12-01T00:00:00+07:00'))
    expect(urls[0]).toContain(encodeURIComponent('2026-12-14T23:59:59+07:00'))
    expect(result.counts.WAITING_CUSTOMER).toBe(1)
  })

  it('resolves closed CS ticket codes by numeric suffix, reads UNASSIGNED_HIGH, and maps MSG-FE20 codes cleanly', async () => {
    const urls: string[] = []
    const transport: BackendTransport = {
      farmPath: (farmId, suffix) => `/api/farms/${farmId}${suffix}`,
      get: async (url) => {
        urls.push(url)
        if (url.startsWith('/api/platform/support/tickets?')) {
          return { items: [], total: 0, page: 0, size: 50, counts: { ALL: 2, UNASSIGNED: 1, UNASSIGNED_HIGH: 1 } }
        }
        if (url === '/api/platform/support/tickets/7') {
          return {
            id: 7, code: 'TK-0007', version: 3, subject: 'Đã đóng', description: 'Chi tiết', category: 'PAYMENT',
            priority: 'HIGH', status: 'CLOSED', requesterId: 10, requesterName: 'Chủ trại', createdAt: '2026-12-14T00:00:00Z', updatedAt: '2026-12-14T01:00:00Z',
            messages: { items: [] }, resolutions: [], internalRequests: [],
          }
        }
        throw new BackendError(404, { message: 'not found' })
      },
      command: async () => {
        throw new BackendError(422, { code: 'MSG-FE20-12', detail: 'MSG-FE20-12', message: 'MSG-FE20-12' })
      },
    }
    const actor = { id: 1, name: 'CS', role: 'CS' as const }
    const api = createPlatformSupportApi({ mode: 'backend', farmId: null, transport, store: supportDemoStore })
    const queue = await api.listQueue(actor, {})
    expect(queue.counts.unassignedHigh).toBe(1)

    const closedTicket = await api.getTicket(actor, 'TK-0007')
    expect(closedTicket.id).toBe(7)
    expect(closedTicket.status).toBe('CLOSED')
    expect(urls).toContain('/api/platform/support/tickets/7')

    await expect(api.resolve(actor, 'TK-0007', { content: 'Xong', expectedVersion: 3 })).rejects.toThrow(/Còn yêu cầu nội bộ đang mở/)
  })

  it('unwraps nested PenCriteriaVersionDTO.criteria in cattleMapper.mapPen', () => {
    const pen = mapPen({
      id: 10,
      code: 'B1',
      name: 'Chuồng B1',
      capacity: 20,
      headcount: 5,
      status: 'ACTIVE',
      acceptsSummary: 'Sinh sản · Bò cái sinh sản',
      currentCriteria: {
        criteria: { purposeTypes: ['BREEDING'], lifeStages: ['MATURE_COW'], minAgeMonths: 18, minWeightKg: 280 },
      },
    })
    expect(pen.purpose).toBe('BREEDING')
    expect(pen.stage).toBe('MATURE_COW')
    expect(pen.minAge).toBe(18)
    expect(pen.minKg).toBe(280)
  })

  it('queries ?all=true when herdExitBackendApi resolves an older voucher code', async () => {
    const urls: string[] = []
    const transport: BackendTransport = {
      farmPath: (farmId, suffix) => `/api/farms/${farmId}${suffix}`,
      get: async (url) => {
        urls.push(url)
        if (url === '/api/farms/1801/exit-vouchers') return { vouchers: [] }
        if (url === '/api/farms/1801/exit-vouchers?all=true') return { vouchers: [{ id: 88, code: 'PX-2025-0001', exitType: 'SALE', status: 'POSTED', exitDate: '2025-02-01' }] }
        if (url === '/api/farms/1801/exit-vouchers/88') return { id: 88, code: 'PX-2025-0001', exitType: 'SALE', status: 'POSTED', exitDate: '2025-02-01', lines: [] }
        if (url === '/api/farms/1801/exit-vouchers/88/attachments') return []
        throw new Error(`Unexpected GET ${url}`)
      },
      command: async () => ({}),
    }
    const api = createHerdExitBackendApi({ transport, farmId: 1801 })
    const voucher = await api.get('PX-2025-0001')
    expect(voucher.id).toBe('PX-2025-0001')
    expect(urls).toContain('/api/farms/1801/exit-vouchers?all=true')
  })

  it('sends problem+json alongside xlsx in financeBackendApi.exportXlsx Accept header', async () => {
    const headersSeen: Array<Record<string, string> | undefined> = []
    const transport: BackendTransport = {
      farmPath: (farmId, suffix) => `/api/farms/${farmId}${suffix}`,
      get: async (_url, opts) => {
        headersSeen.push(opts?.headers)
        return new Blob(['ok'])
      },
      command: async () => ({}),
    }
    const api = createFinanceBackendApi(transport)
    await api.exportXlsx(15)
    expect(headersSeen[0]?.Accept).toContain('application/vnd.openxmlformats-officedocument.spreadsheetml.sheet')
    expect(headersSeen[0]?.Accept).toContain('application/problem+json')
  })

  it('renders LegalPage for unauthenticated /terms and /data-policy instead of SignInPage', async () => {
    const client = { mode: 'backend', getLanding: vi.fn(), getPrices: vi.fn() } as unknown as AuthClient
    const { unmount } = render(
      <MemoryRouter initialEntries={['/terms']}>
        <GuestAuthFlow client={client} onAuthenticated={vi.fn()} />
      </MemoryRouter>,
    )
    expect(await screen.findByRole('heading', { name: 'Điều khoản sử dụng' })).toBeInTheDocument()
    unmount()

    render(
      <MemoryRouter initialEntries={['/data-policy']}>
        <GuestAuthFlow client={client} onAuthenticated={vi.fn()} />
      </MemoryRouter>,
    )
    expect(await screen.findByRole('heading', { name: 'Chính sách dữ liệu' })).toBeInTheDocument()
  })

  it('preserves /ho-tro/:id in RequireFarm returnTo when redirecting to Select Farm', () => {
    sessionStorage.clear()
    render(
      <MemoryRouter initialEntries={['/ho-tro/42']}>
        <Routes>
          <Route path="/ho-tro/*" element={<RequireFarm param="farmId"><div>Ticket</div></RequireFarm>} />
          <Route path="/chon-trai" element={<Where />} />
        </Routes>
      </MemoryRouter>,
    )
    expect(screen.getByTestId('where')).toHaveTextContent('/chon-trai')
    expect(screen.getByTestId('where')).toHaveAttribute('data-return-to', '/ho-tro/42')
  })
})
