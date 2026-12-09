import { describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, useLocation } from 'react-router-dom'
import { AuthProvider } from '../../../src/features/authentication'
import type { AuthClient } from '../../../src/features/authentication/AuthContext'
import { AuthGate } from '../../../src/features/authorization'
import { createMockAuthClient } from '../../../src/features/authentication/data/mockAuthClient'
import { BackendError } from '../../../src/shared/api/backendClient'

function renderAuth(client: AuthClient, path: string) {
  return render(<MemoryRouter initialEntries={[path]}><AuthProvider client={client}><AuthGate><div>Private content</div></AuthGate></AuthProvider><Location /></MemoryRouter>)
}

function Location() {
  return <output data-testid="location">{useLocation().pathname}</output>
}

describe('guest authentication pages', () => {
  it('opens consent only after a valid registration submit and preserves the form when closed', async () => {
    const user = userEvent.setup()
    renderAuth(createMockAuthClient(), '/dang-ky')

    await screen.findByRole('heading', { name: 'Tạo tài khoản chủ trại' })
    await user.type(screen.getByLabelText('Họ và tên'), 'Nguyễn Văn An')
    await user.type(screen.getByLabelText('Email'), 'owner@beefcare.vn')
    await user.type(screen.getByLabelText('Mật khẩu'), 'BeefCare123!')
    await user.type(screen.getByLabelText('Xác nhận mật khẩu'), 'BeefCare123!')
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))
    expect(screen.getByRole('tab', { name: 'Điều khoản sử dụng' })).toHaveAttribute('aria-selected', 'true')
    await user.click(screen.getByRole('tab', { name: 'Chính sách dữ liệu' }))
    expect(screen.getByRole('tab', { name: 'Chính sách dữ liệu' })).toHaveAttribute('aria-selected', 'true')
    await user.click(screen.getByRole('button', { name: 'Đóng' }))

    expect(screen.getByLabelText('Họ và tên')).toHaveValue('Nguyễn Văn An')
    expect(screen.getByLabelText('Email')).toHaveValue('owner@beefcare.vn')
    expect(screen.getByLabelText('Mật khẩu')).toHaveValue('BeefCare123!')
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    expect(screen.getByTestId('location')).toHaveTextContent('/dang-ky')
  })

  it('opens the password reset form from the canonical resetpassword email route', async () => {
    const client: AuthClient = {
      mode: 'backend',
      isAuthenticated: vi.fn().mockResolvedValue(false),
      login: vi.fn().mockResolvedValue(undefined),
      logout: vi.fn().mockResolvedValue(undefined),
      validatePasswordReset: vi.fn().mockResolvedValue({ valid: true, email: 'owner@beefcare.vn' }),
    }

    renderAuth(client, '/resetpassword?token=email-token')

    expect(await screen.findByRole('heading', { name: 'Đặt mật khẩu mới' })).toBeInTheDocument()
    expect(await screen.findByDisplayValue('owner@beefcare.vn')).toBeInTheDocument()
  })

  it('navigates from registration to verification and keeps the mock session in memory', async () => {
    const user = userEvent.setup()
    const mock = createMockAuthClient()
    renderAuth(mock, '/dang-ky')

    await screen.findByRole('heading', { name: 'Tạo tài khoản chủ trại' })
    await user.type(screen.getByLabelText('Họ và tên'), 'Nguyen Van An')
    await user.type(screen.getByLabelText('Email'), ' OWNER@BEEFCARE.VN ')
    await user.type(screen.getByLabelText('Mật khẩu'), 'BeefCare123!')
    await user.type(screen.getByLabelText('Xác nhận mật khẩu'), 'BeefCare123!')
    await user.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))
    expect(screen.getByRole('button', { name: 'Đồng ý và xác nhận' })).toBeDisabled()
    await user.click(screen.getByRole('checkbox'))
    await user.click(screen.getByRole('button', { name: 'Đồng ý và xác nhận' }))

    expect(await screen.findByRole('heading', { name: 'Xác minh email' })).toBeInTheDocument()
    expect(screen.getByText('owner@beefcare.vn')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /thử lại sau (?:59|60)s/ })).toBeDisabled()
    expect(await mock.isAuthenticated()).toBe(false)

    await user.click(screen.getByRole('link', { name: 'Quay lại đăng nhập' }))
    await screen.findByRole('heading', { name: 'Đăng nhập' })
    await user.type(screen.getByLabelText('Email'), 'owner@beefcare.vn')
    await user.type(screen.getByLabelText('Mật khẩu'), 'BeefCare123!')
    await user.click(screen.getByRole('button', { name: 'Đăng nhập' }))
    await waitFor(() => expect(screen.getByText('Private content')).toBeInTheDocument())
    expect(await mock.isAuthenticated()).toBe(true)
    expect(localStorage.length).toBe(0)
  })

  it('keeps consent checked and allows retry when registration fails', async () => {
    const user = userEvent.setup()
    const register = vi.fn().mockRejectedValueOnce(new Error('temporary failure')).mockResolvedValueOnce(undefined)
    renderAuth({ ...createMockAuthClient(), register }, '/dang-ky')

    await screen.findByRole('heading', { name: 'Tạo tài khoản chủ trại' })
    await user.type(screen.getByLabelText('Họ và tên'), 'Nguyễn Văn An')
    await user.type(screen.getByLabelText('Email'), 'owner@beefcare.vn')
    await user.type(screen.getByLabelText('Mật khẩu'), 'BeefCare123!')
    await user.type(screen.getByLabelText('Xác nhận mật khẩu'), 'BeefCare123!')
    await user.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))
    await user.click(screen.getByRole('checkbox'))
    await user.click(screen.getByRole('button', { name: 'Đồng ý và xác nhận' }))

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.getByRole('checkbox')).toBeChecked()
    await user.click(screen.getByRole('button', { name: 'Đồng ý và xác nhận' }))

    expect(await screen.findByRole('heading', { name: 'Xác minh email' })).toBeInTheDocument()
    expect(register).toHaveBeenCalledTimes(2)
  })

  it('does not fall back to a mock session when backend sign-in fails', async () => {
    const user = userEvent.setup()
    const client: AuthClient = {
      mode: 'backend',
      isAuthenticated: vi.fn().mockResolvedValue(false),
      login: vi.fn().mockRejectedValue(new Error('Failed to fetch')),
      logout: vi.fn().mockResolvedValue(undefined),
    }
    renderAuth(client, '/sign-in')

    await screen.findByRole('heading', { name: 'Đăng nhập' })
    await user.type(screen.getByLabelText('Email'), 'owner@beefcare.vn')
    await user.type(screen.getByLabelText('Mật khẩu'), 'BeefCare123!')
    await user.click(screen.getByRole('button', { name: 'Đăng nhập' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Không thể kết nối máy chủ')
    expect(client.login).toHaveBeenCalledOnce()
    expect(await client.isAuthenticated()).toBe(false)
    expect(screen.queryByText('Private content')).not.toBeInTheDocument()
    expect(screen.queryByText(/Chế độ mô phỏng/)).not.toBeInTheDocument()
  })

  it('explains a rejected Google sign-in from the OAuth callback', async () => {
    const client: AuthClient = {
      mode: 'backend',
      isAuthenticated: vi.fn().mockResolvedValue(false),
      login: vi.fn().mockResolvedValue(undefined),
      logout: vi.fn().mockResolvedValue(undefined),
    }

    renderAuth(client, '/sign-in?error=google-sign-in')

    expect(await screen.findByRole('alert')).toHaveTextContent('Không thể đăng nhập với Google')
  })

  it('keeps Google sign-in available during the password lockout', async () => {
    const client: AuthClient = {
      mode: 'backend',
      isAuthenticated: vi.fn().mockResolvedValue(false),
      login: vi.fn().mockResolvedValue(undefined),
      logout: vi.fn().mockResolvedValue(undefined),
    }

    renderAuth(client, '/sign-in?error=google-sign-in')

    expect(await screen.findByRole('alert')).toHaveTextContent('Không thể đăng nhập với Google')
    expect(screen.getByRole('link', { name: 'Tiếp tục với Google' })).toBeEnabled()
  })

  it('opens the suspended-account state for the backend suspension code', async () => {
    const user = userEvent.setup()
    const client: AuthClient = {
      mode: 'backend',
      isAuthenticated: vi.fn().mockResolvedValue(false),
      login: vi.fn().mockRejectedValue({ code: 'MSG-FE01-03', status: 403 }),
      logout: vi.fn().mockResolvedValue(undefined),
    }
    renderAuth(client, '/sign-in')
    await screen.findByRole('heading', { name: 'Đăng nhập' })
    await user.type(screen.getByLabelText('Email'), 'owner@beefcare.vn')
    await user.type(screen.getByLabelText('Mật khẩu'), 'BeefCare123!')
    await user.click(screen.getByRole('button', { name: 'Đăng nhập' }))
    expect(await screen.findByRole('heading', { name: 'Tài khoản đang tạm ngưng' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'beefcare@gmail.com' })).toHaveAttribute('href', 'mailto:beefcare@gmail.com')
  })

  it('shows the suspended-account state instead of a generic session-check error', async () => {
    const user = userEvent.setup()
    const client: AuthClient = {
      mode: 'backend',
      isAuthenticated: vi.fn().mockRejectedValue(new BackendError(403, { code: 'MSG-FE01-03' })),
      login: vi.fn().mockResolvedValue(undefined),
      logout: vi.fn().mockResolvedValue(undefined),
    }
    renderAuth(client, '/sign-in')
    expect(await screen.findByRole('heading', { name: 'Tài khoản đang tạm ngưng' })).toBeInTheDocument()
    expect(screen.queryByText('Không thể kiểm tra phiên đăng nhập với máy chủ')).not.toBeInTheDocument()
    await user.click(screen.getByRole('link', { name: 'Quay lại đăng nhập' }))
    expect(await screen.findByRole('heading', { name: 'Đăng nhập' })).toBeInTheDocument()
  })

  it('keeps unverified-email errors distinct from incorrect credentials', async () => {
    const user = userEvent.setup()
    const client: AuthClient = {
      mode: 'backend',
      isAuthenticated: vi.fn().mockResolvedValue(false),
      login: vi.fn().mockRejectedValue({ code: 'MSG-FE01-11', status: 401 }),
      logout: vi.fn().mockResolvedValue(undefined),
      resendVerification: vi.fn().mockResolvedValue(undefined),
    }
    renderAuth(client, '/sign-in')
    await screen.findByRole('heading', { name: 'Đăng nhập' })
    await user.type(screen.getByLabelText('Email'), 'owner@beefcare.vn')
    await user.type(screen.getByLabelText('Mật khẩu'), 'BeefCare123!')
    await user.click(screen.getByRole('button', { name: 'Đăng nhập' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Email chưa được xác minh')
    expect(screen.getByRole('alert')).not.toHaveTextContent('Email hoặc mật khẩu chưa chính xác')
    await user.click(screen.getByRole('link', { name: 'Gửi lại email xác minh' }))
    expect(await screen.findByRole('heading', { name: 'Xác minh email' })).toBeInTheDocument()
    expect(screen.getByText('owner@beefcare.vn')).toBeInTheDocument()
  })

  it('FE01-INT-02: duplicate email closes consent and offers sign-in with the email filled in', async () => {
    const user = userEvent.setup()
    const register = vi.fn().mockRejectedValue(new BackendError(409, { code: 'MSG-FE01-10', message: 'Email exists' }))
    renderAuth({ ...createMockAuthClient(), register }, '/dang-ky')

    await screen.findByRole('heading', { name: 'Tạo tài khoản chủ trại' })
    await user.type(screen.getByLabelText('Họ và tên'), 'Nguyễn Văn Trùng')
    await user.type(screen.getByLabelText('Email'), 'Owner@beefcare.test')
    await user.type(screen.getByLabelText('Mật khẩu'), 'BeefCare123!')
    await user.type(screen.getByLabelText('Xác nhận mật khẩu'), 'BeefCare123!')
    await user.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))
    await user.click(screen.getByRole('checkbox'))
    await user.click(screen.getByRole('button', { name: 'Đồng ý và xác nhận' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Email này đã có tài khoản BeefCare')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Quên mật khẩu' })).toBeInTheDocument()
    await user.click(screen.getAllByRole('link', { name: 'Đăng nhập' })[0])

    expect(await screen.findByRole('heading', { name: 'Đăng nhập' })).toBeInTheDocument()
    expect(screen.getByLabelText('Email')).toHaveValue('owner@beefcare.test')
  })

  it('FE01-INT-28: forgot password starts the 60 s resend countdown right after the first request', async () => {
    const user = userEvent.setup()
    const requestPasswordReset = vi.fn().mockResolvedValue(undefined)
    renderAuth({ ...createMockAuthClient(), requestPasswordReset }, '/quen-mat-khau')

    await user.type(await screen.findByLabelText('Email đăng ký'), 'owner@beefcare.vn')
    await user.click(screen.getByRole('button', { name: /Gửi liên kết đặt lại/ }))

    expect(await screen.findByRole('heading', { name: 'Kiểm tra email' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Gửi lại liên kết · thử lại sau (59|60)s/ })).toBeDisabled()
    expect(requestPasswordReset).toHaveBeenCalledTimes(1)
  })

  it('uses the verification resend time returned by the server', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    vi.setSystemTime(new Date('2026-11-08T12:00:00Z'))
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime })
    const client: AuthClient = {
      mode: 'backend',
      isAuthenticated: vi.fn().mockResolvedValue(false),
      login: vi.fn().mockResolvedValue(undefined),
      logout: vi.fn().mockResolvedValue(undefined),
      resendVerification: vi.fn().mockResolvedValue({ nextAllowedAt: '2026-11-08T12:02:00Z' }),
    }
    renderAuth(client, '/xac-minh-email?email=owner%40beefcare.vn')

    await user.click(await screen.findByRole('button', { name: 'Gửi lại email xác minh' }))

    expect(await screen.findByRole('button', { name: /thử lại sau 1(?:19|20)s/ })).toBeDisabled()
    vi.useRealTimers()
  })
})
