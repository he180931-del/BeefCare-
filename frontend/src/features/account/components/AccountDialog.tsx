import { useEffect, useRef } from 'react'
import { Link } from 'react-router-dom'
import { useSession } from '../../../app/session/sessionContext'
import { Icon } from '../../../shared/ui'
import type { AccountDialogTab } from './AccountDialogContext'
import { AccountProfilePanel } from './AccountProfilePanel'
import { RolePermissionsPanel } from './RolePermissionsPanel'

export type AccountDialogProps = {
  active: AccountDialogTab
  mobilePage?: boolean
  onTabChange: (tab: AccountDialogTab) => void
  onClose: () => void
}

export function AccountDialog({ active, mobilePage = false, onTabChange, onClose }: AccountDialogProps) {
  const session = useSession()
  const dialogRef = useRef<HTMLDivElement>(null)
  useEffect(() => {
    const previousOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && document.querySelectorAll('[role="dialog"]').length === 1) onClose()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => {
      document.body.style.overflow = previousOverflow
      window.removeEventListener('keydown', onKeyDown)
    }
  }, [onClose])

  const tabClass = (selected: boolean) => `flex min-w-max items-center gap-2.5 rounded-xl px-3.5 py-3 text-left text-sm font-semibold text-white transition-colors md:w-full ${selected ? 'bg-[#3b8b6d]' : 'hover:bg-white/10'}`

  const trapFocus = (event: React.KeyboardEvent<HTMLDivElement>) => {
    if (event.key !== 'Tab' || (event.target as Element).closest('[role="dialog"]') !== event.currentTarget) return
    const focusable = [...event.currentTarget.querySelectorAll<HTMLElement>('button:not([disabled]), input:not([disabled]), [href], select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])')]
    if (!focusable.length) return
    const first = focusable[0]
    const last = focusable[focusable.length - 1]
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault()
      last.focus()
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault()
      first.focus()
    }
  }

  if (mobilePage) {
    return (
      <div
        data-testid="account-dialog-backdrop"
        className="fixed inset-x-0 top-0 bottom-[58px] z-20 box-border flex justify-center overflow-hidden bg-page"
      >
        <div
          role="dialog"
          ref={dialogRef}
          aria-modal="true"
          aria-label="Cài đặt"
          onKeyDown={trapFocus}
          className="relative flex h-full w-full max-w-[430px] min-w-0 flex-col overflow-hidden bg-page"
        >
          <header
            data-testid="account-dialog-header"
            className="flex min-h-[54px] shrink-0 items-center gap-2.5 border-b border-field bg-white px-4 py-2.5"
          >
            {active === 'permissions' && (
              <button
                type="button"
                aria-label="Quay lại"
                onClick={() => onTabChange('profile')}
                className="-ml-1.5 grid size-10 shrink-0 cursor-pointer place-items-center rounded-xl text-brand-dark hover:bg-page"
              >
                <Icon name="chevron-left" size={22} label="Quay lại" />
              </button>
            )}
            <div className="min-w-0 flex-1">
              <h2 className="m-0 truncate text-sm font-semibold leading-[18px] text-ink-strong">
                {active === 'permissions' ? 'Quyền theo vai trò' : 'Tài khoản'}
              </h2>
              {active === 'profile' && session?.farmName && (
                <p className="m-0 mt-0.5 truncate text-[11px] leading-[14px] text-muted">{session.farmName}</p>
              )}
            </div>
            <button
              autoFocus
              type="button"
              aria-label="Đóng cài đặt"
              onClick={onClose}
              className="grid size-9 shrink-0 cursor-pointer place-items-center rounded-xl border border-field text-subtle hover:bg-[#f1f5f2] hover:text-brand-dark focus:outline-none focus:ring-2 focus:ring-brand/30"
            >
              <Icon name="x" size={18} />
            </button>
          </header>

          <div data-testid="account-dialog-body" className="no-scrollbar flex min-h-0 flex-1 flex-col overflow-y-auto">
            <div data-testid="account-dialog-content" className="@container flex min-w-0 flex-1 flex-col gap-4 px-4 pb-6 pt-4">
              {active === 'profile' ? (
                <>
                  <AccountProfilePanel />
                  <div className="overflow-hidden rounded-2xl border border-field bg-white divide-y divide-field">
                    <button
                      type="button"
                      onClick={() => onTabChange('permissions')}
                      className="flex w-full cursor-pointer items-center gap-3 px-4 py-3.5 text-left text-sm font-semibold text-ink hover:bg-page"
                    >
                      <Icon name="shield-lock" size={18} className="text-brand" />
                      <span className="min-w-0 flex-1">Quyền theo vai trò</span>
                      <Icon name="chevron-right" size={18} className="text-muted" />
                    </button>
                    <Link
                      to="/chon-trai"
                      onClick={onClose}
                      className="flex w-full items-center gap-3 px-4 py-3.5 text-left text-sm font-semibold text-ink no-underline hover:bg-page"
                    >
                      <Icon name="building-warehouse" size={18} className="text-brand" />
                      <span className="min-w-0 flex-1">Quản lý trang trại</span>
                      <Icon name="chevron-right" size={18} className="text-muted" />
                    </Link>
                  </div>
                  {session && (
                    <button
                      type="button"
                      onClick={() => { onClose(); void session.logout() }}
                      className="flex w-full cursor-pointer items-center justify-center gap-2 rounded-2xl border border-err-bg bg-white px-4 py-3.5 text-sm font-semibold text-err-fg hover:bg-err-bg/40"
                    >
                      <Icon name="logout" size={18} />
                      Đăng xuất
                    </button>
                  )}
                </>
              ) : (
                <RolePermissionsPanel />
              )}
            </div>
          </div>
        </div>
      </div>
    )
  }

  return (
    <div
      data-testid="account-dialog-backdrop"
      className="fixed inset-0 z-40 box-border flex items-center justify-center overflow-hidden bg-[rgba(23,37,30,0.26)] p-3 sm:p-6"
      onMouseDown={(event) => { if (event.target === event.currentTarget) onClose() }}
    >
      <div
        role="dialog"
        ref={dialogRef}
        aria-modal="true"
        aria-label="Cài đặt"
        onKeyDown={trapFocus}
        className="relative flex h-[min(640px,calc(100vh-1.5rem))] w-full max-w-[940px] min-w-0 flex-col overflow-hidden rounded-2xl bg-white shadow-2xl sm:h-[min(640px,calc(100vh-3rem))]"
      >
        <header data-testid="account-dialog-header" className="flex h-[68px] shrink-0 items-center border-b border-[#dfe6e1] bg-white px-5 sm:px-7">
          <h2 className="m-0 text-xl font-bold tracking-[-0.02em] text-brand-dark">Cài đặt</h2>
          <div className="flex-1" />
          <button autoFocus type="button" aria-label="Đóng cài đặt" onClick={onClose} className="grid size-10 place-items-center rounded-full text-subtle transition hover:bg-[#f1f5f2] hover:text-brand-dark focus:outline-none focus:ring-2 focus:ring-brand/30">
            <Icon name="x" size={20} />
          </button>
        </header>

        <div data-testid="account-dialog-body" className="flex min-h-0 flex-1 flex-col overflow-y-auto md:grid md:grid-cols-[220px_minmax(0,1fr)] md:overflow-hidden">
          <aside className="shrink-0 border-b border-[#216b51] bg-[#2a765b] p-2.5 md:h-full md:border-b-0 md:border-r md:p-3">
            <nav aria-label="Tài khoản" className="flex gap-2 overflow-x-auto md:h-full md:flex-col md:overflow-visible">
              <button type="button" aria-current={active === 'profile' ? 'page' : undefined} onClick={() => onTabChange('profile')} className={tabClass(active === 'profile')}>
                <Icon name="user-circle" size={18} />
                Hồ sơ
              </button>
              <button type="button" aria-current={active === 'permissions' ? 'page' : undefined} onClick={() => onTabChange('permissions')} className={tabClass(active === 'permissions')}>
                <Icon name="shield-lock" size={18} />
                Quyền theo vai trò
              </button>
              {session && (
                <button
                  type="button"
                  onClick={() => { onClose(); void session.logout() }}
                  className="hidden min-w-max cursor-pointer items-center gap-2.5 rounded-xl px-3.5 py-3 text-left text-sm font-semibold text-[#ffd8d4] transition-colors hover:bg-white/10 md:mt-auto md:flex md:w-full"
                >
                  <Icon name="logout" size={18} />
                  Đăng xuất
                </button>
              )}
            </nav>
          </aside>

          <div data-testid="account-dialog-content" className="@container min-w-0 bg-[#fbfbf8] px-4 pb-8 pt-7 sm:px-6 sm:pb-8 sm:pt-8 md:h-full md:min-h-0 md:overflow-y-auto">
            {active === 'profile' ? <AccountProfilePanel /> : <RolePermissionsPanel />}
          </div>
        </div>
      </div>
    </div>
  )
}
