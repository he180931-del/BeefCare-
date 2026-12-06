package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Root;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.enumeration.PlatformRole;
import vn.edu.fpt.beefcare.repository.FarmRepository;
import vn.edu.fpt.beefcare.service.PlatformFarmService.FarmOverview;
import vn.edu.fpt.beefcare.service.PlatformFarmService.FarmServicePage;
import vn.edu.fpt.beefcare.service.PlatformFarmService.FarmServiceTiles;
import vn.edu.fpt.beefcare.service.PlatformFarmService.ServiceChange;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE02-04 {@link PlatformFarmService#overview} and UC-FE02-05
 * {@link PlatformFarmService#suspend}. Every method is one UTCID column of the DucNV Report 5.1 workbook.
 */
@ExtendWith(MockitoExtension.class)
class PlatformFarmServiceUnitTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");

    @Mock PlatformAccessService access;
    @Mock FarmRepository farms;
    @Mock AuditService audit;
    @Mock NotificationService notifications;
    @Mock FarmServiceFacts facts;

    private PlatformFarmService service;
    private AppUser pm;
    private AppUser owner;

    @BeforeEach
    void setUp() {
        service = new PlatformFarmService(access, farms, audit, notifications, facts);
        pm = user(5L, "Platform Manager", "pm@beefcare.test");
        owner = user(11L, "Nguyen Van Duc", "owner@beefcare.test");
    }

    private static AppUser user(long id, String name, String email) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setFullName(name);
        user.setEmail(email);
        return user;
    }

    private static Farm farm(long id, String name, String status) {
        Farm farm = new Farm();
        farm.setId(id);
        farm.setName(name);
        farm.setServiceStatus(status);
        farm.setVersion(4);
        return farm;
    }

    private void signedInAsPm() {
        when(access.requireRole(PlatformRole.PM)).thenReturn(new PlatformContext(pm, null, PlatformRole.PM));
    }

    private void signedInAsOtherStaff() {
        when(access.requireRole(PlatformRole.PM)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));
    }

    private static void assertDomainError(Throwable error, String code, HttpStatus status) {
        assertThat(error).isInstanceOf(DomainException.class);
        DomainException domain = (DomainException) error;
        assertThat(domain.getCode()).isEqualTo(code);
        assertThat(domain.getStatus()).isEqualTo(status);
    }

    // ================================================================== overview() — UC-FE02-04

    @SuppressWarnings("unchecked")
    private void farmsFound(Farm... rows) {
        when(farms.findAll(any(Specification.class))).thenReturn(List.of(rows));
    }

    private static Farm[] numberedFarms(int count) {
        Farm[] many = new Farm[count];
        for (int i = 0; i < count; i++) many[i] = farm(i + 1L, String.format("Trai %03d", i + 1), "ACTIVE");
        return many;
    }

    /** Runs the captured filter on deep-stub criteria objects and returns the builder to verify the predicates. */
    @SuppressWarnings("unchecked")
    private CriteriaBuilder appliedFilter() {
        ArgumentCaptor<Specification<Farm>> spec = ArgumentCaptor.forClass(Specification.class);
        verify(farms).findAll(spec.capture());
        Root<Farm> root = mock(Root.class, RETURNS_DEEP_STUBS);
        CriteriaQuery<?> query = mock(CriteriaQuery.class, RETURNS_DEEP_STUBS);
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
        spec.getValue().toPredicate(root, query, cb);
        return cb;
    }

    @Test
    void overview_UTCID01_tilesCountEveryFarmByStatusWithTheActivePercentage() {
        signedInAsPm();
        farmsFound();
        when(facts.farmsByStatus()).thenReturn(Map.of("ACTIVE", 6L, "EXPIRED", 2L, "PENDING_PAYMENT", 1L, "SUSPENDED", 1L));

        FarmServicePage page = service.overview(null, null, null, 0, 20);

        assertThat(page.tiles()).isEqualTo(new FarmServiceTiles(10, 6, 60, 1, 2, 1));
        CriteriaBuilder cb = appliedFilter();
        verify(cb, never()).like(any(), any(String.class), eq('\\'));
        verify(cb, never()).equal(any(), eq("ACTIVE"));
    }

    @Test
    void overview_UTCID02_withoutAnyFarmTheTilesAreZeroAndTheListIsEmpty() {
        signedInAsPm();
        farmsFound();
        when(facts.farmsByStatus()).thenReturn(Map.of());

        FarmServicePage page = service.overview(null, null, null, 0, 20);

        assertThat(page.tiles()).isEqualTo(new FarmServiceTiles(0, 0, 0, 0, 0, 0));
        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isZero();
    }

    @Test
    void overview_UTCID03_rowsCarryOwnerLatestEndCattleAndTheSuspensionDateOfSuspendedFarms() {
        signedInAsPm();
        Farm active = farm(1L, "Trai A", "ACTIVE");
        Farm suspended = farm(2L, "Trai B", "SUSPENDED");
        farmsFound(active, suspended);
        Instant end = Instant.parse("2027-01-31T16:59:59Z");
        Instant suspendedAt = Instant.parse("2026-11-20T02:00:00Z");
        when(facts.owners(List.of(1L, 2L))).thenReturn(Map.of(1L, owner));
        when(facts.latestEnd(List.of(1L, 2L))).thenReturn(Map.of(1L, end));
        when(facts.activeCattle(List.of(1L, 2L))).thenReturn(Map.of(1L, 30L));
        when(facts.lastSuspension(List.of(2L))).thenReturn(Map.of(2L, new FarmServiceFacts.Suspension(suspendedAt, "PM", "Vi pham")));

        List<FarmOverview> rows = service.overview(null, null, null, 0, 20).items();

        assertThat(rows).containsExactly(
            new FarmOverview(1L, "Trai A", 11L, "Nguyen Van Duc", "owner@beefcare.test", "ACTIVE", end, false, null, 30L, 4),
            new FarmOverview(2L, "Trai B", null, null, null, "SUSPENDED", null, true, suspendedAt, 0L, 4)
        );
    }

    @Test
    void overview_UTCID04_theDefaultOrderIsTheFarmNameIgnoringCaseWithAMissingNameFirst() {
        signedInAsPm();
        farmsFound(farm(1L, "trai c", "ACTIVE"), farm(2L, "Trai A", "ACTIVE"), farm(3L, "trai b", "ACTIVE"), farm(4L, null, "ACTIVE"));

        assertThat(service.overview(null, null, null, 0, 20).items()).extracting(FarmOverview::farmId).containsExactly(4L, 2L, 3L, 1L);
    }

    @Test
    void overview_UTCID05_coverageEndDescendingPutsFarmsWithoutAnEndLast() {
        signedInAsPm();
        farmsFound(farm(1L, "A", "PENDING_PAYMENT"), farm(2L, "B", "ACTIVE"), farm(3L, "C", "EXPIRED"));
        when(facts.latestEnd(List.of(1L, 2L, 3L))).thenReturn(Map.of(2L, Instant.parse("2027-01-01T00:00:00Z"), 3L, Instant.parse("2026-10-01T00:00:00Z")));

        assertThat(service.overview(null, null, "-coverageEnd", 0, 20).items()).extracting(FarmOverview::farmId).containsExactly(2L, 3L, 1L);
    }

    @Test
    void overview_UTCID06_coverageEndAscendingAlsoPutsFarmsWithoutAnEndLast() {
        signedInAsPm();
        farmsFound(farm(1L, "A", "PENDING_PAYMENT"), farm(2L, "B", "ACTIVE"), farm(3L, "C", "EXPIRED"));
        when(facts.latestEnd(List.of(1L, 2L, 3L))).thenReturn(Map.of(2L, Instant.parse("2027-01-01T00:00:00Z"), 3L, Instant.parse("2026-10-01T00:00:00Z")));

        assertThat(service.overview(null, null, " coverageEnd ", 0, 20).items()).extracting(FarmOverview::farmId).containsExactly(3L, 2L, 1L);
    }

    @Test
    void overview_UTCID07_statusOrderIsAlphabeticalThenByName() {
        signedInAsPm();
        farmsFound(farm(1L, "Trai B", "SUSPENDED"), farm(2L, "Trai C", "ACTIVE"), farm(3L, "Trai A", "EXPIRED"), farm(4L, "Trai A", "ACTIVE"), farm(5L, "Trai D", null));

        assertThat(service.overview(null, null, "status", 0, 20).items()).extracting(FarmOverview::farmId).containsExactly(5L, 4L, 2L, 3L, 1L);
    }

    @Test
    void overview_UTCID08_nameDescendingReversesTheNameOrder() {
        signedInAsPm();
        farmsFound(farm(1L, "trai c", "ACTIVE"), farm(2L, "Trai A", "ACTIVE"), farm(3L, "trai b", "ACTIVE"));

        assertThat(service.overview(null, null, "-name", 0, 20).items()).extracting(FarmOverview::farmId).containsExactly(1L, 3L, 2L);
    }

    @Test
    void overview_UTCID09_anUnknownSortKeyGetsMsgCom10BeforeTheFarmsAreRead() {
        signedInAsPm();

        assertThatThrownBy(() -> service.overview(null, null, "owner", 0, 20)).satisfies(error -> {
            assertDomainError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(((DomainException) error).getParams()).containsEntry("field", "sort");
        });
        verifyNoInteractions(farms, facts);
    }

    @Test
    void overview_UTCID10_aPageSizeAboveOneHundredIsCutToOneHundredRows() {
        signedInAsPm();
        farmsFound(numberedFarms(105));

        FarmServicePage page = service.overview(null, null, null, 0, 500);

        assertThat(page.items()).hasSize(100);
        assertThat(page.total()).isEqualTo(105);
    }

    @Test
    void overview_UTCID11_aPageSizeOfZeroAndANegativePageGiveTheFirstRowOnly() {
        signedInAsPm();
        farmsFound(numberedFarms(3));

        FarmServicePage page = service.overview(null, null, null, -1, 0);

        assertThat(page.items()).extracting(FarmOverview::farmId).containsExactly(1L);
        assertThat(page.total()).isEqualTo(3);
    }

    @Test
    void overview_UTCID12_aPagePastTheEndIsEmptyButKeepsTheTotal() {
        signedInAsPm();
        farmsFound(numberedFarms(105));

        FarmServicePage page = service.overview(null, null, null, 9, 20);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isEqualTo(105);
    }

    @Test
    void overview_UTCID13_theSearchAndStatusAreTrimmedAndMatchTheFarmNameOrTheActiveOwnerEmail() {
        signedInAsPm();
        farmsFound(farm(3L, "Trai C", "EXPIRED"));

        assertThat(service.overview("  Owner@Beef  ", " expired ", null, 0, 20).items()).extracting(FarmOverview::farmId).containsExactly(3L);

        CriteriaBuilder cb = appliedFilter();
        verify(cb).equal(any(), eq("EXPIRED"));
        verify(cb, times(2)).like(any(), eq("%owner@beef%"), eq('\\'));
        verify(cb).equal(any(), eq("OWNER"));
        verify(cb).equal(any(), eq("ACTIVE"));
        verify(cb).exists(any());
    }

    @Test
    void overview_UTCID14_percentAndUnderscoreInTheSearchAreMatchedLiterally() {
        signedInAsPm();
        farmsFound();

        assertThat(service.overview("50%_off", "  ", null, 0, 20).items()).isEmpty();

        CriteriaBuilder cb = appliedFilter();
        verify(cb, times(2)).like(any(), eq("%50\\%\\_off%"), eq('\\'));
        verify(cb, never()).equal(any(), eq("EXPIRED"));
    }

    @Test
    void overview_UTCID15_customerSupportOrSystemAdministratorGetsMsgCom01() {
        signedInAsOtherStaff();

        assertThatThrownBy(() -> service.overview(null, null, null, 0, 20))
            .satisfies(error -> assertDomainError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        verifyNoInteractions(farms, facts);
    }

    // ================================================================== suspend() — UC-FE02-05

    private Farm locked(String status) {
        Farm farm = farm(21L, "Trai Ba Vi", status);
        when(farms.lockById(21L)).thenReturn(Optional.of(farm));
        return farm;
    }

    private void ownerAndClock() {
        when(facts.owners(List.of(21L))).thenReturn(Map.of(21L, owner));
        when(facts.now()).thenReturn(NOW);
    }

    private String notifiedSummary() {
        ArgumentCaptor<String> summary = ArgumentCaptor.forClass(String.class);
        verify(notifications).notify(eq(owner), eq("service"), eq("Farm"), eq(21L), eq("Dịch vụ trang trại đã thay đổi"), summary.capture(), eq("FARM_SERVICE_SUSPEND:21:4"));
        return summary.getValue();
    }

    private void assertNothingWritten(Farm farm, String status) {
        if (farm != null) assertThat(farm.getServiceStatus()).isEqualTo(status);
        verify(farms, never()).saveAndFlush(any());
        verifyNoInteractions(audit, notifications);
    }

    @Test
    void suspend_UTCID01_anActiveFarmIsSuspendedWithAnAuditEntryAndAnOwnerNotification() {
        signedInAsPm();
        Farm farm = locked("ACTIVE");
        ownerAndClock();

        FarmOverview row = service.suspend(21L, new ServiceChange("  Vi pham dieu khoan  ", 4));

        assertThat(farm.getServiceStatus()).isEqualTo("SUSPENDED");
        verify(farms).saveAndFlush(farm);
        verify(audit).logAt(farm, pm, "FARM_SERVICE_SUSPEND", "Farm", 21L,
            Map.of("statusBefore", "ACTIVE", "statusAfter", "SUSPENDED", "reason", "Vi pham dieu khoan"), NOW);
        assertThat(notifiedSummary()).isEqualTo("Dịch vụ của Trai Ba Vi hiện là Tạm ngưng. Lý do: Vi pham dieu khoan");
        assertThat(row.farmId()).isEqualTo(21L);
        assertThat(row.serviceStatus()).isEqualTo("SUSPENDED");
        assertThat(row.suspended()).isTrue();
        assertThat(row.ownerEmail()).isEqualTo("owner@beefcare.test");
    }

    @Test
    void suspend_UTCID02_aPendingPaymentFarmCanAlsoBeSuspended() {
        signedInAsPm();
        Farm farm = locked("PENDING_PAYMENT");
        ownerAndClock();

        service.suspend(21L, new ServiceChange("Gian lan", 4));

        assertThat(farm.getServiceStatus()).isEqualTo("SUSPENDED");
        verify(audit).logAt(farm, pm, "FARM_SERVICE_SUSPEND", "Farm", 21L,
            Map.of("statusBefore", "PENDING_PAYMENT", "statusAfter", "SUSPENDED", "reason", "Gian lan"), NOW);
    }

    @Test
    void suspend_UTCID03_anExpiredFarmWithoutAnActiveOwnerIsSuspendedWithoutANotification() {
        signedInAsPm();
        Farm farm = locked("EXPIRED");
        when(facts.now()).thenReturn(NOW);

        FarmOverview row = service.suspend(21L, new ServiceChange("Vi pham", 4));

        assertThat(farm.getServiceStatus()).isEqualTo("SUSPENDED");
        verify(audit).logAt(farm, pm, "FARM_SERVICE_SUSPEND", "Farm", 21L,
            Map.of("statusBefore", "EXPIRED", "statusAfter", "SUSPENDED", "reason", "Vi pham"), NOW);
        verifyNoInteractions(notifications);
        assertThat(row.ownerId()).isNull();
    }

    @Test
    void suspend_UTCID04_aReasonOfExactlyFiveHundredCharactersIsAcceptedAndTheNotificationIsCut() {
        signedInAsPm();
        Farm farm = locked("ACTIVE");
        ownerAndClock();

        service.suspend(21L, new ServiceChange("R".repeat(500), 4));

        assertThat(farm.getServiceStatus()).isEqualTo("SUSPENDED");
        String summary = notifiedSummary();
        assertThat(summary).hasSize(500).startsWith("Dịch vụ của Trai Ba Vi hiện là Tạm ngưng. Lý do: RRR").endsWith("R…");
    }

    @Test
    void suspend_UTCID05_spacesAroundAFiveHundredCharacterReasonAreTrimmedBeforeTheLengthCheck() {
        signedInAsPm();
        Farm farm = locked("ACTIVE");
        ownerAndClock();

        service.suspend(21L, new ServiceChange(" " + "R".repeat(500) + " ", 4));

        assertThat(farm.getServiceStatus()).isEqualTo("SUSPENDED");
        verify(audit).logAt(farm, pm, "FARM_SERVICE_SUSPEND", "Farm", 21L,
            Map.of("statusBefore", "ACTIVE", "statusAfter", "SUSPENDED", "reason", "R".repeat(500)), NOW);
    }

    @Test
    void suspend_UTCID06_aReasonOfFiveHundredAndOneCharactersGetsMsgCom10() {
        signedInAsPm();

        assertThatThrownBy(() -> service.suspend(21L, new ServiceChange("R".repeat(501), 4))).satisfies(error -> {
            assertDomainError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(((DomainException) error).getParams()).containsEntry("field", "reason");
        });
        verifyNoInteractions(farms);
        assertNothingWritten(null, null);
    }

    @Test
    void suspend_UTCID07_aBlankReasonGetsMsgCom06() {
        signedInAsPm();

        assertThatThrownBy(() -> service.suspend(21L, new ServiceChange("   ", 4))).satisfies(error -> {
            assertDomainError(error, MessageCodes.COM_06, HttpStatus.BAD_REQUEST);
            assertThat(((DomainException) error).getParams()).containsEntry("field", "reason");
        });
        verifyNoInteractions(farms);
        assertNothingWritten(null, null);
    }

    @Test
    void suspend_UTCID08_aMissingReasonGetsMsgCom06() {
        signedInAsPm();

        assertThatThrownBy(() -> service.suspend(21L, new ServiceChange(null, 4))).satisfies(error -> {
            assertDomainError(error, MessageCodes.COM_06, HttpStatus.BAD_REQUEST);
            assertThat(((DomainException) error).getParams()).containsEntry("field", "reason");
        });
        verifyNoInteractions(farms);
    }

    @Test
    void suspend_UTCID09_aMissingRequestBodyGetsMsgCom06() {
        signedInAsPm();

        assertThatThrownBy(() -> service.suspend(21L, null)).satisfies(error -> {
            assertDomainError(error, MessageCodes.COM_06, HttpStatus.BAD_REQUEST);
            assertThat(((DomainException) error).getParams()).containsEntry("field", "reason");
        });
        verifyNoInteractions(farms);
    }

    @Test
    void suspend_UTCID10_aFarmThatIsAlreadySuspendedGetsMsgFe0209AndNoNewHistoryEntry() {
        signedInAsPm();
        Farm farm = locked("SUSPENDED");

        assertThatThrownBy(() -> service.suspend(21L, new ServiceChange("Lan hai", 4))).satisfies(error -> {
            assertDomainError(error, MessageCodes.FE02_09, HttpStatus.CONFLICT);
            assertThat(((DomainException) error).getParams()).containsEntry("farm", "Trai Ba Vi").containsEntry("status", "SUSPENDED");
        });
        assertNothingWritten(farm, "SUSPENDED");
    }

    @Test
    void suspend_UTCID11_aLowerCaseSuspendedStatusIsAlsoTreatedAsAlreadySuspended() {
        signedInAsPm();
        Farm farm = locked("suspended");

        assertThatThrownBy(() -> service.suspend(21L, new ServiceChange("Lan hai", 4)))
            .satisfies(error -> assertDomainError(error, MessageCodes.FE02_09, HttpStatus.CONFLICT));
        assertNothingWritten(farm, "suspended");
    }

    @Test
    void suspend_UTCID12_anOutdatedVersionGetsMsgCom05() {
        signedInAsPm();
        Farm farm = locked("ACTIVE");

        assertThatThrownBy(() -> service.suspend(21L, new ServiceChange("Vi pham", 3))).satisfies(error -> {
            assertDomainError(error, MessageCodes.COM_05, HttpStatus.CONFLICT);
            assertThat(((DomainException) error).getParams()).containsEntry("expected", 3).containsEntry("actual", 4);
        });
        assertNothingWritten(farm, "ACTIVE");
    }

    @Test
    void suspend_UTCID13_aMissingVersionGetsMsgCom05() {
        signedInAsPm();
        Farm farm = locked("ACTIVE");

        assertThatThrownBy(() -> service.suspend(21L, new ServiceChange("Vi pham", null))).satisfies(error -> {
            assertDomainError(error, MessageCodes.COM_05, HttpStatus.CONFLICT);
            assertThat(((DomainException) error).getParams()).containsEntry("reason", "expected_version_required");
        });
        assertNothingWritten(farm, "ACTIVE");
    }

    @Test
    void suspend_UTCID14_anUnknownFarmGetsMsgCom08() {
        signedInAsPm();
        when(farms.lockById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.suspend(99L, new ServiceChange("Vi pham", 4)))
            .satisfies(error -> assertDomainError(error, MessageCodes.COM_08, HttpStatus.NOT_FOUND));
        assertNothingWritten(null, null);
    }

    @Test
    void suspend_UTCID15_onlyThePlatformManagerCanSuspendAFarm() {
        signedInAsOtherStaff();

        assertThatThrownBy(() -> service.suspend(21L, new ServiceChange("Vi pham", 4)))
            .satisfies(error -> assertDomainError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        verifyNoInteractions(farms, audit, notifications);
    }
}
