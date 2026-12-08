package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_MOCKS;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import vn.edu.fpt.beefcare.domain.enumeration.PlatformRole;
import vn.edu.fpt.beefcare.service.PlatformAuditQueryService.AuditActor;
import vn.edu.fpt.beefcare.service.PlatformAuditQueryService.AuditPage;
import vn.edu.fpt.beefcare.service.PlatformAuditQueryService.AuditRow;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE17-01 {@link PlatformAuditQueryService#search}. The JPA
 * criteria objects are Mockito mocks; the audit catalogue and the farm clock (fixed, UTC+7) are the real classes. Every
 * method is one UTCID column of the DucNV Report 5.1 workbook.
 */
@ExtendWith(MockitoExtension.class)
class PlatformAuditQueryServiceUnitTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");
    private static final LocalDate FROM = LocalDate.of(2026, 11, 20);
    private static final LocalDate TO = LocalDate.of(2026, 11, 26);

    @Mock PlatformAccessService platformAccess;
    @Mock EntityManager em;

    private PlatformAuditQueryService service;
    private CriteriaBuilder cb;

    @BeforeEach
    void setUp() {
        service = new PlatformAuditQueryService(platformAccess, em, new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)));
    }

    private void signedInAsSa() {
        when(platformAccess.requireRole(PlatformRole.SA)).thenReturn(new PlatformContext(null, null, PlatformRole.SA));
    }

    private AuditPage search(LocalDate from, LocalDate to, String actor, boolean system, String action, String type, int page, int size, String dir) {
        return service.search(from, to, actor, system, action, type, page, size, dir);
    }

    private static DomainException domainError(Throwable error) {
        assertThat(error).isInstanceOf(DomainException.class);
        return (DomainException) error;
    }

    private void assertRejected(Runnable call, String code, String field) {
        assertThatThrownBy(call::run).satisfies(error -> {
            assertThat(domainError(error).getCode()).isEqualTo(code);
            assertThat(domainError(error).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", field);
        });
        verifyNoInteractions(em);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private TypedQuery<Long> countQuery(long total) {
        cb = mock(CriteriaBuilder.class, RETURNS_MOCKS);
        when(em.getCriteriaBuilder()).thenReturn(cb);
        TypedQuery<Long> count = mock(TypedQuery.class);
        when(count.getSingleResult()).thenReturn(total);
        // lenient: withRows() replaces this stub with one that answers the count query first and the row query second
        lenient().when(em.createQuery(any(CriteriaQuery.class))).thenReturn((TypedQuery) count);
        return count;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private TypedQuery<Tuple> withRows(long total, Tuple... rows) {
        TypedQuery<Long> count = countQuery(total);
        TypedQuery<Tuple> query = mock(TypedQuery.class);
        when(query.setFirstResult(anyInt())).thenReturn(query);
        when(query.setMaxResults(anyInt())).thenReturn(query);
        when(query.getResultList()).thenReturn(List.of(rows));
        when(em.createQuery(any(CriteriaQuery.class))).thenReturn((TypedQuery) count, (TypedQuery) query);
        return query;
    }

    @SuppressWarnings("unchecked")
    private void labelsFound(Tuple... rows) {
        TypedQuery<Tuple> labels = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(Tuple.class))).thenReturn(labels);
        when(labels.setParameter(eq("ids"), any())).thenReturn(labels);
        when(labels.getResultList()).thenReturn(List.of(rows));
    }

    private static Tuple tuple(Object... values) {
        Tuple tuple = mock(Tuple.class);
        when(tuple.get(anyInt(), any())).thenAnswer(call -> values[(int) call.getArgument(0)]);
        return tuple;
    }

    @Test
    void search_UTCID01_rowsShowTheCatalogueActionCodeTheActorWithRoleAndTheTargetDisplayName() {
        signedInAsSa();
        Instant at = Instant.parse("2026-11-25T08:00:00Z");
        withRows(1, tuple(501L, at, "ACCOUNT_SUSPEND", "AppUser", 12L, "SA", 90L, "Ngô Văn Đức", "duc@x.vn"));
        labelsFound(tuple(12L, "Tran Thi Binh", "binh@x.vn"));

        AuditPage page = search(FROM, TO, null, false, null, null, 0, 20, null);

        assertThat(page.items()).containsExactly(new AuditRow(501L, at, new AuditActor(90L, "Ngô Văn Đức", "NĐ", "SA"), "ACCOUNT_SUSPENDED", "ACCOUNT", "Tran Thi Binh"));
        assertThat(page.total()).isEqualTo(1);
    }

    @Test
    void search_UTCID02_aJobEntryHasNoActorSoTheRowShowsSystem() {
        signedInAsSa();
        withRows(1, tuple(502L, NOW, "SERVICE_STATUS_JOB", "Farm", 21L, null, null, null, null));
        labelsFound(tuple(21L, "  Trai Ba Vi  "));

        AuditRow row = search(FROM, TO, null, false, null, null, 0, 20, null).items().get(0);

        assertThat(row).isEqualTo(new AuditRow(502L, NOW, null, "FARM_SERVICE_STATUS_CHANGED", "FARM", "Trai Ba Vi"));
    }

    @Test
    void search_UTCID03_anActorWithoutANameIsShownAsAMaskedEmailAndAnUnknownTargetAsItsId() {
        signedInAsSa();
        withRows(1, tuple(503L, NOW, "MEMBER_ACCEPT", "FarmMembership", 77L, "MANAGER", 73L, " ", "ngovanduc@gmail.com"));
        labelsFound();

        AuditRow row = search(FROM, TO, null, false, null, null, 0, 20, null).items().get(0);

        assertThat(row.actor()).isEqualTo(new AuditActor(73L, "ng***@gmail.com", "N", "MANAGER"));
        assertThat(row.targetLabel()).isEqualTo("#77");
        assertThat(row.action()).isEqualTo("MEMBERSHIP_JOINED");
    }

    @Test
    void search_UTCID04_theNewestEntriesComeFirstByDefaultAndThePageIsReadFromItsOffset() {
        signedInAsSa();
        TypedQuery<Tuple> rows = withRows(45, tuple(504L, NOW, "FARM_REGISTER", "Farm", 21L, "OWNER", 11L, "Owner", "o@x.vn"));
        labelsFound();

        AuditPage page = search(FROM, TO, null, false, null, null, 2, 20, null);

        verify(cb, times(2)).desc(any());
        verify(cb, never()).asc(any());
        verify(rows).setFirstResult(40);
        verify(rows).setMaxResults(20);
        assertThat(page.total()).isEqualTo(45);
        assertThat(page.page()).isEqualTo(2);
    }

    @Test
    void search_UTCID05_anUpperCaseAscendingDirectionReversesTimeAndId() {
        signedInAsSa();
        withRows(1, tuple(504L, NOW, "FARM_REGISTER", "Farm", 21L, "OWNER", 11L, "Owner", "o@x.vn"));
        labelsFound();

        search(FROM, TO, null, false, null, null, 0, 20, " ASC ");

        verify(cb, times(2)).asc(any());
        verify(cb, never()).desc(any());
    }

    @Test
    void search_UTCID06_theSystemFilterKeepsOnlyEntriesWithoutAnActor() {
        signedInAsSa();
        countQuery(0L);

        AuditPage page = search(FROM, TO, "  ", true, null, null, 0, 20, null);

        verify(cb, atLeastOnce()).isNull(any());
        assertThat(page.items()).isEmpty();
    }

    @Test
    void search_UTCID07_theActorTextMatchesPartOfTheNameOrEmailWithWildcardsTakenLiterally() {
        signedInAsSa();
        countQuery(0L);

        search(FROM, TO, "  Duc_% ", false, null, null, 0, 20, null);

        verify(cb, times(2)).like(any(), eq("%duc\\_\\%%"), eq('\\'));
        verify(cb, never()).isNull(any());
    }

    @Test
    void search_UTCID08_filteringOnPaymentConfirmedAndTargetPaymentMatchesTheStoredPaymentPaidSuffix() {
        signedInAsSa();
        countQuery(0L);

        search(FROM, TO, null, false, "PAYMENT_CONFIRMED", " payment ", 0, 20, null);

        verify(cb).like(any(), eq("%\\_PAYMENT\\_PAID"), eq('\\'));
    }

    @Test
    void search_UTCID09_anExactlyTwelveMonthRangeOfUtcPlus7DaysIsAcceptedAndAnEmptyCountSkipsTheRowQuery() {
        signedInAsSa();
        TypedQuery<Long> count = countQuery(0L);

        AuditPage page = search(FROM, FROM.plusMonths(12), null, false, null, null, 0, 500, null);

        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isZero();
        assertThat(page.size()).isEqualTo(100);
        verify(cb).greaterThanOrEqualTo(any(Expression.class), eq(Instant.parse("2026-11-19T17:00:00Z")));
        verify(cb).lessThan(any(Expression.class), eq(Instant.parse("2027-11-20T17:00:00Z")));
        verify(em, times(1)).createQuery(any(CriteriaQuery.class));
        verify(count).getSingleResult();
    }

    @Test
    void search_UTCID10_anActionOutsideTheSelectedTargetTypeReturnsAnEmptyPageWithoutQuerying() {
        signedInAsSa();

        AuditPage page = search(FROM, TO, null, false, "ACCOUNT_SUSPENDED", "payment", -3, 0, null);

        assertThat(page).isEqualTo(new AuditPage(List.of(), 0, 0, 1));
        verifyNoInteractions(em);
    }

    @Test
    void search_UTCID11_aMissingStartDateGetsMsgCom06() {
        signedInAsSa();

        assertRejected(() -> search(null, TO, null, false, null, null, 0, 20, null), MessageCodes.COM_06, "from");
    }

    @Test
    void search_UTCID12_aStartDateAfterTheEndDateGetsMsgCom11() {
        signedInAsSa();

        assertRejected(() -> search(TO, FROM, null, false, null, null, 0, 20, null), MessageCodes.COM_11, "dateRange");
    }

    @Test
    void search_UTCID13_aRangeOfTwelveMonthsAndOneDayGetsMsgCom10() {
        signedInAsSa();

        assertRejected(() -> search(FROM, FROM.plusMonths(12).plusDays(1), null, false, null, null, 0, 20, null), MessageCodes.COM_10, "dateRange");
    }

    @Test
    void search_UTCID14_aFarmDataActionIsNotPartOfTheCentralAuditFilterAndGetsMsgCom10() {
        signedInAsSa();

        assertRejected(() -> search(FROM, TO, null, false, "HEALTH_RECORD_CREATE", null, 0, 20, null), MessageCodes.COM_10, "action");
    }

    @Test
    void search_UTCID15_onlyAnActiveSystemAdministratorCanSearchTheAudit() {
        when(platformAccess.requireRole(PlatformRole.SA)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));

        assertThatThrownBy(() -> search(FROM, TO, null, false, null, null, 0, 20, null)).satisfies(error -> {
            assertThat(domainError(error).getCode()).isEqualTo(MessageCodes.COM_01);
            assertThat(domainError(error).getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        });
        verifyNoInteractions(em);
    }

    @Test
    void search_UTCID16_aMissingEndDateGetsMsgCom06() {
        signedInAsSa();

        assertRejected(() -> search(FROM, null, null, false, null, null, 0, 20, null), MessageCodes.COM_06, "to");
    }

    @Test
    void search_UTCID17_anActorTextOfTwoHundredFiftyFiveCharactersGetsMsgCom10() {
        signedInAsSa();

        assertRejected(() -> search(FROM, TO, "a".repeat(255), false, null, null, 0, 20, null), MessageCodes.COM_10, "actor");
    }

    @Test
    void search_UTCID18_theSystemFilterWithAnActorTextGetsMsgCom10() {
        signedInAsSa();

        assertRejected(() -> search(FROM, TO, "duc", true, null, null, 0, 20, null), MessageCodes.COM_10, "actor");
    }

    @Test
    void search_UTCID19_anUnknownTargetTypeGetsMsgCom10() {
        signedInAsSa();

        assertRejected(() -> search(FROM, TO, null, false, null, "COW", 0, 20, null), MessageCodes.COM_10, "targetType");
    }

    @Test
    void search_UTCID20_aDirectionOtherThanAscOrDescGetsMsgCom10() {
        signedInAsSa();

        assertRejected(() -> search(FROM, TO, null, false, null, null, 0, 20, "sideways"), MessageCodes.COM_10, "dir");
    }

    @Test
    void search_UTCID21_anActorTextOfTwoHundredFiftyFourCharactersIsAccepted() {
        signedInAsSa();
        countQuery(0L);
        String longest = "a".repeat(254);

        AuditPage page = search(FROM, TO, longest, false, null, null, 0, 20, null);

        assertThat(page.items()).isEmpty();
        verify(cb, times(2)).like(any(), eq("%" + longest + "%"), eq('\\'));
    }
}
