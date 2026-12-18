import { lazy, Suspense, type ReactElement } from 'react'
import { Navigate, Route, Routes, useLocation, useParams } from 'react-router-dom'
import { loadImportDetailPage, loadImportListPage, loadImportNewPage } from '../../features/herd-entry/routes'
import { loadExportDetailPage, loadExportListPage, loadExportNewPage } from '../../features/herd-exit/routes'
import { loadCowListPage, loadCowProfilePage, loadScanQrPage, loadTechnicianCattleRoutes, loadTechnicianHerdPage, loadTechnicianProfilePage } from '../../features/cattle/routes'
import { loadPenListPage } from '../../features/pen-management/routes'
import { loadFeedCataloguePage, loadFeedConsumptionReportPage, loadFeedFeedingPage, loadFeedFeedingPrintPage, loadFeedRationFormPage, loadFeedRationPage, loadFeedRationPrintPage, loadFeedReceiptFormPage, loadFeedReceiptPage, loadFeedStockAdjustmentFormPage, loadFeedStockAdjustmentPage, loadFeedStockPage, loadFeedTodayRationsPage } from '../../features/feed-stock/routes'
import { loadCalvingPage, loadReproductionWorklistPage, loadTechnicianReproductionPage } from '../../features/reproduction/routes'
import { loadAcceptInvitationPage, loadFarmInformationPage, loadFarmRegistrationPage, loadFarmSelectPage, loadInvitationsPage, loadMembersPage, loadOwnerRegistrationPage } from '../../features/farm-workspace/routes'
import { loadCashFlowReportPage, loadFarmDashboardPage, loadManagementReportPage, loadRemindersPage, loadTechnicianDesktopHomePage, loadTechnicianHomePage, loadTechnicianRemindersPage } from '../../features/farm-overview/routes'
import { loadAnnouncementRoutes, loadTechnicianAnnouncementRoutes } from '../../features/farm-announcements/routes'
import { loadGrowthRoutes } from '../../features/growth/routes'
import { loadVaccinationRoutes } from '../../features/vaccination/routes'
import { loadHealthRoutes } from '../../features/health/routes'
import { loadCatalogueRoutes } from '../../features/farm-catalogue/routes'
import { loadFirstSubscriptionPage, loadSubscriptionRoutes } from '../../features/subscription/routes'
import { loadSupportRoutes } from '../../features/support/routes'
import { loadMyNotificationsPage } from '../../features/notifications/routes'
import { loadInternalRequestRoutes, loadSupportDeskRoutes } from '../../features/platform-support/routes'
import { loadFarmServiceRoutes, loadPaymentReconciliationRoutes, loadPlanPriceRoutes, loadPlatformSubscriptionRoutes } from '../../features/platform-service/routes'
import { loadCashReportRoutes, loadManualFinanceRoutes, loadPmSupportNoticePage, loadReceiptRoutes, loadReconciliationNoticePage } from '../../features/platform-finance/routes'
import { loadAdminNoticePage, loadAuditRoutes, loadUserAccountRoutes } from '../../features/platform-admin/routes'
import { AccountRouteRedirect, HomeRedirect, RoleGate, type AppRole } from '../../features/authorization'
import { useIsMobileViewport } from '../../shared/hooks/useIsMobileViewport'
import { useSession } from '../session/sessionContext'
import { LoadingBlock } from '../../shared/ui'
import { PersistentAppShell } from '../layouts/FarmPlatformLayout'
import { RequireFarm } from './RequireFarm'
import { RouteErrorBoundary } from './RouteErrorBoundary'
import { preloadRoute } from './routePreload'
import { loadLegalPage } from '../../features/authentication/routes'

// Mỗi trang tải lazy: lỗi ở một trang không làm hỏng các trang khác.
const ImportList = lazy(loadImportListPage)
const ImportNew = lazy(loadImportNewPage)
const ImportDetail = lazy(loadImportDetailPage)
const ExportList = lazy(loadExportListPage)
const ExportNew = lazy(loadExportNewPage)
const ExportDetail = lazy(loadExportDetailPage)
const BarnList = lazy(loadPenListPage)
const CowList = lazy(loadCowListPage)
const CowProfile = lazy(loadCowProfilePage)
const ScanQr = lazy(loadScanQrPage)
const TechnicianCattle = lazy(loadTechnicianCattleRoutes)
const TechnicianHerd = lazy(loadTechnicianHerdPage)
const TechnicianProfile = lazy(loadTechnicianProfilePage)
const FeedStock = lazy(loadFeedStockPage)
const FeedReceipts = lazy(loadFeedReceiptPage)
const FeedReceiptForm = lazy(loadFeedReceiptFormPage)
const FeedStockAdjustments = lazy(loadFeedStockAdjustmentPage)
const FeedStockAdjustmentForm = lazy(loadFeedStockAdjustmentFormPage)
const FeedRations = lazy(loadFeedRationPage)
const FeedRationForm = lazy(loadFeedRationFormPage)
const FeedRationPrint = lazy(loadFeedRationPrintPage)
const FeedFeeding = lazy(loadFeedFeedingPage)
const FeedFeedingPrint = lazy(loadFeedFeedingPrintPage)
const FeedCatalogue = lazy(loadFeedCataloguePage)
const FeedConsumptionReport = lazy(loadFeedConsumptionReportPage)
const FeedTodayRations = lazy(loadFeedTodayRationsPage)
const ReproductionWorklist = lazy(loadReproductionWorklistPage)
const TechnicianReproduction = lazy(loadTechnicianReproductionPage)
const Calving = lazy(loadCalvingPage)
const OwnerRegistration = lazy(loadOwnerRegistrationPage)
const FarmSelect = lazy(loadFarmSelectPage)
const FarmRegistration = lazy(loadFarmRegistrationPage)
const FarmInformation = lazy(loadFarmInformationPage)
const Members = lazy(loadMembersPage)
const Invitations = lazy(loadInvitationsPage)
const AcceptInvitation = lazy(loadAcceptInvitationPage)
const FarmDashboard = lazy(loadFarmDashboardPage)
const Reminders = lazy(loadRemindersPage)
const ManagementReport = lazy(loadManagementReportPage)
const CashFlowReport = lazy(loadCashFlowReportPage)
const TechnicianHome = lazy(loadTechnicianHomePage)
const TechnicianDesktopHome = lazy(loadTechnicianDesktopHomePage)
const TechnicianReminders = lazy(loadTechnicianRemindersPage)
const Announcements = lazy(loadAnnouncementRoutes)
const TechnicianAnnouncements = lazy(loadTechnicianAnnouncementRoutes)
const Growth = lazy(loadGrowthRoutes)
const Vaccination = lazy(loadVaccinationRoutes)
const Health = lazy(loadHealthRoutes)
const Catalogue = lazy(loadCatalogueRoutes)
const Subscription = lazy(loadSubscriptionRoutes)
const FirstSubscription = lazy(loadFirstSubscriptionPage)
const Support = lazy(loadSupportRoutes)
const MyNotifications = lazy(loadMyNotificationsPage)
const SupportDesk = lazy(loadSupportDeskRoutes)
const InternalRequests = lazy(loadInternalRequestRoutes)
const FarmService = lazy(loadFarmServiceRoutes)
const PlatformSubscriptions = lazy(loadPlatformSubscriptionRoutes)
const PaymentReconciliation = lazy(loadPaymentReconciliationRoutes)
const PlanPrices = lazy(loadPlanPriceRoutes)
const Receipts = lazy(loadReceiptRoutes)
const ManualFinance = lazy(loadManualFinanceRoutes)
const CashReport = lazy(loadCashReportRoutes)
const ReconciliationNotices = lazy(loadReconciliationNoticePage)
const PmSupportNotices = lazy(loadPmSupportNoticePage)
const UserAccounts = lazy(loadUserAccountRoutes)
const Audit = lazy(loadAuditRoutes)
const AdminNotices = lazy(loadAdminNoticePage)
const Legal = lazy(loadLegalPage)
const Placeholder = lazy(() => import('./PlaceholderPage'))

const only = (allow: readonly AppRole[], element: ReactElement, farmParam?: 'farm' | 'farmId') => <RoleGate allow={allow} farmParam={farmParam}>{element}</RoleGate>
// Farm screens: the farm entered in this tab, or (Owner pages reached from Select Farm) the farm named in the address.
// The farm comes first: the role checked is the role in that farm.
const inFarm = (allow: readonly AppRole[], element: ReactElement, param?: 'farm' | 'farmId') => <RequireFarm param={param}>{only(allow, element, param)}</RequireFarm>
const desk = (element: ReactElement, param?: 'farm' | 'farmId') => inFarm(['OWNER', 'MANAGER'], element, param)
const owner = (element: ReactElement, farmParam?: 'farm' | 'farmId') => only(['OWNER'], element, farmParam)
const ownerFarm = (element: ReactElement, param: 'farm' | 'farmId') => inFarm(['OWNER'], element, param)
const farmMember = (element: ReactElement) => inFarm(['OWNER', 'MANAGER', 'TECHNICIAN'], element)
const technician = (element: ReactElement) => inFarm(['TECHNICIAN'], element)
const cs = (element: ReactElement) => only(['CS'], element)
const pm = (element: ReactElement) => only(['PM'], element)
const sa = (element: ReactElement) => only(['SA'], element)

function TechnicianAdaptive({ desktop, mobile }: { desktop: ReactElement; mobile: ReactElement }) {
  const session = useSession()
  const isMobile = useIsMobileViewport()
  return session?.role === 'TECHNICIAN' && isMobile ? mobile : desktop
}

function TechnicianKtRoute({ desktopTo, mobile, preserveWildcard = false }: { desktopTo: string; mobile: ReactElement; preserveWildcard?: boolean }) {
  const isMobile = useIsMobileViewport()
  const location = useLocation()
  const splat = useParams()['*']
  if (isMobile) return mobile
  const pathname = preserveWildcard && splat ? `${desktopTo}/${splat}` : desktopTo
  return <Navigate to={{ pathname, search: location.search }} replace />
}

export default function AppRoutes() {
  return (
    <RouteErrorBoundary>
      <Suspense fallback={<div className="p-6"><LoadingBlock /></div>}>
        <Routes>
        <Route path="/terms" element={<Legal kind="terms" signedIn />} />
        <Route path="/dieu-khoan-su-dung" element={<Legal kind="terms" signedIn />} />
        <Route path="/data-policy" element={<Legal kind="policy" signedIn />} />
        <Route path="/chinh-sach" element={<Legal kind="policy" signedIn />} />
        <Route path="/dang-nhap" element={<Navigate to="/" replace />} />
        <Route path="/dang-nhap-that-bai" element={<Navigate to="/" replace />} />
        <Route path="/dang-ky" element={<Navigate to="/" replace />} />
        <Route path="/xac-minh-email" element={<Navigate to="/" replace />} />
        <Route path="/quen-mat-khau" element={<Navigate to="/" replace />} />
        <Route path="/kiem-tra-email" element={<Navigate to="/" replace />} />
        <Route path="/dat-lai-mat-khau" element={<Navigate to="/" replace />} />
        <Route path="/reset-password" element={<Navigate to="/" replace />} />
        <Route path="/resetpassword" element={<Navigate to="/" replace />} />
        <Route path="/" element={<HomeRedirect />} />
        {/* Google sends a first sign-in here; SessionProvider shows the terms on top, then this picks the real destination. */}
        <Route path="/chap-nhan-dieu-khoan" element={<HomeRedirect />} />
        <Route path="/owner-registration" element={<OwnerRegistration />} />
        <Route path="/chon-trai" element={<FarmSelect />} />
        <Route path="/dang-ky-trai" element={<FarmRegistration />} />
        <Route path="/dang-ky-goi" element={ownerFarm(<FirstSubscription />, 'farm')} />
        <Route path="/invitation/accept" element={<AcceptInvitation />} />
        <Route path="/thuc-an/khau-phan/:id/in" element={farmMember(<FeedRationPrint />)} />
        <Route path="/thuc-an/nhat-ky/in" element={farmMember(<FeedFeedingPrint />)} />
        <Route path="/tai-khoan" element={<AccountRouteRedirect />} />
        <Route path="/quyen-theo-vai-tro" element={<Navigate to="/" replace />} />
        <Route path="/ho-so" element={<Navigate to="/" replace />} />
        <Route path="/kt/tai-khoan" element={<Navigate to="/" replace />} />
        <Route path="/nen-tang/ho-so" element={<Navigate to="/" replace />} />

        {/* Các trang dùng khung menu (sidebar + topbar): giữ cố định khung, chỉ tải lại nội dung bên trong `<main>`. */}
        <Route element={<PersistentAppShell onPreloadRoute={preloadRoute} />}>
          <Route path="/tong-quan" element={desk(<FarmDashboard />)} />
          <Route path="/nhac-viec" element={farmMember(<TechnicianAdaptive desktop={<Reminders />} mobile={<TechnicianReminders />} />)} />
          <Route path="/bao-cao" element={desk(<ManagementReport />)} />
          <Route path="/bao-cao-thu-chi" element={desk(<CashFlowReport />)} />
          <Route path="/thong-bao/*" element={farmMember(<TechnicianAdaptive desktop={<Announcements />} mobile={<TechnicianAnnouncements />} />)} />
          <Route path="/herd-entry" element={desk(<ImportList />)} />
          <Route path="/herd-entry/new" element={desk(<ImportNew />)} />
          <Route path="/herd-entry/:id" element={desk(<ImportDetail />)} />
          <Route path="/herd-exit" element={desk(<ExportList />)} />
          <Route path="/herd-exit/new" element={desk(<ExportNew />)} />
          <Route path="/herd-exit/:id" element={desk(<ExportDetail />)} />
          <Route path="/pens" element={farmMember(<BarnList />)} />
          <Route path="/cattle" element={farmMember(<TechnicianAdaptive desktop={<CowList />} mobile={<TechnicianHerd />} />)} />
          <Route path="/cattle/:code/sinh-san/de" element={desk(<Calving />)} />
          <Route path="/cattle/:code" element={farmMember(<TechnicianAdaptive desktop={<CowProfile />} mobile={<TechnicianProfile />} />)} />
          <Route path="/quet-qr" element={farmMember(<ScanQr />)} />
          <Route path="/can-nang/*" element={farmMember(<Growth />)} />
          <Route path="/tiem-phong/*" element={farmMember(<Vaccination />)} />
          <Route path="/suc-khoe/*" element={farmMember(<Health />)} />
          <Route path="/sinh-san" element={farmMember(<TechnicianAdaptive desktop={<ReproductionWorklist />} mobile={<TechnicianReproduction />} />)} />
          <Route path="/thuc-an" element={desk(<FeedStock />)} />
          <Route path="/thuc-an/hom-nay" element={farmMember(<FeedTodayRations />)} />
          <Route path="/thuc-an/phieu-nhap" element={desk(<FeedReceipts />)} />
          <Route path="/thuc-an/phieu-nhap/moi" element={desk(<FeedReceiptForm />)} />
          <Route path="/thuc-an/phieu-nhap/:id" element={desk(<FeedReceiptForm />)} />
          <Route path="/thuc-an/kiem-ke" element={desk(<FeedStockAdjustments />)} />
          <Route path="/thuc-an/kiem-ke/moi" element={desk(<FeedStockAdjustmentForm />)} />
          <Route path="/thuc-an/kiem-ke/:id" element={desk(<FeedStockAdjustmentForm />)} />
          <Route path="/thuc-an/khau-phan" element={farmMember(<FeedRations />)} />
          <Route path="/thuc-an/khau-phan/moi" element={desk(<FeedRationForm />)} />
          <Route path="/thuc-an/khau-phan/:id" element={desk(<FeedRationForm />)} />
          <Route path="/thuc-an/nhat-ky" element={farmMember(<FeedFeeding />)} />
          <Route path="/thuc-an/danh-muc" element={desk(<FeedCatalogue />)} />
          <Route path="/thuc-an/bao-cao" element={desk(<FeedConsumptionReport />)} />
          <Route path="/danh-muc/*" element={farmMember(<Catalogue />)} />
          <Route path="/thong-tin-trai" element={ownerFarm(<FarmInformation />, 'farmId')} />
          <Route path="/thanh-vien" element={desk(<Members />, 'farmId')} />
          <Route path="/loi-moi" element={ownerFarm(<Invitations />, 'farmId')} />
          <Route path="/goi-dich-vu/*" element={ownerFarm(<Subscription />, 'farm')} />
          <Route path="/ho-tro/*" element={ownerFarm(<Support />, 'farmId')} />
          <Route path="/thong-bao-cua-toi" element={owner(<MyNotifications />)} />

          <Route path="/kt" element={technician(<TechnicianAdaptive desktop={<TechnicianDesktopHome />} mobile={<TechnicianHome />} />)} />
          <Route path="/kt/nhac-viec" element={technician(<TechnicianKtRoute desktopTo="/nhac-viec" mobile={<TechnicianReminders />} />)} />
          <Route path="/kt/thong-bao/*" element={technician(<TechnicianKtRoute desktopTo="/thong-bao" preserveWildcard mobile={<TechnicianAnnouncements />} />)} />
          <Route path="/kt/dan-bo/*" element={technician(<TechnicianKtRoute desktopTo="/cattle" preserveWildcard mobile={<TechnicianCattle />} />)} />
          <Route path="/kt/quet-qr" element={technician(<TechnicianKtRoute desktopTo="/quet-qr" mobile={<ScanQr />} />)} />
          <Route path="/kt/sinh-san" element={technician(<TechnicianKtRoute desktopTo="/sinh-san" mobile={<TechnicianReproduction />} />)} />
          <Route path="/kt/thuc-an" element={technician(<TechnicianKtRoute desktopTo="/thuc-an/hom-nay" mobile={<FeedTodayRations />} />)} />

          <Route path="/nen-tang/ho-tro/*" element={cs(<SupportDesk />)} />
          <Route path="/nen-tang/yeu-cau/*" element={only(['PM', 'SA'], <InternalRequests />)} />
          <Route path="/nen-tang/dich-vu/*" element={pm(<FarmService />)} />
          <Route path="/nen-tang/goi-dang-ky/*" element={pm(<PlatformSubscriptions />)} />
          <Route path="/nen-tang/thanh-toan/*" element={pm(<PaymentReconciliation />)} />
          <Route path="/nen-tang/bang-gia/*" element={pm(<PlanPrices />)} />
          <Route path="/nen-tang/bien-nhan/*" element={pm(<Receipts />)} />
          <Route path="/nen-tang/thu-chi/*" element={pm(<ManualFinance />)} />
          <Route path="/nen-tang/bao-cao-dong-tien/*" element={pm(<CashReport />)} />
          <Route path="/nen-tang/thong-bao-doi-soat" element={pm(<ReconciliationNotices />)} />
          <Route path="/nen-tang/thong-bao-ho-tro" element={pm(<PmSupportNotices />)} />
          <Route path="/nen-tang/tai-khoan/*" element={sa(<UserAccounts />)} />
          <Route path="/nen-tang/audit/*" element={sa(<Audit />)} />
          <Route path="/nen-tang/thong-bao" element={sa(<AdminNotices />)} />

          <Route path="*" element={<Placeholder />} />
        </Route>
      </Routes>
      </Suspense>
    </RouteErrorBoundary>
  )
}
