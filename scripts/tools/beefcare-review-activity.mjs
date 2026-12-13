#!/usr/bin/env node
// Review-scenario activity through the real API, after the one-shot demo seed (docs/DEMO_SEED_HANDOFF.md).
// The named accounts act as users would: farm announcements (FE-07), support tickets with CS handling and internal
// requests (FE-20), and Platform Manager finance records with a report snapshot (FE-21). The application itself writes
// the notifications (FE-14) and audit entries (FE-17) of these actions. Each part runs once and is skipped when its data
// already exists (announcements of the demo farm, each support ticket by its requester and subject, platform finance
// records), so a run that stopped halfway can simply be started again.
//
//   BEEFCARE_REVIEW_PASSWORD=<shared password> node scripts/tools/beefcare-review-activity.mjs [backend-url]
//
// The password is the DEMO_SEED_ACCOUNT_PASSWORD used for the seed; it is read from the environment and never printed.
import { randomUUID } from 'node:crypto'

const BASE = (process.argv[2] || process.env.BEEFCARE_BACKEND_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '')
const PASSWORD = process.env.BEEFCARE_REVIEW_PASSWORD
if (!PASSWORD) { console.error('Set BEEFCARE_REVIEW_PASSWORD to the shared password of the review accounts.'); process.exit(2) }

const OWNER = 'nguyenvanhung@gmail.com', MANAGER = 'tranthilan@gmail.com', THU = 'phamthithu@gmail.com', LONG = 'trinhvanlong@gmail.com'
const CS = 'buithimai@gmail.com', PM = 'dothanhson@gmail.com'

class Session {
  constructor(email) { this.email = email; this.cookies = new Map(); this.csrf = null; this.header = 'X-XSRF-TOKEN' }
  async call(path, { method = 'GET', body, idempotent = method !== 'GET' } = {}) {
    const headers = { Accept: 'application/json' }
    if (this.cookies.size) headers.Cookie = [...this.cookies].map(([k, v]) => `${k}=${v}`).join('; ')
    if (body !== undefined) headers['Content-Type'] = 'application/json'
    if (method !== 'GET' && this.csrf) headers[this.header] = this.csrf
    if (idempotent && method !== 'GET') headers['Idempotency-Key'] = randomUUID()
    const res = await fetch(BASE + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body), redirect: 'manual' })
    for (const c of res.headers.getSetCookie?.() ?? []) { const [pair] = c.split(';'); const i = pair.indexOf('='); this.cookies.set(pair.slice(0, i).trim(), pair.slice(i + 1).trim()) }
    const text = await res.text(); let json = null; try { json = text ? JSON.parse(text) : null } catch { json = text }
    if (res.status >= 400) throw new Error(`${this.email} ${method} ${path} -> ${res.status} ${typeof json === 'object' ? JSON.stringify(json).slice(0, 300) : ''}`)
    return json
  }
  async csrfToken() { const r = await this.call('/api/csrf'); this.csrf = r.token; this.header = r.headerName || 'X-XSRF-TOKEN' }
  async signIn() {
    await this.csrfToken()
    await this.call('/api/authenticate', { method: 'POST', body: { username: this.email, password: PASSWORD, rememberMe: false }, idempotent: false })
    await this.csrfToken()
    return this
  }
}
const as = (email) => new Session(email).signIn()
const step = (label) => console.log(`- ${label}`)

const owner = await as(OWNER)
const farms = Object.fromEntries((await owner.call('/api/farms')).map((f) => [f.name, f.id]))
const baVi = farms['Trang trại bò Ba Vì']
if (!baVi) { console.error('The demo farm is missing: run the demo seed with DEMO_SEED_ACCOUNT_PASSWORD first.'); process.exit(2) }
const rows = (page) => page?.items ?? page?.content ?? (Array.isArray(page) ? page : [])
const manager = await as(MANAGER)
const thu = await as(THU)
const long = await as(LONG)
const farmOf = async (session, name) => (await session.call('/api/farms')).find((f) => f.name === name).id
const luongSon = await farmOf(thu, 'Trang trại bò Lương Sơn')
const trangBom = await farmOf(long, 'Trang trại bò Trảng Bom')
const camLo = await farmOf(thu, 'Trang trại bò Cam Lộ')

// FE-07 farm announcements, each with its author's role and recipients (checked by title so live December
// announcements are created alongside the 11 historical monthly announcements seeded in Java).
const existingAnnouncementKeys = new Set()
for (const [session, farmId] of [[owner, baVi], [thu, luongSon], [long, trangBom]]) {
  rows(await session.call(`/api/farms/${farmId}/announcements`)).forEach((a) => {
    if (a?.title) existingAnnouncementKeys.add(`${farmId}:${a.title}`)
  })
}
async function announce(session, farmId, title, body, recipientRoles) {
  if (existingAnnouncementKeys.has(`${farmId}:${title}`)) {
    step(`announcement "${title}" already recorded`)
    return
  }
  const draft = await session.call(`/api/farms/${farmId}/announcements/drafts`, { method: 'POST', body: { title, body, recipientRoles } })
  await session.call(`/api/farms/${farmId}/announcements/${draft.id}/publish`, { method: 'POST', body: { expectedVersion: draft.version } })
  step(`announcement "${title}"`)
}
await announce(owner, baVi, 'Lịch tiêm LMLM đợt 2', 'Thứ Bảy tuần này tiêm vắc-xin Lở mồm long móng cho toàn bộ bò vỗ béo chuồng VB-A và VB-B. Anh em chuẩn bị gióng cố định từ 6 giờ sáng, cán bộ thú y xã đến lúc 7 giờ.', ['MANAGER', 'TECHNICIAN'])
await announce(owner, baVi, 'Vệ sinh tiêu độc chuồng cuối tháng', 'Chiều thứ Sáu cuối tháng phun tiêu độc toàn bộ khu chuồng và rắc vôi lối đi. Kỹ thuật viên ghi lại chuồng đã làm vào nhật ký.', ['TECHNICIAN'])
await announce(manager, baVi, 'Nhập lô cám tinh mới', 'Đại lý Minh Phát giao 1,5 tấn cám tinh vào sáng mai. Khi nhận kiểm tra bao bì, hạn dùng và độ ẩm trước khi xếp kho.', ['TECHNICIAN'])
await announce(thu, luongSon, 'Cân định kỳ đàn vỗ béo', 'Anh Hùng sắp xếp cân toàn bộ 8 con vỗ béo trong tuần này và nhập số liệu lên hệ thống trước Chủ nhật.', ['MANAGER'])
await announce(long, trangBom, 'Theo dõi bò cái sắp động dục', 'Các con trong chuồng SS-01 đang vào chu kỳ. Kỹ thuật viên quan sát sáng và chiều, báo ngay khi thấy biểu hiện động dục.', ['TECHNICIAN'])

// FE-20 support: Owner tickets handled by Customer Support, with internal requests to the Platform Manager.
const cs = await as(CS)
const pm = await as(PM)
const pmRecipients = await cs.call('/api/platform/support/recipients?role=PM')
const pmRecipient = pmRecipients.find((r) => r.name === 'Đỗ Thanh Sơn')
if (!pmRecipient) { console.error('The Platform Manager Đỗ Thanh Sơn is not an available recipient.'); process.exit(2) }
const pmId = pmRecipient.id
const ticket = (session, body) => session.call('/api/support/tickets', { method: 'POST', body })
const csTicket = (id) => cs.call(`/api/platform/support/tickets/${id}`)

// Each ticket is created once: a requester's existing ticket with the same subject is left as it is.
const subjects = new Set()
for (const session of [owner, thu, long]) rows(await session.call('/api/support/tickets')).forEach((t) => subjects.add(t.subject))
const fresh = (subject) => { if (subjects.has(subject)) { step(`support ticket "${subject}" already recorded`); return false } return true }
if (fresh('Hỏi về gia hạn gói trước khi hết hạn')) {
// 1. Payment question, answered and closed after the Owner acknowledged the resolution.
let t1 = await ticket(owner, { category: 'PAYMENT', scope: 'FARM', farmId: baVi, subject: 'Hỏi về gia hạn gói trước khi hết hạn',
  description: 'Gói của trại Ba Vì sắp hết hạn. Tôi gia hạn bây giờ thì thời hạn mới tính từ hôm nay hay nối tiếp ngày hết hạn cũ?' })
t1 = await cs.call(`/api/platform/support/tickets/${t1.id}/processing`, { method: 'POST', body: { action: 'CLAIM', expectedVersion: t1.version } })
t1 = await cs.call(`/api/platform/support/tickets/${t1.id}/replies`, { method: 'POST', body: { content: 'Chào anh Hùng, thời hạn mới được nối tiếp ngay sau ngày hết hạn hiện tại, nên anh gia hạn sớm cũng không mất ngày nào.', expectedVersion: t1.version } })
t1 = await cs.call(`/api/platform/support/tickets/${t1.id}/resolutions`, { method: 'POST', body: { content: 'Gia hạn trong 90 ngày cuối được cộng nối tiếp vào thời hạn hiện tại.', expectedVersion: t1.version } })
t1 = await owner.call(`/api/support/tickets/${t1.id}`)
const resolution = (t1.resolutions ?? []).at(-1)
t1 = await owner.call(`/api/support/tickets/${t1.id}/acknowledgments`, { method: 'POST', body: { resolutionVersion: resolution?.version ?? 1, comment: 'Cảm ơn chị, tôi đã rõ.', expectedVersion: t1.version } })
t1 = await csTicket(t1.id)
await cs.call(`/api/platform/support/tickets/${t1.id}/close`, { method: 'POST', body: { reviewedAcknowledgment: true, note: 'Chủ trại đã xác nhận.', expectedVersion: t1.version } })
step('support ticket 1: answered, acknowledged and closed')
}

if (fresh('Không in được tem QR cho bê mới sinh')) {
// 2. A usage problem in progress, with an internal request the Platform Manager has completed.
let t2 = await ticket(owner, { category: 'SYSTEM_USAGE', scope: 'FARM', farmId: baVi, subject: 'Không in được tem QR cho bê mới sinh',
  description: 'Bê sinh đôi của bò BC-000064 chưa xác nhận nên tôi chưa thấy nút in tem QR. Nhờ hướng dẫn giúp.' })
t2 = await cs.call(`/api/platform/support/tickets/${t2.id}/processing`, { method: 'POST', body: { action: 'CLAIM', expectedVersion: t2.version } })
t2 = await cs.call(`/api/platform/support/tickets/${t2.id}/replies`, { method: 'POST', body: { content: 'Bê cần được xác nhận nhập đàn trước, sau đó hệ thống mới cấp mã bò và tem QR. Em đang kiểm tra thêm với bộ phận vận hành.', expectedVersion: t2.version } })
const r2 = await cs.call(`/api/platform/support/tickets/${t2.id}/internal-requests`, { method: 'POST', body: { targetRole: 'PM', recipientId: pmId,
  requestText: 'Nhờ anh xác nhận trại Ba Vì đang ở trạng thái dịch vụ hoạt động để chủ trại xác nhận bê và in tem.', ticketVersion: t2.version } })
await pm.call(`/api/platform/internal-requests/${r2.id}/completion`, { method: 'POST', body: { outcome: 'CONFIRMED', resultNote: 'Trại Ba Vì đang hoạt động, gói còn hiệu lực đến cuối tháng sau.', expectedVersion: r2.version } })
step('support ticket 2: in progress, internal request completed by the PM')
}

if (fresh('Đã chuyển khoản nhưng trại chưa được kích hoạt')) {
// 3. A payment mismatch waiting for the Platform Manager (matches the short transfer of the Cam Lộ farm).
let t3 = await ticket(thu, { category: 'PAYMENT', scope: 'FARM', farmId: camLo, subject: 'Đã chuyển khoản nhưng trại chưa được kích hoạt',
  description: 'Tôi đã chuyển 5.000.000 đ đúng nội dung mã thanh toán cho trại Cam Lộ nhưng trại vẫn chờ thanh toán. Nhờ kiểm tra giúp.' })
t3 = await cs.call(`/api/platform/support/tickets/${t3.id}/processing`, { method: 'POST', body: { action: 'CLAIM', priority: 'HIGH', expectedVersion: t3.version } })
await cs.call(`/api/platform/support/tickets/${t3.id}/internal-requests`, { method: 'POST', body: { targetRole: 'PM', recipientId: pmId,
  requestText: 'Chủ trại Cam Lộ báo đã chuyển 5.000.000 đ, yêu cầu thanh toán là 5.400.000 đ. Nhờ anh đối soát giao dịch và hướng xử lý phần thiếu.', ticketVersion: t3.version } })
step('support ticket 3: waiting for the PM to reconcile')
}

if (fresh('Kỹ thuật viên không nhận được email mời')) {
// 4. A new ticket nobody has claimed yet.
await ticket(long, { category: 'ACCOUNT_ACCESS', scope: 'ACCOUNT', subject: 'Kỹ thuật viên không nhận được email mời',
  description: 'Tôi đã mời kỹ thuật viên vào trại Trảng Bom hai lần nhưng bạn ấy chưa nhận được email. Nhờ kiểm tra giúp.' })
step('support ticket 4: new, unassigned')
}

// 5. A sign-in problem the System Admin has to look at.
if (fresh('Không đăng nhập được bằng Google')) {
const saRecipient = (await cs.call('/api/platform/support/recipients?role=SA')).find((r) => r.name === 'Ngô Quang Huy')
if (!saRecipient) { console.error('The System Admin Ngô Quang Huy is not an available recipient.'); process.exit(2) }
let t5 = await ticket(thu, { category: 'ACCOUNT_ACCESS', scope: 'ACCOUNT', subject: 'Không đăng nhập được bằng Google',
  description: 'Từ hôm qua tôi bấm Tiếp tục với Google thì báo lỗi, đăng nhập bằng mật khẩu vẫn được. Nhờ kiểm tra giúp tài khoản của tôi.' })
t5 = await cs.call(`/api/platform/support/tickets/${t5.id}/processing`, { method: 'POST', body: { action: 'CLAIM', expectedVersion: t5.version } })
t5 = await cs.call(`/api/platform/support/tickets/${t5.id}/replies`, { method: 'POST', body: { content: 'Chào chị Thu, em đã chuyển cho quản trị hệ thống kiểm tra liên kết Google của tài khoản chị.', expectedVersion: t5.version } })
await cs.call(`/api/platform/support/tickets/${t5.id}/internal-requests`, { method: 'POST', body: { targetRole: 'SA', recipientId: saRecipient.id,
  requestText: 'Nhờ anh kiểm tra liên kết Google của tài khoản phamthithu@gmail.com, chủ trại báo lỗi khi đăng nhập bằng Google.', ticketVersion: t5.version } })
step('support ticket 5: internal request waiting for the SA')
}

// FE-21 platform finance: posted income and expenses, one draft, and a report snapshot.
async function record(fields, post = true) {
  const created = await pm.call('/api/platform/finance/records', { method: 'POST', body: { fields: { sourceType: 'MANUAL', ...fields } } })
  if (post) await pm.call(`/api/platform/finance/records/${created.id}/post`, { method: 'POST', body: { version: created.version } })
}
const now = new Date(), today = now.toISOString().slice(0, 10)
const monthDate = (monthsAgo, day = 15) => {
  const d = new Date(Date.UTC(now.getUTCFullYear(), now.getUTCMonth() - monthsAgo, 1))
  const lastDay = new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + 1, 0)).getUTCDate()
  d.setUTCDate(Math.min(day, lastDay))
  const iso = d.toISOString().slice(0, 10)
  return iso > today ? today : iso
}
if (rows(await pm.call('/api/platform/finance/records')).length > 0) step('platform finance already recorded')
else {
// Full 12-month monthly history (M-12 through M-0) so FE-21 charts and reports have continuous data in every month.
const monthlyRecords = [
  { type: 'EXPENSE', category: 'SERVER_STORAGE', amountVnd: 2100000, occurredOn: monthDate(12, 20), scope: 'GENERAL', documentNumber: 'HD-FIN-M12', description: 'Thuê máy chủ và lưu trữ cuối năm trước' },
  { type: 'EXPENSE', category: 'SERVER_STORAGE', amountVnd: 2150000, occurredOn: monthDate(11, 25), scope: 'GENERAL', documentNumber: 'HD-FIN-M11', description: 'Thuê máy chủ và lưu trữ tháng 1' },
  { type: 'INCOME', category: 'USER_TRAINING', amountVnd: 2200000, occurredOn: monthDate(10, 18), scope: 'FARM', farmId: baVi, documentNumber: 'PT-FIN-M10', description: 'Hướng dẫn thiết lập danh mục ban đầu cho trại Ba Vì' },
  { type: 'EXPENSE', category: 'EMAIL_NOTIFICATIONS', amountVnd: 310000, occurredOn: monthDate(10, 26), scope: 'GENERAL', documentNumber: 'INV-FIN-M10', description: 'Dịch vụ gửi email thông báo tháng 2' },
  { type: 'EXPENSE', category: 'SERVER_STORAGE', amountVnd: 2200000, occurredOn: monthDate(9, 28), scope: 'GENERAL', documentNumber: 'HD-FIN-M09', description: 'Thuê máy chủ và lưu trữ tháng 3' },
  { type: 'EXPENSE', category: 'DOMAIN_SOFTWARE', amountVnd: 650000, occurredOn: monthDate(8, 15), scope: 'GENERAL', documentNumber: 'HD-FIN-M08', description: 'Gia hạn công cụ giám sát hạ tầng tháng 4' },
  { type: 'INCOME', category: 'USER_TRAINING', amountVnd: 2500000, occurredOn: monthDate(7, 15), scope: 'FARM', farmId: baVi, documentNumber: 'PT-FIN-M07', description: 'Tập huấn nhập liệu và quản lý đàn cho trại Ba Vì' },
  { type: 'EXPENSE', category: 'SERVER_STORAGE', amountVnd: 2300000, occurredOn: monthDate(6, 25), scope: 'GENERAL', documentNumber: 'HD-FIN-M06', description: 'Thuê máy chủ và lưu trữ tháng 6' },
  { type: 'EXPENSE', category: 'EMAIL_NOTIFICATIONS', amountVnd: 320000, occurredOn: monthDate(5, 10), scope: 'GENERAL', documentNumber: 'INV-FIN-M05', description: 'Dịch vụ gửi email thông báo tháng 7' },
  { type: 'EXPENSE', category: 'SERVER_STORAGE', amountVnd: 2350000, occurredOn: monthDate(4, 24), scope: 'GENERAL', documentNumber: 'HD-FIN-M04', description: 'Thuê máy chủ và lưu trữ tháng 8' },
  { type: 'INCOME', category: 'USER_TRAINING', amountVnd: 2800000, occurredOn: monthDate(3, 20), scope: 'FARM', farmId: trangBom, documentNumber: 'PT-FIN-M03', description: 'Tập huấn vận hành phần mềm cho trại Trảng Bom' },
  { type: 'EXPENSE', category: 'SERVER_STORAGE', amountVnd: 2450000, occurredOn: monthDate(2, 28), scope: 'GENERAL', documentNumber: 'HD-0010245', description: 'Thuê máy chủ và lưu trữ tháng 10' },
  { type: 'EXPENSE', category: 'EMAIL_NOTIFICATIONS', amountVnd: 350000, occurredOn: monthDate(1, 5), scope: 'GENERAL', documentNumber: 'INV-118342', description: 'Dịch vụ gửi email thông báo tháng 11' },
  { type: 'EXPENSE', category: 'DOMAIN_SOFTWARE', amountVnd: 790000, occurredOn: monthDate(1, 12), scope: 'GENERAL', documentNumber: 'HD-0011207', description: 'Gia hạn tên miền và chứng chỉ SSL' },
  { type: 'INCOME', category: 'USER_TRAINING', amountVnd: 3000000, occurredOn: monthDate(1, 18), scope: 'FARM', farmId: luongSon, documentNumber: 'PT-2026-031', description: 'Tập huấn sử dụng phần mềm cho trại Lương Sơn' },
  { type: 'INCOME', category: 'USER_TRAINING', amountVnd: 1800000, occurredOn: monthDate(0, 5), scope: 'FARM', farmId: baVi, documentNumber: 'PT-2026-042', description: 'Hỗ trợ kiểm kê và đối chiếu báo cáo cuối năm trại Ba Vì' },
].filter((r) => r.occurredOn <= today)
for (const entry of monthlyRecords) await record(entry)
await record({ type: 'EXPENSE', category: 'SERVER_STORAGE', amountVnd: 2450000, occurredOn: today, scope: 'GENERAL', description: 'Thuê máy chủ và lưu trữ tháng này (chờ hóa đơn)' }, false)
step(`platform finance: ${monthlyRecords.length} posted records (full 12-month history), 1 draft`)
await pm.call('/api/platform/finance/reports', { method: 'POST', body: { dateFrom: monthDate(12, 1), dateTo: today, farmId: null, sourceFilter: null } })
step('platform finance: report snapshot')
}
console.log('Done.')
