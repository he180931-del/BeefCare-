import { loadImportDetailPage, loadImportListPage, loadImportNewPage } from '../../features/herd-entry/routes'
import { loadExportDetailPage, loadExportListPage, loadExportNewPage } from '../../features/herd-exit/routes'
import { loadCowListPage, loadCowProfilePage, loadScanQrPage, loadTechnicianCattleRoutes } from '../../features/cattle/routes'
import { loadPenListPage } from '../../features/pen-management/routes'
import {
  loadFeedCataloguePage, loadFeedConsumptionReportPage, loadFeedFeedingPage, loadFeedRationFormPage,
  loadFeedRationPage, loadFeedReceiptFormPage, loadFeedReceiptPage, loadFeedStockAdjustmentFormPage,
  loadFeedStockAdjustmentPage, loadFeedStockPage, loadFeedTodayRationsPage,
} from '../../features/feed-stock/routes'
import { loadCalvingPage, loadReproductionWorklistPage, loadTechnicianReproductionPage } from '../../features/reproduction/routes'
import { loadFarmInformationPage, loadFarmSelectPage, loadInvitationsPage, loadMembersPage } from '../../features/farm-workspace/routes'
import {
  loadCashFlowReportPage, loadFarmDashboardPage, loadManagementReportPage, loadRemindersPage,
  loadTechnicianDesktopHomePage, loadTechnicianRemindersPage,
} from '../../features/farm-overview/routes'
import { loadAnnouncementRoutes } from '../../features/farm-announcements/routes'
import { loadGrowthRoutes } from '../../features/growth/routes'
import { loadVaccinationRoutes } from '../../features/vaccination/routes'
import { loadHealthRoutes } from '../../features/health/routes'
import { loadCatalogueRoutes } from '../../features/farm-catalogue/routes'
import { loadSubscriptionRoutes } from '../../features/subscription/routes'
import { loadSupportRoutes } from '../../features/support/routes'
import { loadMyNotificationsPage } from '../../features/notifications/routes'
import { loadInternalRequestRoutes, loadSupportDeskRoutes } from '../../features/platform-support/routes'
import { loadFarmServiceRoutes, loadPaymentReconciliationRoutes, loadPlanPriceRoutes, loadPlatformSubscriptionRoutes } from '../../features/platform-service/routes'
import { loadCashReportRoutes, loadManualFinanceRoutes, loadPmSupportNoticePage, loadReceiptRoutes, loadReconciliationNoticePage } from '../../features/platform-finance/routes'
import { loadAdminNoticePage, loadAuditRoutes, loadUserAccountRoutes } from '../../features/platform-admin/routes'

type ChunkLoader = () => Promise<unknown>

const EXACT_LOADERS: Readonly<Record<string, ChunkLoader>> = {
  '/chon-trai': loadFarmSelectPage,
  '/tong-quan': loadFarmDashboardPage,
  '/nhac-viec': loadRemindersPage,
  '/bao-cao': loadManagementReportPage,
  '/bao-cao-thu-chi': loadCashFlowReportPage,
  '/herd-entry': loadImportListPage,
  '/herd-entry/new': loadImportNewPage,
  '/herd-exit': loadExportListPage,
  '/herd-exit/new': loadExportNewPage,
  '/pens': loadPenListPage,
  '/cattle': loadCowListPage,
  '/quet-qr': loadScanQrPage,
  '/sinh-san': loadReproductionWorklistPage,
  '/thuc-an': loadFeedStockPage,
  '/thuc-an/hom-nay': loadFeedTodayRationsPage,
  '/thuc-an/phieu-nhap': loadFeedReceiptPage,
  '/thuc-an/phieu-nhap/moi': loadFeedReceiptFormPage,
  '/thuc-an/kiem-ke': loadFeedStockAdjustmentPage,
  '/thuc-an/kiem-ke/moi': loadFeedStockAdjustmentFormPage,
  '/thuc-an/khau-phan': loadFeedRationPage,
  '/thuc-an/khau-phan/moi': loadFeedRationFormPage,
  '/thuc-an/nhat-ky': loadFeedFeedingPage,
  '/thuc-an/danh-muc': loadFeedCataloguePage,
  '/thuc-an/bao-cao': loadFeedConsumptionReportPage,
  '/thong-tin-trai': loadFarmInformationPage,
  '/thanh-vien': loadMembersPage,
  '/loi-moi': loadInvitationsPage,
  '/thong-bao-cua-toi': loadMyNotificationsPage,
  '/kt': loadTechnicianDesktopHomePage,
  '/kt/nhac-viec': loadTechnicianRemindersPage,
  '/kt/quet-qr': loadScanQrPage,
  '/kt/sinh-san': loadTechnicianReproductionPage,
  '/kt/thuc-an': loadFeedTodayRationsPage,
  '/nen-tang/thong-bao-doi-soat': loadReconciliationNoticePage,
  '/nen-tang/thong-bao-ho-tro': loadPmSupportNoticePage,
  '/nen-tang/thong-bao': loadAdminNoticePage,
}

const PATTERN_LOADERS: ReadonlyArray<readonly [RegExp, ChunkLoader]> = [
  [/^\/cattle\/[^/]+\/sinh-san\/de$/, loadCalvingPage],
  [/^\/cattle\/[^/]+$/, loadCowProfilePage],
  [/^\/herd-entry\/[^/]+$/, loadImportDetailPage],
  [/^\/herd-exit\/[^/]+$/, loadExportDetailPage],
  [/^\/thuc-an\/phieu-nhap\/[^/]+$/, loadFeedReceiptFormPage],
  [/^\/thuc-an\/kiem-ke\/[^/]+$/, loadFeedStockAdjustmentFormPage],
  [/^\/thuc-an\/khau-phan\/[^/]+$/, loadFeedRationFormPage],
  [/^\/thong-bao(?:\/|$)/, loadAnnouncementRoutes],
  [/^\/can-nang(?:\/|$)/, loadGrowthRoutes],
  [/^\/tiem-phong(?:\/|$)/, loadVaccinationRoutes],
  [/^\/suc-khoe(?:\/|$)/, loadHealthRoutes],
  [/^\/danh-muc(?:\/|$)/, loadCatalogueRoutes],
  [/^\/goi-dich-vu(?:\/|$)/, loadSubscriptionRoutes],
  [/^\/ho-tro(?:\/|$)/, loadSupportRoutes],
  [/^\/kt\/dan-bo(?:\/|$)/, loadTechnicianCattleRoutes],
  [/^\/nen-tang\/ho-tro(?:\/|$)/, loadSupportDeskRoutes],
  [/^\/nen-tang\/yeu-cau(?:\/|$)/, loadInternalRequestRoutes],
  [/^\/nen-tang\/dich-vu(?:\/|$)/, loadFarmServiceRoutes],
  [/^\/nen-tang\/goi-dang-ky(?:\/|$)/, loadPlatformSubscriptionRoutes],
  [/^\/nen-tang\/thanh-toan(?:\/|$)/, loadPaymentReconciliationRoutes],
  [/^\/nen-tang\/bang-gia(?:\/|$)/, loadPlanPriceRoutes],
  [/^\/nen-tang\/bien-nhan(?:\/|$)/, loadReceiptRoutes],
  [/^\/nen-tang\/thu-chi(?:\/|$)/, loadManualFinanceRoutes],
  [/^\/nen-tang\/bao-cao-dong-tien(?:\/|$)/, loadCashReportRoutes],
  [/^\/nen-tang\/tai-khoan(?:\/|$)/, loadUserAccountRoutes],
  [/^\/nen-tang\/audit(?:\/|$)/, loadAuditRoutes],
]

const preloaded = new Set<ChunkLoader>()

function resolveLoader(rawPath: string): ChunkLoader | undefined {
  const pathname = rawPath.split(/[?#]/, 1)[0] || '/'
  const exact = EXACT_LOADERS[pathname]
  if (exact) return exact
  return PATTERN_LOADERS.find(([pattern]) => pattern.test(pathname))?.[1]
}

/** Triggers the lazy route chunk import once in advance (best-effort; failures clear so real navigation can retry). */
export function preloadRoute(path: string): void {
  const loader = resolveLoader(path)
  if (!loader || preloaded.has(loader)) return
  preloaded.add(loader)
  void loader().catch(() => {
    preloaded.delete(loader)
  })
}
