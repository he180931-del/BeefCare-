import { useEffect, useRef, useState } from 'react'
import { useSession } from '../../../app/session/sessionContext'
import { Icon, UserIdentity, handleMenuArrowKey } from '../../../shared/ui'
import { useAccountDialog } from './AccountDialogContext'

const initialsOf = (fullName: string) => {
  const words = fullName.trim().split(/\s+/).filter(Boolean)
  if (!words.length) return ''
  const first = words[0].charAt(0)
  return (words.length > 1 ? first + words[words.length - 1].charAt(0) : first).toLocaleUpperCase('vi')
}

export function AccountMenu({ fallbackName, fallbackInitials, fallbackRole }: {
  fallbackName?: string
  fallbackInitials?: string
  fallbackRole?: string
}) {
  const session = useSession()
  const { openAccountDialog } = useAccountDialog()
  const [open, setOpen] = useState(false)
  const menuRef = useRef<HTMLDivElement>(null)
  const triggerRef = useRef<HTMLButtonElement>(null)
  const name = session?.fullName ?? fallbackName ?? ''
  const initials = (session ? initialsOf(session.fullName) : fallbackInitials) || ''
  const role = fallbackRole ?? session?.role ?? ''

  useEffect(() => {
    if (!open) return
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpen(false)
        triggerRef.current?.focus()
      }
    }
    const onPointerDown = (event: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(event.target as Node)) setOpen(false)
    }
    window.addEventListener('keydown', onKey)
    window.addEventListener('mousedown', onPointerDown)
    return () => {
      window.removeEventListener('keydown', onKey)
      window.removeEventListener('mousedown', onPointerDown)
    }
  }, [open])

  if (!name) return null

  return (
    <div ref={menuRef} className="relative shrink-0">
      <button
        ref={triggerRef}
        type="button"
        aria-haspopup="menu"
        data-account-menu-trigger="true"
        aria-expanded={open}
        aria-label={`${name}${role ? `, ${role}` : ''}`}
        onClick={() => setOpen((value) => !value)}
        onKeyDown={(event) => {
          if (event.key === 'ArrowDown' && !open) {
            event.preventDefault()
            setOpen(true)
            requestAnimationFrame(() => menuRef.current?.querySelector<HTMLElement>('[role="menuitem"]')?.focus())
          }
        }}
        className="max-w-[220px] cursor-pointer rounded-xl border-0 bg-transparent p-0 text-left shadow-none focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-brand"
      >
        <UserIdentity initials={initials} name={name} nameClassName="font-bold" />
      </button>
      {open && (
        <div role="menu" onKeyDown={handleMenuArrowKey} className="absolute right-0 top-[52px] z-40 w-[200px] rounded-xl border border-field bg-white py-1 text-xs shadow-lg">
          <button role="menuitem" type="button" onClick={() => { setOpen(false); openAccountDialog('profile') }} className="flex w-full cursor-pointer items-center gap-2 px-3 py-2 text-left text-ink hover:bg-page focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-brand">
            <Icon name="user-circle" />Hồ sơ của tôi
          </button>
          {session && (
            <button role="menuitem" type="button" onClick={() => { setOpen(false); void session.logout() }} className="flex w-full cursor-pointer items-center gap-2 px-3 py-2 text-left text-err-fg hover:bg-page focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-brand">
              <Icon name="logout" />Đăng xuất
            </button>
          )}
        </div>
      )}
    </div>
  )
}
