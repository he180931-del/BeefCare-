import { lazy } from 'react'
import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import Layout, { PersistentAppShell } from '../../../src/app/layouts/FarmPlatformLayout'
import { SessionContext, type Session } from '../../../src/app/session/sessionContext'
import { useTopbarTitle } from '../../../src/shared/ui'

const saSession: Session = {
  role: 'SA',
  fullName: 'Vũ Hoàng Nam',
  email: 'nam.vh@beefcare.vn',
  farmId: null,
  farmName: null,
  ownerRegistrationCompleted: false,
  platformRole: 'SA',
  activeFarmCount: 0,
  farms: [],
  farmRoles: {},
  logout: async () => undefined,
}

function AccountsStub() {
  useTopbarTitle('Tài khoản › Chi tiết #7')
  return (
    <Layout title="Tài khoản người dùng">
      <h1>Nội dung tài khoản</h1>
    </Layout>
  )
}

function SimpleAuditStub() {
  return (
    <Layout title="Lịch sử audit nền tảng">
      <h1>Nội dung audit</h1>
    </Layout>
  )
}

describe('PersistentAppShell', () => {
  it('keeps the exact same sidebar and topbar DOM nodes across lazy route transitions and resets title overrides', async () => {
    const user = userEvent.setup()
    let resolveAudit!: (module: { default: typeof SimpleAuditStub }) => void
    const LazyAudit = lazy(() => new Promise<{ default: typeof SimpleAuditStub }>((resolve) => { resolveAudit = resolve }))

    render(
      <SessionContext.Provider value={saSession}>
        <MemoryRouter initialEntries={['/nen-tang/tai-khoan']}>
          <Routes>
            <Route element={<PersistentAppShell />}>
              <Route path="/nen-tang/tai-khoan" element={<AccountsStub />} />
              <Route path="/nen-tang/audit" element={<LazyAudit />} />
            </Route>
          </Routes>
        </MemoryRouter>
      </SessionContext.Provider>,
    )

    expect(await screen.findByRole('heading', { name: 'Nội dung tài khoản' })).toBeInTheDocument()
    const asideBefore = document.querySelector('aside')
    const headerBefore = document.querySelector('header')
    expect(asideBefore).not.toBeNull()
    expect(headerBefore).not.toBeNull()
    // Exactly one sidebar and one header — <Layout> inside the page does not nest a second shell.
    expect(document.querySelectorAll('aside')).toHaveLength(1)
    expect(document.querySelectorAll('header')).toHaveLength(1)
    expect(within(headerBefore as HTMLElement).getByText('Tài khoản › Chi tiết #7')).toBeInTheDocument()

    // Navigate to a still-loading lazy route via the sidebar link.
    await user.click(within(asideBefore as HTMLElement).getByRole('link', { name: 'Lịch sử audit' }))

    // Sidebar and topbar stay mounted (exact same DOM nodes) while only <main> shows the Suspense fallback.
    const asideDuringLoad = document.querySelector('aside')
    const headerDuringLoad = document.querySelector('header')
    const mainDuringLoad = document.querySelector('main')
    expect(asideDuringLoad).toBe(asideBefore)
    expect(headerDuringLoad).toBe(headerBefore)
    expect(within(headerDuringLoad as HTMLElement).getByText('Lịch sử audit')).toBeInTheDocument()
    expect(within(mainDuringLoad as HTMLElement).getByRole('status')).toBeInTheDocument()

    // Resolve the lazy route: title syncs to the page's <Layout title>, content renders in <main>, menu never remounted.
    resolveAudit({ default: SimpleAuditStub })
    expect(await screen.findByRole('heading', { name: 'Nội dung audit' })).toBeInTheDocument()
    expect(document.querySelector('aside')).toBe(asideBefore)
    expect(document.querySelector('header')).toBe(headerBefore)
    expect(document.querySelectorAll('aside')).toHaveLength(1)
    expect(document.querySelectorAll('header')).toHaveLength(1)
    expect(within(headerBefore as HTMLElement).getByText('Lịch sử audit nền tảng')).toBeInTheDocument()
  })

  it('still renders a full standalone shell when <Layout> is used outside PersistentAppShell', () => {
    render(
      <SessionContext.Provider value={saSession}>
        <MemoryRouter initialEntries={['/nen-tang/tai-khoan']}>
          <Layout title="Trang độc lập">
            <h1>Nội dung độc lập</h1>
          </Layout>
        </MemoryRouter>
      </SessionContext.Provider>,
    )

    expect(document.querySelectorAll('aside')).toHaveLength(1)
    expect(document.querySelectorAll('header')).toHaveLength(1)
    expect(screen.getByText('Trang độc lập')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Nội dung độc lập' })).toBeInTheDocument()
  })
})
