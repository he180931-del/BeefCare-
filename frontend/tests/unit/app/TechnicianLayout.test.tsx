import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { expect, it, vi } from 'vitest'
import TechnicianLayout from '../../../src/app/layouts/TechnicianLayout'
import { SessionContext, type Session } from '../../../src/app/session/sessionContext'
import { AccountDialogProvider } from '../../../src/features/account'

const renderAt = (props: { hero?: boolean; back?: string | true }) => render(
  <MemoryRouter initialEntries={['/kt']}>
    <Routes>
      <Route path="/kt" element={<TechnicianLayout title="Trang" {...props}>nội dung</TechnicianLayout>} />
      <Route path="/chon-trai" element={<h1>Danh sách trang trại</h1>} />
    </Routes>
  </MemoryRouter>,
)

function Where() {
  const { pathname } = useLocation()
  return <output data-testid="where">{pathname}</output>
}

it.each([
  ['the home hero header', { hero: true }],
  ['a plain header', {}],
  ['a header with a back link', { back: '/kt' }],
])('goes back to the farm list from %s', async (_name, props) => {
  renderAt(props)
  const link = screen.getByRole('link', { name: 'Quản lý trang trại' })
  // The technician frame is the same on desktop and phone: no breakpoint may hide the link.
  expect(link.className).not.toMatch(/(^|\s|:)hidden(\s|$)/)
  await userEvent.setup().click(link)
  expect(screen.getByRole('heading', { name: 'Danh sách trang trại' })).toBeInTheDocument()
})

it('opens Account as a full mobile page above the bottom nav, closes on tab switch, and supports sign out', async () => {
  const logout = vi.fn(async () => undefined)
  const session: Session = {
    role: 'TECHNICIAN',
    fullName: 'Lê Thị Mai',
    email: 'technician@beefcare.local',
    farmId: 1,
    farmName: 'Trại bò Yên Bài – Ba Vì',
    logout,
  }
  const user = userEvent.setup()
  render(
    <SessionContext.Provider value={session}>
      <MemoryRouter initialEntries={['/kt/dan-bo']}>
        <AccountDialogProvider>
          <Routes>
            <Route path="/kt/dan-bo" element={<TechnicianLayout title="Đàn bò">nội dung<Where /></TechnicianLayout>} />
            <Route path="/kt" element={<TechnicianLayout title="Trang chủ" hero><h1>Trang chủ KTV</h1><Where /></TechnicianLayout>} />
          </Routes>
        </AccountDialogProvider>
      </MemoryRouter>
    </SessionContext.Provider>,
  )

  const accountBtn = screen.getByRole('button', { name: 'Tài khoản' })
  await user.click(accountBtn)

  const dialog = await screen.findByRole('dialog', { name: 'Cài đặt' })
  expect(screen.getByTestId('account-dialog-backdrop').className).toContain('bottom-[58px]')
  expect(within(dialog).queryByRole('navigation', { name: 'Tài khoản' })).not.toBeInTheDocument()
  expect(await within(dialog).findByRole('heading', { name: 'Hồ sơ của tôi' })).toBeInTheDocument()
  expect(screen.getByTestId('where')).toHaveTextContent('/kt/dan-bo')
  expect(screen.getByRole('navigation', { name: 'Điều hướng chính' })).toBeVisible()
  expect(accountBtn).toHaveAttribute('aria-current', 'page')

  // Drill into "Quyền theo vai trò" and return with the mobile header back button.
  await user.click(within(dialog).getByRole('button', { name: 'Quyền theo vai trò' }))
  expect(await within(dialog).findByRole('heading', { name: 'Quyền theo vai trò', level: 1 })).toBeInTheDocument()
  await user.click(within(dialog).getByRole('button', { name: 'Quay lại' }))
  expect(await within(dialog).findByRole('heading', { name: 'Hồ sơ của tôi' })).toBeInTheDocument()

  // Tapping another bottom tab closes the Account page and navigates cleanly.
  await user.click(screen.getByRole('link', { name: 'Trang chủ' }))
  expect(screen.queryByRole('dialog', { name: 'Cài đặt' })).not.toBeInTheDocument()
  expect(await screen.findByRole('heading', { name: 'Trang chủ KTV' })).toBeInTheDocument()

  // Re-open Account and test sign out.
  await user.click(screen.getByRole('button', { name: 'Tài khoản' }))
  const reopened = await screen.findByRole('dialog', { name: 'Cài đặt' })
  await user.click(within(reopened).getByRole('button', { name: 'Đăng xuất' }))
  expect(logout).toHaveBeenCalledOnce()
})
