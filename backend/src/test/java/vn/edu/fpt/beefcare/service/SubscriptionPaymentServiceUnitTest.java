package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Root;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.BankTransferEvidence;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.Payment;
import vn.edu.fpt.beefcare.domain.PlanVersion;
import vn.edu.fpt.beefcare.domain.Subscription;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.repository.BankTransferEvidenceRepository;
import vn.edu.fpt.beefcare.repository.FarmRepository;
import vn.edu.fpt.beefcare.repository.PaymentRepository;
import vn.edu.fpt.beefcare.repository.PlanVersionRepository;
import vn.edu.fpt.beefcare.repository.SubscriptionRepository;
import vn.edu.fpt.beefcare.service.SubscriptionPaymentService.PaymentDTO;
import vn.edu.fpt.beefcare.service.SubscriptionPaymentService.PaymentHistoryPage;
import vn.edu.fpt.beefcare.service.SubscriptionPaymentService.PaymentRequest;
import vn.edu.fpt.beefcare.service.SubscriptionPaymentService.PurchasedPeriod;
import vn.edu.fpt.beefcare.service.SubscriptionPaymentService.RequestEligibility;
import vn.edu.fpt.beefcare.service.SubscriptionPaymentService.SubscriptionOverview;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE19-01 {@link SubscriptionPaymentService#overview} and
 * {@link SubscriptionPaymentService#history}, and UC-FE19-02 {@link SubscriptionPaymentService#requestPayment}. The farm
 * clock is fixed; the receiving account is a test configuration. Every method is one UTCID column of the DucNV Report 5.1
 * workbook.
 */
@ExtendWith(MockitoExtension.class)
class SubscriptionPaymentServiceUnitTest {

    /** 2026-10-01 10:00 in UTC+7. */
    private static final Instant NOW = Instant.parse("2026-10-01T03:00:00Z");
    private static final long FARM_ID = 301L;

    @Mock FarmAccessService farmAccess;
    @Mock FarmRepository farms;
    @Mock SubscriptionRepository subscriptions;
    @Mock PaymentRepository payments;
    @Mock PlanVersionRepository plans;
    @Mock AuditService audit;
    @Mock BankTransferEvidenceRepository evidences;
    @Mock FarmServiceFacts serviceFacts;

    private Farm farm;
    private AppUser owner;
    private PlanVersion v1;
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        farm = new Farm();
        farm.setId(FARM_ID);
        farm.setName("Trai Ba Vi");
        farm.setServiceStatus("ACTIVE");
        owner = new AppUser();
        owner.setId(11L);
        v1 = price(1L, 1_200_000, 2_200_000, 3_000_000);
    }

    private SubscriptionPaymentService service(String bankCode, String account) {
        return service(bankCode, account, "CONG TY BEEFCARE", "LOCAL-MOCK", "mock");
    }

    private SubscriptionPaymentService service(String bankCode, String account, String accountName, String namespace, String environment) {
        return new SubscriptionPaymentService(farmAccess, farms, subscriptions, payments, plans, audit, evidences,
            new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)), serviceFacts, bankCode, account, accountName, namespace, environment);
    }

    private SubscriptionPaymentService service() {
        return service("MB", "0123 456 789");
    }

    private static PlanVersion price(long id, long oneYear, long twoYears, long threeYears) {
        PlanVersion price = new PlanVersion();
        price.setId(id);
        price.setPrice1y(BigDecimal.valueOf(oneYear));
        price.setPrice2y(BigDecimal.valueOf(twoYears));
        price.setPrice3y(BigDecimal.valueOf(threeYears));
        price.setEffectiveAt(Instant.parse("2026-01-01T00:00:00Z"));
        return price;
    }

    private Payment payment(String state, Instant start, Instant end, Instant expiresAt) {
        Payment payment = new Payment();
        payment.setId(nextId++);
        payment.setQuoteRef("BCPAY" + payment.getId());
        payment.setDurationYears(1);
        payment.setAmountVnd(BigDecimal.valueOf(1_200_000));
        payment.setState(state);
        payment.setRequestedAt(NOW.minus(Duration.ofDays(400)));
        payment.setExpiresAt(expiresAt);
        payment.setPurchasedStart(start);
        payment.setPurchasedEnd(end);
        payment.setPriceVersion(v1);
        payment.setReceivingEnvironment("MOCK");
        payment.setReceivingAccountNamespace("LOCAL-MOCK");
        payment.setReceivingAccount("0123456789");
        payment.setReceivingBankCode("MB");
        return payment;
    }

    private Payment paid(Instant start, Instant end) {
        return payment("PAID", start, end, start);
    }

    private void owns(FarmAction action) {
        when(farmAccess.require(FARM_ID, action)).thenReturn(new FarmContext(farm, owner, FarmRole.OWNER));
    }

    private void notOwner(FarmAction action) {
        when(farmAccess.require(FARM_ID, action)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));
    }

    private void requests(Payment... rows) {
        when(payments.findAllBySubscription_Farm_IdOrderByRequestedAtDescIdDesc(FARM_ID)).thenReturn(List.of(rows));
    }

    private void currentPrice(PlanVersion price) {
        when(plans.findFirstByWithdrawnAtIsNullAndEffectiveAtLessThanEqualOrderByEffectiveAtDescIdDesc(NOW)).thenReturn(Optional.ofNullable(price));
    }

    private static DomainException domainError(Throwable error) {
        assertThat(error).isInstanceOf(DomainException.class);
        return (DomainException) error;
    }

    private static void assertError(Throwable error, String code, HttpStatus status) {
        assertThat(domainError(error).getCode()).isEqualTo(code);
        assertThat(domainError(error).getStatus()).isEqualTo(status);
    }

    // ================================================================== overview() — UC-FE19-01

    private SubscriptionOverview overviewWith(Payment... rows) {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        requests(rows);
        currentPrice(v1);
        return service().overview(FARM_ID);
    }

    @Test
    void overview_UTCID01_aNewFarmWithoutPaymentsHasNoPeriodEndOrRenewalDateAndNothingIsWritten() {
        SubscriptionOverview overview = overviewWith();

        assertThat(overview.serviceStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(overview.entitlementStatus()).isEqualTo("NONE");
        assertThat(overview.latestEnd()).isNull();
        assertThat(overview.renewalOpensAt()).isNull();
        assertThat(overview.currentPeriod()).isNull();
        assertThat(overview.daysRemaining()).isNull();
        assertThat(overview.periods()).isEmpty();
        assertThat(overview.farmName()).isEqualTo("Trai Ba Vi");
        assertThat(overview.currentPrices().price1y()).isEqualByComparingTo("1200000");
        assertThat(overview.eligibility()).isEqualTo(new RequestEligibility(true, null, null));
        verify(payments, never()).saveAndFlush(any());
        verifyNoInteractions(subscriptions, audit, serviceFacts);
    }

    @Test
    void overview_UTCID02_paidPeriodsAreClassifiedPastCurrentAndFutureWithTheLatestEndAndRenewalDate() {
        Payment past = paid(Instant.parse("2024-09-30T17:00:00Z"), Instant.parse("2025-09-30T17:00:00Z"));
        Payment current = paid(Instant.parse("2025-09-30T17:00:00Z"), Instant.parse("2026-12-30T17:00:00Z"));
        Payment future = paid(Instant.parse("2026-12-30T17:00:00Z"), Instant.parse("2027-12-30T17:00:00Z"));
        Payment expiredRequest = payment("EXPIRED", null, null, NOW.minus(Duration.ofDays(2)));

        SubscriptionOverview overview = overviewWith(expiredRequest, future, current, past);

        assertThat(overview.periods()).extracting(PurchasedPeriod::status).containsExactly("FUTURE", "CURRENT", "PAST");
        assertThat(overview.currentPeriod().paymentCode()).isEqualTo(current.getQuoteRef());
        assertThat(overview.futurePeriods()).extracting(PurchasedPeriod::paymentCode).containsExactly(future.getQuoteRef());
        assertThat(overview.latestEnd()).isEqualTo(Instant.parse("2027-12-30T17:00:00Z"));
        assertThat(overview.renewalOpensAt()).isEqualTo(Instant.parse("2027-10-01T17:00:00Z"));
        assertThat(overview.serviceStatus()).isEqualTo("ACTIVE");
        assertThat(overview.entitlementStatus()).isEqualTo("CURRENT");
        assertThat(overview.pendingPayment()).isNull();
        assertThat(overview.eligibility()).isEqualTo(new RequestEligibility(false, "OUTSIDE_WINDOW", Instant.parse("2027-10-01T17:00:00Z")));
    }

    @Test
    void overview_UTCID03_aCurrentPeriodEndingInTwentyFourHoursHasOneDayRemaining() {
        SubscriptionOverview overview = overviewWith(paid(NOW.minus(Duration.ofDays(30)), NOW.plus(Duration.ofHours(24))));

        assertThat(overview.daysRemaining()).isEqualTo(1);
    }

    @Test
    void overview_UTCID04_aCurrentPeriodEndingInTwentyThreeHoursHasZeroDaysRemainingButIsStillCurrent() {
        SubscriptionOverview overview = overviewWith(paid(NOW.minus(Duration.ofDays(30)), NOW.plus(Duration.ofHours(23))));

        assertThat(overview.daysRemaining()).isZero();
        assertThat(overview.entitlementStatus()).isEqualTo("CURRENT");
    }

    @Test
    void overview_UTCID05_renewalIsBlockedOneSecondBeforeTheOpeningInstant() {
        SubscriptionOverview overview = overviewWith(paid(NOW.minus(Duration.ofDays(30)), NOW.plus(Duration.ofDays(90)).plusSeconds(1)));

        assertThat(overview.eligibility()).isEqualTo(new RequestEligibility(false, "OUTSIDE_WINDOW", NOW.plusSeconds(1)));
    }

    @Test
    void overview_UTCID06_renewalIsAllowedExactlyAtTheOpeningInstant() {
        SubscriptionOverview overview = overviewWith(paid(NOW.minus(Duration.ofDays(30)), NOW.plus(Duration.ofDays(90))));

        assertThat(overview.renewalOpensAt()).isEqualTo(NOW);
        assertThat(overview.eligibility()).isEqualTo(new RequestEligibility(true, null, null));
    }

    @Test
    void overview_UTCID07_aPendingRequestDueExactlyNowIsNotShownAsTheRequestInProgress() {
        Payment due = payment("PENDING", null, null, NOW);

        SubscriptionOverview overview = overviewWith(due);

        assertThat(overview.pendingPayment()).isNull();
        assertThat(due.getState()).isEqualTo("PENDING");
    }

    @Test
    void overview_UTCID08_aPendingRequestValidForOneMoreSecondIsShownAsTheRequestInProgress() {
        Payment open = payment("PENDING", null, null, NOW.plusSeconds(1));

        SubscriptionOverview overview = overviewWith(open);

        assertThat(overview.pendingPayment().quoteRef()).isEqualTo(open.getQuoteRef());
        assertThat(overview.pendingPayment().state()).isEqualTo("PENDING");
        assertThat(overview.pendingPayment().qrImageUrl()).contains("acc=0123456789").contains("bank=MB");
    }

    @Test
    void overview_UTCID09_withoutAnEffectivePriceTheOverviewHasNoPricesAndCannotRequestAPayment() {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        requests();
        currentPrice(null);

        SubscriptionOverview overview = service().overview(FARM_ID);

        assertThat(overview.currentPrices()).isNull();
        assertThat(overview.eligibility()).isEqualTo(new RequestEligibility(false, "PRICE_UNAVAILABLE", null));
    }

    @Test
    void overview_UTCID10_aSuspendedFarmShowsItsSuspensionDateAndKeepsCountingItsCurrentPeriod() {
        farm.setServiceStatus("SUSPENDED");
        Instant since = Instant.parse("2026-09-20T02:00:00Z");
        when(serviceFacts.lastSuspension(List.of(FARM_ID))).thenReturn(Map.of(FARM_ID, new FarmServiceFacts.Suspension(since, "PM", "Vi pham")));

        SubscriptionOverview overview = overviewWith(paid(NOW.minus(Duration.ofDays(30)), NOW.plus(Duration.ofDays(200))));

        assertThat(overview.serviceStatus()).isEqualTo("SUSPENDED");
        assertThat(overview.suspended()).isTrue();
        assertThat(overview.suspendedSince()).isEqualTo(since);
        assertThat(overview.daysRemaining()).isEqualTo(200);
        assertThat(overview.eligibility()).isEqualTo(new RequestEligibility(false, "SUSPENDED", null));
    }

    @Test
    void overview_UTCID11_aFarmWhosePeriodsHaveAllEndedIsExpiredAndCanRenew() {
        SubscriptionOverview overview = overviewWith(paid(NOW.minus(Duration.ofDays(400)), NOW.minus(Duration.ofDays(35))));

        assertThat(overview.serviceStatus()).isEqualTo("EXPIRED");
        assertThat(overview.entitlementStatus()).isEqualTo("NONE");
        assertThat(overview.currentPeriod()).isNull();
        assertThat(overview.daysRemaining()).isNull();
        assertThat(overview.eligibility().ok()).isTrue();
    }

    @Test
    void overview_UTCID12_aFarmWithOnlyAFuturePeriodHasFutureOnlyCoverage() {
        Payment future = paid(NOW.plus(Duration.ofDays(10)), NOW.plus(Duration.ofDays(375)));

        SubscriptionOverview overview = overviewWith(future);

        assertThat(overview.entitlementStatus()).isEqualTo("FUTURE_ONLY");
        assertThat(overview.serviceStatus()).isEqualTo("EXPIRED");
        assertThat(overview.futurePeriods()).extracting(PurchasedPeriod::paymentCode).containsExactly(future.getQuoteRef());
        assertThat(overview.eligibility().reason()).isEqualTo("OUTSIDE_WINDOW");
    }

    @Test
    void overview_UTCID13_someoneWhoIsNotTheOwnerOfTheFarmCannotReadItsSubscription() {
        notOwner(FarmAction.VIEW_FARM_INFORMATION);

        assertThatThrownBy(() -> service().overview(FARM_ID)).satisfies(error -> assertError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        verifyNoInteractions(payments, plans, serviceFacts);
    }

    @Test
    void overview_UTCID14_aSuspendedFarmWithoutAStoredSuspensionHasNoSuspensionDate() {
        farm.setServiceStatus("SUSPENDED");
        when(serviceFacts.lastSuspension(List.of(FARM_ID))).thenReturn(Map.of());

        SubscriptionOverview overview = overviewWith();

        assertThat(overview.serviceStatus()).isEqualTo("SUSPENDED");
        assertThat(overview.suspended()).isTrue();
        assertThat(overview.suspendedSince()).isNull();
        assertThat(overview.eligibility()).isEqualTo(new RequestEligibility(false, "SUSPENDED", null));
    }

    // ================================================================== history() — UC-FE19-01

    @SuppressWarnings("unchecked")
    private void historyPage(List<Payment> rows) {
        when(payments.findAll(any(Specification.class), any(Pageable.class))).thenAnswer(call -> new PageImpl<>(rows, call.getArgument(1), rows.size()));
    }

    private Pageable requestedPage() {
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(payments).findAll(any(Specification.class), pageable.capture());
        return pageable.getValue();
    }

    /** Runs the captured filter on deep-stub criteria objects and returns the builder to verify the predicates. */
    @SuppressWarnings("unchecked")
    private CriteriaBuilder appliedFilter() {
        ArgumentCaptor<Specification<Payment>> spec = ArgumentCaptor.forClass(Specification.class);
        verify(payments).findAll(spec.capture(), any(Pageable.class));
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
        spec.getValue().toPredicate(mock(Root.class, RETURNS_DEEP_STUBS), mock(CriteriaQuery.class, RETURNS_DEEP_STUBS), cb);
        return cb;
    }

    private void assertHistoryRejected(Runnable call, String code, String field) {
        assertThatThrownBy(call::run).satisfies(error -> {
            assertError(error, code, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", field);
        });
        verifyNoInteractions(payments, evidences);
    }

    private BankTransferEvidence evidence(String quoteRef, String account, Instant at) {
        BankTransferEvidence evidence = new BankTransferEvidence();
        evidence.setId(nextId++);
        evidence.setQuoteRef(quoteRef);
        evidence.setAuthOutcome("VERIFIED");
        evidence.setTransferDirection("IN");
        evidence.setEnvironment("MOCK");
        evidence.setAccountNamespace("LOCAL-MOCK");
        evidence.setReceivingAccount(account);
        evidence.setFirstReceivedAt(at);
        evidence.setBankPaidAt(at);
        return evidence;
    }

    @Test
    void history_UTCID01_pagesHaveTwentyRowsSortedByTheChosenTimeThenId() {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        historyPage(List.of());

        PaymentHistoryPage page = service().history(FARM_ID, null, null, null, null, "expiresAt", "asc", 1);

        Pageable pageable = requestedPage();
        assertThat(pageable.getPageNumber()).isEqualTo(1);
        assertThat(pageable.getPageSize()).isEqualTo(20);
        assertThat(pageable.getSort()).containsExactly(Sort.Order.asc("expiresAt"), Sort.Order.asc("id"));
        assertThat(page.content()).isEmpty();
        verifyNoInteractions(evidences);
        CriteriaBuilder cb = appliedFilter();
        verify(cb).equal(any(), eq(FARM_ID));
        verify(cb, never()).like(any(), anyString(), eq('!'));
    }

    @Test
    void history_UTCID02_aPendingRequestDueExactlyNowIsListedAsExpiredWithoutChangingItsStoredState() {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        Payment due = payment("PENDING", null, null, NOW);
        historyPage(List.of(due));

        PaymentDTO row = service().history(FARM_ID, null, null, null, null, "requestedAt", "desc", 0).content().get(0);

        assertThat(row.state()).isEqualTo("EXPIRED");
        assertThat(due.getState()).isEqualTo("PENDING");
        verify(payments, never()).saveAndFlush(any());
    }

    @Test
    void history_UTCID03_eachRowGetsTheBankTimesOfItsOwnEvidenceFromTwoQueriesForTheWholePage() {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        Payment allocatedRow = payment("PAID", null, null, NOW);
        Payment unallocatedRow = payment("PENDING", null, null, NOW.plus(Duration.ofHours(5)));
        Payment wrongAccountRow = payment("PENDING", null, null, NOW.plus(Duration.ofHours(5)));
        historyPage(List.of(allocatedRow, unallocatedRow, wrongAccountRow));
        BankTransferEvidence allocated = evidence(allocatedRow.getQuoteRef(), "0123456789", Instant.parse("2026-09-30T01:00:00Z"));
        allocated.setPayment(allocatedRow);
        BankTransferEvidence lowerCase = evidence(unallocatedRow.getQuoteRef().toLowerCase(), "0123 456 789", Instant.parse("2026-09-30T02:00:00Z"));
        BankTransferEvidence otherAccount = evidence(wrongAccountRow.getQuoteRef(), "999999", Instant.parse("2026-09-30T03:00:00Z"));
        when(evidences.findAllByPayment_IdInOrderByIdAsc(anyList())).thenReturn(List.of(allocated));
        when(evidences.findAllByUpperQuoteRefIn(anyList())).thenReturn(List.of(allocated, lowerCase, otherAccount));

        List<PaymentDTO> rows = service().history(FARM_ID, null, null, null, null, "requestedAt", "desc", 0).content();

        assertThat(rows.get(0).bankPaidAt()).isEqualTo(Instant.parse("2026-09-30T01:00:00Z"));
        assertThat(rows.get(1).receivedAt()).isEqualTo(Instant.parse("2026-09-30T02:00:00Z"));
        assertThat(rows.get(2).receivedAt()).isNull();
        verify(evidences).findAllByPayment_IdInOrderByIdAsc(List.of(allocatedRow.getId(), unallocatedRow.getId(), wrongAccountRow.getId()));
        verify(evidences).findAllByUpperQuoteRefIn(List.of(allocatedRow.getQuoteRef(), unallocatedRow.getQuoteRef(), wrongAccountRow.getQuoteRef()));
    }

    @Test
    void history_UTCID04_aOneHundredCharacterSearchAOneDayRangeAndTheLastAllowedPageAreAccepted() {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        historyPage(List.of());

        PaymentHistoryPage page = service().history(FARM_ID, "x".repeat(100), "PAID", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 1),
            "requestedAt", "desc", SubscriptionPaymentService.MAX_HISTORY_PAGE);

        assertThat(page.number()).isEqualTo(SubscriptionPaymentService.MAX_HISTORY_PAGE);
        assertThat(page.size()).isEqualTo(20);
    }

    @Test
    void history_UTCID05_theSearchDatesAndEffectiveStatusBecomeFiltersInTheUtcPlus7Day() {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        historyPage(List.of());

        service().history(FARM_ID, "  BC_1%! ", "EXPIRED", LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30), "requestedAt", "desc", 0);

        CriteriaBuilder cb = appliedFilter();
        verify(cb).like(any(), eq("%bc!_1!%!!%"), eq('!'));
        verify(cb).greaterThanOrEqualTo(any(Expression.class), eq(Instant.parse("2026-08-31T17:00:00Z")));
        verify(cb).lessThan(any(Expression.class), eq(Instant.parse("2026-09-30T17:00:00Z")));
        verify(cb).lessThanOrEqualTo(any(Expression.class), eq(NOW));
        verify(cb).equal(any(), eq("PENDING"));
        verify(cb).equal(any(), eq("EXPIRED"));
    }

    @Test
    void history_UTCID06_onlyTheStartDateIsAppliedWhenTheEndDateIsEmpty() {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        historyPage(List.of());

        service().history(FARM_ID, null, null, LocalDate.of(2026, 9, 1), null, "requestedAt", "desc", 0);

        CriteriaBuilder cb = appliedFilter();
        verify(cb).greaterThanOrEqualTo(any(Expression.class), eq(Instant.parse("2026-08-31T17:00:00Z")));
        verify(cb, never()).lessThan(any(Expression.class), any(Instant.class));
        verify(cb, never()).equal(any(), eq("PENDING"));
    }

    @Test
    void history_UTCID07_aSearchOfOneHundredAndOneCharactersGetsMsgCom10() {
        owns(FarmAction.VIEW_FARM_INFORMATION);

        assertHistoryRejected(() -> service().history(FARM_ID, "x".repeat(101), null, null, null, "requestedAt", "desc", 0), MessageCodes.COM_10, "q");
    }

    @Test
    void history_UTCID08_anUnknownStatusGetsMsgCom10() {
        owns(FarmAction.VIEW_FARM_INFORMATION);

        assertHistoryRejected(() -> service().history(FARM_ID, null, "OPEN", null, null, "requestedAt", "desc", 0), MessageCodes.COM_10, "status");
    }

    @Test
    void history_UTCID09_aStartDateAfterTheEndDateGetsMsgCom11() {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        LocalDate day = LocalDate.of(2026, 9, 1);

        assertHistoryRejected(() -> service().history(FARM_ID, null, null, day.plusDays(1), day, "requestedAt", "desc", 0), MessageCodes.COM_11, "from");
    }

    @Test
    void history_UTCID10_aSortOtherThanRequestedAtOrExpiresAtGetsMsgCom10() {
        owns(FarmAction.VIEW_FARM_INFORMATION);

        assertHistoryRejected(() -> service().history(FARM_ID, null, null, null, null, "amountVnd", "desc", 0), MessageCodes.COM_10, "sort");
    }

    @Test
    void history_UTCID11_anUpperCaseDirectionGetsMsgCom10() {
        owns(FarmAction.VIEW_FARM_INFORMATION);

        assertHistoryRejected(() -> service().history(FARM_ID, null, null, null, null, "requestedAt", "DESC", 0), MessageCodes.COM_10, "dir");
    }

    @Test
    void history_UTCID12_aPageAfterTheLastAllowedPageGetsMsgCom10() {
        owns(FarmAction.VIEW_FARM_INFORMATION);

        assertHistoryRejected(() -> service().history(FARM_ID, null, null, null, null, "requestedAt", "desc", SubscriptionPaymentService.MAX_HISTORY_PAGE + 1),
            MessageCodes.COM_10, "page");
    }

    @Test
    void history_UTCID13_aNegativePageGetsMsgCom10() {
        owns(FarmAction.VIEW_FARM_INFORMATION);

        assertHistoryRejected(() -> service().history(FARM_ID, null, null, null, null, "requestedAt", "desc", -1), MessageCodes.COM_10, "page");
    }

    @Test
    void history_UTCID14_someoneWhoIsNotTheOwnerCannotReadThePaymentHistory() {
        notOwner(FarmAction.VIEW_FARM_INFORMATION);

        assertThatThrownBy(() -> service().history(FARM_ID, null, null, null, null, "requestedAt", "desc", 0))
            .satisfies(error -> assertError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        verifyNoInteractions(payments, evidences);
    }

    @Test
    void history_UTCID15_aSearchOfOnlySpacesIsNoSearch() {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        historyPage(List.of());

        service().history(FARM_ID, "   ", null, null, null, "requestedAt", "desc", 0);

        CriteriaBuilder cb = appliedFilter();
        verify(cb, never()).like(any(), anyString(), eq('!'));
    }

    @Test
    void history_UTCID16_onlyTheEndDateIsAppliedWhenTheStartDateIsEmpty() {
        owns(FarmAction.VIEW_FARM_INFORMATION);
        historyPage(List.of());

        service().history(FARM_ID, null, null, null, LocalDate.of(2026, 9, 30), "requestedAt", "desc", 0);

        CriteriaBuilder cb = appliedFilter();
        verify(cb).lessThan(any(Expression.class), eq(Instant.parse("2026-09-30T17:00:00Z")));
        verify(cb, never()).greaterThanOrEqualTo(any(Expression.class), any(Instant.class));
    }

    // ================================================================== requestPayment() — UC-FE19-02

    private void requestable(Payment... existing) {
        owns(FarmAction.MANAGE_FARM_INFORMATION);
        when(farms.lockById(FARM_ID)).thenReturn(Optional.of(farm));
        requests(existing);
        lenient().when(plans.findFirstByWithdrawnAtIsNullAndEffectiveAtLessThanEqualOrderByEffectiveAtDescIdDesc(NOW)).thenReturn(Optional.of(v1));
        lenient().when(subscriptions.lockByFarmId(FARM_ID)).thenReturn(Optional.empty());
        lenient().when(subscriptions.saveAndFlush(any(Subscription.class))).thenAnswer(call -> call.getArgument(0));
        lenient().when(payments.saveAndFlush(any(Payment.class))).thenAnswer(call -> {
            Payment saved = call.getArgument(0);
            saved.setId(900L);
            return saved;
        });
    }

    private void assertNoRequestCreated() {
        verify(payments, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void requestPayment_UTCID01_aOneYearRequestIsPendingFor24HoursWithAUniqueCodeTheCurrentAmountAndANewSubscription() {
        requestable();

        PaymentDTO dto = service().requestPayment(FARM_ID, new PaymentRequest(1, 1L));

        assertThat(dto.id()).isEqualTo(900L);
        assertThat(dto.state()).isEqualTo("PENDING");
        assertThat(dto.requestedAt()).isEqualTo(NOW);
        assertThat(dto.expiresAt()).isEqualTo(NOW.plus(Duration.ofHours(24)));
        assertThat(dto.quoteRef()).matches("BC[0-9A-F]{12}");
        assertThat(dto.durationYears()).isEqualTo(1);
        assertThat(dto.amountVnd()).isEqualByComparingTo("1200000");
        assertThat(dto.priceVersionId()).isEqualTo(1L);
        assertThat(dto.bankCode()).isEqualTo("MB");
        assertThat(dto.accountNumber()).isEqualTo("0123 456 789");
        assertThat(dto.accountName()).isEqualTo("CONG TY BEEFCARE");
        assertThat(dto.qrImageUrl()).contains("acc=0123").contains("amount=1200000").contains("des=" + dto.quoteRef());
        assertThat(dto.reopened()).isFalse();
        ArgumentCaptor<Subscription> created = ArgumentCaptor.forClass(Subscription.class);
        verify(subscriptions).saveAndFlush(created.capture());
        assertThat(created.getValue().getEntitlementStatus()).isEqualTo("PENDING");
        assertThat(created.getValue().getFarm()).isSameAs(farm);
        verify(audit).logAt(farm, owner, "PAYMENT_REQUEST", "Payment", 900L, Map.of(
            "quoteRef", dto.quoteRef(), "termYears", 1, "amountVnd", BigDecimal.valueOf(1_200_000), "priceVersionId", 1L), NOW);
    }

    @Test
    void requestPayment_UTCID02_aTwoYearRequestUsesTheTwoYearPrice() {
        requestable();

        assertThat(service().requestPayment(FARM_ID, new PaymentRequest(2, 1L)).amountVnd()).isEqualByComparingTo("2200000");
    }

    @Test
    void requestPayment_UTCID03_aThreeYearRequestUsesTheThreeYearPrice() {
        requestable();

        assertThat(service().requestPayment(FARM_ID, new PaymentRequest(3, 1L)).amountVnd()).isEqualByComparingTo("3000000");
    }

    @Test
    void requestPayment_UTCID04_anUnexpiredPendingRequestIsReopenedInsteadOfCreatingANewOneEvenWhenSuspended() {
        farm.setServiceStatus("SUSPENDED");
        Payment open = payment("PENDING", null, null, NOW.plus(Duration.ofHours(3)));
        requestable(open);

        PaymentDTO dto = service().requestPayment(FARM_ID, new PaymentRequest(2, 99L));

        assertThat(dto.id()).isEqualTo(open.getId());
        assertThat(dto.reopened()).isTrue();
        assertNoRequestCreated();
        verifyNoInteractions(subscriptions);
    }

    @Test
    void requestPayment_UTCID05_anOverduePendingRequestIsExpiredAndTheExistingSubscriptionIsReused() {
        Payment overdue = payment("PENDING", null, null, NOW.minusSeconds(1));
        requestable(overdue);
        Subscription existing = new Subscription();
        existing.setId(55L);
        when(subscriptions.lockByFarmId(FARM_ID)).thenReturn(Optional.of(existing));

        service().requestPayment(FARM_ID, new PaymentRequest(1, 1L));

        assertThat(overdue.getState()).isEqualTo("EXPIRED");
        verify(subscriptions, never()).saveAndFlush(any());
        ArgumentCaptor<Payment> saved = ArgumentCaptor.forClass(Payment.class);
        verify(payments).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getSubscription()).isSameAs(existing);
        assertThat(saved.getValue().getReceivingEnvironment()).isEqualTo("MOCK");
        assertThat(saved.getValue().getReceivingAccountNamespace()).isEqualTo("LOCAL-MOCK");
        assertThat(saved.getValue().getRequestedBy()).isSameAs(owner);
    }

    @Test
    void requestPayment_UTCID06_aRenewalExactlyNinetyDaysBeforeTheConfirmedEndIsAccepted() {
        requestable(paid(NOW.minus(Duration.ofDays(275)), NOW.plus(Duration.ofDays(90))));

        assertThat(service().requestPayment(FARM_ID, new PaymentRequest(1, 1L)).state()).isEqualTo("PENDING");
    }

    @Test
    void requestPayment_UTCID07_aRenewalOneSecondBeforeTheWindowOpensGetsMsgFe1903WithTheOpeningDate() {
        Instant end = NOW.plus(Duration.ofDays(90)).plusSeconds(1);
        requestable(paid(NOW.minus(Duration.ofDays(275)), end));

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(1, 1L))).satisfies(error -> {
            assertError(error, "MSG-FE19-03", HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("opensAt", NOW.plusSeconds(1)).containsEntry("confirmedEnd", end);
        });
        assertNoRequestCreated();
    }

    @Test
    void requestPayment_UTCID08_aPriceSeenBeforeANewPublicationGetsMsgFe1902WithTheSeenAndCurrentAmounts() {
        requestable();
        PlanVersion v2 = price(2L, 1_500_000, 2_800_000, 4_000_000);
        when(plans.findFirstByWithdrawnAtIsNullAndEffectiveAtLessThanEqualOrderByEffectiveAtDescIdDesc(NOW)).thenReturn(Optional.of(v2));
        when(plans.findById(1L)).thenReturn(Optional.of(v1));

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(1, 1L))).satisfies(error -> {
            assertError(error, "MSG-FE19-02", HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams())
                .containsEntry("seen", Map.of("version", 1L, "term", 1, "amountVnd", BigDecimal.valueOf(1_200_000)))
                .containsEntry("current", Map.of("version", 2L, "term", 1, "amountVnd", BigDecimal.valueOf(1_500_000)));
        });
        assertNoRequestCreated();
        verifyNoInteractions(subscriptions);
    }

    @Test
    void requestPayment_UTCID09_aSuspendedFarmWithoutAnOpenRequestGetsMsgFe1909() {
        farm.setServiceStatus("SUSPENDED");
        requestable();

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(1, 1L))).satisfies(error -> {
            assertError(error, "MSG-FE19-09", HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("farmName", "Trai Ba Vi");
        });
        assertNoRequestCreated();
    }

    @Test
    void requestPayment_UTCID10_withoutAnEffectivePriceTheRequestGetsMsgFe1904() {
        requestable();
        when(plans.findFirstByWithdrawnAtIsNullAndEffectiveAtLessThanEqualOrderByEffectiveAtDescIdDesc(NOW)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(1, 1L)))
            .satisfies(error -> assertError(error, "MSG-FE19-04", HttpStatus.CONFLICT));
        assertNoRequestCreated();
    }

    @Test
    void requestPayment_UTCID11_withoutAReceivingAccountNumberTheRequestGetsMsgFe1904() {
        requestable();

        assertThatThrownBy(() -> service("MB", " ").requestPayment(FARM_ID, new PaymentRequest(1, 1L)))
            .satisfies(error -> assertError(error, "MSG-FE19-04", HttpStatus.CONFLICT));
        assertNoRequestCreated();
    }

    @Test
    void requestPayment_UTCID12_aFourYearTermGetsMsgCom10BeforeTheFarmIsLocked() {
        owns(FarmAction.MANAGE_FARM_INFORMATION);

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(4, 1L))).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "durationYears");
        });
        verifyNoInteractions(farms, payments, subscriptions, audit);
    }

    @Test
    void requestPayment_UTCID13_aMissingReviewedPriceVersionGetsMsgCom06BeforeTheFarmIsLocked() {
        owns(FarmAction.MANAGE_FARM_INFORMATION);

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(1, null))).satisfies(error -> {
            assertError(error, MessageCodes.COM_06, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "reviewedPriceVersion");
        });
        verifyNoInteractions(farms, payments, subscriptions, audit);
    }

    @Test
    void requestPayment_UTCID14_anUnknownReviewedPriceVersionGetsMsgCom10() {
        requestable();
        when(plans.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(1, 42L))).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "reviewedPriceVersion");
        });
        assertNoRequestCreated();
    }

    @Test
    void requestPayment_UTCID15_aManagerCannotRequestAPayment() {
        notOwner(FarmAction.MANAGE_FARM_INFORMATION);

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(1, 1L)))
            .satisfies(error -> assertError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        verifyNoInteractions(farms, payments, subscriptions, audit);
    }

    @Test
    void requestPayment_UTCID16_aMissingTermGetsMsgCom10BeforeTheFarmIsLocked() {
        owns(FarmAction.MANAGE_FARM_INFORMATION);

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(null, 1L))).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "durationYears");
        });
        verifyNoInteractions(farms, payments, subscriptions, audit);
    }

    @Test
    void requestPayment_UTCID17_aReviewedPriceVersionOfZeroGetsMsgCom06BeforeTheFarmIsLocked() {
        owns(FarmAction.MANAGE_FARM_INFORMATION);

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(1, 0L))).satisfies(error -> {
            assertError(error, MessageCodes.COM_06, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "reviewedPriceVersion");
        });
        verifyNoInteractions(farms, payments, subscriptions, audit);
    }

    @Test
    void requestPayment_UTCID18_aFarmThatNoLongerExistsWhenLockedGetsMsgCom08() {
        owns(FarmAction.MANAGE_FARM_INFORMATION);
        when(farms.lockById(FARM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, new PaymentRequest(1, 1L)))
            .satisfies(error -> assertError(error, MessageCodes.COM_08, HttpStatus.NOT_FOUND));
        verifyNoInteractions(payments, subscriptions, audit);
    }

    @Test
    void requestPayment_UTCID19_withoutAReceivingBankCodeTheRequestGetsMsgFe1904() {
        requestable();

        assertThatThrownBy(() -> service(" ", "0123 456 789").requestPayment(FARM_ID, new PaymentRequest(1, 1L)))
            .satisfies(error -> assertError(error, "MSG-FE19-04", HttpStatus.CONFLICT));
        assertNoRequestCreated();
    }

    @Test
    void requestPayment_UTCID20_withoutAReceivingAccountNameTheRequestGetsMsgFe1904() {
        requestable();

        assertThatThrownBy(() -> service("MB", "0123 456 789", " ", "LOCAL-MOCK", "mock").requestPayment(FARM_ID, new PaymentRequest(1, 1L)))
            .satisfies(error -> assertError(error, "MSG-FE19-04", HttpStatus.CONFLICT));
        assertNoRequestCreated();
    }

    @Test
    void requestPayment_UTCID21_withoutAnAccountNamespaceTheRequestGetsMsgFe1904() {
        requestable();

        assertThatThrownBy(() -> service("MB", "0123 456 789", "CONG TY BEEFCARE", null, "mock").requestPayment(FARM_ID, new PaymentRequest(1, 1L)))
            .satisfies(error -> assertError(error, "MSG-FE19-04", HttpStatus.CONFLICT));
        assertNoRequestCreated();
    }

    @Test
    void requestPayment_UTCID22_withoutAPaymentEnvironmentTheRequestGetsMsgFe1904() {
        requestable();

        assertThatThrownBy(() -> service("MB", "0123 456 789", "CONG TY BEEFCARE", "LOCAL-MOCK", "").requestPayment(FARM_ID, new PaymentRequest(1, 1L)))
            .satisfies(error -> assertError(error, "MSG-FE19-04", HttpStatus.CONFLICT));
        assertNoRequestCreated();
    }

    @Test
    void requestPayment_UTCID23_aMissingRequestBodyGetsMsgCom10BeforeTheFarmIsLocked() {
        owns(FarmAction.MANAGE_FARM_INFORMATION);

        assertThatThrownBy(() -> service().requestPayment(FARM_ID, null)).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "durationYears");
        });
        verifyNoInteractions(farms, payments, subscriptions, audit);
    }
}
