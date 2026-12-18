import { entryVoucherVoidCheck } from '../api'
import { useQuery } from '../../../shared/hooks/useQuery'
import type { EntryVoucherVoidCheck, HerdEntry } from '../types'

export function canVoidEntryVoucher(check: EntryVoucherVoidCheck) {
  return check.canVoid && check.rows.length > 0 && check.rows.every(row => row.canVoid)
}

/** Popup Hủy phiếu #2: loads the server-side void check (R-06-15) when the popup opens. */
export function useEntryVoucherVoidCheck(record: HerdEntry) {
  return useQuery<EntryVoucherVoidCheck>(() => entryVoucherVoidCheck(record), [record.id, record.backendId, record.version])
}
