import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useSession } from '../../../app/session/sessionContext'
import { AccountDialog } from './AccountDialog'

export type AccountDialogTab = 'profile' | 'permissions'

type AccountDialogController = {
  isOpen: boolean
  openAccountDialog: (tab?: AccountDialogTab) => void
  closeAccountDialog: () => void
  registerMobileShell: () => () => void
}

const NOOP_CONTROLLER: AccountDialogController = {
  isOpen: false,
  openAccountDialog: () => undefined,
  closeAccountDialog: () => undefined,
  registerMobileShell: () => () => undefined,
}

const AccountDialogContext = createContext<AccountDialogController>(NOOP_CONTROLLER)

export function AccountDialogProvider({ children }: { children: ReactNode }) {
  const session = useSession()
  const [search] = useSearchParams()
  const [active, setActive] = useState<AccountDialogTab | null>(null)
  const [mobileShellCount, setMobileShellCount] = useState(0)
  const returnFocusRef = useRef<HTMLElement | null>(null)

  useEffect(() => {
    if (session && ['ho-so', 'doi-mat-khau'].includes(search.get('m') ?? '')) setActive('profile')
  }, [search, session])

  const registerMobileShell = useCallback(() => {
    setMobileShellCount((count) => count + 1)
    return () => setMobileShellCount((count) => Math.max(0, count - 1))
  }, [])

  const controller = useMemo<AccountDialogController>(() => ({
    isOpen: active !== null,
    openAccountDialog: (tab = 'profile') => {
      if (!session) return
      returnFocusRef.current = document.activeElement instanceof HTMLElement ? document.activeElement : null
      setActive(tab)
    },
    closeAccountDialog: () => {
      setActive(null)
      window.setTimeout(() => {
        const target = returnFocusRef.current?.isConnected
          ? returnFocusRef.current
          : document.querySelector<HTMLElement>('[data-account-menu-trigger="true"]')
        target?.focus()
      }, 0)
    },
    registerMobileShell,
  }), [active, registerMobileShell, session])

  return (
    <AccountDialogContext.Provider value={controller}>
      {children}
      {session && active && (
        <AccountDialog
          active={active}
          mobilePage={mobileShellCount > 0}
          onTabChange={setActive}
          onClose={controller.closeAccountDialog}
        />
      )}
    </AccountDialogContext.Provider>
  )
}

export const useAccountDialog = () => useContext(AccountDialogContext)
