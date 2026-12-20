import type { CattleInput } from '../../cattle'
import type { EntryCalf, EntryLineCommandResult, EntryLineCorrectionInput, EntryLineNotice, EntryLineVoidCheck, EntryLineVoidInput, EntryPayment, EntryVoidOutcome, EntryVoucherVoidCheck, HerdEntry } from '../types'
import type { Pen } from '../../pen-management'
import { asRecord, asRows, nullableNumber, numberValue, textValue } from '../../../shared/api/parse'
import type { BackendTransport } from '../../../shared/api/backendTransport'
import { isoDate } from '../../../shared/lib/date/isoDate'
import { birthAccuracy, declaration, entryType, enumPaymentMethod, findNamedId, findPurposeId, fullDate, lifeStage, mapDocuments, mapPendingCalf, mapVoucher, mergeDocuments, sex, unwrapVoucher } from './herdEntryMapper'
import type { LifeStageAges } from '../domain/entryLifeStage'
import { BackendError } from '../../../shared/api/backendClient'
import { requireVersion, type VoucherPaymentSnapshot, type VoucherSnapshot } from '../../../shared/api/snapshotVersion'
import { voidVoucherPayment } from '../../../shared/api/voucherPayments'
import type { VoidVoucherPaymentInput } from '../../../shared/domain/voucherPayment'

export type { BackendTransport } from '../../../shared/api/backendTransport'

/**
 * attempt: one per opened entry form. A new voucher has no id, so without it two forms with the same content (a calf
 * registered again after its voucher was voided) would share the Idempotency-Key and replay the voided voucher.
 */
type SaveInput = { id?: string; expectedVersion?: number; record: Partial<HerdEntry>; cattleRows?: CattleInput[]; documents?: File[]; attempt?: string }
type PaymentInput = Pick<EntryPayment, 'date' | 'amount' | 'method' | 'ref'> & { note?: string }

export type EntryListFilters = { type?: 'PURCHASE' | 'FARM_BORN'; from?: string; to?: string; sellerId?: number; sellerName?: string }
export type EntryListView = { rows: HerdEntry[]; tiles: Record<string, unknown>; counts: Record<string, number> }
export type EntrySeller = { id: string; name: string; phone: string; area: string; active: boolean }
export type EntrySellerInput = { name: string; phone: string; area: string }
export type EntryVaccineOption = { id: number; code: string; name: string; available: boolean }
export type EntryBreedOption = { id: number; code: string; name: string; available: boolean }
export type EntryPurposeOption = { id: number; name: string; purposeType: string; available: boolean }
export type EntryParentOption = { id: number; code: string; sex: 'MALE' | 'FEMALE'; name: string }

const canonical = (value: unknown): string => {
  if (value === null) return 'null'
  if (value === undefined) return 'undefined'
  if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') return JSON.stringify(value)
  if (Array.isArray(value)) return `[${value.map(canonical).join(',')}]`
  const record = value as Record<string, unknown>
  return `{${Object.keys(record).sort().map((key) => `${JSON.stringify(key)}:${canonical(record[key])}`).join(',')}}`
}

const digest = (value: unknown): string => {
  const input = canonical(value)
  let first = 2166136261
  let second = 16777619
  for (let index = 0; index < input.length; index += 1) {
    const code = input.charCodeAt(index)
    first = Math.imul(first ^ code, 16777619)
    second = Math.imul(second ^ code, 2166136261)
  }
  return `${(first >>> 0).toString(16).padStart(8, '0')}${(second >>> 0).toString(16).padStart(8, '0')}`
}

const requestKey = (prefix: string, value: unknown): string => `${prefix}:${digest(value)}`

const lineNotice = (value: unknown): EntryLineNotice | null => {
  if (value == null) return null
  const row = asRecord(value)
  return { code: textValue(row.code), params: asRecord(row.params), message: textValue(row.message) }
}
const voidCheckRow = (value: unknown): EntryLineVoidCheck => {
  const row = asRecord(value)
  return {
    entryId: nullableNumber(row.entryId) ?? undefined, lineNo: nullableNumber(row.lineNo) ?? undefined,
    cattleId: nullableNumber(row.cattleId) ?? undefined, cattleCode: textValue(row.cattleCode),
    eventsAfterEntry: Array.isArray(row.eventsAfterEntry) ? row.eventsAfterEntry.map(item => textValue(item)).filter(Boolean) : [],
    canVoid: row.canVoid === true, reason: textValue(row.reason) || null,
  }
}
const lineResult = (value: unknown): EntryLineCommandResult => {
  const row = asRecord(value)
  return { notice: lineNotice(row.notice), overpaidNotice: lineNotice(row.overpaidNotice) }
}

const digestBytes = async (bytes: Uint8Array): Promise<string> => {
  if (globalThis.crypto?.subtle) {
    const copied = new Uint8Array(bytes.byteLength)
    copied.set(bytes)
    const buffer = await globalThis.crypto.subtle.digest('SHA-256', copied.buffer)
    return [...new Uint8Array(buffer)].map((byte) => byte.toString(16).padStart(2, '0')).join('')
  }
  return digest(bytes)
}

const readFileBytes = async (file: File): Promise<ArrayBuffer> => {
  if (typeof file.arrayBuffer === 'function') return file.arrayBuffer()
  return new Promise<ArrayBuffer>((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => reader.result instanceof ArrayBuffer ? resolve(reader.result) : reject(new Error('Không thể đọc nội dung chứng từ'))
    reader.onerror = () => reject(reader.error ?? new Error('Không thể đọc nội dung chứng từ'))
    reader.readAsArrayBuffer(file)
  })
}

const fileDigest = async (file: File): Promise<string> => {
  const metadata = new TextEncoder().encode(`${file.name}\u0000${file.type}\u0000${file.size}\u0000${file.lastModified}\u0000`)
  const content = new Uint8Array(await readFileBytes(file))
  const bytes = new Uint8Array(metadata.length + content.length)
  bytes.set(metadata)
  bytes.set(content, metadata.length)
  return digestBytes(bytes)
}

export function createHerdEntryBackendApi({ transport, farmId }: { transport: BackendTransport; farmId: string | number | null }) {
  const root = transport.farmPath(farmId, '/entry-vouchers')
  const entryPath = (entryId: number) => transport.farmPath(farmId, `/herd-entries/${entryId}`)
  const entryVoidCheck = async (entryId: number): Promise<EntryLineVoidCheck> => voidCheckRow(await transport.get(`${entryPath(entryId)}/void-check`))
  const voidEntryLine = async (entryId: number, input: EntryLineVoidInput): Promise<EntryLineCommandResult> => {
    const body = { reason: input.reason.trim(), expectedVersion: requireVersion(input.expectedVersion) }
    return lineResult(await transport.command(`${entryPath(entryId)}/void`, body, {
      key: `beefcare-entry-line-void-${digest({ entryId, ...body })}`,
    }))
  }
  const correctEntryLine = async (entryId: number, input: EntryLineCorrectionInput): Promise<EntryLineCommandResult> => {
    const body = { reason: input.reason.trim(), expectedVersion: requireVersion(input.expectedVersion), voucherVersion: requireVersion(input.voucherVersion),
      changes: Object.fromEntries(Object.entries(input.changes).filter(([, value]) => value != null)),
    }
    return lineResult(await transport.command(entryPath(entryId), body, {
      method: 'PATCH', key: `beefcare-entry-line-correct-${digest({ entryId, ...body })}`,
    }))
  }
  const listView = async (filters: EntryListFilters = {}): Promise<EntryListView> => {
    const params = new URLSearchParams()
    if (filters.type) params.set('type', filters.type)
    if (filters.from) params.set('from', filters.from)
    if (filters.to) params.set('to', filters.to)
    if (filters.sellerId != null) params.set('sellerId', String(filters.sellerId))
    const body = asRecord(await transport.get(params.size ? `${root}?${params.toString()}` : root))
    return {
      rows: asRows(body.items).map(mapVoucher),
      tiles: asRecord(body.tiles),
      counts: Object.fromEntries(Object.entries(asRecord(body.statusCounts)).flatMap(([key, value]) => typeof value === 'number' ? [[key, value]] : [])),
    }
  }
  const list = async (): Promise<HerdEntry[]> => (await listView()).rows
  const listPens = async (): Promise<Pen[]> => {
    const response = await transport.get(transport.farmPath(farmId, '/pens'))
    const body = asRecord(response)
    // PenResource returns PenListDTO `{ pens: [...] }`; accepting a bare array
    // here also keeps the adapter tolerant of the older local proxy response.
    const rows = Array.isArray(response) ? asRows(response) : asRows(body.pens)
    return rows.map((pen) => {
      const envelope = asRecord(pen.currentCriteria)
      const criteria = asRecord(envelope.criteria ?? envelope)
      const list = (value: unknown) => Array.isArray(value) ? value.map((item) => textValue(item)).filter(Boolean) : undefined
      return {
        id: numberValue(pen.id), code: textValue(pen.code), name: textValue(pen.name, textValue(pen.code)), count: numberValue(pen.headcount), capacity: numberValue(pen.capacity),
        status: pen.status === 'INACTIVE' ? 'INACTIVE' : 'ACTIVE', cows: [], accept: textValue(pen.acceptsSummary),
        receptionCriteria: {
          purposeTypes: list(criteria.purposeTypes),
          lifeStages: list(criteria.lifeStages),
          sex: textValue(criteria.sex) || undefined,
          minAgeMonths: criteria.minAgeMonths == null ? null : numberValue(criteria.minAgeMonths),
          minWeightKg: criteria.minWeightKg == null ? null : numberValue(criteria.minWeightKg),
        },
      }
    })
  }
  const resolve = async (code: string, backendId?: number): Promise<{ backendId: number }> => {
    if (backendId != null) return { backendId }
    const row = (await list()).find((item) => item.id === code || String(item.backendId) === code)
    if (!row) throw new BackendError(404, { message: `Không tìm thấy phiếu nhập ${code}` })
    return { backendId: numberValue(row.backendId) }
  }
  const discard = async (code: string, expectedVersion: number | undefined, backendId?: number): Promise<void> => {
    const version = requireVersion(expectedVersion)
    const current = await resolve(code, backendId)
    await transport.command(`${root}/${current.backendId}?expectedVersion=${version}`, undefined, {
      method: 'DELETE', key: requestKey('entry-discard', { voucherId: current.backendId, version }),
    })
  }
  const get = async (code: string, knownBackendId?: number): Promise<HerdEntry> => {
    const { backendId } = await resolve(code, knownBackendId)
    const [voucherBody, documentBody, breedsBody] = await Promise.all([
      transport.get(`${root}/${backendId}`),
      transport.get(`${root}/${backendId}/attachments`),
      transport.get(transport.farmPath(farmId, '/catalogues/breeds')),
    ])
    const result = mapVoucher(voucherBody, [], breedsBody)
    result.detail = {
      ...result.detail,
      docs: mapDocuments(documentBody, root, backendId),
    }
    return result
  }
  const downloadAttachment = async (code: string, attachmentId: number): Promise<Blob> => {
    const { backendId } = await resolve(code)
    const result = await transport.get(`${root}/${backendId}/attachments/${attachmentId}`)
    if (!(result instanceof Blob)) throw new Error('Backend không trả về nội dung chứng từ hợp lệ')
    return result
  }
  const removeAttachment = async (code: string, attachmentId: number): Promise<void> => {
    const { backendId } = await resolve(code)
    await transport.command(`${root}/${backendId}/attachments/${attachmentId}`, undefined, { method: 'DELETE' })
  }
  const downloadImportTemplate = async (): Promise<Blob> => {
    const result = await transport.get(`${root}/import-template`)
    if (!(result instanceof Blob)) throw new Error('Backend không trả về file mẫu Excel hợp lệ')
    return result
  }
  const importExcel = async (code: string, file: File, commit: boolean): Promise<unknown> => {
    const { backendId } = await resolve(code)
    const form = new FormData()
    form.append('file', file)
    return transport.command(`${root}/${backendId}/import?commit=${commit ? 'true' : 'false'}`, form, {
      key: requestKey(commit ? 'entry-excel-commit' : 'entry-excel-preview', { voucherId: backendId, file: await fileDigest(file) }),
    })
  }
  const previewExcel = (code: string, file: File) => importExcel(code, file, false)
  const commitExcel = (code: string, file: File) => importExcel(code, file, true)
  const save = async ({ id, expectedVersion, record, cattleRows, documents = [], attempt }: SaveInput): Promise<HerdEntry> => {
    const version = id ? requireVersion(expectedVersion) : null
    const existing = id ? await resolve(id, record.backendId) : null
    const draft = record.draft ?? {}
    const detail = record.detail ?? {}
    const lineRows = cattleRows ?? (record.draft?.calves ?? record.draft?.cows ?? [])
    const persistedDocuments = existing
      ? mapDocuments(await transport.get(`${root}/${existing.backendId}/attachments`), root, existing.backendId)
      : []
    const [pensBody, breedsBody, purposesBody, partnersBody] = await Promise.all([
      transport.get(transport.farmPath(farmId, '/pens')),
      transport.get(transport.farmPath(farmId, '/catalogues/breeds')),
      transport.get(transport.farmPath(farmId, '/catalogues/production-purposes')),
      transport.get(transport.farmPath(farmId, '/trading-partners?role=SELLER')),
    ])
    const penRows = asRows(asRecord(pensBody).pens ?? pensBody)
    const sourceName = textValue(detail.sourceName ?? record.source).split(' · ')[0].trim()
    const draftSellerId = /^\d+$/.test(textValue(draft.sourceId)) ? Number(draft.sourceId) : null
    const sellerId = entryType(record.type) === 'PURCHASE'
      ? (draftSellerId && asRows(partnersBody).some((partner) => nullableNumber(partner.id) === draftSellerId)
        ? draftSellerId
        : sourceName ? findNamedId(partnersBody, sourceName) : null)
      : null
    const farmBorn = entryType(record.type) === 'FARM_BORN'
    const body = {
      entryType: entryType(record.type), entryDate: textValue(record.date ?? draft.date), sellerId: farmBorn ? null : sellerId,
      note: textValue(draft.note ?? detail.note) || null,
      ...(farmBorn ? {} : { newSeller: !sellerId && sourceName ? { name: sourceName, phone: textValue(detail.phone), area: '' } : null }),
      // GBR-92: one basis belongs to the voucher, including empty drafts and Excel rows.
      ...(farmBorn ? {} : { quarantineCertNo: textValue(draft.quarantine ?? detail.quarantine ?? record.quarantine) || null, vehiclePlate: textValue(draft.plate ?? detail.plate) || null, pricingBasis: (draft.pricing ?? record.pricing) === 'con' ? 'PER_HEAD' : 'PER_KG', transportFee: numberValue(draft.freight ?? detail.freight), amountPaid: numberValue(draft.paid ?? record.paid), paymentMethod: enumPaymentMethod(draft.method ?? detail.method), paymentDueDate: textValue(draft.due ?? detail.due) || null }),
      lines: lineRows.map((cow) => {
        const hist = asRecord(cow.hist)
        const vaccineItems = Array.isArray(hist.vaccineItems) ? hist.vaccineItems.map(asRecord) : []
        const diseaseItems = Array.isArray(hist.diseaseItems) ? hist.diseaseItems.map((item) => textValue(item).trim()).filter(Boolean) : []
        const barn = textValue(cow.barn)
        const basis = cow.weightBasis ?? (numberValue(cow.weight) > 0 ? (cow.estimated ? 'ESTIMATED' : 'MEASURED') : null)
        const keepWeight = farmBorn ? cow.pricing !== 'con' && Boolean(basis) : numberValue(cow.weight) > 0
        const selectedPurposeId = nullableNumber(cow.purposeId)
        // The catalogue ID chosen on screen wins; the name match only serves legacy rows that carry a name alone.
        const purposeId = selectedPurposeId != null && selectedPurposeId > 0
          ? selectedPurposeId
          : findPurposeId(purposesBody, textValue(cow.purpose))
        return {
          earTagNumber: textValue(cow.tag) || null, name: textValue(cow.name) || null, photoUrl: null, colourMarkings: textValue(cow.colourMarkings) || null,
          breedId: nullableNumber(cow.breedId) ?? findNamedId(breedsBody, textValue(cow.breed)), sex: sex(cow.sex), birthDate: fullDate(cow.dob ?? cow.born),
          birthDateAccuracy: birthAccuracy(cow.dobAccuracy), ageMonths: farmBorn ? null : nullableNumber(cow.ageMonths), lifeStage: lifeStage(cow.stage ?? cow.group, farmBorn),
          purposeId, entryWeightKg: keepWeight ? numberValue(cow.weight) : null,
          weightBasis: keepWeight ? basis : null, penId: findNamedId(penRows.map((pen) => ({ ...pen, name: pen.code })), barn) ?? nullableNumber(cow.penId),
          unitPrice: numberValue(cow.unitPrice), quarantineUntil: textValue(cow.quarantineUntil) || null, warningReason: textValue(cow.warningReason) || null,
          vaccination: {
            status: declaration(hist.vaccine),
            informationSource: textValue(hist.vaccineDeclarationSource ?? hist.vaccineSource ?? hist.vaccineNote) || null,
            items: (vaccineItems.length ? vaccineItems : (hist.vaccineId != null || textValue(hist.vaccineName) || textValue(hist.vaccineDate) || textValue(hist.vaccineSource)) ? [{ vaccineId: nullableNumber(hist.vaccineId), vaccineName: textValue(hist.vaccineName) || null, date: fullDate(hist.vaccineDate), informationSource: textValue(hist.vaccineSource) || null }] : []).map((item) => ({ vaccineId: nullableNumber(item.vaccineId), vaccineName: textValue(item.vaccineName) || null, date: fullDate(item.date ?? item.vaccineDate), informationSource: textValue(item.informationSource ?? item.vaccineSource) || null })),
          },
          disease: { status: declaration(hist.disease), description: (diseaseItems.length ? diseaseItems : [textValue(hist.diseaseNote)]).filter(Boolean).join('\n') || null },
          reproduction: { status: declaration(hist.repro), earlierCalvings: nullableNumber(hist.earlierCalvings), pregnantAtEntry: textValue(hist.pregnantAtEntry) || 'UNKNOWN', estMonthsPregnant: textValue(hist.pregnantAtEntry) === 'YES' ? nullableNumber(hist.pregnancyMonths) : null, description: textValue(hist.reproductionNote) || null },
          // D55: parentage comes from the referenced calving; never submit parent overrides.
          calfOutcomeId: nullableNumber(cow.calfOutcomeId),
        }
      }),
      expectedVersion: version,
    }
    const operationKey = requestKey('entry-save', { id: id ?? null, ...(!id && attempt ? { attempt } : {}), body })
    const saved = unwrapVoucher(await transport.command(existing ? `${root}/${existing.backendId}` : root, body, { ...(existing ? { method: 'PUT' } : {}), key: operationKey }))
    const voucherId = numberValue(saved.id)
    const persistedDraft = mapVoucher(saved)
    const uploadedDocuments = []
    try {
      for (const document of documents) {
        const form = new FormData()
        form.append('file', document)
        uploadedDocuments.push(await transport.command(`${root}/${voucherId}/attachments`, form, { key: requestKey('entry-attachment', { voucherId, file: await fileDigest(document) }) }))
      }
      if (record.status !== 'Đã nhập') {
        const result = mapVoucher(saved)
        result.detail = { ...result.detail, docs: mergeDocuments(persistedDocuments, detail.docs, mapDocuments(uploadedDocuments, root, voucherId)) }
        return result
      }
      const postBody = { expectedVersion: requireVersion(saved.version), printQr: Boolean(draft.printQr ?? record.printQr) }
      const posted = await transport.command(`${root}/${voucherId}/post`, postBody, { key: requestKey('entry-post', { voucherId, body: postBody }) })
      const result = mapVoucher(unwrapVoucher(posted))
      result.detail = { ...result.detail, docs: mergeDocuments(persistedDocuments, detail.docs, mapDocuments(uploadedDocuments, root, voucherId)) }
      return result
    } catch (failure) {
      persistedDraft.detail = { ...persistedDraft.detail, docs: mergeDocuments(persistedDocuments, detail.docs, mapDocuments(uploadedDocuments, root, voucherId)) }
      if (failure && typeof failure === 'object') Object.assign(failure, { persistedDraft })
      throw failure
    }
  }
  // GET …/entry-vouchers/{id}/void-check: per cattle the events after entry (R-06-15, popup Hủy phiếu #2).
  const voucherVoidCheck = async (code: string, backendId?: number): Promise<EntryVoucherVoidCheck> => {
    const current = await resolve(code, backendId)
    const body = asRecord(await transport.get(`${root}/${current.backendId}/void-check`))
    return {
      canVoid: body.canVoid === true, paid: numberValue(body.paid), rows: asRows(body.rows).map(voidCheckRow),
      confirm: lineNotice(body.confirm), blocked: lineNotice(body.blocked),
    }
  }
  const voidVoucher = async (code: string, { reason, expectedVersion, backendId }: VoucherSnapshot & { reason: string }): Promise<EntryVoidOutcome> => {
    const version = requireVersion(expectedVersion)
    const current = await resolve(code, backendId)
    const body = { reason, expectedVersion: version }
    const result = asRecord(await transport.command(`${root}/${current.backendId}/void`, body, { key: requestKey('entry-void', { voucherId: current.backendId, ...body }) }))
    const record = mapVoucher(unwrapVoucher(result))
    // MSG-FE06-22 from EntryDtos.VoidResult.notice; the spec text is the fallback.
    return { record, notice: lineNotice(result.notice)?.message || `Đã hủy phiếu ${record.id || code}.` }
  }
  const recordPayment = async (code: string, payment: PaymentInput, snapshot: VoucherPaymentSnapshot): Promise<HerdEntry> => {
    const version = requireVersion(snapshot?.voucherVersion)
    const current = await resolve(code, snapshot?.backendId)
    const body = {
      paymentDate: isoDate(payment.date), amount: payment.amount, method: enumPaymentMethod(payment.method), reference: payment.ref || null,
      note: payment.note || null, voucherVersion: version,
    }
    const key = `beefcare-entry-payment-${digest({ voucherId: current.backendId, ...body })}`
    await transport.command(transport.farmPath(farmId, `/vouchers/entry/${current.backendId}/payments`), body, { key })
    return get(code, current.backendId)
  }
  const voidPayment = (paymentId: number, input: VoidVoucherPaymentInput) => voidVoucherPayment(transport, farmId, paymentId, input)
  const pendingCalves = async (): Promise<EntryCalf[]> => asRows(await transport.get(transport.farmPath(farmId, '/pending-calves'))).map(mapPendingCalf)
  const diedBeforeRegistration = async (calfOutcomeId: number, reason: string): Promise<EntryCalf> => {
    const result = await transport.command(
      transport.farmPath(farmId, `/pending-calves/${calfOutcomeId}/died-before-registration`),
      { reason },
      { key: requestKey('pending-calf-died', { calfOutcomeId, reason }) },
    )
    return mapPendingCalf(asRecord(result))
  }
  const mapSeller = (row: Record<string, unknown>, fallback: Partial<EntrySeller> = {}): EntrySeller => ({
    id: String(numberValue(row.id)), name: textValue(row.name, fallback.name ?? ''), phone: textValue(row.phone, fallback.phone ?? ''),
    area: textValue(row.area, fallback.area ?? ''), active: textValue(row.status, 'ACTIVE') === 'ACTIVE',
  })
  const sellers = async (): Promise<EntrySeller[]> => asRows(await transport.get(transport.farmPath(farmId, '/trading-partners?role=SELLER'))).map((row) => mapSeller(row))
  /** FE-06 "+ Thêm nguồn mới": POST /trading-partners with the SELLER role only. */
  const saveSeller = async (input: EntrySellerInput, options: { key?: string } = {}): Promise<EntrySeller> => {
    const name = input.name.trim()
    const phone = input.phone.trim()
    const area = input.area.trim()
    if (!name) throw new Error('Tên người bán là bắt buộc.')
    const response = await transport.command(transport.farmPath(farmId, '/trading-partners'), {
      name, phone, area, note: '', seller: true, buyer: false, supplier: false,
    }, { method: 'POST', ...(options.key ? { key: options.key } : {}) })
    return mapSeller(asRecord(response), { name, phone, area })
  }
  const vaccines = async (): Promise<EntryVaccineOption[]> => asRows(asRecord(await transport.get(transport.farmPath(farmId, '/catalogues'))).vaccines).map((row) => ({
    id: numberValue(row.id), code: textValue(row.code), name: textValue(row.name, textValue(row.code)), available: row.available !== false,
  })).filter((row) => row.id > 0 && row.available)
  const breeds = async (): Promise<EntryBreedOption[]> => asRows(await transport.get(transport.farmPath(farmId, '/catalogues/breeds'))).map((row) => ({
    id: numberValue(row.id), code: textValue(row.code), name: textValue(row.name, textValue(row.code)), available: row.available !== false,
  })).filter((row) => row.id > 0 && row.available)
  const parentCattle = async (): Promise<EntryParentOption[]> => {
    const body = asRecord(await transport.get(transport.farmPath(farmId, '/cattle?herdStatus=ACTIVE&size=200')))
    return asRows(body.items).map((row): EntryParentOption => ({ id: numberValue(row.id), code: textValue(row.code ?? row.displayCode), sex: row.sex === 'MALE' ? 'MALE' : 'FEMALE', name: textValue(row.name) })).filter((row) => row.id > 0)
  }
  const purposes = async (): Promise<EntryPurposeOption[]> => asRows(await transport.get(transport.farmPath(farmId, '/catalogues/production-purposes'))).map(row => ({
    id: numberValue(row.id), name: textValue(row.name), purposeType: textValue(row.purposeType), available: row.available !== false && row.status !== 'INACTIVE',
  })).filter(row => row.id > 0 && row.available)
  // GET …/entry-vouchers/life-stage-proposal: stage ages of the farm parameter version effective on the entry date.
  const lifeStageAges = async (entryDate: string): Promise<LifeStageAges> => {
    const body = asRecord(await transport.get(transport.farmPath(farmId, `/entry-vouchers/life-stage-proposal?entryDate=${encodeURIComponent(entryDate)}`)))
    const ages = { weaningAgeMonths: numberValue(body.weaningAgeMonths), youngStockAgeMonths: numberValue(body.youngStockAgeMonths), adultAgeMonths: numberValue(body.adultAgeMonths) }
    if (!(ages.weaningAgeMonths > 0 && ages.weaningAgeMonths < ages.youngStockAgeMonths && ages.youngStockAgeMonths < ages.adultAgeMonths)) {
      throw new Error('Máy chủ không trả về mốc tuổi giai đoạn sống hợp lệ.')
    }
    return ages
  }
  return { list, listView, listPens, lifeStageAges, get, save, discard, voidVoucher, recordPayment, voidPayment, pendingCalves, diedBeforeRegistration, sellers, saveSeller, vaccines, breeds, purposes, parentCattle, downloadAttachment, removeAttachment, downloadImportTemplate, previewExcel, commitExcel, entryVoidCheck, voucherVoidCheck, voidEntryLine, correctEntryLine }
}
