package vn.edu.fpt.beefcare.service.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.transaction.PlatformTransactionManager;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.FarmMembership;
import vn.edu.fpt.beefcare.domain.Payment;
import vn.edu.fpt.beefcare.domain.Subscription;
import vn.edu.fpt.beefcare.repository.FarmMembershipRepository;
import vn.edu.fpt.beefcare.repository.FarmRepository;
import vn.edu.fpt.beefcare.repository.PaymentRepository;
import vn.edu.fpt.beefcare.repository.SubscriptionRepository;
import vn.edu.fpt.beefcare.service.AuditService;
import vn.edu.fpt.beefcare.service.FarmClock;
import vn.edu.fpt.beefcare.service.NotificationService;

/**
 * Unit tests (Mockito, no Spring context, no database) for the scheduled jobs of FE-19: JOB-03
 * {@link SubscriptionLifecycleJob#expireUnpaidRequests()} and JOB-04 {@link SubscriptionLifecycleJob#evaluateCoverage()}.
 * Repositories and the transaction manager are mocks, so each per-row transaction runs its callback directly; the clock
 * is fixed. Every method is one UTCID column of the DucNV Report 5.1 workbook.
 */
@ExtendWith(MockitoExtension.class)
class SubscriptionLifecycleJobUnitTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");
    private static final String EXPIRED_TITLE = "Thời hạn dịch vụ đã hết";
    private static final String EXPIRED_SUMMARY = "Gói dịch vụ của trang trại đã hết hạn. Hãy gia hạn để tiếp tục sử dụng đầy đủ chức năng.";

    @Mock PaymentRepository payments;
    @Mock SubscriptionRepository subscriptions;
    @Mock FarmRepository farms;
    @Mock FarmMembershipRepository memberships;
    @Mock AuditService audit;
    @Mock NotificationService notifications;
    @Mock PlatformTransactionManager transactionManager;

    private SubscriptionLifecycleJob job;

    @BeforeEach
    void setUp() {
        job = new SubscriptionLifecycleJob(payments, subscriptions, farms, memberships, audit, notifications,
            new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)), transactionManager);
    }

    private ListAppender<ILoggingEvent> logs;

    /** Captures what {@link SubscriptionLifecycleJob} logs, so an outcome that is only logged can still be checked. */
    private ListAppender<ILoggingEvent> captureLogs() {
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(SubscriptionLifecycleJob.class)).addAppender(logs);
        return logs;
    }

    @AfterEach
    void releaseLogs() {
        if (logs != null) ((Logger) LoggerFactory.getLogger(SubscriptionLifecycleJob.class)).detachAppender(logs);
    }

    private static void assertLogged(ListAppender<ILoggingEvent> captured, Level level, String message) {
        assertThat(captured.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(level);
            assertThat(event.getFormattedMessage()).isEqualTo(message);
        });
    }

    private static Farm farm(long id, String serviceStatus) {
        Farm farm = new Farm();
        farm.setId(id);
        farm.setName("Trai " + id);
        farm.setServiceStatus(serviceStatus);
        return farm;
    }

    private static Subscription subscription(long id, Farm farm, String entitlement, Instant latestEnd) {
        Subscription subscription = new Subscription();
        subscription.setId(id);
        subscription.setFarm(farm);
        subscription.setEntitlementStatus(entitlement);
        subscription.setLatestEnd(latestEnd);
        return subscription;
    }

    private AppUser activeOwnerOf(long farmId) {
        AppUser owner = new AppUser();
        owner.setId(farmId * 10);
        FarmMembership row = new FarmMembership();
        row.setUser(owner);
        when(memberships.findFirstByFarmIdAndRoleIgnoreCaseAndStatusIgnoreCase(farmId, "OWNER", "ACTIVE")).thenReturn(Optional.of(row));
        return owner;
    }

    // ================================================================== JOB-03 expireUnpaidRequests()

    /** A PENDING request of the farm, overdue by default, found by the due query and lockable with the farm. */
    private Payment dueRequest(long paymentId, Farm farm, Instant expiresAt, String lockedState) {
        Payment observed = new Payment();
        observed.setId(paymentId);
        observed.setQuoteRef("BCREQ" + paymentId);
        observed.setState("PENDING");
        observed.setExpiresAt(expiresAt);
        observed.setSubscription(subscription(farm.getId() + 1000, farm, "PENDING", null));
        observed.setState(lockedState);
        when(payments.findById(paymentId)).thenReturn(Optional.of(observed));
        when(farms.lockById(farm.getId())).thenReturn(Optional.of(farm));
        when(subscriptions.lockByFarmId(farm.getId())).thenReturn(Optional.of(observed.getSubscription()));
        when(payments.lockById(paymentId)).thenReturn(Optional.of(observed));
        return observed;
    }

    private void due(Payment... rows) {
        when(payments.findAllByStateIgnoreCaseAndExpiresAtBefore("PENDING", NOW)).thenReturn(List.of(rows));
    }

    private void assertExpiredWithAudit(Payment request) {
        assertThat(request.getState()).isEqualTo("EXPIRED");
        verify(payments).saveAndFlush(request);
        verify(audit).log(null, null, "PAYMENT_EXPIRED", "Payment", request.getId(), Map.of("quoteRef", request.getQuoteRef()));
    }

    private void assertNotExpired(Payment request, String state) {
        assertThat(request.getState()).isEqualTo(state);
        verify(payments, never()).saveAndFlush(any());
        verifyNoInteractions(audit, notifications, memberships);
    }

    @Test
    void expireUnpaidRequests_UTCID01_anOverduePendingRequestIsExpiredUnderTheFarmLockAuditedAndTheOwnerIsTold() {
        Farm farm = farm(301L, "PENDING_PAYMENT");
        Payment request = dueRequest(900L, farm, NOW.minusSeconds(1), "PENDING");
        due(request);
        AppUser owner = activeOwnerOf(301L);

        job.expireUnpaidRequests();

        assertExpiredWithAudit(request);
        verify(notifications).notify(owner, "subscription", "Payment", 900L, "Yêu cầu thanh toán đã hết hạn",
            "Mã yêu cầu BCREQ900 đã hết hạn. Bạn có thể tạo yêu cầu mới.", "PAYMENT_EXPIRED:900");
        InOrder order = inOrder(payments, farms, subscriptions);
        order.verify(payments).findById(900L);
        order.verify(farms).lockById(301L);
        order.verify(subscriptions).lockByFarmId(301L);
        order.verify(payments).lockById(900L);
        order.verify(payments).saveAndFlush(request);
    }

    @Test
    void expireUnpaidRequests_UTCID02_withoutAnOverdueRequestNothingIsLockedOrWritten() {
        due();

        job.expireUnpaidRequests();

        verify(payments, never()).lockById(anyLong());
        verifyNoInteractions(farms, subscriptions, audit, notifications);
    }

    @Test
    void expireUnpaidRequests_UTCID03_aRequestThatNoLongerExistsIsSkippedWithoutLocking() {
        Payment gone = new Payment();
        gone.setId(900L);
        due(gone);
        when(payments.findById(900L)).thenReturn(Optional.empty());

        job.expireUnpaidRequests();

        verifyNoInteractions(farms, subscriptions, audit, notifications);
        verify(payments, never()).saveAndFlush(any());
    }

    @Test
    void expireUnpaidRequests_UTCID04_aRequestPaidWhileWaitingForTheFarmLockStaysPaid() {
        Payment request = dueRequest(900L, farm(301L, "ACTIVE"), NOW.minusSeconds(1), "PAID");
        due(request);

        job.expireUnpaidRequests();

        assertNotExpired(request, "PAID");
    }

    @Test
    void expireUnpaidRequests_UTCID05_aRequestCancelledByTheOwnerIsNotTouched() {
        Payment request = dueRequest(900L, farm(301L, "PENDING_PAYMENT"), NOW.minusSeconds(1), "CANCELLED");
        due(request);

        job.expireUnpaidRequests();

        assertNotExpired(request, "CANCELLED");
    }

    @Test
    void expireUnpaidRequests_UTCID06_aLockedRequestWhoseExpiryIsExactlyNowIsNotExpiredYet() {
        Payment request = dueRequest(900L, farm(301L, "PENDING_PAYMENT"), NOW, "PENDING");
        due(request);

        job.expireUnpaidRequests();

        assertNotExpired(request, "PENDING");
    }

    @Test
    void expireUnpaidRequests_UTCID07_withoutAnActiveOwnerTheRequestIsStillExpiredAndAuditedButNobodyIsNotified() {
        Payment request = dueRequest(900L, farm(301L, "PENDING_PAYMENT"), NOW.minus(Duration.ofHours(2)), "PENDING");
        due(request);
        when(memberships.findFirstByFarmIdAndRoleIgnoreCaseAndStatusIgnoreCase(301L, "OWNER", "ACTIVE")).thenReturn(Optional.empty());

        job.expireUnpaidRequests();

        assertExpiredWithAudit(request);
        verifyNoInteractions(notifications);
    }

    @Test
    void expireUnpaidRequests_UTCID08_aFailureOnOneFarmIsRetriedNextRunWhileTheOtherRequestsAreStillExpired() {
        Farm blocked = farm(301L, "PENDING_PAYMENT");
        Payment first = new Payment();
        first.setId(900L);
        first.setState("PENDING");
        first.setSubscription(subscription(1301L, blocked, "PENDING", null));
        when(payments.findById(900L)).thenReturn(Optional.of(first));
        when(farms.lockById(301L)).thenThrow(new CannotAcquireLockException("lock timeout"));
        Payment second = dueRequest(901L, farm(302L, "PENDING_PAYMENT"), NOW.minusSeconds(1), "PENDING");
        due(first, second);
        AppUser owner = activeOwnerOf(302L);
        ListAppender<ILoggingEvent> captured = captureLogs();

        job.expireUnpaidRequests();

        assertLogged(captured, Level.ERROR, "Subscription lifecycle job failed for payment 900; it will be retried on the next run");
        assertLogged(captured, Level.INFO, "Expired 1 unpaid subscription payment requests");
        assertThat(first.getState()).isEqualTo("PENDING");
        assertExpiredWithAudit(second);
        verify(payments, never()).lockById(900L);
        verify(notifications).notify(owner, "subscription", "Payment", 901L, "Yêu cầu thanh toán đã hết hạn",
            "Mã yêu cầu BCREQ901 đã hết hạn. Bạn có thể tạo yêu cầu mới.", "PAYMENT_EXPIRED:901");
    }

    @Test
    void expireUnpaidRequests_UTCID09_aRequestDeletedAfterTheFarmLockWasTakenIsSkipped() {
        Farm farm = farm(301L, "PENDING_PAYMENT");
        Payment observed = new Payment();
        observed.setId(900L);
        observed.setQuoteRef("BCREQ900");
        observed.setState("PENDING");
        observed.setExpiresAt(NOW.minusSeconds(1));
        observed.setSubscription(subscription(1301L, farm, "PENDING", null));
        due(observed);
        when(payments.findById(900L)).thenReturn(Optional.of(observed));
        when(farms.lockById(301L)).thenReturn(Optional.of(farm));
        when(subscriptions.lockByFarmId(301L)).thenReturn(Optional.of(observed.getSubscription()));
        when(payments.lockById(900L)).thenReturn(Optional.empty());

        job.expireUnpaidRequests();

        assertNotExpired(observed, "PENDING");
    }

    @Test
    void expireUnpaidRequests_UTCID10_aPendingStateStoredInLowerCaseIsStillExpired() {
        Payment request = dueRequest(900L, farm(301L, "PENDING_PAYMENT"), NOW.minusSeconds(1), "pending");
        due(request);
        AppUser owner = activeOwnerOf(301L);

        job.expireUnpaidRequests();

        assertExpiredWithAudit(request);
        verify(notifications).notify(owner, "subscription", "Payment", 900L, "Yêu cầu thanh toán đã hết hạn",
            "Mã yêu cầu BCREQ900 đã hết hạn. Bạn có thể tạo yêu cầu mới.", "PAYMENT_EXPIRED:900");
    }

    // ================================================================== JOB-04 evaluateCoverage()

    /** The subscription list returns {@code observed}; only its id is read before the farm lock returns {@code locked}. */
    private void coverageOf(Subscription locked) {
        long farmId = locked.getFarm().getId();
        when(subscriptions.findFarmIdById(locked.getId())).thenReturn(Optional.of(farmId));
        when(farms.lockById(farmId)).thenReturn(Optional.of(locked.getFarm()));
        when(subscriptions.lockByFarmId(farmId)).thenReturn(Optional.of(locked));
    }

    private void listed(Subscription... rows) {
        when(subscriptions.findAll()).thenReturn(List.of(rows));
    }

    private static Subscription observed(long id) {
        Subscription stale = new Subscription();
        stale.setId(id);
        return stale;
    }

    private void assertChanged(Subscription subscription, String before, String after) {
        Farm farm = subscription.getFarm();
        assertThat(subscription.getEntitlementStatus()).isEqualTo(after);
        assertThat(farm.getServiceStatus()).isEqualTo(after);
        verify(subscriptions).save(subscription);
        verify(farms).saveAndFlush(farm);
        verify(audit).log(farm, null, "SERVICE_STATUS_JOB", "Farm", farm.getId(), Map.of(
            "statusBefore", before, "statusAfter", after, "entitlementStatus", after,
            "latestEnd", subscription.getLatestEnd() == null ? "" : subscription.getLatestEnd().toString()));
    }

    private void assertNothingSaved() {
        verify(subscriptions, never()).save(any());
        verify(farms, never()).saveAndFlush(any());
        verifyNoInteractions(audit, notifications);
    }

    @Test
    void evaluateCoverage_UTCID01_whenThePurchasedPeriodHasEndedTheFarmBecomesExpiredWithAnAuditAndAnOwnerNotice() {
        Instant end = NOW.minus(Duration.ofMinutes(1));
        Subscription locked = subscription(55L, farm(301L, "ACTIVE"), "ACTIVE", end);
        listed(observed(55L));
        coverageOf(locked);
        AppUser owner = activeOwnerOf(301L);

        job.evaluateCoverage();

        assertChanged(locked, "ACTIVE", "EXPIRED");
        verify(notifications).notify(owner, "subscription", "Farm", 301L, EXPIRED_TITLE, EXPIRED_SUMMARY, "SUBSCRIPTION_EXPIRED:301:" + end);
        InOrder order = inOrder(subscriptions, farms);
        order.verify(subscriptions).findFarmIdById(55L);
        order.verify(farms).lockById(301L);
        order.verify(subscriptions).lockByFarmId(301L);
    }

    @Test
    void evaluateCoverage_UTCID02_whenAPurchasedPeriodHasStartedAFarmWaitingForPaymentBecomesActiveWithoutANotice() {
        Subscription locked = subscription(55L, farm(301L, "PENDING_PAYMENT"), "PENDING", NOW.plus(Duration.ofDays(365)));
        listed(observed(55L));
        coverageOf(locked);

        job.evaluateCoverage();

        assertChanged(locked, "PENDING_PAYMENT", "ACTIVE");
        verifyNoInteractions(notifications, memberships);
    }

    @Test
    void evaluateCoverage_UTCID03_aPeriodEndingExactlyNowNoLongerCoversTheFarm() {
        Subscription locked = subscription(55L, farm(301L, "ACTIVE"), "ACTIVE", NOW);
        listed(observed(55L));
        coverageOf(locked);
        activeOwnerOf(301L);

        job.evaluateCoverage();

        assertChanged(locked, "ACTIVE", "EXPIRED");
    }

    @Test
    void evaluateCoverage_UTCID04_aPeriodEndingOneSecondAfterNowStillCoversTheFarmAndNothingIsSaved() {
        Subscription locked = subscription(55L, farm(301L, "ACTIVE"), "ACTIVE", NOW.plusSeconds(1));
        listed(observed(55L));
        coverageOf(locked);

        job.evaluateCoverage();

        assertThat(locked.getEntitlementStatus()).isEqualTo("ACTIVE");
        assertThat(locked.getFarm().getServiceStatus()).isEqualTo("ACTIVE");
        assertNothingSaved();
    }

    @Test
    void evaluateCoverage_UTCID05_aRenewalConfirmedAfterExpiryMakesTheExpiredFarmActiveAgainWithoutAnExpiryNotice() {
        Subscription locked = subscription(55L, farm(301L, "EXPIRED"), "EXPIRED", NOW.plus(Duration.ofDays(30)));
        listed(observed(55L));
        coverageOf(locked);

        job.evaluateCoverage();

        assertChanged(locked, "EXPIRED", "ACTIVE");
        verifyNoInteractions(notifications);
    }

    @Test
    void evaluateCoverage_UTCID06_aFarmThatNeverPaidKeepsWaitingForPaymentWithoutAnAudit() {
        Subscription locked = subscription(55L, farm(301L, "PENDING_PAYMENT"), "PENDING", null);
        listed(observed(55L));
        coverageOf(locked);

        job.evaluateCoverage();

        assertThat(locked.getEntitlementStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(locked.getFarm().getServiceStatus()).isEqualTo("PENDING_PAYMENT");
        assertNothingSaved();
    }

    @Test
    void evaluateCoverage_UTCID07_aSuspendedFarmWhoseCoverageEndedStaysSuspendedWithoutAuditOrNotice() {
        Subscription locked = subscription(55L, farm(301L, "SUSPENDED"), "ACTIVE", NOW.minus(Duration.ofDays(1)));
        listed(observed(55L));
        coverageOf(locked);

        job.evaluateCoverage();

        assertThat(locked.getFarm().getServiceStatus()).isEqualTo("SUSPENDED");
        assertThat(locked.getEntitlementStatus()).isEqualTo("EXPIRED");
        assertNothingSaved();
    }

    @Test
    void evaluateCoverage_UTCID08_whenCoverageEndsWithoutAnActiveOwnerTheChangeIsAuditedButNobodyIsNotified() {
        Subscription locked = subscription(55L, farm(301L, "ACTIVE"), "ACTIVE", NOW.minus(Duration.ofHours(1)));
        listed(observed(55L));
        coverageOf(locked);
        when(memberships.findFirstByFarmIdAndRoleIgnoreCaseAndStatusIgnoreCase(301L, "OWNER", "ACTIVE")).thenReturn(Optional.empty());

        job.evaluateCoverage();

        assertChanged(locked, "ACTIVE", "EXPIRED");
        verifyNoInteractions(notifications);
    }

    @Test
    void evaluateCoverage_UTCID09_aSubscriptionDeletedSinceTheListWasReadIsSkippedWithoutLocking() {
        listed(observed(55L));
        when(subscriptions.findFarmIdById(55L)).thenReturn(Optional.empty());

        job.evaluateCoverage();

        verifyNoInteractions(farms, audit, notifications);
        verify(subscriptions, never()).lockByFarmId(anyLong());
    }

    @Test
    void evaluateCoverage_UTCID10_aFarmThatCannotBeLockedAnyMoreIsSkipped() {
        listed(observed(55L));
        when(subscriptions.findFarmIdById(55L)).thenReturn(Optional.of(301L));
        when(farms.lockById(301L)).thenReturn(Optional.empty());

        job.evaluateCoverage();

        verify(subscriptions, never()).lockByFarmId(anyLong());
        verify(farms, never()).saveAndFlush(any());
        verifyNoInteractions(audit, notifications);
    }

    @Test
    void evaluateCoverage_UTCID11_aFarmWhoseSubscriptionRowIsGoneAfterTheLockIsSkipped() {
        Farm farm = farm(301L, "ACTIVE");
        listed(observed(55L));
        when(subscriptions.findFarmIdById(55L)).thenReturn(Optional.of(301L));
        when(farms.lockById(301L)).thenReturn(Optional.of(farm));
        when(subscriptions.lockByFarmId(301L)).thenReturn(Optional.empty());

        job.evaluateCoverage();

        assertThat(farm.getServiceStatus()).isEqualTo("ACTIVE");
        assertNothingSaved();
    }

    @Test
    void evaluateCoverage_UTCID12_aFailureOnOneFarmIsRetriedNextRunWhileTheOtherFarmsAreStillEvaluated() {
        Subscription other = subscription(56L, farm(302L, "ACTIVE"), "ACTIVE", NOW.minus(Duration.ofHours(1)));
        listed(observed(55L), observed(56L));
        when(subscriptions.findFarmIdById(55L)).thenReturn(Optional.of(301L));
        when(farms.lockById(301L)).thenThrow(new CannotAcquireLockException("lock timeout"));
        coverageOf(other);
        activeOwnerOf(302L);
        ListAppender<ILoggingEvent> captured = captureLogs();

        job.evaluateCoverage();

        assertLogged(captured, Level.ERROR, "Subscription lifecycle job failed for subscription 55; it will be retried on the next run");
        assertLogged(captured, Level.INFO, "Reconciled subscription coverage for 1 farms");
        assertChanged(other, "ACTIVE", "EXPIRED");
        verify(subscriptions, never()).lockByFarmId(301L);
    }

    @Test
    void evaluateCoverage_UTCID13_withoutAnySubscriptionNothingIsLockedOrWritten() {
        listed();

        job.evaluateCoverage();

        verifyNoInteractions(farms, audit, notifications, memberships);
        verify(subscriptions, never()).findFarmIdById(anyLong());
    }

    @Test
    void evaluateCoverage_UTCID14_anActiveFarmWithoutAnyPaidPeriodGoesBackToWaitingForPaymentWithAnEmptyLatestEnd() {
        Subscription locked = subscription(55L, farm(301L, "ACTIVE"), "ACTIVE", null);
        listed(observed(55L));
        coverageOf(locked);

        job.evaluateCoverage();

        assertChanged(locked, "ACTIVE", "PENDING_PAYMENT");
        verifyNoInteractions(notifications, memberships);
    }

    @Test
    void evaluateCoverage_UTCID15_aFarmAlreadyExpiredIsNotSavedAuditedOrNotifiedAgain() {
        Subscription locked = subscription(55L, farm(301L, "EXPIRED"), "EXPIRED", NOW.minus(Duration.ofDays(3)));
        listed(observed(55L));
        coverageOf(locked);

        job.evaluateCoverage();

        assertThat(locked.getEntitlementStatus()).isEqualTo("EXPIRED");
        assertThat(locked.getFarm().getServiceStatus()).isEqualTo("EXPIRED");
        assertNothingSaved();
        verifyNoInteractions(memberships);
    }
}
