import { createContext, useContext, useState, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { useLocation, useNavigate } from 'react-router-dom'
import Layout from '../../../app/layouts/FarmPlatformLayout'
import TechnicianLayout from '../../../app/layouts/TechnicianLayout'
import { useSession } from '../../../app/session/sessionContext'
import { useIsMobileViewport } from '../../../shared/hooks/useIsMobileViewport'
import { PageHeader, Segmented } from '../../../shared/ui'

export const TABS = [
  { value: 'giong', label: 'Giống bò' },
  { value: 'vac-xin', label: 'Vắc-xin' },
  { value: 'thuoc', label: 'Thuốc tham chiếu' },
  { value: 'muc-dich', label: 'Mục đích nuôi' },
  { value: 'tham-so', label: 'Tham số trạng thái & nhắc việc' },
]

const SlotContext = createContext<HTMLElement | null>(null)

/** Nút theo từng tab (Thêm giống, Lưu phiên bản mới…) được đưa lên đúng chỗ trong tiêu đề trang. */
export function HeaderActions({ children }: { children: ReactNode }) {
  const slot = useContext(SlotContext)
  return slot ? createPortal(children, slot) : null
}

/** Khung chung của năm tab: Layout, tiêu đề, thanh chuyển tab. Layout giữ nguyên khi đổi tab. */
export default function CatalogueShell({ children }: { children: ReactNode }) {
  const [slot, setSlot] = useState<HTMLElement | null>(null)
  const { pathname } = useLocation()
  const navigate = useNavigate()
  const technician = useSession()?.role === 'TECHNICIAN'
  const isMobileViewport = useIsMobileViewport()
  const useMobileShell = technician && isMobileViewport
  const tab = TABS.find((t) => pathname.split('/')[2] === t.value)?.value ?? 'giong'
  const content = (
    <div className="flex min-w-0 flex-col gap-4">
      {!useMobileShell && (
        <PageHeader title="Danh mục & Tham số trại" sub="Giống, thuốc và mục đích chỉ sửa hoặc ngừng/dùng lại. Chỉ xóa vắc-xin chưa từng dùng.">
          <div ref={setSlot} className="flex flex-wrap items-center gap-2" />
        </PageHeader>
      )}
      <div className="no-scrollbar max-w-full overflow-x-auto">
        <div className="w-fit">
          <Segmented options={TABS} value={tab} onChange={(value) => navigate(`/danh-muc/${value}`)} className={useMobileShell ? 'w-max max-w-none! flex-nowrap! [&>button]:min-h-9' : undefined} />
        </div>
      </div>
      <SlotContext.Provider value={slot}>{children}</SlotContext.Provider>
    </div>
  )
  return useMobileShell
    ? <TechnicianLayout title="Danh mục trại" back="/kt" wide>{content}</TechnicianLayout>
    : <Layout title="Danh mục & Tham số trại">{content}</Layout>
}
