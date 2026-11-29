// Entry-specific façade. Entry data is backend-owned; do not expose the
// localStorage-backed domain collections through this feature boundary.
export {
  entryPaymentVoidEnabled,
  voidEntryPayment,
  entryLineCorrectionEnabled,
  entryReceiverEditable,
  entryHistoryDemoEnabled,
  correctEntryHistoryDemo,
  entryVoidCheck,
  entryVoucherVoidCheck,
  voidEntryLine,
  correctEntryLine,
  commitEntryExcel,
  discardHerdEntryDraft,
  downloadEntryAttachment,
  downloadEntryImportTemplate,
  entryExcelBackendEnabled,
  entryPaymentDefaults,
  listEntrySourceFilters,
  newEntryDefaults,
  getEntryDraftState,
  herdEntryApi,
  listEntrySellers,
  saveEntrySeller,
  listEntryPens,
  listEntryVaccines,
  listEntryBreeds,
  listEntryPurposes,
  getEntryLifeStageAges,
  listEntryParentCattle,
  listPendingEntryCalves,
  markCalfDiedBeforeRegistration,
  previewEntryExcel,
  removeEntryAttachment,
  saveHerdEntry,
  voidHerdEntry,
} from './herdEntryApi'
export type { EntrySeller, EntrySellerInput } from './herdEntryBackendApi'

// Kept as a compatibility façade for existing Entry tests/components. Its
// implementation is the backend pen endpoint, never the local collection.
import { listEntryPens } from './herdEntryApi'
export const pens = { list: listEntryPens }
