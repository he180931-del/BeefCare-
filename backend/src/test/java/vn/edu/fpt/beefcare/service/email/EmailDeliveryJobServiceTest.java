package vn.edu.fpt.beefcare.service.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import vn.edu.fpt.beefcare.domain.EmailDeliveryJob;
import vn.edu.fpt.beefcare.domain.FarmInvitation;
import vn.edu.fpt.beefcare.repository.EmailDeliveryJobRepository;
import vn.edu.fpt.beefcare.repository.FarmInvitationRepository;
import vn.edu.fpt.beefcare.service.FarmClock;

class EmailDeliveryJobServiceTest {

    private static final long JOB_ID = 72L;
    private static final long INVITATION_ID = 91L;
    private static final String RECIPIENT = "owner@example.test";
    private final Instant now = Instant.now();
    private final EmailDeliveryJobRepository jobs = mock(EmailDeliveryJobRepository.class);
    private final FarmInvitationRepository invitations = mock(FarmInvitationRepository.class);
    private final ActionLinkSigner signer = mock(ActionLinkSigner.class);
    private final EmailDelivery provider = mock(EmailDelivery.class);
    private final SpringTemplateEngine templates = mock(SpringTemplateEngine.class);
    private final FarmClock clock = mock(FarmClock.class);
    private final EmailDeliveryJobService service = new EmailDeliveryJobService(
        jobs, null, invitations, null, null, null, null, null, null, signer, provider, templates,
        transactionManager(), clock, "https://app.example.test", "https://api.example.test"
    );

    @Test
    void utcid01_sendsClaimedInvitationAndClearsLease() {
        EmailDeliveryJob job = dueJob(now.minus(1, ChronoUnit.HOURS), true);
        validInvitation();

        service.dispatchDueJobs();

        verify(provider).deliver(argThat(message -> RECIPIENT.equals(message.to())));
        verifyNoMoreInteractions(provider);
        assertThat(job.getStatus()).isEqualTo("SENT");
        assertThat(job.getLeaseUntil()).isNull();
        assertThat(job.getSentAt()).isNotNull();
    }

    @Test
    void utcid02_retriesTransientFailureAndClearsLease() {
        EmailDeliveryJob job = dueJob(now.minus(1, ChronoUnit.HOURS), true);
        Instant originalAvailability = job.getAvailableAt();
        validInvitation();
        doThrow(new IllegalStateException("Temporary provider outage")).when(provider).deliver(any());

        service.dispatchDueJobs();

        verify(provider).deliver(any());
        verifyNoMoreInteractions(provider);
        assertThat(job.getStatus()).isEqualTo("PENDING");
        assertThat(job.getLeaseUntil()).isNull();
        assertThat(job.getAvailableAt()).isAfter(originalAvailability);
    }

    @Test
    void utcid03_neverSendsAfterRetryDeadline() {
        EmailDeliveryJob job = dueJob(now.minus(25, ChronoUnit.HOURS), true);

        service.dispatchDueJobs();

        verifyNoInteractions(invitations, provider);
        assertThat(job.getStatus()).isEqualTo("FAILED");
        assertThat(job.getLeaseUntil()).isNull();
    }

    @Test
    void utcid04_cancelsJobForExpiredInvitation() {
        EmailDeliveryJob job = dueJob(now.minus(1, ChronoUnit.HOURS), true);
        invitation(now.minusSeconds(1));

        service.dispatchDueJobs();

        verify(invitations).findById(INVITATION_ID);
        verifyNoInteractions(provider);
        assertThat(job.getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void utcid05_doesNotSendAJobAnotherWorkerHasLeased() {
        EmailDeliveryJob job = dueJob(now.minus(1, ChronoUnit.HOURS), false);
        Instant existingLease = job.getLeaseUntil();

        service.dispatchDueJobs();

        verify(jobs).claim(eq(JOB_ID), any(), any());
        verify(jobs, never()).findById(any());
        verifyNoInteractions(provider);
        assertThat(job.getStatus()).isEqualTo("PENDING");
        assertThat(job.getLeaseUntil()).isEqualTo(existingLease);
    }

    private EmailDeliveryJob dueJob(Instant createdAt, boolean claimable) {
        var job = new EmailDeliveryJob();
        ReflectionTestUtils.setField(job, "id", JOB_ID);
        job.setCreatedAt(createdAt);
        job.setAvailableAt(now.minusSeconds(60));
        job.setLeaseUntil(now.plusSeconds(120));
        job.setRecipient(RECIPIENT);
        job.setSubject("Farm invitation");
        job.setTemplateKey("FARM_INVITATION");
        job.setLinkSource("INVITATION");
        job.setLinkSourceId(INVITATION_ID);
        job.setStatus("PENDING");
        job.setAttempts(1);
        when(jobs.findByStatusAndAvailableAtLessThanEqualOrderByCreatedAtAsc(eq("PENDING"), any(), eq(PageRequest.of(0, 25))))
            .thenReturn(List.of(job));
        when(jobs.claim(eq(JOB_ID), any(), any())).thenReturn(claimable ? 1 : 0);
        if (claimable) when(jobs.findById(JOB_ID)).thenReturn(Optional.of(job));
        return job;
    }

    private void invitation(Instant expiresAt) {
        var invitation = new FarmInvitation();
        invitation.setId(INVITATION_ID);
        invitation.setInvitedEmail(RECIPIENT);
        invitation.setStatus("PENDING");
        invitation.setExpiresAt(expiresAt);
        invitation.setTokenNonce("test-nonce");
        invitation.setTokenHash("test-hash");
        when(clock.now()).thenReturn(now);
        when(invitations.findById(INVITATION_ID)).thenReturn(Optional.of(invitation));
    }

    private void validInvitation() {
        invitation(now.plus(1, ChronoUnit.DAYS));
        when(signer.bearer("FARM_INVITATION", INVITATION_ID, "test-nonce")).thenReturn("test-token");
        when(signer.matchesHash("test-token", "test-hash")).thenReturn(true);
        when(templates.process(eq("mail/srs/action"), any(Context.class))).thenReturn("<p>Farm invitation</p>");
    }

    private static PlatformTransactionManager transactionManager() {
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        return manager;
    }
}
