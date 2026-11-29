import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const response = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } })

const draftVoucher = (status = 'DRAFT', version = 1) => ({
  id: 41, code: 'PN-BACKEND-0041', entryType: 'PURCHASE', status, entryDate: '2026-10-30',
  sellerId: 7, sellerName: 'Trại giống Backend', sellerPhone: '0909000000', quarantineCertNo: 'KD-BACKEND-01',
  vehiclePlate: '29C-001.41', note: 'Phiếu backend', pricingBasis: 'PER_HEAD', cattleAmount: 85000,
  transportFee: 0, totalPayable: 85000, amountPaid: 0, outstanding: 85000, paymentMethod: null,
  paymentDueDate: null, version, cattleCount: 1, totalWeightKg: 236,
  lines: [{
    id: 91, lineNo: 1, status: 'DRAFT', cattleCode: null, earTagNumber: 'BC-BACKEND-001',
    entryDate: '2026-10-30', entryWeightKg: 236, weightBasis: 'MEASURED', estimatedWeight: false,
    unitPrice: 85000, lineAmount: 85000, penId: 11, penCode: 'B1', currentHerdStatus: 'DRAFT',
    currentPenId: null, currentPenCode: null, version: 1,
    data: { name: 'Bò backend', breedId: 2, breedName: 'Brahman lai', sex: 'FEMALE', birthDate: '2025-10-01',
      birthDateAccuracy: 'EXACT', lifeStage: 'ADULT', purposeId: 31, purposeName: 'Vỗ béo', purposeType: 'FATTENING',
      entryWeightKg: 236, weightBasis: 'MEASURED', unitPrice: 85000 },
  }],
  payments: [], history: [],
})

// The server stores the requested ear tag on its own line view (with catalogue names).
const storedLines = (body: unknown) => draftVoucher().lines.map((line, index) => ({ ...line, earTagNumber: ((body as { lines?: Array<{ earTagNumber?: string }> }).lines?.[index]?.earTagNumber) ?? line.earTagNumber }))

describe('purchase entry page in backend mode', () => {
  let serverVoucher: ReturnType<typeof draftVoucher> | null = null
  const requests: Array<{ method: string; path: string; body?: unknown }> = []

  beforeEach(() => {
    requests.length = 0
    serverVoucher = null
    vi.resetModules()
    vi.stubEnv('VITE_BEEFCARE_DATA_SOURCE', 'backend')
    sessionStorage.setItem('beefcare.currentFarmId', '9')
    localStorage.setItem('beefcare:latency', '0')
    vi.stubGlobal('fetch', async (input: RequestInfo | URL, init?: RequestInit) => {
      const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.toString() : input.url, 'http://backend.test')
      const method = init?.method ?? (input instanceof Request ? input.method : 'GET')
      const body = typeof init?.body === 'string' ? JSON.parse(init.body) : undefined
      requests.push({ method, path: url.pathname, body })
      if (url.pathname === '/api/farms/9/entry-vouchers' && method === 'GET') return response({ items: serverVoucher ? [serverVoucher] : [] })
      if (url.pathname === '/api/farms/9/entry-vouchers' && method === 'POST') {
        serverVoucher = { ...draftVoucher(), ...(body as object), lines: storedLines(body), version: 1 }
        return response(serverVoucher)
      }
      if (url.pathname === '/api/farms/9/entry-vouchers/41' && method === 'GET') return response(serverVoucher ?? draftVoucher())
      if (url.pathname === '/api/farms/9/entry-vouchers/41' && method === 'PUT') {
        serverVoucher = { ...draftVoucher(), ...(body as object), lines: storedLines(body), status: 'DRAFT', version: 2 }
        return response(serverVoucher)
      }
      if (url.pathname === '/api/farms/9/entry-vouchers/41/attachments' && method === 'GET') {
        return response(serverVoucher ? [{ id: 71, originalFilename: 'purchase.pdf', contentType: 'application/pdf', fileSize: 3 }] : [])
      }
      if (url.pathname === '/api/farms/9/entry-vouchers/41/attachments' && method === 'POST') return response({ id: 71, originalFilename: 'purchase.pdf', contentType: 'application/pdf', fileSize: 3 })
      if (url.pathname === '/api/farms/9/entry-vouchers/41/post' && method === 'POST') {
        serverVoucher = { ...(serverVoucher ?? draftVoucher()), status: 'POSTED', version: 3 }
        return response(serverVoucher)
      }
      if (url.pathname === '/api/farms/9/pens') return response({ pens: [{ id: 11, code: 'B1', name: 'B1 – Vỗ béo', headcount: 4, capacity: 20, status: 'ACTIVE' }] })
      if (url.pathname === '/api/farms/9/entry-vouchers/life-stage-proposal') return response({ lifeStage: null, weaningAgeMonths: 5, youngStockAgeMonths: 11, adultAgeMonths: 20 })
      if (url.pathname.endsWith('/catalogues/breeds')) return response([{ id: 2, code: 'BRAHMAN_LAI', name: 'Brahman lai' }])
      if (url.pathname.endsWith('/catalogues/production-purposes')) return response([{ id: 31, code: 'FATTENING', name: 'Vỗ béo', purposeType: 'FATTENING', available: true }])
      if (url.pathname.endsWith('/trading-partners')) return response([{ id: 7, name: 'Trại giống Backend', phone: '0909000000' }])
      if (url.pathname === '/api/farms/9/pending-calves') return response([])
      if (url.pathname === '/api/csrf') return response({ token: 'test-csrf' })
      throw new Error(`Unexpected ${method} ${url.pathname}`)
    })
  })

  afterEach(() => {
    cleanup()
    vi.unstubAllGlobals()
    vi.unstubAllEnvs()
    sessionStorage.removeItem('beefcare.currentFarmId')
  })

  it('saves a purchase draft, reopens its header/line/document metadata, then posts through the real adapter', async () => {
    const user = userEvent.setup()
    const { default: ImportNew } = await import('../../../src/features/herd-entry/pages/ImportNew')
    const first = render(<MemoryRouter initialEntries={['/herd-entry/new']}><Routes><Route path="/herd-entry/new" element={<ImportNew />} /></Routes></MemoryRouter>)

    await screen.findByDisplayValue('Mua ngoài')
    // D76: a new voucher is priced per head, so the line table has no unit-price column; no line yet shows "Trống".
    expect(screen.getByRole('button', { name: 'Theo con' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByRole('cell', { name: 'Trống' })).toBeInTheDocument()
    expect(screen.queryByRole('columnheader', { name: 'Đơn giá/kg' })).not.toBeInTheDocument()
    // FE-06 field 4 starts empty: pick the seller from the searchable list.
    await user.click(screen.getByRole('combobox', { name: 'Nguồn / chủ bò cũ' }))
    await user.click(screen.getByRole('option', { name: /Trại giống Backend/ }))
    await user.click(screen.getByRole('button', { name: 'Theo con' }))
    await user.click(screen.getByRole('button', { name: 'Thêm con' }))
    const dialog = screen.getByRole('dialog')
    const comboBoxes = within(dialog).getAllByRole('combobox')
    await user.type(within(dialog).getAllByRole('textbox')[0], 'BC-BACKEND-001')
    await user.selectOptions(comboBoxes[0], 'Brahman lai')
    const numberInputs = [within(dialog).getByLabelText('Cân nhập (kg)')]
    await user.clear(numberInputs[0])
    await user.type(numberInputs[0], '236')
    // An entered weight needs a basis even when the voucher is priced per head (GBR-92).
    // Per head: the line amount field replaces the per-kg unit price.
    const amount = dialog.querySelector('#entry-cow-unit-price') as HTMLInputElement
    await user.clear(amount)
    await user.type(amount, '85000')
    await user.selectOptions(dialog.querySelector('#entry-cow-barn') as HTMLSelectElement, 'B1')
    const selectWith = (option: string) => within(dialog).getAllByRole('combobox').find((select) => within(select).queryByRole('option', { name: option }))!
    // Stage ranges come from the farm parameters served by life-stage-proposal, not fixed 6/12/24 months.
    await within(dialog).findByRole('option', { name: 'Bò tơ (11–19 tháng)' })
    await user.selectOptions(selectWith('Bò tơ (11–19 tháng)'), 'YOUNG_STOCK')
    await user.selectOptions(selectWith('Vỗ béo · Vỗ béo'), '31')
    await user.click(within(dialog).getByRole('button', { name: 'Thêm con' }))
    const file = new File(['pdf'], 'purchase.pdf', { type: 'application/pdf' })
    await user.upload(screen.getByLabelText('Chọn chứng từ đính kèm'), file)
    await user.click(screen.getByRole('button', { name: 'Lưu nháp phiếu' }))
    await waitFor(() => expect(requests.some((request) => request.method === 'POST' && request.path === '/api/farms/9/entry-vouchers')).toBe(true))
    expect(requests.find((request) => request.method === 'POST' && request.path === '/api/farms/9/entry-vouchers')?.body).toMatchObject({ entryType: 'PURCHASE', sellerId: 7, pricingBasis: 'PER_HEAD', lines: [{ entryWeightKg: 236, weightBasis: 'MEASURED', unitPrice: 85000, lifeStage: 'YOUNG_STOCK' }] })
    await waitFor(() => expect(requests.some((request) => request.method === 'POST' && request.path.endsWith('/attachments'))).toBe(true))

    first.unmount()
    render(<MemoryRouter initialEntries={['/herd-entry/new?id=PN-BACKEND-0041']}><Routes><Route path="/herd-entry/new" element={<ImportNew />} /></Routes></MemoryRouter>)
    expect(await screen.findByDisplayValue('PN-BACKEND-0041')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Theo con' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByText('BC-BACKEND-001')).toBeInTheDocument()
    expect(screen.getByText('purchase.pdf')).toBeInTheDocument()

    // Máy chủ tự ghi người tạo / ghi sổ theo phiên: ô Người nhập chỉ đọc và không chặn ghi sổ.
    expect(screen.getByRole('textbox', { name: 'Người nhập' })).toHaveAttribute('readonly')
    await user.click(screen.getByRole('button', { name: /Lưu & tạo hồ sơ 1 con/ }))
    await waitFor(() => expect(requests.some((request) => request.method === 'POST' && request.path.endsWith('/post'))).toBe(true))
    expect(requests.find((request) => request.method === 'PUT' && request.path.endsWith('/entry-vouchers/41'))?.body).toMatchObject({ pricingBasis: 'PER_HEAD', lines: [{ entryWeightKg: 236, weightBasis: 'MEASURED', unitPrice: 85000 }] })
    expect(serverVoucher?.status).toBe('POSTED')
  }, 20000)
})
