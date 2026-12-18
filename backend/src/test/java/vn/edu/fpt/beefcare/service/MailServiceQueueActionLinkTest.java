package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import vn.edu.fpt.beefcare.domain.EmailDeliveryJob;
import vn.edu.fpt.beefcare.repository.EmailDeliveryJobRepository;

class MailServiceQueueActionLinkTest {

    private final EmailDeliveryJobRepository jobs = mock(EmailDeliveryJobRepository.class);
    private final MailService mail = new MailService(null, null, null, null, null, jobs, null);

    @Test
    void utcid01_queuesInvitation() {
        assertPendingJob("FARM_INVITATION", "INVITATION");
    }

    @Test
    void utcid02_queuesEmailVerification() {
        assertPendingJob("VERIFY_EMAIL", "ACCOUNT_LINK");
    }

    @Test
    void utcid03_queuesPasswordReset() {
        assertPendingJob("RESET_PASSWORD", "ACCOUNT_LINK");
    }

    @Test
    void utcid04_rejectsUnsupportedTemplateBeforeSaving() {
        assertThatIllegalArgumentException().isThrownBy(() -> queue("UNKNOWN", "INVITATION"));
        verifyNoInteractions(jobs);
    }

    private void assertPendingJob(String template, String source) {
        queue(template, source);

        var saved = ArgumentCaptor.forClass(EmailDeliveryJob.class);
        verify(jobs).save(saved.capture());
        verifyNoMoreInteractions(jobs);
        assertThat(saved.getValue()).satisfies(job -> {
            assertThat(job.getStatus()).isEqualTo("PENDING");
            assertThat(job.getRecipient()).isEqualTo("owner@example.test");
            assertThat(job.getTemplateKey()).isEqualTo(template);
            assertThat(job.getLinkSource()).isEqualTo(source);
            assertThat(job.getLinkSourceId()).isEqualTo(91L);
            assertThat(job.getDisplayName()).isEqualTo("Test Owner");
            assertThat(job.getContextName()).isEqualTo("Farm A");
            assertThat(job.getContextRole()).isEqualTo("OWNER");
        });
    }

    private void queue(String template, String source) {
        mail.queueActionLink("owner@example.test", template, source, 91L, "Test Owner", "Farm A", "OWNER");
    }
}
