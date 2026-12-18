import { businessDate } from '../../../shared/lib/date/farmTime'
import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useNavigate, useParams, useSearchParams } from 'react-router-dom'
import Layout from '../../../app/layouts/FarmPlatformLayout'
import { useSession } from '../../../app/session/sessionContext'
import { useModalParam } from '../../../shared/hooks/useModalParam'
import { Badge, Button, Card, DateInput, Field, Icon, Info, inputCls, Note, PageHeader, Select, Table, Td, Th } from '../../../shared/ui'
import { AttachmentList, FileDropzone } from '../../../shared/ui'
import { listFeedStock } from '../api/feedStockApi'
import { feedReceiptServerBacked, downloadFeedReceiptAttachment, downloadFeedReceiptPaymentAttachment, listFeedReceiptAttachments, listFeedReceiptMembers, removeFeedReceiptAttachment, uploadFeedReceiptAttachment } from '../api/feedReceiptApi'
import { listFeedSuppliers } from '../api/feedCatalogueApi'
import { useFeedReceiptForm } from '../hooks/useFeedReceiptForm'
import { blankFeedReceiptLine, initialFeedReceiptForm, minimumExpiryDate, todayIso, type FeedReceiptFormLine, type FeedReceiptFormValues } from '../domain/feedReceiptForm'
import { toFeedReceiptDraftInput } from '../api/feedReceiptPayload'
import { validateFeedReceiptForm } from '../validation/feedReceiptValidation'
import { deriveFeedStockStatus } from '../domain/feedStockStatus'
import { feedReceiptError } from '../domain/feedReceiptErrors'
import { FEED_DOCUMENT_ACCEPT, prepareFeedDocumentFile } from '../domain/feedDocumentFile'
import { feedGroupLabel, formatDate, formatKg, formatMoney, formatNumber, formatVnd } from '../domain/feedLabels'
import type { FeedSupplier } from '../types/feedCatalogue'
import type { FeedReceipt, FeedReceiptAttachment, FeedReceiptPayment, FeedReceiptPaymentResult } from '../types/feedReceipt'
import type { FeedReceiptDemoRecord } from '../types/feedReceiptDemo'
import FeedManagementTabs from '../components/FeedManagementTabs'
import { FeedReceiptAudit } from '../components/FeedReceiptAudit'
import { FeedReceiptPrintView } from '../components/FeedReceiptPrintView'
import { FeedReceiptDiscardDialog, FeedReceiptPaymentDialog, FeedReceiptPaymentVoidDialog, FeedReceiptVoidDialog, FeedSupplierQuickDialog } from '../components/FeedReceiptDialogs'
import { newFeedCommandKey } from '../api/command'

const TITLE = 'Thức ăn › Phiếu nhập kho'
const newReceiptCommandKey = () => newFeedCommandKey('feed-receipt')

const withPaymentResult = (receipt: FeedReceipt, result: FeedReceiptPaymentResult): FeedReceipt => ({
  ...receipt,
  amountPaid: result.summary.paid,
  outstanding: result.summary.outstanding,
  payments: result.payments ?? receipt.payments,
})

const unitText = (unit: string | undefined, kgPer: number | undefined) => (!unit || unit.toLocaleLowerCase('vi') === 'kg') ? 'kg' : `${unit.toLocaleLowerCase('vi')} ${formatNumber(kgPer ?? 1)} kg`

const normalizePurchaseUnit = (unit: string | undefined) => {
  const trimmed = unit?.trim()
  return !trimmed || trimmed.toLocaleLowerCase('vi') === 'kg' ? 'kg' : trimmed
}

function lineKg(line: FeedReceiptFormLine, feed?: { kgPerPurchaseUnit?: number; purchaseUnit?: string } | null) {
  const amount = Number(line.quantityPurchase)
  const unit = line.purchaseUnit.trim().toLocaleLowerCase('vi')
  const purchaseUnit = feed?.purchaseUnit?.trim().toLocaleLowerCase('vi')
  const conversion = unit !== 'kg' && purchaseUnit && unit === purchaseUnit ? feed?.kgPerPurchaseUnit ?? 1 : 1
  return Number.isFinite(amount) ? amount * conversion : 0
}

function lineAmount(line: FeedReceiptFormLine) {
  const quantity = Number(line.quantityPurchase)
  const price = Number(line.unitPrice)
  return Number.isFinite(quantity) && Number.isFinite(price) ? Math.round(quantity * price) : 0
}

const STATUS_BADGE: Record<string, { label: string; tone: 'info' | 'ok' | 'outline'; icon?: 'pencil' | 'circle-check' }> = {
  DRAFT: { label: 'NHÁP', tone: 'info', icon: 'pencil' },
  POSTED: { label: 'ĐÃ GHI', tone: 'info', icon: 'pencil' },
  VOIDED: { label: 'ĐÃ HỦY', tone: 'outline' },
}

function nextReceiptCode(codes: readonly string[]) {
  const prefix = `PNK-${businessDate().slice(0, 4)}-`
  const max = Math.max(0, ...codes.filter((code) => code.startsWith(prefix)).map((code) => Number(code.slice(prefix.length)) || 0))
  return `${prefix}${String(max + 1).padStart(4, '0')}`
}

export default function FeedReceiptFormPage() {
  const { id } = useParams()
  const [searchParams] = useSearchParams()
  const navigate = useNavigate()
  const initialFeedItemId = searchParams.get('feedItemId') ?? ''
  const formQuery = useFeedReceiptForm(id)

  if (formQuery.error) {
    return (
      <Layout title={TITLE} user="manager">
        <div role="alert" className="text-sm text-err-fg">{feedReceiptError(formQuery.error, 'Không thể mở phiếu nhập kho.')}</div>
        <div><Button onClick={() => navigate('/thuc-an/phieu-nhap')}>Quay lại danh sách</Button></div>
      </Layout>
    )
  }

  if (formQuery.loading || !formQuery.data) {
    return (
      <Layout title={TITLE} user="manager">
        <p role="status" className="m-0 text-xs text-muted">Đang tải phiếu…</p>
      </Layout>
    )
  }

  if (id && !formQuery.data.receipt) {
    return (
      <Layout title={TITLE} user="manager">
        <PageHeader title="Không tìm thấy phiếu nhập kho" />
        <div><Button onClick={() => navigate('/thuc-an/phieu-nhap')}>Quay lại danh sách</Button></div>
      </Layout>
    )
  }

  return (
    <FeedReceiptForm
      key={id ?? `new-${initialFeedItemId}`}
      record={formQuery.data.receipt}
      stockRows={formQuery.data.stock}
      initialSuppliers={formQuery.data.suppliers}
      initialAttachments={formQuery.data.attachments}
      initialFeedItemId={initialFeedItemId}
      nextCode={feedReceiptServerBacked ? 'Tự sinh khi lưu' : nextReceiptCode(formQuery.data.receipts.map((row) => row.code))}
      onChanged={() => formQuery.refetch()}
      saveDraft={formQuery.saveDraft}
      createAndPost={formQuery.createAndPost}
      postReceipt={formQuery.post}
    />
  )
}

function MoneyBox({ id, value, label }: { id: string; value: string; label: string }) {
  return (
    <div className="relative">
      <input id={id} aria-label={label} readOnly value={value} className={`${inputCls} pr-8`} />
      <span aria-hidden="true" className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-xs text-muted">đ</span>
    </div>
  )
}

function CheckLine({ ok, children }: { ok: boolean; children: ReactNode }) {
  return (
    <div className={`flex gap-2 text-xs ${ok ? 'text-ink' : 'text-err-fg'}`}>
      <span aria-hidden="true" className={`font-bold ${ok ? 'text-brand' : 'text-err-fg'}`}>{ok ? '✓' : '✗'}</span>
      <span>{children}</span>
    </div>
  )
}

function FeedReceiptForm({ record, stockRows, initialSuppliers, initialAttachments, initialFeedItemId, nextCode, onChanged, saveDraft, createAndPost, postReceipt }: {
  record: FeedReceipt | FeedReceiptDemoRecord | null
  stockRows: Awaited<ReturnType<typeof listFeedStock>>
  initialSuppliers: FeedSupplier[]
  initialAttachments: FeedReceiptAttachment[]
  initialFeedItemId: string
  nextCode: string
  onChanged: () => void
  saveDraft: ReturnType<typeof useFeedReceiptForm>['saveDraft']
  createAndPost: ReturnType<typeof useFeedReceiptForm>['createAndPost']
  postReceipt: ReturnType<typeof useFeedReceiptForm>['post']
}) {
  const navigate = useNavigate()
  const session = useSession()
  const [recipientNames, setRecipientNames] = useState<string[]>(() => session?.fullName.trim() ? [session.fullName.trim()] : [])
  const [modal, openModal, closeModal] = useModalParam()
  const [suppliers, setSuppliers] = useState(initialSuppliers)
  const [values, setValues] = useState<FeedReceiptFormValues>(() => {
    const initial = initialFeedReceiptForm(record, initialFeedItemId, session?.fullName ?? '')
    if (!record && initialFeedItemId) {
      const feed = stockRows.find((row) => row.feedItemId === Number(initialFeedItemId))
      if (initial.lines[0] && feed) initial.lines[0].purchaseUnit = normalizePurchaseUnit(feed.purchaseUnit)
    }
    return initial
  })
  const [currentRecord, setCurrentRecord] = useState<FeedReceipt | null>(record)
  const [docs, setDocs] = useState<Array<{ name: string; ext: string }>>([])
  const [attachments, setAttachments] = useState(initialAttachments)
  const [newFiles, setNewFiles] = useState<File[]>([])
  const [paymentToVoid, setPaymentToVoid] = useState<FeedReceiptPayment | null>(null)
  const [error, setError] = useState('')
  const [saving, setSaving] = useState(false)
  const errorRef = useRef<HTMLDivElement>(null)
  const savingRef = useRef(false)
  const saveCommandKey = useRef('')
  const pendingPost = useRef<{ id: number; version: number; key: string } | null>(null)
  const readOnly = Boolean(currentRecord && currentRecord.status !== 'DRAFT')
  const status = currentRecord?.status ?? 'DRAFT'
  const title = !currentRecord ? 'Phiếu nhập kho mới' : `Phiếu nhập kho ${currentRecord.code} · ${status === 'POSTED' ? 'Đã ghi' : status === 'VOIDED' ? 'Đã hủy' : 'Nháp'}`
  const sub = !currentRecord
    ? 'Lưu phiếu sẽ cộng tồn kho từng thức ăn theo đơn vị kg'
    : status === 'POSTED'
      ? 'Phiếu đã ghi chỉ xem. Ghi trả nhà cung cấp, in phiếu, hoặc hủy phiếu khi tồn kho còn đủ để trừ lại.'
      : status === 'VOIDED' ? 'Phiếu đã hủy chỉ xem. Lý do hủy được lưu trong lịch sử phiếu.' : 'Phiếu nháp chưa cộng kho; sửa rồi lưu hoặc cộng kho khi đã nhận đủ hàng.'
  const supplier = suppliers.find((item) => item.id === Number(values.supplierId))

  useEffect(() => {
    if (error) errorRef.current?.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
  }, [error])

  useEffect(() => {
    if (readOnly) return
    let current = true
    listFeedReceiptMembers().then((names) => {
      if (current) setRecipientNames((existing) => [...new Set([...existing, ...names])])
    }).catch(() => {
      // The membership endpoint may be forbidden for this role; current-user suggestions and free text still work.
    })
    return () => { current = false }
  }, [readOnly])

  const summary = useMemo(() => {
    const totalsByFeed = new Map<number, number>()
    for (const line of values.lines) {
      const feed = stockRows.find((row) => row.feedItemId === Number(line.feedItemId))
      if (feed) totalsByFeed.set(feed.feedItemId, (totalsByFeed.get(feed.feedItemId) ?? 0) + lineKg(line, feed))
    }
    const selected = values.lines.map((line) => {
      const feed = stockRows.find((row) => row.feedItemId === Number(line.feedItemId))
      const amountKg = lineKg(line, feed)
      const current = feed?.onHandKg ?? 0
      const after = current + (feed ? totalsByFeed.get(feed.feedItemId) ?? 0 : 0)
      return { line, feed, amountKg, before: current, after }
    })
    const goodsAmount = values.lines.reduce((sum, line) => sum + lineAmount(line), 0)
    const transportFee = Number(values.transportFee) || 0
    const totalPayable = goodsAmount + transportFee
    return {
      selected,
      itemCount: selected.filter((item) => item.feed).length,
      totalKg: selected.reduce((sum, item) => sum + item.amountKg, 0),
      goodsAmount,
      transportFee,
      totalPayable,
      owed: Math.max(0, totalPayable - (Number(values.amountPaid) || 0)),
    }
  }, [currentRecord?.status, stockRows, values.amountPaid, values.lines, values.transportFee])

  const stockSummary = summary.selected.filter((item, index, rows) => item.feed && rows.findIndex((other) => other.feed?.feedItemId === item.feed?.feedItemId) === index)
  const recovered = readOnly ? [] : stockSummary.filter((item) => item.feed && item.feed.status !== 'SUFFICIENT'
    && deriveFeedStockStatus(item.after, item.feed.minimumStockKg, item.feed.averageDailyUseKg) === 'SUFFICIENT')
  const paidAmount = Number(values.amountPaid.trim() || '0')
  const needsPaymentMethod = Number.isFinite(paidAmount) && paidAmount > 0
  const checks = {
    supplier: Boolean(supplier && (supplier.active || supplier.id === currentRecord?.supplierId)),
    feeds: values.lines.length > 0 && values.lines.every((line) => {
      const feed = stockRows.find((row) => row.feedItemId === Number(line.feedItemId))
      return Boolean(feed) && (feed?.available !== false || Boolean(currentRecord?.lines.some((savedLine) => savedLine.feedItemId === feed?.feedItemId)))
    }),
    quantities: values.lines.every((line) => Number(line.quantityPurchase) >= 0.001 && line.unitPrice.trim() !== '' && Number(line.unitPrice) >= 0),
    expiry: values.lines.every((line) => !line.expiryDate || line.expiryDate > values.receiptDate),
    date: Boolean(values.receiptDate) && values.receiptDate <= todayIso(),
    paymentMethod: !needsPaymentMethod || Boolean(values.paymentMethod),
  }

  const update = <K extends keyof Omit<FeedReceiptFormValues, 'lines'>,>(key: K, value: FeedReceiptFormValues[K]) => {
    setValues((current) => ({ ...current, [key]: value }))
    saveCommandKey.current = ''
    pendingPost.current = null
    setError('')
  }
  const updateLine = <K extends Exclude<keyof FeedReceiptFormLine, 'id'>,>(index: number, key: K, value: FeedReceiptFormLine[K]) => {
    setValues((current) => ({
      ...current,
      lines: current.lines.map((line, itemIndex) => itemIndex === index ? { ...line, [key]: value } : line),
    }))
    saveCommandKey.current = ''
    pendingPost.current = null
    setError('')
  }
  const selectFeed = (index: number, feedItemId: string) => {
    const feed = stockRows.find((row) => row.feedItemId === Number(feedItemId))
    setValues((current) => ({
      ...current,
      lines: current.lines.map((line, itemIndex) => itemIndex === index
        ? { ...line, feedItemId, purchaseUnit: normalizePurchaseUnit(feed?.purchaseUnit) }
        : line),
    }))
    saveCommandKey.current = ''
    pendingPost.current = null
    setError('')
  }
  const addLine = () => { saveCommandKey.current = ''; pendingPost.current = null; setValues((current) => ({ ...current, lines: [...current.lines, blankFeedReceiptLine()] })) }
  const removeLine = (index: number) => { saveCommandKey.current = ''; pendingPost.current = null; setValues((current) => ({ ...current, lines: current.lines.filter((_, itemIndex) => itemIndex !== index) })) }
  const adjustQuantity = (index: number, amount: 0.1 | -0.1) => {
    const value = values.lines[index]?.quantityPurchase ?? ''
    const current = Number(value)
    if (!value) {
      if (amount > 0) updateLine(index, 'quantityPurchase', '0.1')
      return
    }
    if (!Number.isFinite(current) || (amount < 0 && current <= 0.1)) return
    const decimals = Math.min(15, Math.max(1, value.split('.')[1]?.length ?? 0))
    updateLine(index, 'quantityPurchase', String(Number((current + amount).toFixed(decimals))))
  }

  const selectNewFiles = (files: File[]) => {
    const accepted: File[] = []
    let firstError = ''
    for (const file of files) {
      const prepared = prepareFeedDocumentFile(file)
      if (prepared.error !== null) {
        if (!firstError) firstError = prepared.error
      } else {
        accepted.push(prepared.file)
      }
    }
    if (accepted.length > 0) {
      saveCommandKey.current = ''
      pendingPost.current = null
      setNewFiles((current) => [...current, ...accepted])
    }
    setError(firstError)
  }

  const uploadPendingFiles = async (receiptId: number) => {
    if (!feedReceiptServerBacked || newFiles.length === 0) return
    for (const file of newFiles) {
      const prepared = prepareFeedDocumentFile(file)
      if (prepared.error !== null) throw new Error(prepared.error)
      const uploaded = await uploadFeedReceiptAttachment(receiptId, prepared.file)
      setAttachments((current) => current.some((item) => item.id === uploaded.id) ? current : [...current, uploaded])
      setNewFiles((current) => current.filter((item) => item !== file))
    }
    setAttachments(await listFeedReceiptAttachments(receiptId))
  }

  const viewAttachment = async (attachment: FeedReceiptAttachment) => {
    if (!currentRecord) return
    try {
      const blob = await downloadFeedReceiptAttachment(currentRecord.id, attachment.id)
      const objectUrl = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = objectUrl
      link.target = '_blank'
      link.rel = 'noopener noreferrer'
      link.click()
      window.setTimeout(() => URL.revokeObjectURL(objectUrl), 60_000)
    } catch (attachmentError) {
      setError(feedReceiptError(attachmentError, 'Không thể tải chứng từ phiếu nhập.'))
    }
  }

  const viewPaymentAttachment = async (paymentId: number, attachment: FeedReceiptAttachment) => {
    if (!currentRecord) return
    try {
      const blob = await downloadFeedReceiptPaymentAttachment(currentRecord.id, paymentId, attachment.id)
      const objectUrl = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = objectUrl
      link.target = '_blank'
      link.rel = 'noopener noreferrer'
      link.click()
      window.setTimeout(() => URL.revokeObjectURL(objectUrl), 60_000)
    } catch (attachmentError) {
      setError(feedReceiptError(attachmentError, 'Không thể tải chứng từ khoản trả.'))
    }
  }

  const removeAttachment = async (attachment: FeedReceiptAttachment) => {
    if (!currentRecord) return
    setError('')
    try {
      await removeFeedReceiptAttachment(currentRecord.id, attachment.id)
      saveCommandKey.current = ''
      pendingPost.current = null
      setAttachments((current) => current.filter((item) => item.id !== attachment.id))
    } catch (attachmentError) {
      setError(feedReceiptError(attachmentError, 'Không thể xóa chứng từ phiếu nhập.'))
    }
  }

  const submit = async (postNow: boolean) => {
    if (savingRef.current) return
    const pending = pendingPost.current
    if (postNow && currentRecord?.status === 'DRAFT' && pending && pending.id === currentRecord.id && pending.version === currentRecord.version) {
      savingRef.current = true
      setSaving(true)
      setError('')
      try {
        const posted = await postReceipt({ id: pending.id, version: pending.version, options: { key: pending.key } })
        pendingPost.current = null
        setCurrentRecord(posted)
        navigate('/thuc-an/phieu-nhap', { state: { receiptMessage: `Phiếu ${posted.code} đã ghi. ${formatNumber(summary.totalKg)} kg đã cộng vào kho.` } })
      } catch (postError) {
        setError(feedReceiptError(postError, 'Không thể ghi sổ phiếu. Vui lòng thử lại.'))
      } finally {
        savingRef.current = false
        setSaving(false)
      }
      return
    }
    const existingFeedIds = currentRecord?.lines.map((line) => line.feedItemId) ?? []
    // The backend uses the receipt date when an initial payment has no separate date.
    const submitPaid = Number(values.amountPaid.trim() || '0')
    const submitValues = { ...values, paymentDate: submitPaid > 0 ? (values.paymentDate || values.receiptDate) : '' }
    const validation = validateFeedReceiptForm(submitValues, stockRows, suppliers, undefined, currentRecord?.supplierId, existingFeedIds)
    if (validation) {
      setError(validation)
      return
    }
    savingRef.current = true
    setSaving(true)
    setError('')
    try {
      const input = toFeedReceiptDraftInput(submitValues, stockRows, suppliers, currentRecord?.id, currentRecord?.supplierId, existingFeedIds)
      if (postNow && !currentRecord && newFiles.length === 0) {
        if (!saveCommandKey.current) saveCommandKey.current = newReceiptCommandKey()
        const posted = await createAndPost({ input, options: { key: saveCommandKey.current } })
        saveCommandKey.current = ''
        setCurrentRecord(posted)
        navigate('/thuc-an/phieu-nhap', { state: { receiptMessage: `Phiếu ${posted.code} đã ghi. ${formatNumber(summary.totalKg)} kg đã cộng vào kho.` } })
        return
      }
      if (!saveCommandKey.current) saveCommandKey.current = newReceiptCommandKey()
      const saved = await saveDraft({ input, options: { key: saveCommandKey.current } })
      saveCommandKey.current = ''
      setCurrentRecord(saved)
      try {
        await uploadPendingFiles(saved.id)
      } catch (attachmentError) {
        const detail = feedReceiptError(attachmentError, 'vui lòng thử lại hoặc bỏ tệp rồi bấm lưu lại.')
        if (postNow) {
          setError(`Phiếu ${saved.code} đã lưu nháp nhưng chưa cộng kho vì không thể tải chứng từ đính kèm: ${detail}`)
          return
        }
        navigate('/thuc-an/phieu-nhap', {
          state: { receiptMessage: `${saved.code} đã lưu nháp. Tồn kho chưa thay đổi. Không thể tải chứng từ đính kèm: ${detail}` },
        })
        return
      }
      if (postNow) {
        const key = newReceiptCommandKey()
        pendingPost.current = { id: saved.id, version: saved.version, key }
        const posted = await postReceipt({ id: saved.id, version: saved.version, options: { key } })
        pendingPost.current = null
        setCurrentRecord(posted)
        navigate('/thuc-an/phieu-nhap', { state: { receiptMessage: `Phiếu ${posted.code} đã ghi. ${formatNumber(summary.totalKg)} kg đã cộng vào kho.` } })
      } else {
        navigate('/thuc-an/phieu-nhap', { state: { receiptMessage: `${saved.code} đã lưu nháp. Tồn kho chưa thay đổi.` } })
      }
    } catch (saveError) {
      setError(feedReceiptError(saveError, 'Không thể lưu phiếu. Vui lòng thử lại.'))
    } finally {
      savingRef.current = false
      setSaving(false)
    }
  }

  const badge = STATUS_BADGE[status]
  const paidShown = currentRecord && readOnly ? currentRecord.amountPaid ?? 0 : Number(values.amountPaid) || 0
  const owedShown = readOnly && currentRecord ? currentRecord.outstanding ?? currentRecord.totalPayable - (currentRecord.amountPaid ?? 0) : summary.owed
  const attachmentDocs = attachments.map((attachment) => ({
    id: attachment.id,
    name: attachment.originalFilename,
    ext: attachment.contentType === 'application/pdf' ? 'PDF' : 'JPG',
  }))

  return (
    <Layout title={TITLE} user="manager">
      <PageHeader title={title} sub={sub} />
      <FeedManagementTabs />
      {error && <div ref={errorRef} role="alert" className="rounded-2xl border border-err-bg bg-white p-3 text-sm text-err-fg">{error}</div>}

      {/* Bento §1: form chính 8 cột, tóm tắt và kiểm tra 4 cột; vùng nội dung 880–1.023 px (laptop 1.280 px) chia 5+3. */}
      <div className="@container">
      <div className="grid items-start gap-4 @min-[880px]:grid-cols-[minmax(0,5fr)_minmax(0,3fr)] @min-[1024px]:grid-cols-[minmax(0,8fr)_minmax(0,4fr)] @min-[1024px]:gap-6">
        <div className="@container/receipt-form flex min-w-0 flex-col gap-4 @min-[1024px]:gap-6">
          <Card variant="panel" title="1. Thông tin phiếu">
            <div className="grid gap-3 sm:grid-cols-3">
              <Field label="Mã phiếu" id="feed-receipt-code">
                <input id="feed-receipt-code" readOnly value={currentRecord?.code ?? nextCode} className={inputCls} />
              </Field>
              <Field label="Ngày nhập kho *" id="feed-receipt-date">
                <DateInput id="feed-receipt-date" readOnly={readOnly} value={values.receiptDate} onChange={(value) => update('receiptDate', value)} />
              </Field>
              <Field
                label="Nhà cung cấp *"
                id="feed-receipt-supplier"
                hint={<>{supplier?.phone ? `${supplier.phone} · ` : ''}{!readOnly && <button type="button" onClick={() => openModal('ncc')} className="cursor-pointer border-0 bg-transparent p-0 text-[11px] font-semibold text-brand">+ Thêm nhà cung cấp</button>}</>}
              >
                <Select id="feed-receipt-supplier" aria-label="Nhà cung cấp" disabled={readOnly} value={values.supplierId} onChange={(event) => update('supplierId', event.target.value)}>
                  <option value="">Chọn nhà cung cấp</option>
                  {suppliers.filter((item) => item.active || item.id === currentRecord?.supplierId).map((item) => (
                    <option key={item.id} value={item.id}>{item.name}{item.active ? '' : ' · Ngừng hoạt động'}</option>
                  ))}
                </Select>
              </Field>
              <Field label="Số hóa đơn / phiếu giao" id="feed-receipt-invoice">
                <input id="feed-receipt-invoice" maxLength={50} readOnly={readOnly} value={values.invoiceNumber} onChange={(event) => update('invoiceNumber', event.target.value)} className={inputCls} />
              </Field>
              <Field label="Người nhận hàng" id="feed-receipt-received-by">
                <input id="feed-receipt-received-by" list={readOnly ? undefined : 'feed-receipt-received-by-options'} maxLength={100} readOnly={readOnly} value={values.receivedBy} onChange={(event) => update('receivedBy', event.target.value)} className={inputCls} />
                {!readOnly && <datalist id="feed-receipt-received-by-options">{recipientNames.map((name) => <option key={name} value={name} />)}</datalist>}
              </Field>
              <Field label="Nơi để" id="feed-receipt-location">
                <input id="feed-receipt-location" maxLength={100} readOnly={readOnly} value={values.storageLocation} onChange={(event) => update('storageLocation', event.target.value)} className={inputCls} />
              </Field>
            </div>
            <Field label="Ghi chú" id="feed-receipt-note">
              <input id="feed-receipt-note" maxLength={1000} readOnly={readOnly} value={values.note} onChange={(event) => update('note', event.target.value)} className={inputCls} />
            </Field>
          </Card>

          {currentRecord && <FeedReceiptAudit receipt={currentRecord} />}

          <Card variant="panel"
            title="2. Danh sách thức ăn"
            sub={`${summary.itemCount} mặt hàng · quy đổi về kg theo quy cách trong Danh mục`}
            actions={!readOnly && <Button size="sm" onClick={addLine}><span className="inline-flex items-center gap-1.5"><Icon name="circle-plus" size={16} />Thêm mặt hàng</span></Button>}
          >
            <Table scroll stack={false}>
              <thead>
                <tr><Th>#</Th><Th>Thức ăn</Th><Th className="whitespace-nowrap">Số lô · Hạn sử dụng</Th><Th className="whitespace-nowrap">Số lượng</Th><Th className="whitespace-nowrap">Đơn vị</Th><Th className="whitespace-nowrap">Quy đổi</Th><Th className="whitespace-nowrap">Đơn giá</Th><Th className="whitespace-nowrap">Thành tiền</Th>{!readOnly && <Th aria-label="Xóa" />}</tr>
              </thead>
              <tbody>
                {values.lines.map((line, index) => {
                  const lineNumber = index + 1
                  const selected = stockRows.find((row) => row.feedItemId === Number(line.feedItemId))
                  const selectedUnit = normalizePurchaseUnit(selected?.purchaseUnit)
                  const chosenUnit = normalizePurchaseUnit(line.purchaseUnit || selected?.purchaseUnit)
                  const unit = unitText(chosenUnit, selected?.kgPerPurchaseUnit)
                  const perUnit = chosenUnit.toLocaleLowerCase('vi') === 'kg' ? 'kg' : chosenUnit.toLocaleLowerCase('vi')
                  return (
                    <tr key={line.id ?? `new-${index}`}>
                      <Td className="font-medium">{lineNumber}</Td>
                      <Td className="min-w-[150px]">
                        {readOnly
                          ? <><div className="font-medium">{selected?.name ?? '—'}</div><div className="text-[11px] text-muted">{selected ? `${feedGroupLabel(selected.group)} · ${selected.code}` : ''}</div></>
                          : (
                            <Select id={`feed-receipt-feed-${index}`} aria-label={`Thức ăn dòng ${lineNumber}`} value={line.feedItemId} onChange={(event) => selectFeed(index, event.target.value)}>
                              <option value="">Chọn thức ăn</option>
                              {stockRows.filter((feed) => feed.available !== false || currentRecord?.lines.some((savedLine) => savedLine.feedItemId === feed.feedItemId)).map((feed) => <option key={feed.feedItemId} value={feed.feedItemId}>{feed.code} · {feed.name}{feed.available === false ? ' · Ngừng hoạt động' : ''}</option>)}
                            </Select>
                          )}
                      </Td>
                      <Td className="min-w-[120px]">
                        {readOnly
                          ? <><div className="font-medium">{line.lotNumber || '—'}</div>{line.expiryDate && <div className="whitespace-nowrap text-[11px] text-muted">Hạn sử dụng {formatDate(line.expiryDate)}</div>}</>
                          : (
                            <div className="flex flex-col gap-1">
                              <input aria-label={`Số lô dòng ${lineNumber}`} placeholder="Số lô" maxLength={30} value={line.lotNumber} onChange={(event) => updateLine(index, 'lotNumber', event.target.value)} className="h-8 w-full rounded-lg border border-field bg-white px-2 text-xs focus:outline-none focus:border-brand focus:ring-2 focus:ring-brand/25" />
                              <input aria-label={`Hạn sử dụng dòng ${lineNumber}`} title="Hạn sử dụng phải sau ngày nhập kho" type="date" min={minimumExpiryDate(values.receiptDate)} value={line.expiryDate} onClick={(event) => event.currentTarget.showPicker?.()} onChange={(event) => updateLine(index, 'expiryDate', event.target.value)} className="h-8 w-full rounded-lg border border-field bg-white px-2 text-xs focus:outline-none focus:border-brand focus:ring-2 focus:ring-brand/25" />
                              {line.expiryDate && line.expiryDate <= values.receiptDate && <span className="text-[11px] text-err-fg">Hạn sử dụng phải sau ngày nhập kho.</span>}
                            </div>
                          )}
                      </Td>
                      <Td className="whitespace-nowrap">
                        {readOnly
                          ? line.quantityPurchase
                          : (
                            <div className="flex items-center gap-1">
                              <input aria-label={`Số lượng dòng ${lineNumber}`} type="number" min="0.001" step="any" value={line.quantityPurchase} onChange={(event) => updateLine(index, 'quantityPurchase', event.target.value)} className="h-10 w-[76px] appearance-none rounded-xl border border-field bg-white px-2 text-sm focus:outline-none focus:border-brand focus:ring-2 focus:ring-brand/25" />
                              <span className="flex flex-col">
                                <button type="button" aria-label={`Tăng số lượng dòng ${lineNumber}`} title="Tăng 0,1" onClick={() => adjustQuantity(index, 0.1)} className="grid h-7 w-7 cursor-pointer place-items-center rounded-t-md border border-field bg-white text-muted hover:bg-chip focus-visible:outline-2 focus-visible:outline-brand"><Icon name="chevron-down" size={12} className="rotate-180" /></button>
                                <button type="button" aria-label={`Giảm số lượng dòng ${lineNumber}`} title="Giảm 0,1" disabled={Number(line.quantityPurchase) <= 0.1} onClick={() => adjustQuantity(index, -0.1)} className="grid h-7 w-7 cursor-pointer place-items-center rounded-b-md border border-t-0 border-field bg-white text-muted enabled:hover:bg-chip focus-visible:outline-2 focus-visible:outline-brand disabled:cursor-not-allowed disabled:opacity-40"><Icon name="chevron-down" size={12} /></button>
                              </span>
                            </div>
                          )}
                      </Td>
                      <Td className="whitespace-nowrap">
                        {readOnly
                          ? <span aria-label={`Đơn vị dòng ${lineNumber}`}>{unit}</span>
                          : (
                            <Select aria-label={`Đơn vị dòng ${lineNumber}`} className="w-fit min-w-[88px] max-w-[260px]" style={{ width: `${Math.min(260, Math.max(88, chosenUnit.length * 9 + 48))}px` }} value={chosenUnit} onChange={(event) => updateLine(index, 'purchaseUnit', event.target.value)}>
                              {selectedUnit !== 'kg' && <option value={selectedUnit}>{selectedUnit}</option>}
                              <option value="kg">kg</option>
                            </Select>
                          )}
                      </Td>
                      <Td className="whitespace-nowrap" aria-label={`Quy đổi kg dòng ${lineNumber}`}>{line.quantityPurchase ? formatKg(lineKg(line, selected), 0) : '—'}</Td>
                      <Td className="whitespace-nowrap">
                        {readOnly
                          ? `${formatMoney(Number(line.unitPrice))}/${perUnit}`
                          : (
                            <div className="flex items-center gap-1">
                              <input aria-label={`Đơn giá dòng ${lineNumber}`} type="number" min="0" step="1" value={line.unitPrice} onChange={(event) => updateLine(index, 'unitPrice', event.target.value)} className="h-10 w-[92px] rounded-xl border border-field bg-white px-2 text-sm focus:outline-none focus:border-brand focus:ring-2 focus:ring-brand/25" />
                              <span className="text-[11px] text-muted">/{perUnit}</span>
                            </div>
                          )}
                      </Td>
                      <Td className="whitespace-nowrap">{formatMoney(lineAmount(line))}</Td>
                      {!readOnly && <Td><Button variant="link" size="sm" disabled={values.lines.length === 1} aria-label={`Xóa dòng ${lineNumber}`} onClick={() => removeLine(index)}>Xóa</Button></Td>}
                    </tr>
                  )
                })}
              </tbody>
              <tfoot>
                <tr>
                  <Td />
                  <Td className="font-semibold">Tổng</Td>
                  <Td /><Td /><Td />
                  <Td className="whitespace-nowrap font-semibold">{formatKg(summary.totalKg, 0)}</Td>
                  <Td />
                  <Td className="whitespace-nowrap font-semibold">{formatMoney(summary.goodsAmount)}</Td>
                  {!readOnly && <Td />}
                </tr>
              </tfoot>
            </Table>
          </Card>

          {/* Chứng từ 5 phần, Thanh toán 7 phần để hai cột tiền/ô chọn trong Thanh toán không cắt chữ; hẹp hơn 640 px thì xếp dọc. */}
          <div className="grid items-start gap-4 @min-[640px]/receipt-form:grid-cols-[minmax(0,5fr)_minmax(0,7fr)]">
            <Card variant="panel" title="3. Chứng từ đính kèm">
              {feedReceiptServerBacked ? (
                <>
                  {!readOnly && <FileDropzone accept={FEED_DOCUMENT_ACCEPT} label="Chọn chứng từ đính kèm" hint="Hóa đơn, phiếu giao · PDF, JPG ≤ 10MB · tải lên khi lưu nháp" onFiles={selectNewFiles} />}
                  <AttachmentList items={attachmentDocs.map((doc, index) => ({ key: `saved:${index}`, name: doc.name, extension: doc.ext }))} onView={(key) => { const item = attachments[Number(key.split(':')[1])]; if (item) void viewAttachment(item) }} onRemove={readOnly ? undefined : (key) => { const item = attachments[Number(key.split(':')[1])]; if (item) void removeAttachment(item) }} />
                  {newFiles.map((file, index) => (
                    <div className="flex items-center gap-2 text-xs" key={`${file.name}-${index}`}>
                      <Badge>{file.type === 'application/pdf' ? 'PDF' : 'JPG'}</Badge><span>{file.name} · chờ tải lên</span><span className="flex-1" />
                      <Button variant="link" size="sm" aria-label={`Bỏ tệp ${file.name}`} onClick={() => { saveCommandKey.current = ''; pendingPost.current = null; setNewFiles((current) => current.filter((item) => item !== file)) }}>Bỏ</Button>
                    </div>
                  ))}
                  {readOnly && attachments.length === 0 && <p className="m-0 text-xs text-muted">Phiếu không có chứng từ đính kèm.</p>}
                </>
              ) : (
                <>
                  {!readOnly && <FileDropzone accept={FEED_DOCUMENT_ACCEPT} label="Chọn chứng từ đính kèm" hint="Hóa đơn, phiếu giao · PDF, JPG ≤ 10MB" onFiles={(files) => setDocs((current) => [...current, ...files.map((file) => ({ name: file.name, ext: file.name.split('.').pop()?.toUpperCase() ?? 'TỆP' }))])} />}
                  <AttachmentList items={docs.map((doc, index) => ({ key: `new:${index}`, name: doc.name, extension: doc.ext }))} onRemove={readOnly ? undefined : (key) => setDocs((current) => current.filter((_, itemIndex) => itemIndex !== Number(key.split(':')[1])))} />
                  {docs.length > 0 && <p className="m-0 text-[11px] text-muted">Tệp chưa được lưu lên máy chủ trong bản demo.</p>}
                  {readOnly && docs.length === 0 && <p className="m-0 text-xs text-muted">Phiếu không có chứng từ đính kèm.</p>}
                </>
              )}
            </Card>
            <Card variant="panel" title="4. Thanh toán">
              <div className="grid grid-cols-1 gap-3 min-[420px]:grid-cols-2">
                <Field label="Tiền hàng" id="feed-receipt-goods"><MoneyBox id="feed-receipt-goods" label="Tiền hàng" value={formatMoney(summary.goodsAmount)} /></Field>
                <Field label="Phí vận chuyển" id="feed-receipt-transport">
                  <div className="relative">
                    <input id="feed-receipt-transport" type="number" min="0" step="1" readOnly={readOnly} value={values.transportFee} onChange={(event) => update('transportFee', event.target.value)} className={`${inputCls} pr-8`} />
                    <span aria-hidden="true" className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-xs text-muted">đ</span>
                  </div>
                </Field>
                <Field label="Đã thanh toán" id="feed-receipt-paid">
                  <div className="relative">
                    <input id="feed-receipt-paid" aria-label="Đã thanh toán" type="number" min="0" step="1" readOnly={readOnly} value={readOnly && currentRecord ? String(currentRecord.amountPaid) : values.amountPaid} onChange={(event) => update('amountPaid', event.target.value)} className={`${inputCls} pr-8`} />
                    <span aria-hidden="true" className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-xs text-muted">đ</span>
                  </div>
                </Field>
                <Field label="Còn nợ" id="feed-receipt-owed"><MoneyBox id="feed-receipt-owed" label="Còn nợ" value={formatMoney(owedShown)} /></Field>
                <Field
                  label={needsPaymentMethod ? 'Phương thức *' : 'Phương thức'}
                  id="feed-receipt-payment-method"
                  hint={needsPaymentMethod && !values.paymentMethod ? <span className="text-err-fg">Bắt buộc khi đã thanh toán &gt; 0 đ.</span> : undefined}
                >
                  <Select id="feed-receipt-payment-method" aria-label="Phương thức thanh toán" aria-invalid={needsPaymentMethod && !values.paymentMethod} disabled={readOnly} value={values.paymentMethod} onChange={(event) => update('paymentMethod', event.target.value as FeedReceiptFormValues['paymentMethod'])}>
                    <option value="">Chọn phương thức</option>
                    <option value="CASH">Tiền mặt</option>
                    <option value="BANK_TRANSFER">Chuyển khoản</option>
                  </Select>
                </Field>
                <Field label="Hạn trả phần nợ" id="feed-receipt-balance-due-date">
                  <DateInput id="feed-receipt-balance-due-date" readOnly={readOnly} value={values.balanceDueDate} onChange={(value) => update('balanceDueDate', value)} />
                </Field>
                {Number(values.amountPaid) > 0 && <Field label="Ngày trả lần đầu" id="feed-receipt-payment-date">
                  <DateInput id="feed-receipt-payment-date" readOnly={readOnly} value={values.paymentDate || values.receiptDate} onChange={(value) => update('paymentDate', value)} />
                </Field>}
              </div>
              {currentRecord?.payments?.length ? (
                <div className="mt-4 flex flex-col gap-2">
                  <h4 className="m-0 text-xs font-semibold">Lịch sử trả nhà cung cấp</h4>
                  <Table scroll stack={false}>
                    <thead><tr><Th>Ngày</Th><Th>Phương thức</Th><Th>Số tiền</Th><Th>Nội dung / người ghi</Th><Th>Trạng thái</Th><Th aria-label="Thao tác" /></tr></thead>
                    <tbody>
                      {currentRecord.payments.map((payment) => (
                        <tr key={payment.id} className={payment.status === 'VOIDED' ? 'text-muted line-through' : ''}>
                          <Td className="whitespace-nowrap">{formatDate(payment.paymentDate)}</Td>
                          <Td>{payment.method === 'CASH' ? 'Tiền mặt' : 'Chuyển khoản'}</Td>
                          <Td className="whitespace-nowrap">{formatMoney(payment.amount)}</Td>
                          <Td className="min-w-[150px]">
                            {payment.reference || payment.note || '—'}
                            <div className="text-[11px] text-muted">{payment.recordedByName ?? ''}</div>
                            {payment.attachments?.map((attachment) => <div key={attachment.id}><Button variant="link" size="sm" onClick={() => void viewPaymentAttachment(payment.id, attachment)}>{attachment.originalFilename} · {Math.ceil(attachment.fileSize / 1024)} KB</Button></div>)}
                          </Td>
                          <Td>{payment.status === 'VOIDED' ? `Đã hủy${payment.voidReason ? ` · ${payment.voidReason}` : ''}` : 'Đã ghi'}</Td>
                          <Td>{payment.status === 'RECORDED' && feedReceiptServerBacked && <Button variant="link" size="sm" onClick={() => { setPaymentToVoid(payment); openModal('huy-tra') }}>Hủy</Button>}</Td>
                        </tr>
                      ))}
                    </tbody>
                  </Table>
                </div>
              ) : currentRecord?.status !== 'DRAFT' ? <p className="mb-0 mt-3 text-xs text-muted">Chưa có khoản trả nào trong lịch sử.</p> : null}
            </Card>
          </div>
        </div>

        <aside className="flex min-w-0 flex-col gap-4 @min-[1024px]:gap-6">
          <Card variant="panel" title="Tóm tắt phiếu nhập kho" actions={badge && <Badge tone={badge.tone} icon={badge.icon}>{badge.label}</Badge>}>
            <Info cols={2} items={[
              ['Số mặt hàng', summary.itemCount],
              ['Tổng khối lượng', formatKg(summary.totalKg, 0)],
              ['Tổng phải trả', formatVnd(summary.totalPayable)],
              ['Còn nợ', formatVnd(owedShown)],
            ]} />
            {paidShown > 0 && <p className="m-0 text-[11px] text-muted">Đã thanh toán {formatVnd(paidShown)}</p>}
            <h4 className="m-0 text-xs font-semibold">{readOnly ? 'Tồn kho hiện tại' : 'Tồn sau khi nhập'}</h4>
            <Table stack={false}>
              <thead><tr><Th>Thức ăn</Th><Th>{readOnly ? 'Tồn hiện tại' : 'Trước → sau'}</Th></tr></thead>
              <tbody>
                {stockSummary.map((item, index) => (
                  <tr key={`${item.feed?.feedItemId}-${index}`}>
                    <Td className="font-medium">{item.feed?.name}</Td>
                    <Td className="whitespace-nowrap">{readOnly ? formatKg(item.before, 0) : <>{formatNumber(item.before, 0)} → {formatKg(item.after, 0)}</>}</Td>
                  </tr>
                ))}
                {summary.itemCount === 0 && <tr><Td colSpan={2} className="text-muted">Chọn thức ăn để xem tồn sau khi nhập.</Td></tr>}
              </tbody>
            </Table>
            {recovered.length > 0 && (
              <Note tone="ok">
                {recovered.map((item) => `${item.feed?.name} hết cảnh báo “Sắp hết” sau khi nhập (${formatKg(item.after, 0)} > mức tối thiểu ${formatKg(item.feed?.minimumStockKg ?? 0, 0)}).`).join(' ')}
              </Note>
            )}
          </Card>

          <Card variant="panel" title="Kiểm tra trước khi lưu">
            <CheckLine ok={checks.supplier}>Đã chọn nhà cung cấp</CheckLine>
            <CheckLine ok={checks.feeds}>Đã chọn thức ăn đang dùng trong danh mục</CheckLine>
            <CheckLine ok={checks.quantities}>Số lượng &gt; 0, đơn giá ≥ 0</CheckLine>
            <CheckLine ok={checks.expiry}>Hạn dùng sau ngày nhập kho</CheckLine>
            <CheckLine ok={checks.date}>Ngày nhập không ở tương lai</CheckLine>
            {needsPaymentMethod && <CheckLine ok={checks.paymentMethod}>Đã chọn phương thức thanh toán</CheckLine>}
          </Card>

          {!readOnly ? (
            <div className="flex flex-col gap-2.5">
              {error && <p className="m-0 rounded-xl border border-err-bg bg-white p-2.5 text-xs text-err-fg">{error}</p>}
              <Button variant="primary" block disabled={saving} onClick={() => void submit(true)}>{saving ? 'Đang ghi…' : 'Lưu & cộng kho'}</Button>
              <Button block disabled={saving} onClick={() => void submit(false)}>{saving ? 'Đang lưu…' : 'Lưu nháp phiếu'}</Button>
              {currentRecord?.status === 'DRAFT' && feedReceiptServerBacked
                ? <Button variant="danger" block disabled={saving} onClick={() => openModal('bo-nhap')}>Bỏ nháp</Button>
                : <Button block disabled={saving} onClick={() => navigate('/thuc-an/phieu-nhap')}>Hủy</Button>}
              {currentRecord && <Button block onClick={() => window.print()}><span className="inline-flex items-center gap-1.5"><Icon name="printer" size={16} />In phiếu</span></Button>}
            </div>
          ) : (
            <div className="flex flex-col gap-2.5">
              {status === 'POSTED' && (
                <Button variant="primary" block disabled={owedShown <= 0} title={owedShown <= 0 ? 'Phiếu đã trả đủ' : undefined} onClick={() => openModal('tra')}>
                  <span className="inline-flex items-center gap-1.5"><Icon name="cash" size={16} />Ghi trả nhà cung cấp</span>
                </Button>
              )}
              <Button block onClick={() => window.print()}><span className="inline-flex items-center gap-1.5"><Icon name="printer" size={16} />In phiếu</span></Button>
              {status === 'POSTED' && <Button block onClick={() => openModal('huy')}><span className="inline-flex items-center gap-1.5"><Icon name="circle-x" size={16} />Hủy phiếu</span></Button>}
              <Button block onClick={() => navigate('/thuc-an/phieu-nhap')}>Quay lại danh sách</Button>
            </div>
          )}
        </aside>
      </div>
      </div>

      {currentRecord && <FeedReceiptPrintView receipt={currentRecord} attachments={attachments} farmName={session?.farmName} />}

      {modal === 'ncc' && !readOnly && (
        <FeedSupplierQuickDialog
          onClose={closeModal}
          onAdded={async (added) => {
            const refreshed = await listFeedSuppliers().catch(() => null)
            setSuppliers((current) => {
              if (refreshed) return refreshed.some((supplier) => supplier.id === added.id) ? refreshed : [...refreshed, added]
              return current.some((supplier) => supplier.id === added.id) ? current : [...current, added]
            })
            update('supplierId', String(added.id))
            closeModal()
          }}
        />
      )}
      {modal === 'bo-nhap' && currentRecord?.status === 'DRAFT' && feedReceiptServerBacked && (
        <FeedReceiptDiscardDialog
          record={currentRecord}
          onClose={closeModal}
          onDone={() => navigate('/thuc-an/phieu-nhap', { state: { receiptMessage: `Đã bỏ nháp ${currentRecord.code}.` } })}
        />
      )}
      {modal === 'huy' && currentRecord && status === 'POSTED' && (
        <FeedReceiptVoidDialog
          record={currentRecord}
          onClose={closeModal}
          onDone={(voided) => navigate('/thuc-an/phieu-nhap', { state: { receiptMessage: `Phiếu ${voided.code} đã được hủy.` } })}
        />
      )}
      {modal === 'tra' && currentRecord && status === 'POSTED' && (
        <FeedReceiptPaymentDialog
          record={currentRecord}
          onClose={closeModal}
          onDone={(result) => { setCurrentRecord(withPaymentResult(currentRecord, result)); closeModal(); onChanged() }}
        />
      )}
      {modal === 'huy-tra' && currentRecord && paymentToVoid && (
        <FeedReceiptPaymentVoidDialog
          receiptId={currentRecord.id}
          payment={paymentToVoid}
          onClose={() => { setPaymentToVoid(null); closeModal() }}
          onDone={(result) => { setCurrentRecord(withPaymentResult(currentRecord, result)); setPaymentToVoid(null); closeModal(); onChanged() }}
        />
      )}
    </Layout>
  )
}
