package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.*;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Notification;
import vn.edu.fpt.beefcare.repository.NotificationRepository;

@ExtendWith(MockitoExtension.class)
class NotificationDeliveryScopeTest {

    @Mock NotificationRepository repository;
    @Mock FarmClock clock;
    @InjectMocks NotificationService service;

    @Test
    void utcid01_createsNoticeForRecipientAndEvent() {
        saveReturnsNotice();
        AppUser user = recipient(31L);

        var created = notify(user, "SUPPORT", "event-501");

        assertThat(created.getEventKey()).isEqualTo("event-501");
        assertThat(created.getTargetId()).isEqualTo(82L);
        assertThat(created.getRecipient()).isSameAs(user);
        verify(repository).saveAndFlush(created);
    }

    @Test
    void utcid02_reusesExistingNoticeForTheSameRecipient() {
        var existing = existingForRecipient31();

        assertThat(notify(existing.getRecipient(), "SUPPORT", "event-501")).isSameAs(existing);
        assertThat(existing.getId()).isEqualTo(301L);
        verify(repository, never()).saveAndFlush(any(Notification.class));
    }

    @Test
    void utcid03_sharedEventKeyDoesNotDeduplicateAcrossRecipients() {
        lenient().when(repository.findByEventKeyAndRecipient_Id("event-501", 31L)).thenReturn(Optional.of(noticeFor31()));
        saveReturnsNotice();
        AppUser user = recipient(32L);

        var created = notify(user, "SUPPORT", "event-501");

        assertThat(created.getEventKey()).isEqualTo("event-501");
        assertThat(created.getRecipient()).isSameAs(user);
        verify(repository).findByEventKeyAndRecipient_Id("event-501", 32L);
        verify(repository).saveAndFlush(created);
    }

    @Test
    void utcid04_rejectsEmptyEventKeyBeforePersistence() {
        assertThatIllegalArgumentException().isThrownBy(() -> notify(recipient(31L), "SUPPORT", ""));
        verifyNoInteractions(repository);
    }

    @Test
    void utcid05_rejectsCategoryOverFortyCharactersBeforePersistence() {
        assertThatIllegalArgumentException().isThrownBy(() -> notify(recipient(31L), "A".repeat(41), "event-501"));
        verifyNoInteractions(repository);
    }

    private void saveReturnsNotice() {
        when(repository.saveAndFlush(any(Notification.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private Notification existingForRecipient31() {
        var notice = noticeFor31();
        when(repository.findByEventKeyAndRecipient_Id("event-501", 31L)).thenReturn(Optional.of(notice));
        return notice;
    }

    private static Notification noticeFor31() {
        var notice = new Notification();
        notice.setId(301L);
        notice.setRecipient(recipient(31L));
        notice.setEventKey("event-501");
        return notice;
    }

    private Notification notify(AppUser user, String category, String eventKey) {
        return service.notify(user, category, "SUPPORT_TICKET", 82L, "Ticket updated", null, eventKey);
    }

    private static AppUser recipient(long id) {
        var user = new AppUser();
        user.setId(id);
        return user;
    }
}
