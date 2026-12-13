package vn.edu.fpt.beefcare.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.edu.fpt.beefcare.repository.AccountLinkTokenRepository;
import vn.edu.fpt.beefcare.repository.BankEvidenceJobRepository;
import vn.edu.fpt.beefcare.repository.CashReportSnapshotRepository;
import vn.edu.fpt.beefcare.repository.EmailDeliveryJobRepository;
import vn.edu.fpt.beefcare.repository.FarmInvitationRepository;
import vn.edu.fpt.beefcare.repository.IdempotencyRecordRepository;
import vn.edu.fpt.beefcare.repository.OutboxEventRepository;
import vn.edu.fpt.beefcare.repository.SePayWebhookRejectionRepository;

/**
 * JOB-08 (SRS 24.8, D97): removes technical data that is no longer needed.
 * <ul>
 *   <li>Verification, reset and invitation link hashes expired more than 7 days ago are removed (invitation records and statuses stay).</li>
 *   <li>Cash report snapshots past their 30-day availability are deleted.</li>
 *   <li>Technical tables older than 30 days are purged in bounded batches: rejected SePay webhook metadata (UC-FE19-08 E1),
 *       published {@code outbox_event} rows, {@code idempotency_record} replay rows, terminal {@code email_delivery_job} rows
 *       without an eternal dedup {@code event_key}, and terminal {@code bank_evidence_job} rows ({@code bank_transfer_evidence} stays).</li>
 * </ul>
 * Each batch of up to 5,000 rows commits on its own, so a failed batch is rolled back and the rest is picked up by the
 * next run; no business record is touched.
 */
@Component
public class DataRetentionJob {

    static final int BATCH_SIZE = 5_000;
    static final Duration LINK_GRACE = Duration.ofDays(7);
    static final Duration TECHNICAL_RETENTION = Duration.ofDays(30);
    static final Duration WEBHOOK_REJECTION_RETENTION = TECHNICAL_RETENTION;
    private static final int MAX_BATCHES_PER_STEP = 200;
    private static final Logger LOG = LoggerFactory.getLogger(DataRetentionJob.class);

    private final AccountLinkTokenRepository accountLinks;
    private final FarmInvitationRepository invitations;
    private final CashReportSnapshotRepository snapshots;
    private final SePayWebhookRejectionRepository webhookRejections;
    private final OutboxEventRepository outboxEvents;
    private final IdempotencyRecordRepository idempotencyRecords;
    private final EmailDeliveryJobRepository emailJobs;
    private final BankEvidenceJobRepository bankEvidenceJobs;
    private final FarmClock clock;
    private final TransactionTemplate batch;

    public DataRetentionJob(
        AccountLinkTokenRepository accountLinks,
        FarmInvitationRepository invitations,
        CashReportSnapshotRepository snapshots,
        SePayWebhookRejectionRepository webhookRejections,
        OutboxEventRepository outboxEvents,
        IdempotencyRecordRepository idempotencyRecords,
        EmailDeliveryJobRepository emailJobs,
        BankEvidenceJobRepository bankEvidenceJobs,
        FarmClock clock,
        PlatformTransactionManager transactionManager
    ) {
        this.accountLinks = accountLinks;
        this.invitations = invitations;
        this.snapshots = snapshots;
        this.webhookRejections = webhookRejections;
        this.outboxEvents = outboxEvents;
        this.idempotencyRecords = idempotencyRecords;
        this.emailJobs = emailJobs;
        this.bankEvidenceJobs = bankEvidenceJobs;
        this.clock = clock;
        this.batch = new TransactionTemplate(transactionManager);
    }

    @Scheduled(cron = "${beefcare.jobs.retention-cron:0 0 2 * * *}", zone = FarmTimeZones.SCHEDULER_ZONE)
    public void purgeExpired() {
        Result result = purge();
        if (result.total() > 0) {
            LOG.info(
                "JOB-08 removed {} account links, cleared {} invitation links, deleted {} cash report snapshots, {} rejected webhook records, {} outbox events, {} idempotency records, {} email delivery jobs and {} bank evidence jobs",
                result.accountLinks(),
                result.invitationLinks(),
                result.snapshots(),
                result.webhookRejections(),
                result.outboxEvents(),
                result.idempotencyRecords(),
                result.emailDeliveryJobs(),
                result.bankEvidenceJobs()
            );
        }
    }

    /** One complete run; returns the counts it logged. */
    public Result purge() {
        Instant now = clock.now();
        Instant linkCutoff = now.minus(LINK_GRACE);
        Instant technicalCutoff = now.minus(TECHNICAL_RETENTION);
        int links = inBatches("account links", page -> accountLinks.findIdsExpiredBefore(linkCutoff, page), accountLinks::deleteByIdIn);
        int invitationLinks = inBatches("invitation links", page -> invitations.findIdsWithLinkExpiredBefore(linkCutoff, page), invitations::clearLinks);
        int reports = inBatches("cash report snapshots", page -> snapshots.findIdsExpiredAt(now, page), snapshots::deleteByIdIn);
        int rejections = inBatches("rejected webhook records", page -> webhookRejections.findIdsReceivedBefore(technicalCutoff, page),
            webhookRejections::deleteByIdIn);
        int publishedOutbox = inBatches("published outbox events", page -> outboxEvents.findIdsPublishedBefore(technicalCutoff, page),
            outboxEvents::deleteByIdIn);
        int idempotency = inBatches("idempotency records", page -> idempotencyRecords.findIdsCreatedBefore(technicalCutoff, page),
            idempotencyRecords::deleteByIdIn);
        int emails = inBatches("email delivery jobs", page -> emailJobs.findTerminalIdsWithoutEventKeyCreatedBefore(technicalCutoff, page),
            emailJobs::deleteByIdIn);
        int bankJobs = inBatches("bank evidence jobs", page -> bankEvidenceJobs.findTerminalIdsCompletedBefore(technicalCutoff, page),
            bankEvidenceJobs::deleteByIdIn);
        return new Result(links, invitationLinks, reports, rejections, publishedOutbox, idempotency, emails, bankJobs);
    }

    private int inBatches(String label, Function<Pageable, List<Long>> nextIds, ToIntFunction<List<Long>> apply) {
        int total = 0;
        for (int round = 0; round < MAX_BATCHES_PER_STEP; round++) {
            Integer done;
            try {
                done = batch.execute(status -> {
                    List<Long> ids = nextIds.apply(PageRequest.of(0, BATCH_SIZE));
                    return ids.isEmpty() ? 0 : apply.applyAsInt(ids);
                });
            } catch (RuntimeException failure) {
                LOG.error("JOB-08 batch of {} failed; it is retried at the next run", label, failure);
                return total;
            }
            if (done == null || done == 0) return total;
            total += done;
            if (done < BATCH_SIZE) return total;
        }
        return total;
    }

    public record Result(
        int accountLinks,
        int invitationLinks,
        int snapshots,
        int webhookRejections,
        int outboxEvents,
        int idempotencyRecords,
        int emailDeliveryJobs,
        int bankEvidenceJobs
    ) {
        int total() {
            return accountLinks
                + invitationLinks
                + snapshots
                + webhookRejections
                + outboxEvents
                + idempotencyRecords
                + emailDeliveryJobs
                + bankEvidenceJobs;
        }
    }
}
