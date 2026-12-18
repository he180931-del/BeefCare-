package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Notification;
import vn.edu.fpt.beefcare.repository.NotificationRepository;
import vn.edu.fpt.beefcare.repository.PaymentRepository;

@ExtendWith(MockitoExtension.class)
class NotificationInboxScopeTest {

    @Mock NotificationRepository repository;
    @Mock FarmAccessService access;
    @Mock NotificationTargetAccessService targetAccess;
    @Mock PaymentRepository payments;
    @InjectMocks NotificationService service;
    private final AppUser recipient = new AppUser();

    @BeforeEach
    void currentRecipient() {
        recipient.setId(31L);
        when(access.currentActiveUser()).thenReturn(recipient);
    }

    @Test
    void utcid01_keepsUnreadAuthorizedPaymentAndFiltersRevokedTarget() {
        var allowed = notice(301, "PAYMENT", 1);
        var revoked = notice(302, "PAYMENT", 2);
        inbox(allowed, revoked);
        authorize(allowed);
        farm(1L, 12L);

        assertThat(service.mine()).singleElement().satisfies(row -> {
            assertThat(row.id()).isEqualTo(301L);
            assertThat(row.farmId()).isEqualTo(12L);
            assertThat(row.readTime()).isNull();
        });
        verify(targetAccess).canOpen(recipient, revoked);
        verify(payments, never()).findRequestFarmById(2L);
    }

    @Test
    void utcid02_keepsTheReadTimestampAndPaymentFarm() {
        var payment = notice(301, "PAYMENT", 2);
        var readAt = Instant.parse("2026-11-26T03:00:00Z");
        payment.setReadTime(readAt);
        inbox(payment);
        authorize(payment);
        farm(2L, 13L);

        assertThat(service.mine()).singleElement().satisfies(row -> {
            assertThat(row.farmId()).isEqualTo(13L);
            assertThat(row.readTime()).isEqualTo(readAt);
        });
    }

    @Test
    void utcid03_supportNoticesHaveNoPaymentFarm() {
        var support = notice(301, "SUPPORT_TICKET", 82);
        inbox(support);
        authorize(support);

        assertThat(service.mine()).singleElement().satisfies(row -> {
            assertThat(row.targetType()).isEqualTo("SUPPORT_TICKET");
            assertThat(row.farmId()).isNull();
        });
        verifyNoInteractions(payments);
    }

    @Test
    void utcid04_hidesTheOnlyNoticeWhenTargetAccessIsRevoked() {
        var revoked = notice(301, "SUPPORT_TICKET", 82);
        inbox(revoked);

        assertThat(service.mine()).isEmpty();
        verify(targetAccess).canOpen(recipient, revoked);
    }

    @Test
    void utcid05_returnsEmptyInboxWithoutTargetLookups() {
        inbox();

        assertThat(service.mine()).isEmpty();
        verifyNoInteractions(targetAccess, payments);
    }

    private void inbox(Notification... rows) {
        when(repository.findAllByRecipient_IdOrderByCreatedTimeDescIdDesc(31L)).thenReturn(List.of(rows));
    }

    private void authorize(Notification notice) {
        when(targetAccess.canOpen(recipient, notice)).thenReturn(true);
    }

    private void farm(long paymentId, long farmId) {
        var payment = mock(PaymentRepository.RequestFarm.class);
        when(payment.getFarmId()).thenReturn(farmId);
        when(payments.findRequestFarmById(paymentId)).thenReturn(Optional.of(payment));
    }

    private Notification notice(long id, String type, long target) {
        var notice = new Notification();
        notice.setId(id);
        notice.setRecipient(recipient);
        notice.setTargetType(type);
        notice.setTargetId(target);
        return notice;
    }
}
