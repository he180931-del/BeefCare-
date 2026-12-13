package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.ServiceIntegrationTest;
import vn.edu.fpt.beefcare.domain.AccountLinkToken;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.BankEvidenceJob;
import vn.edu.fpt.beefcare.domain.BankTransferEvidence;
import vn.edu.fpt.beefcare.domain.CashReportSnapshot;
import vn.edu.fpt.beefcare.domain.EmailDeliveryJob;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.FarmInvitation;
import vn.edu.fpt.beefcare.domain.IdempotencyRecord;
import vn.edu.fpt.beefcare.domain.OutboxEvent;
import vn.edu.fpt.beefcare.domain.SePayWebhookRejection;
import vn.edu.fpt.beefcare.domain.Subscription;
import vn.edu.fpt.beefcare.domain.User;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.service.payment.SubscriptionNoticeJob;
import vn.edu.fpt.beefcare.support.DomainTestSupport;

/** JOB-02, JOB-05 and JOB-08 against hand-built data (SRS 24.2, 24.5, 24.8). */
@ServiceIntegrationTest
@Transactional
class PlatformJobsIT extends DomainTestSupport {

    private static final ZoneId FARM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    DataRetentionJob retention;

    @Autowired
    SubscriptionNoticeJob notices;

    @Autowired
    FarmMembershipService memberships;

    // ------------------------------------------------------------------ JOB-08

    @Test
    void purgeRemovesLinksExpiredOverSevenDaysAndSnapshotsPastThirtyDaysOnly() {
        Instant now = clock.instant();
        User identity = identity();
        AccountLinkToken old = link(identity, now.minus(Duration.ofDays(8)));
        AccountLinkToken recent = link(identity, now.minus(Duration.ofDays(6)));
        AccountLinkToken live = link(identity, now.plus(Duration.ofHours(1)));

        Farm farm = farm();
        AppUser owner = memberWithRole(farm, FarmRole.OWNER);
        FarmInvitation accepted = invitation(farm, owner, "ACCEPTED", now.minus(Duration.ofDays(9)));
        FarmInvitation cancelledRecently = invitation(farm, owner, "CANCELLED", now.minus(Duration.ofDays(3)));
        FarmInvitation pending = invitation(farm, owner, "PENDING", now.minus(Duration.ofDays(9)));

        CashReportSnapshot expired = snapshot(owner, now.minusSeconds(1));
        CashReportSnapshot available = snapshot(owner, now.plus(Duration.ofDays(29)));

        DataRetentionJob.Result result = retention.purge();
        em.flush();
        em.clear();

        assertThat(em.find(AccountLinkToken.class, old.getId())).isNull();
        assertThat(em.find(AccountLinkToken.class, recent.getId())).isNotNull();
        assertThat(em.find(AccountLinkToken.class, live.getId())).isNotNull();
        FarmInvitation acceptedAfter = em.find(FarmInvitation.class, accepted.getId());
        assertThat(acceptedAfter.getTokenHash()).isNull();
        assertThat(acceptedAfter.getTokenNonce()).isNull();
        assertThat(acceptedAfter.getStatus()).isEqualTo("ACCEPTED"); // the record and its status stay
        assertThat(em.find(FarmInvitation.class, cancelledRecently.getId()).getTokenHash()).isNotNull();
        assertThat(em.find(FarmInvitation.class, pending.getId()).getTokenHash()).isNotNull(); // JOB-02 expires it first
        assertThat(em.find(CashReportSnapshot.class, expired.getId())).isNull();
        assertThat(em.find(CashReportSnapshot.class, available.getId())).isNotNull();
        assertThat(result.accountLinks()).isGreaterThanOrEqualTo(1);
        assertThat(result.snapshots()).isGreaterThanOrEqualTo(1);

        // a second run finds nothing more of this data
        retention.purge();
        em.flush();
        em.clear();
        assertThat(em.find(AccountLinkToken.class, recent.getId())).isNotNull();
        assertThat(em.find(CashReportSnapshot.class, available.getId())).isNotNull();
    }

    /** Review UC8 #4: UC-FE19-08 E1 metadata of unauthenticated calls is technical data kept for 30 days. */
    @Test
    void purgeDropsRejectedWebhookMetadataOlderThanThirtyDaysOnly() {
        Instant now = clock.instant();
        SePayWebhookRejection old = rejection(now.minus(Duration.ofDays(31)));
        SePayWebhookRejection recent = rejection(now.minus(Duration.ofDays(29)));

        DataRetentionJob.Result result = retention.purge();
        em.flush();
        em.clear();

        assertThat(em.find(SePayWebhookRejection.class, old.getId())).isNull();
        assertThat(em.find(SePayWebhookRejection.class, recent.getId())).isNotNull();
        assertThat(result.webhookRejections()).isGreaterThanOrEqualTo(1);
    }

    /** D97: JOB-08 keeps technical queues/tables bounded (30 days) without touching active rows or eternal dedup keys. */
    @Test
    void purgeRemovesOldTechnicalRecordsWhilePreservingPendingRecentAndDedupRows() {
        Instant now = clock.instant();
        Instant oldTime = now.minus(Duration.ofDays(31));
        Instant recentTime = now.minus(Duration.ofDays(29));

        OutboxEvent oldPublished = outboxEvent(oldTime, oldTime);
        OutboxEvent recentPublished = outboxEvent(recentTime, recentTime);
        OutboxEvent oldUnpublished = outboxEvent(oldTime, null);

        IdempotencyRecord oldReplay = idempotencyRecord(oldTime);
        IdempotencyRecord recentReplay = idempotencyRecord(recentTime);

        EmailDeliveryJob oldSentNoKey = emailJob("SENT", null, oldTime);
        EmailDeliveryJob oldFailedNoKey = emailJob("FAILED", null, oldTime);
        EmailDeliveryJob oldCancelledNoKey = emailJob("CANCELLED", null, oldTime);
        EmailDeliveryJob oldSentWithDedupKey = emailJob("SENT", "PAYMENT_PAID:" + next(), oldTime);
        EmailDeliveryJob oldPendingNoKey = emailJob("PENDING", null, oldTime);
        EmailDeliveryJob recentSentNoKey = emailJob("SENT", null, recentTime);

        BankTransferEvidence doneEvidence = bankEvidence(oldTime);
        BankEvidenceJob oldDoneBankJob = bankEvidenceJob(doneEvidence, "DONE", oldTime, oldTime);
        BankEvidenceJob oldFailedBankJob = bankEvidenceJob(bankEvidence(oldTime), "FAILED", oldTime, oldTime);
        BankEvidenceJob oldPendingBankJob = bankEvidenceJob(bankEvidence(oldTime), "PENDING", oldTime, null);
        BankEvidenceJob recentDoneBankJob = bankEvidenceJob(bankEvidence(recentTime), "DONE", recentTime, recentTime);

        DataRetentionJob.Result result = retention.purge();
        em.flush();
        em.clear();

        assertThat(em.find(OutboxEvent.class, oldPublished.getId())).isNull();
        assertThat(em.find(OutboxEvent.class, recentPublished.getId())).isNotNull();
        assertThat(em.find(OutboxEvent.class, oldUnpublished.getId())).isNotNull();

        assertThat(em.find(IdempotencyRecord.class, oldReplay.getId())).isNull();
        assertThat(em.find(IdempotencyRecord.class, recentReplay.getId())).isNotNull();

        assertThat(em.find(EmailDeliveryJob.class, oldSentNoKey.getId())).isNull();
        assertThat(em.find(EmailDeliveryJob.class, oldFailedNoKey.getId())).isNull();
        assertThat(em.find(EmailDeliveryJob.class, oldCancelledNoKey.getId())).isNull();
        assertThat(em.find(EmailDeliveryJob.class, oldSentWithDedupKey.getId())).isNotNull();
        assertThat(em.find(EmailDeliveryJob.class, oldPendingNoKey.getId())).isNotNull();
        assertThat(em.find(EmailDeliveryJob.class, recentSentNoKey.getId())).isNotNull();

        assertThat(em.find(BankEvidenceJob.class, oldDoneBankJob.getId())).isNull();
        assertThat(em.find(BankEvidenceJob.class, oldFailedBankJob.getId())).isNull();
        assertThat(em.find(BankEvidenceJob.class, oldPendingBankJob.getId())).isNotNull();
        assertThat(em.find(BankEvidenceJob.class, recentDoneBankJob.getId())).isNotNull();
        // Business evidence must stay even after its completed worker job is purged.
        assertThat(em.find(BankTransferEvidence.class, doneEvidence.getId())).isNotNull();

        assertThat(result.outboxEvents()).isGreaterThanOrEqualTo(1);
        assertThat(result.idempotencyRecords()).isGreaterThanOrEqualTo(1);
        assertThat(result.emailDeliveryJobs()).isGreaterThanOrEqualTo(3);
        assertThat(result.bankEvidenceJobs()).isGreaterThanOrEqualTo(2);
    }

    private OutboxEvent outboxEvent(Instant createdAt, Instant publishedAt) {
        OutboxEvent event = new OutboxEvent();
        event.setEventType("FEED_RECEIPT_POSTED");
        event.setAggregateType("FeedReceipt");
        event.setAggregateId(String.valueOf(next()));
        event.setPayloadJson("{}");
        event.setCreatedAt(createdAt);
        event.setAvailableAt(createdAt);
        event.setAttempts(publishedAt == null ? 0 : 1);
        event.setPublishedAt(publishedAt);
        return save(event);
    }

    private IdempotencyRecord idempotencyRecord(Instant createdAt) {
        IdempotencyRecord record = new IdempotencyRecord();
        record.setActorId(1L);
        record.setFarmScope(0L);
        record.setAction("TEST_ACTION");
        record.setIdempotencyKey("idem-" + next());
        record.setPayloadHash("0".repeat(64));
        record.setResultType("java.lang.String");
        record.setResultJson("\"ok\"");
        record.setCreatedAt(createdAt);
        return save(record);
    }

    private EmailDeliveryJob emailJob(String status, String eventKey, Instant createdAt) {
        EmailDeliveryJob job = new EmailDeliveryJob();
        job.setRecipient("job-" + next() + "@beefcare.test");
        job.setSubject("Retention test");
        job.setTemplateKey("SUPPORT_TICKET_UPDATE");
        job.setLinkSource("SUPPORT_TICKET");
        job.setLinkSourceId((long) next());
        job.setCreatedAt(createdAt);
        job.setAvailableAt(createdAt);
        job.setStatus(status);
        job.setAttempts("PENDING".equals(status) ? 0 : 1);
        job.setEventKey(eventKey);
        if ("SENT".equals(status)) job.setSentAt(createdAt);
        return save(job);
    }

    private BankTransferEvidence bankEvidence(Instant paidAt) {
        BankTransferEvidence evidence = new BankTransferEvidence();
        evidence.setProvider("SEPAY");
        evidence.setEnvironment("MOCK");
        evidence.setAccountNamespace("JOB08-TEST");
        evidence.setProviderTxnId(880_000L + next());
        evidence.setAmount(new BigDecimal("1200000"));
        evidence.setBankPaidAt(paidAt);
        evidence.setTransferDirection("IN");
        evidence.setDeliveryOutcome("STORED");
        evidence.setAuthOutcome("VERIFIED");
        evidence.setReviewStatus("UNMATCHED");
        evidence.setLockedForReturn(false);
        return save(evidence);
    }

    private BankEvidenceJob bankEvidenceJob(BankTransferEvidence evidence, String status, Instant createdAt, Instant completedAt) {
        BankEvidenceJob job = new BankEvidenceJob();
        job.setEvidence(evidence);
        job.setCreatedAt(createdAt);
        job.setAvailableAt(createdAt);
        job.setStatus(status);
        job.setAttempts("PENDING".equals(status) ? 0 : 1);
        job.setCompletedAt(completedAt);
        return save(job);
    }

    private SePayWebhookRejection rejection(Instant receivedAt) {
        SePayWebhookRejection rejected = new SePayWebhookRejection();
        rejected.setReceivedAt(receivedAt);
        rejected.setReason("INVALID_AUTHENTICATION");
        rejected.setBodyBytes(128);
        em.persist(rejected);
        em.flush();
        return rejected;
    }

    // ------------------------------------------------------------------ JOB-02

    @Test
    void expiryJobMarksOnlyPastDueInvitationsAndRecordsHistory() {
        Instant now = clock.instant();
        Farm farm = farm();
        AppUser owner = memberWithRole(farm, FarmRole.OWNER);
        FarmInvitation due = invitation(farm, owner, "PENDING", now.minusSeconds(1));
        FarmInvitation valid = invitation(farm, owner, "PENDING", now.plus(Duration.ofDays(2)));

        memberships.expirePendingInvitations();
        em.flush();
        em.clear();

        FarmInvitation expired = em.find(FarmInvitation.class, due.getId());
        assertThat(expired.getStatus()).isEqualTo("EXPIRED");
        assertThat(expired.getTokenHash()).isNotNull(); // D28: kept so the link can say EXPIRED until JOB-08
        assertThat(em.find(FarmInvitation.class, valid.getId()).getStatus()).isEqualTo("PENDING");
        assertThat(audits("INVITE_EXPIRED", due.getId())).isEqualTo(1);
        assertThat(audits("INVITE_EXPIRED", valid.getId())).isZero();
    }

    // ------------------------------------------------------------------ JOB-05

    @Test
    void renewalOpeningNoticeIsCreatedOnceWithOneEmailForTheOwner() {
        Farm farm = farm();
        AppUser owner = memberWithRole(farm, FarmRole.OWNER);
        Subscription subscription = subscriptionEndingInDays(farm, 90);

        notices.run();
        notices.run(); // same day again: nothing new

        String key = "SUBSCRIPTION_NOTICE:RENEWAL_OPEN:" + farm.getId() + ":" + subscription.getLatestEnd();
        assertThat(notificationsFor(owner, key)).isEqualTo(1);
        assertThat(emailsFor(owner, "RENEWAL_OPEN")).isEqualTo(1);
    }

    @Test
    void expiringNoticesFollowThe30_7_1DayMarksAndNotOtherDays() {
        Farm in7 = farm();
        AppUser owner7 = memberWithRole(in7, FarmRole.OWNER);
        Subscription s7 = subscriptionEndingInDays(in7, 7);
        Farm in8 = farm();
        AppUser owner8 = memberWithRole(in8, FarmRole.OWNER);
        subscriptionEndingInDays(in8, 8);

        notices.run();

        assertThat(notificationsFor(owner7, "SUBSCRIPTION_NOTICE:EXPIRING_7:" + in7.getId() + ":" + s7.getLatestEnd())).isEqualTo(1);
        assertThat(emailsFor(owner7, "EXPIRING_7")).isEqualTo(1);
        assertThat(em.createQuery("select count(n) from Notification n where n.recipient.id = :u", Long.class)
            .setParameter("u", owner8.getId()).getSingleResult()).isZero();
    }

    @Test
    void suspendedFarmGetsNoRenewalNoticeAndExpiredNoticeReusesTheJob04Key() {
        Farm suspended = farm("SUSPENDED");
        AppUser suspendedOwner = memberWithRole(suspended, FarmRole.OWNER);
        subscriptionEndingInDays(suspended, 90);
        Farm ended = farm("EXPIRED");
        AppUser endedOwner = memberWithRole(ended, FarmRole.OWNER);
        Subscription endedToday = subscriptionEndingInDays(ended, 0);

        notices.run();

        assertThat(emailsFor(suspendedOwner, "RENEWAL_OPEN")).isZero();
        String job04Key = "SUBSCRIPTION_EXPIRED:" + ended.getId() + ":" + endedToday.getLatestEnd();
        assertThat(notificationsFor(endedOwner, job04Key)).isEqualTo(1);
        assertThat(emailsFor(endedOwner, "EXPIRED")).isEqualTo(1);
    }

    // ------------------------------------------------------------------ helpers

    private Subscription subscriptionEndingInDays(Farm farm, int days) {
        vn.edu.fpt.beefcare.domain.PlanVersion price = new vn.edu.fpt.beefcare.domain.PlanVersion();
        price.setPrice1y(new BigDecimal("1200000"));
        price.setPrice2y(new BigDecimal("2000000"));
        price.setPrice3y(new BigDecimal("2700000"));
        price.setEffectiveAt(clock.instant().minus(Duration.ofDays(400)));
        save(price);
        Subscription s = new Subscription();
        s.setFarm(farm);
        s.setPlanVersion(price);
        s.setEntitlementStatus(days > 0 ? "ACTIVE" : "EXPIRED");
        s.setLatestEnd(TODAY.plusDays(days).atStartOfDay(FARM_ZONE).toInstant());
        return save(s);
    }

    private long notificationsFor(AppUser recipient, String eventKey) {
        return em.createQuery("select count(n) from Notification n where n.recipient.id = :u and n.eventKey = :k", Long.class)
            .setParameter("u", recipient.getId()).setParameter("k", eventKey).getSingleResult();
    }

    private long emailsFor(AppUser recipient, String notice) {
        return em.createQuery("select count(j) from EmailDeliveryJob j where lower(j.recipient) = lower(:r) and j.templateKey = 'SUBSCRIPTION_NOTICE' and j.contextRole = :n", Long.class)
            .setParameter("r", recipient.getEmail()).setParameter("n", notice).getSingleResult();
    }

    private long audits(String action, Long targetId) {
        return em.createQuery("select count(a) from AuditLog a where a.action = :a and a.targetId = :t", Long.class)
            .setParameter("a", action).setParameter("t", targetId).getSingleResult();
    }

    private User identity() {
        User u = new User();
        u.setLogin("job-user-" + next() + "@beefcare.test");
        u.setEmail(u.getLogin());
        u.setPassword("$2a$10$01234567890123456789012345678901234567890123456789012");
        u.setActivated(true);
        return save(u);
    }

    private AccountLinkToken link(User user, Instant expiresAt) {
        AccountLinkToken t = new AccountLinkToken();
        t.setUser(user);
        t.setTokenType("PASSWORD_RESET");
        t.setTokenHash(UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID().toString().replace("-", ""));
        t.setTokenNonce(UUID.randomUUID().toString());
        t.setCreatedAt(expiresAt.minus(Duration.ofMinutes(30)));
        t.setExpiresAt(expiresAt);
        return save(t);
    }

    private FarmInvitation invitation(Farm farm, AppUser by, String status, Instant expiresAt) {
        FarmInvitation i = new FarmInvitation();
        i.setFarm(farm);
        i.setInvitedBy(by);
        i.setInvitedEmail("invitee" + next() + "@beefcare.test");
        i.setProposedRole("TECHNICIAN");
        i.setStatus(status);
        i.setCreatedAt(expiresAt.minus(Duration.ofDays(7)));
        i.setLastSentAt(i.getCreatedAt());
        i.setExpiresAt(expiresAt);
        i.setTokenHash(UUID.randomUUID().toString().replace("-", ""));
        i.setTokenNonce(UUID.randomUUID().toString());
        return save(i);
    }

    private CashReportSnapshot snapshot(AppUser pm, Instant expiresAt) {
        CashReportSnapshot s = new CashReportSnapshot();
        s.setAsOf(expiresAt.minus(Duration.ofDays(30)));
        s.setDateFrom(TODAY.minusDays(60));
        s.setDateTo(TODAY.minusDays(31));
        s.setTotals(BigDecimal.ZERO);
        s.setPmUser(pm);
        s.setExpiresAt(expiresAt);
        return save(s);
    }
}
