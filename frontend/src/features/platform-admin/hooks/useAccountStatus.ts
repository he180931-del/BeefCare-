import { platformAdminApi } from '../api/platformAdminApi'
import { useCommandKey } from './useCommandKey'
import type { AccountChange, AccountDetail } from '../types'

/**
 * Account status command boundary for SCR-16 suspend / restore dialogs (UC-FE03-08, D32).
 * Components keep only form state and presentation; API calls and retry-key
 * semantics stay in the feature hook.
 */
export function useAccountStatus(account: Pick<AccountDetail, 'id' | 'version'>) {
  const requestKey = useCommandKey()

  const suspendAccount = (command: AccountChange) => {
    const key = requestKey.keyFor([account.id, 'suspend', command.reason, command.expectedVersion])
    return platformAdminApi.suspendAccount(account.id, command, key)
  }
  const restoreAccount = (command: AccountChange) => {
    const key = requestKey.keyFor([account.id, 'restore', command.reason, command.expectedVersion])
    return platformAdminApi.restoreAccount(account.id, command, key)
  }

  return { suspendAccount, restoreAccount, clearRequestKey: requestKey.clear }
}
