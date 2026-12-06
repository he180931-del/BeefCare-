package vn.edu.fpt.beefcare.service.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.transaction.PlatformTransactionManager;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.FarmMembership;
import vn.edu.fpt.beefcare.domain.Subscription;
import vn.edu.fpt.beefcare.repository.EmailDeliveryJobRepository;
import vn.edu.fpt.beefcare.repository.FarmMembershipRepository;
import vn.edu.fpt.beefcare.repository.SubscriptionRepository;
import vn.edu.fpt.beefcare.service.FarmClock;
import vn.edu.fpt.beefcare.service.MailService;
import vn.edu.fpt.beefcare.service.NotificationService;

/**
 * Unit tests (Mockito, no Spring context, no database) for JOB-05 {@link SubscriptionNoticeJob#generateNotices()}, which
 * runs {@link SubscriptionNoticeJob#run()} daily at 07:00 UTC+7. Repositories and the transaction manager are mocks, so
 * each per-farm transaction runs its callback directly. The run happens on 26/11/2026 at 07:00 UTC+7. Every method is one
 * UTCID column of the DucNV Report 5.1 workbook.
 */
@ExtendWith(MockitoExtension.class)
class SubscriptionNoticeJobUnitTest {

    private static final ZoneOffset VN = ZoneOffset.ofHours(7);
    /** 26/11/2026 07:00 in UTC+7. */
    private static final Instant NOW = Instant.parse("2026-11-26T00:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);

    @Mock SubscriptionRepository subscriptions;
    @Mock FarmMembershipRepository memberships;
    @Mock NotificationService notifications;
    @Mock MailService mail;
    @Mock EmailDeliveryJobRepository emailJobs;
    @Mock PlatformTransactionManager transactionManager;

    private SubscriptionNoticeJob job;

    @BeforeEach
    void setUp() {
        job = new SubscriptionNoticeJob(subscriptions, memberships, notifications, mail, emailJobs,
            new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)), transactionManager);
    }

    private ListAppender<ILoggingEvent> logs;

    /** Captures what {@link SubscriptionNoticeJob} logs, so an outcome that is only logged can still be checked. */
    private ListAppender<ILoggingEvent> captureLogs() {
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(SubscriptionNoticeJob.class)).addAppender(logs);
        return logs;
    }

    @AfterEach
    void releaseLogs() {
        if (logs != null) ((Logger) LoggerFactory.getLogger(SubscriptionNoticeJob.class)).detachAppender(logs);
    }

    private static void assertLogged(ListAppender<ILoggingEvent> captured, Level level, String message) {
        assertThat(captured.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(level);
            assertThat(event.getFormattedMessage()).isEqualTo(message);
        });
    }

    /** End of coverage at 10:00 UTC+7 on the given day. */
    private static Instant endOn(LocalDate day) {
        return LocalDateTime.of(day, LocalTime.of(10, 0)).toInstant(VN);
    }

    /** A farm (ACTIVE unless changed) whose subscription is listed and readable by id. */
    private Subscription coverage(long subscriptionId, long farmId, String farmName, String serviceStatus, Instant latestEnd) {
        Farm farm = new Farm();
        farm.setId(farmId);
        farm.setName(farmName);
        farm.setServiceStatus(serviceStatus);
        Subscription subscription = new Subscription();
        subscription.setId(subscriptionId);
        subscription.setFarm(farm);
        subscription.setLatestEnd(latestEnd);
        when(subscriptions.findById(subscriptionId)).thenReturn(Optional.of(subscription));
        return subscription;
    }

    private Subscription coverageEnding(Instant latestEnd) {
        Subscription subscription = coverage(55L, 301L, "Trai Ba Vi", "ACTIVE", latestEnd);
        listed(subscription);
        return subscription;
    }

    private void listed(Subscription... rows) {
        when(subscriptions.findAll()).thenReturn(List.of(rows));
    }

    private AppUser activeOwnerOf(long farmId, String email, String name) {
        AppUser owner = new AppUser();
        owner.setId(farmId * 10);
        owner.setEmail(email);
        owner.setFullName(name);
        FarmMembership row = new FarmMembership();
        row.setUser(owner);
        when(memberships.findFirstByFarmIdAndRoleIgnoreCaseAndStatusIgnoreCase(farmId, "OWNER", "ACTIVE")).thenReturn(Optional.of(row));
        return owner;
    }

    private AppUser owner() {
        return activeOwnerOf(301L, "owner@x.vn", "Nguyen Van A");
    }

    private void assertNotified(AppUser owner, Subscription subscription, String notice, String title, String summary, String eventKey) {
        verify(notifications).notify(owner, "subscription", "SUBSCRIPTION", 301L, title, summary, eventKey);
        verify(mail).queueActionLink("owner@x.vn", "SUBSCRIPTION_NOTICE", "FARM_SUBSCRIPTION", 301L, "Nguyen Van A",
            subscription.getLatestEnd().toString(), notice);
    }

    private void assertNothingSent() {
        verifyNoInteractions(notifications, mail, emailJobs);
    }

    @Test
    void generateNotices_UTCID01_ninetyDaysBeforeTheEndTheOwnerIsToldThatRenewalIsOpenInAppAndByEmail() {
        Subscription subscription = coverageEnding(endOn(TODAY.plusDays(90)));
        AppUser owner = owner();

        int created = job.run();

        assertThat(created).isEqualTo(1);
        assertNotified(owner, subscription, "RENEWAL_OPEN", "Đã mở gia hạn gói dịch vụ",
            "Trang trại Trai Ba Vi đã có thể gia hạn. Thời hạn hiện tại kết thúc ngày 24/02/2027.",
            "SUBSCRIPTION_NOTICE:RENEWAL_OPEN:301:" + subscription.getLatestEnd());
        verify(emailJobs).existsByRecipientIgnoreCaseAndTemplateKeyAndLinkSourceIdAndContextRoleAndContextName(
            "owner@x.vn", "SUBSCRIPTION_NOTICE", 301L, "RENEWAL_OPEN", subscription.getLatestEnd().toString());
    }

    @Test
    void generateNotices_UTCID02_thirtyDaysBeforeTheEndTheOwnerIsToldThatCoverageEndsSoon() {
        Subscription subscription = coverageEnding(endOn(TODAY.plusDays(30)));
        AppUser owner = owner();

        assertThat(job.run()).isEqualTo(1);

        assertNotified(owner, subscription, "EXPIRING_30", "Gói dịch vụ sắp hết hạn",
            "Gói dịch vụ của trang trại Trai Ba Vi sẽ hết hạn sau 30 ngày, vào ngày 26/12/2026.",
            "SUBSCRIPTION_NOTICE:EXPIRING_30:301:" + subscription.getLatestEnd());
    }

    @Test
    void generateNotices_UTCID03_sevenDaysBeforeTheEndTheOwnerIsToldThatCoverageEndsSoon() {
        Subscription subscription = coverageEnding(endOn(TODAY.plusDays(7)));
        AppUser owner = owner();

        assertThat(job.run()).isEqualTo(1);

        assertNotified(owner, subscription, "EXPIRING_7", "Gói dịch vụ sắp hết hạn",
            "Gói dịch vụ của trang trại Trai Ba Vi sẽ hết hạn sau 7 ngày, vào ngày 03/12/2026.",
            "SUBSCRIPTION_NOTICE:EXPIRING_7:301:" + subscription.getLatestEnd());
    }

    @Test
    void generateNotices_UTCID04_oneDayBeforeTheEndTheOwnerIsToldThatCoverageEndsTomorrow() {
        Subscription subscription = coverageEnding(endOn(TODAY.plusDays(1)));
        AppUser owner = owner();

        assertThat(job.run()).isEqualTo(1);

        assertNotified(owner, subscription, "EXPIRING_1", "Gói dịch vụ sắp hết hạn",
            "Gói dịch vụ của trang trại Trai Ba Vi sẽ hết hạn sau 1 ngày, vào ngày 27/11/2026.",
            "SUBSCRIPTION_NOTICE:EXPIRING_1:301:" + subscription.getLatestEnd());
    }

    @Test
    void generateNotices_UTCID05_onTheEndDayTheOwnerIsToldCoverageEndedWithTheSameInAppKeyAsJob04() {
        Subscription subscription = coverageEnding(endOn(TODAY));
        AppUser owner = owner();

        assertThat(job.run()).isEqualTo(1);

        assertNotified(owner, subscription, "EXPIRED", "Thời hạn dịch vụ đã hết",
            "Gói dịch vụ của trang trại Trai Ba Vi đã hết hạn ngày 26/11/2026. Hãy gia hạn để tiếp tục sử dụng đầy đủ chức năng.",
            "SUBSCRIPTION_EXPIRED:301:" + subscription.getLatestEnd());
    }

    @Test
    void generateNotices_UTCID06_eightyNineDaysBeforeTheEndNoNoticeIsDue() {
        coverageEnding(endOn(TODAY.plusDays(89)));

        assertThat(job.run()).isZero();

        assertNothingSent();
        verifyNoInteractions(memberships);
    }

    @Test
    void generateNotices_UTCID07_theEndDayIsTakenInUtcPlus7SoAnEndAtMidnightTomorrowIsStillOneDayAway() {
        Subscription subscription = coverageEnding(Instant.parse("2026-11-26T17:00:00Z"));
        AppUser owner = owner();

        assertThat(job.run()).isEqualTo(1);

        assertNotified(owner, subscription, "EXPIRING_1", "Gói dịch vụ sắp hết hạn",
            "Gói dịch vụ của trang trại Trai Ba Vi sẽ hết hạn sau 1 ngày, vào ngày 27/11/2026.",
            "SUBSCRIPTION_NOTICE:EXPIRING_1:301:2026-11-26T17:00:00Z");
    }

    @Test
    void generateNotices_UTCID08_aSuspendedFarmIsNotToldThatCoverageEndsSoonBecauseItCannotRenew() {
        listed(coverage(55L, 301L, "Trai Ba Vi", "SUSPENDED", endOn(TODAY.plusDays(30))));

        assertThat(job.run()).isZero();

        assertNothingSent();
        verifyNoInteractions(memberships);
    }

    @Test
    void generateNotices_UTCID09_aSuspendedFarmIsStillToldWhenItsCoverageEnded() {
        Subscription subscription = coverage(55L, 301L, "Trai Ba Vi", "SUSPENDED", endOn(TODAY));
        listed(subscription);
        AppUser owner = owner();

        assertThat(job.run()).isEqualTo(1);

        verify(notifications).notify(owner, "subscription", "SUBSCRIPTION", 301L, "Thời hạn dịch vụ đã hết",
            "Gói dịch vụ của trang trại Trai Ba Vi đã hết hạn ngày 26/11/2026. Hãy gia hạn để tiếp tục sử dụng đầy đủ chức năng.",
            "SUBSCRIPTION_EXPIRED:301:" + subscription.getLatestEnd());
    }

    @Test
    void generateNotices_UTCID10_aFarmWithoutAnActiveOwnerGetsNoNotice() {
        coverageEnding(endOn(TODAY.plusDays(7)));
        when(memberships.findFirstByFarmIdAndRoleIgnoreCaseAndStatusIgnoreCase(301L, "OWNER", "ACTIVE")).thenReturn(Optional.empty());

        assertThat(job.run()).isZero();

        assertNothingSent();
    }

    @Test
    void generateNotices_UTCID11_aSecondRunOnTheSameDayQueuesNoSecondEmailAndCountsNothingNew() {
        Subscription subscription = coverageEnding(endOn(TODAY.plusDays(30)));
        AppUser owner = owner();
        when(emailJobs.existsByRecipientIgnoreCaseAndTemplateKeyAndLinkSourceIdAndContextRoleAndContextName(
            "owner@x.vn", "SUBSCRIPTION_NOTICE", 301L, "EXPIRING_30", subscription.getLatestEnd().toString())).thenReturn(true);

        assertThat(job.run()).isZero();

        verify(notifications).notify(owner, "subscription", "SUBSCRIPTION", 301L, "Gói dịch vụ sắp hết hạn",
            "Gói dịch vụ của trang trại Trai Ba Vi sẽ hết hạn sau 30 ngày, vào ngày 26/12/2026.",
            "SUBSCRIPTION_NOTICE:EXPIRING_30:301:" + subscription.getLatestEnd());
        verifyNoInteractions(mail);
    }

    @Test
    void generateNotices_UTCID12_aFarmThatNeverPaidHasNoEndDateAndGetsNoNotice() {
        coverageEnding(null);
        ListAppender<ILoggingEvent> captured = captureLogs();

        job.generateNotices();

        assertThat(captured.list).isEmpty();
        assertNothingSent();
        verifyNoInteractions(memberships);
    }

    @Test
    void generateNotices_UTCID13_aSubscriptionDeletedSinceTheListWasReadIsSkipped() {
        Subscription gone = new Subscription();
        gone.setId(55L);
        listed(gone);
        when(subscriptions.findById(55L)).thenReturn(Optional.empty());

        assertThat(job.run()).isZero();

        assertNothingSent();
        verifyNoInteractions(memberships);
    }

    @Test
    void generateNotices_UTCID14_aFailureOnOneFarmDoesNotStopTheNoticesOfTheOtherFarms() {
        Subscription failing = coverage(55L, 301L, "Trai Ba Vi", "ACTIVE", endOn(TODAY.plusDays(7)));
        Subscription other = coverage(56L, 302L, "Trai Moc Chau", "ACTIVE", endOn(TODAY.plusDays(7)));
        listed(failing, other);
        when(memberships.findFirstByFarmIdAndRoleIgnoreCaseAndStatusIgnoreCase(301L, "OWNER", "ACTIVE"))
            .thenThrow(new CannotAcquireLockException("lock timeout"));
        AppUser otherOwner = activeOwnerOf(302L, "chu@mocchau.vn", "Tran Thi B");
        ListAppender<ILoggingEvent> captured = captureLogs();

        assertThat(job.run()).isEqualTo(1);

        assertLogged(captured, Level.ERROR, "JOB-05 failed for subscription 55; other farms continue");

        verify(notifications).notify(otherOwner, "subscription", "SUBSCRIPTION", 302L, "Gói dịch vụ sắp hết hạn",
            "Gói dịch vụ của trang trại Trai Moc Chau sẽ hết hạn sau 7 ngày, vào ngày 03/12/2026.",
            "SUBSCRIPTION_NOTICE:EXPIRING_7:302:" + other.getLatestEnd());
        verify(mail).queueActionLink("chu@mocchau.vn", "SUBSCRIPTION_NOTICE", "FARM_SUBSCRIPTION", 302L, "Tran Thi B",
            other.getLatestEnd().toString(), "EXPIRING_7");
        verify(notifications, never()).notify(any(), anyString(), anyString(), eq(301L), anyString(), anyString(), anyString());
    }

    @Test
    void generateNotices_UTCID15_theScheduledEntryPointCreatesTheNoticesOfEveryDueFarm() {
        Subscription first = coverage(55L, 301L, "Trai Ba Vi", "ACTIVE", endOn(TODAY.plusDays(90)));
        Subscription second = coverage(56L, 302L, "Trai Moc Chau", "EXPIRED", endOn(TODAY));
        listed(first, second);
        owner();
        activeOwnerOf(302L, "chu@mocchau.vn", "Tran Thi B");
        ListAppender<ILoggingEvent> captured = captureLogs();

        job.generateNotices();

        assertLogged(captured, Level.INFO, "JOB-05 created 2 subscription notices");

        verify(mail).queueActionLink("owner@x.vn", "SUBSCRIPTION_NOTICE", "FARM_SUBSCRIPTION", 301L, "Nguyen Van A",
            first.getLatestEnd().toString(), "RENEWAL_OPEN");
        verify(mail).queueActionLink("chu@mocchau.vn", "SUBSCRIPTION_NOTICE", "FARM_SUBSCRIPTION", 302L, "Tran Thi B",
            second.getLatestEnd().toString(), "EXPIRED");
        verify(notifications, never()).notify(any(), anyString(), anyString(), anyLong(), anyString(), anyString(),
            startsWith("SUBSCRIPTION_NOTICE:EXPIRED"));
    }

    @Test
    void generateNotices_UTCID16_ninetyOneDaysBeforeTheEndRenewalIsNotOpenYet() {
        coverageEnding(endOn(TODAY.plusDays(91)));

        assertThat(job.run()).isZero();

        assertNothingSent();
        verifyNoInteractions(memberships);
    }

    @Test
    void generateNotices_UTCID17_aCoverageThatEndedYesterdayIsNotAnnouncedAgainBecauseAMissedDayIsNotCaughtUp() {
        coverageEnding(endOn(TODAY.minusDays(1)));

        assertThat(job.run()).isZero();

        assertNothingSent();
        verifyNoInteractions(memberships);
    }
}
