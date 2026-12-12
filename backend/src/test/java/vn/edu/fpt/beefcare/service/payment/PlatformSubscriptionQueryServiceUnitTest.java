package vn.edu.fpt.beefcare.service.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.Payment;
import vn.edu.fpt.beefcare.domain.Subscription;
import vn.edu.fpt.beefcare.domain.enumeration.PlatformRole;
import vn.edu.fpt.beefcare.service.DomainException;
import vn.edu.fpt.beefcare.service.FarmClock;
import vn.edu.fpt.beefcare.service.FarmServiceFacts;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.PlatformAccessService;
import vn.edu.fpt.beefcare.service.PlatformContext;
import vn.edu.fpt.beefcare.service.payment.PlatformSubscriptionQueryService.Page;
import vn.edu.fpt.beefcare.service.payment.PlatformSubscriptionQueryService.SubscriptionRow;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE02-04 {@link PlatformSubscriptionQueryService#subscriptions}
 * (SCR-61). The JPQL queries are mocked: each test checks the filter text and parameters the service binds, or how it derives
 * the rows at one fixed read time. Every method is one UTCID column of the DucNV Report 5.1 workbook.
 */
@ExtendWith(MockitoExtension.class)
class PlatformSubscriptionQueryServiceUnitTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");

    @Mock EntityManager em;
    @Mock PlatformAccessService platformAccess;
    @Mock FarmServiceFacts facts;

    private PlatformSubscriptionQueryService service;
    private TypedQuery<Long> count;
    private TypedQuery<Farm> farms;
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        service = new PlatformSubscriptionQueryService(em, platformAccess, new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)), facts);
    }

    private void signedInAsPm() {
        when(platformAccess.requireRole(PlatformRole.PM)).thenReturn(new PlatformContext(null, null, PlatformRole.PM));
    }

    @SuppressWarnings("unchecked")
    private void found(long total, List<Farm> page, List<Payment> paidRows) {
        count = mock(TypedQuery.class);
        farms = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(count);
        when(count.getSingleResult()).thenReturn(total);
        when(em.createQuery(anyString(), eq(Farm.class))).thenReturn(farms);
        when(farms.setFirstResult(anyInt())).thenReturn(farms);
        when(farms.setMaxResults(anyInt())).thenReturn(farms);
        when(farms.getResultList()).thenReturn(page);
        if (!page.isEmpty()) {
            TypedQuery<Payment> paid = mock(TypedQuery.class);
            when(em.createQuery(anyString(), eq(Payment.class))).thenReturn(paid);
            when(paid.setParameter(eq("ids"), any())).thenReturn(paid);
            when(paid.getResultList()).thenReturn(paidRows);
        }
    }

    private String countJpql() {
        ArgumentCaptor<String> jpql = ArgumentCaptor.forClass(String.class);
        verify(em).createQuery(jpql.capture(), eq(Long.class));
        return jpql.getValue();
    }

    private static Farm farm(long id, String name, String status) {
        Farm farm = new Farm();
        farm.setId(id);
        farm.setName(name);
        farm.setServiceStatus(status);
        return farm;
    }

    private Payment paidPeriod(Farm farm, Instant start, Instant end) {
        Subscription subscription = new Subscription();
        subscription.setFarm(farm);
        Payment payment = new Payment();
        payment.setId(nextId++);
        payment.setQuoteRef("BC" + payment.getId());
        payment.setState("PAID");
        payment.setSubscription(subscription);
        payment.setPurchasedStart(start);
        payment.setPurchasedEnd(end);
        payment.setAmountVnd(BigDecimal.valueOf(1_200_000));
        return payment;
    }

    private static void assertInvalid(Runnable call, String code, String field) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(error.getParams()).containsEntry("field", field);
        });
    }

    @Test
    void subscriptions_UTCID01_eachRowDerivesItsServiceStatusAndCurrentPeriodAtTheReadTime() {
        signedInAsPm();
        Farm active = farm(1L, "Trai A", "ACTIVE");
        Farm lapsed = farm(2L, "Trai B", "ACTIVE");
        Farm fresh = farm(3L, "Trai C", "PENDING_PAYMENT");
        Farm suspended = farm(4L, "Trai D", "SUSPENDED");
        Payment current = paidPeriod(active, NOW.minus(Duration.ofDays(10)), NOW.plus(Duration.ofDays(355)));
        Payment next = paidPeriod(active, NOW.plus(Duration.ofDays(355)), NOW.plus(Duration.ofDays(720)));
        Payment past = paidPeriod(lapsed, NOW.minus(Duration.ofDays(400)), NOW.minus(Duration.ofDays(35)));
        Payment suspendedCurrent = paidPeriod(suspended, NOW.minus(Duration.ofDays(5)), NOW.plus(Duration.ofDays(5)));
        found(4, List.of(active, lapsed, fresh, suspended), List.of(current, next, past, suspendedCurrent));
        AppUser owner = new AppUser();
        owner.setFullName("Nguyen Van Duc");
        owner.setEmail("owner@x.vn");
        when(facts.owners(List.of(1L, 2L, 3L, 4L))).thenReturn(Map.of(1L, owner));

        Page<SubscriptionRow> page = service.subscriptions(null, null, null, null, null, 0, 20);

        assertThat(page.items()).containsExactly(
            new SubscriptionRow(1L, "Trai A", "Nguyen Van Duc", "owner@x.vn", "ACTIVE", current.getPurchasedStart(), current.getPurchasedEnd(),
                next.getPurchasedEnd(), List.of("BC1", "BC2")),
            new SubscriptionRow(2L, "Trai B", null, null, "EXPIRED", null, null, past.getPurchasedEnd(), List.of("BC3")),
            new SubscriptionRow(3L, "Trai C", null, null, "PENDING_PAYMENT", null, null, null, List.of()),
            new SubscriptionRow(4L, "Trai D", null, null, "SUSPENDED", suspendedCurrent.getPurchasedStart(), suspendedCurrent.getPurchasedEnd(),
                suspendedCurrent.getPurchasedEnd(), List.of("BC4"))
        );
        assertThat(page.total()).isEqualTo(4);
        assertThat(countJpql()).isEqualTo("select count(f) from Farm f");
        verify(count, never()).setParameter(anyString(), any());
    }

    @Test
    void subscriptions_UTCID02_theSearchMatchesTheFarmNameOrAPaidCodeAndTreatsWildcardsLiterally() {
        signedInAsPm();
        found(0, List.of(), List.of());

        service.subscriptions("  50%_Off!  ", null, null, null, null, 0, 20);

        verify(count).setParameter("q", "%50!%!_off!!%");
        assertThat(countJpql()).contains("lower(f.name) like :q escape '!'").contains("lower(p.quoteRef) like :q escape '!'")
            .contains("upper(p.state)='PAID'");
    }

    @Test
    void subscriptions_UTCID03_currentCoverageAndExpiredStatusBindTheSingleReadTime() {
        signedInAsPm();
        found(0, List.of(), List.of());

        service.subscriptions(null, " current ", "expired", null, null, 0, 20);

        verify(count).setParameter("now", NOW);
        verify(count).setParameter("state", "EXPIRED");
        assertThat(countJpql()).contains(" where exists (select p.id").contains("p.purchasedStart<=:now and p.purchasedEnd>:now")
            .contains("then 'EXPIRED' else 'PENDING_PAYMENT' end)=:state");
    }

    @Test
    void subscriptions_UTCID04_futureOnlyCoverageKeepsFarmsWithOnlyAFuturePaidPeriod() {
        signedInAsPm();
        found(0, List.of(), List.of());

        service.subscriptions(null, "FUTURE_ONLY", null, null, null, 0, 20);

        verify(count).setParameter("now", NOW);
        assertThat(countJpql()).contains(" where not exists (select p.id").contains("p.purchasedEnd>:now) and exists (select p.id")
            .endsWith("p.purchasedStart>:now)");
    }

    @Test
    void subscriptions_UTCID05_noneCoverageKeepsFarmsWithoutACurrentOrFuturePaidPeriod() {
        signedInAsPm();
        found(0, List.of(), List.of());

        service.subscriptions(null, "none", null, null, null, 0, 20);

        verify(count).setParameter("now", NOW);
        assertThat(countJpql()).contains(" where not exists (select p.id").contains("p.purchasedEnd>:now) and not exists (select p.id")
            .endsWith("p.purchasedStart>:now)");
    }

    @Test
    void subscriptions_UTCID06_aOneDayEndRangeUsesTheUtcPlus7DayWithInclusiveBounds() {
        signedInAsPm();
        found(0, List.of(), List.of());

        service.subscriptions(null, null, null, LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 1), 0, 20);

        verify(count).setParameter("endFrom", Instant.parse("2026-12-31T17:00:00Z"));
        verify(count).setParameter("endTo", Instant.parse("2027-01-01T17:00:00Z"));
        assertThat(countJpql()).contains(">:endFrom").contains("<=:endTo");
    }

    @Test
    void subscriptions_UTCID07_onlyTheStartOfTheEndRangeIsBoundWhenTheEndIsEmpty() {
        signedInAsPm();
        found(0, List.of(), List.of());

        service.subscriptions(null, null, null, LocalDate.of(2027, 1, 1), null, 0, 20);

        verify(count).setParameter("endFrom", Instant.parse("2026-12-31T17:00:00Z"));
        verify(count, never()).setParameter(eq("endTo"), any());
        assertThat(countJpql()).contains(">:endFrom").doesNotContain(":endTo");
    }

    @Test
    void subscriptions_UTCID08_blankFiltersReadTheRequestedPageAscendingWithEndsNullLast() {
        signedInAsPm();
        found(45, List.of(), List.of());

        Page<SubscriptionRow> page = service.subscriptions("   ", " ", " ", null, null, "confirmedUntil", "asc", 2, 20);

        verify(farms).setFirstResult(40);
        verify(farms).setMaxResults(20);
        ArgumentCaptor<String> jpql = ArgumentCaptor.forClass(String.class);
        verify(em).createQuery(jpql.capture(), eq(Farm.class));
        assertThat(jpql.getValue()).startsWith("select f from Farm f order by").contains("is null then 1 else 0 end").endsWith(" asc, f.id asc");
        verify(count, never()).setParameter(anyString(), any());
        assertThat(page.total()).isEqualTo(45);
        assertThat(page.items()).isEmpty();
        verify(em, never()).createQuery(anyString(), eq(Payment.class));
    }

    @Test
    void subscriptions_UTCID09_aSearchOfOneHundredAndOneCharactersGetsMsgCom10() {
        signedInAsPm();

        assertInvalid(() -> service.subscriptions("x".repeat(101), null, null, null, null, 0, 20), MessageCodes.COM_10, "q");
        verifyNoInteractions(em);
    }

    @Test
    void subscriptions_UTCID10_anUnknownCoverageGetsMsgCom10() {
        signedInAsPm();

        assertInvalid(() -> service.subscriptions(null, "SOME", null, null, null, 0, 20), MessageCodes.COM_10, "coverage");
        verifyNoInteractions(em);
    }

    @Test
    void subscriptions_UTCID11_anUnknownServiceStatusGetsMsgCom10() {
        signedInAsPm();

        assertInvalid(() -> service.subscriptions(null, null, "DELETED", null, null, 0, 20), MessageCodes.COM_10, "serviceStatus");
        verifyNoInteractions(em);
    }

    @Test
    void subscriptions_UTCID12_anEndRangeStartingAfterItsEndGetsMsgCom11() {
        signedInAsPm();

        assertInvalid(() -> service.subscriptions(null, null, null, LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 1), 0, 20),
            MessageCodes.COM_11, "endTo");
        verifyNoInteractions(em);
    }

    @Test
    void subscriptions_UTCID13_aPageSizeOfOneHundredAndOneGetsMsgCom10() {
        signedInAsPm();

        assertInvalid(() -> service.subscriptions(null, null, null, null, null, 0, 101), MessageCodes.COM_10, "size");
        verifyNoInteractions(em);
    }

    @Test
    void subscriptions_UTCID14_aNegativePageGetsMsgCom10() {
        signedInAsPm();

        assertInvalid(() -> service.subscriptions(null, null, null, null, null, -1, 20), MessageCodes.COM_10, "page");
        verifyNoInteractions(em);
    }

    @Test
    void subscriptions_UTCID15_onlyAnActivePlatformManagerCanReadTheSubscriptions() {
        when(platformAccess.requireRole(PlatformRole.PM)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));

        assertThatThrownBy(() -> service.subscriptions(null, null, null, null, null, 0, 20))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_01);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
            });
        verifyNoInteractions(em, facts);
    }

    @Test
    void subscriptions_UTCID16_aSortKeyOtherThanConfirmedUntilGetsMsgCom10() {
        signedInAsPm();

        assertInvalid(() -> service.subscriptions(null, null, null, null, null, "farmName", "desc", 0, 20), MessageCodes.COM_10, "sort");
        verifyNoInteractions(em);
    }

    @Test
    void subscriptions_UTCID17_aDirectionOtherThanAscOrDescGetsMsgCom10() {
        signedInAsPm();

        assertInvalid(() -> service.subscriptions(null, null, null, null, null, "confirmedUntil", "up", 0, 20), MessageCodes.COM_10, "dir");
        verifyNoInteractions(em);
    }

    @Test
    void subscriptions_UTCID18_aPageSizeOfZeroGetsMsgCom10() {
        signedInAsPm();

        assertInvalid(() -> service.subscriptions(null, null, null, null, null, 0, 0), MessageCodes.COM_10, "size");
        verifyNoInteractions(em);
    }

    @Test
    void subscriptions_UTCID19_aPageWhoseFirstRowWouldOverflowAnIntGetsMsgCom10() {
        signedInAsPm();

        assertInvalid(() -> service.subscriptions(null, null, null, null, null, Integer.MAX_VALUE / 20 + 1, 20), MessageCodes.COM_10, "page");
        verifyNoInteractions(em);
    }
}
