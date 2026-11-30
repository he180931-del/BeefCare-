import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { expect, it } from 'vitest'
import TechnicianLayout from '../../../src/app/layouts/TechnicianLayout'

const renderAt = (props: { hero?: boolean; back?: string | true }) => render(
  <MemoryRouter initialEntries={['/kt']}>
    <Routes>
      <Route path="/kt" element={<TechnicianLayout title="Trang" {...props}>nội dung</TechnicianLayout>} />
      <Route path="/chon-trai" element={<h1>Danh sách trang trại</h1>} />
    </Routes>
  </MemoryRouter>,
)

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
