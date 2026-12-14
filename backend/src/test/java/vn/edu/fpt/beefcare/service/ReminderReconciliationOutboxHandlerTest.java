package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.OutboxEvent;

class ReminderReconciliationOutboxHandlerTest {

    private final ReminderReconciliationService reminders = mock(ReminderReconciliationService.class);
    private final ReminderReconciliationOutboxHandler handler = new ReminderReconciliationOutboxHandler(reminders);

    @Test
    void utcid01_reconcilesAfterReceiptPosting() {
        assertReconciliation("FEED_RECEIPT_POSTED");
    }

    @Test
    void utcid02_reconcilesAfterGrowthRecording() {
        assertReconciliation("GROWTH_RECORDED");
    }

    @Test
    void utcid03_reconcilesAfterFeedingCorrection() {
        assertReconciliation("FEEDING_CORRECTED");
    }

    @Test
    void utcid04_rejectsUnsupportedEvents() {
        assertRejected(event("UNKNOWN", 12L));
    }

    @Test
    void utcid05_rejectsMissingFarmId() {
        assertRejected(event("FEED_RECEIPT_POSTED", null));
    }

    @Test
    void utcid06_rejectsMissingEvent() {
        assertRejected(null);
    }

    private void assertReconciliation(String eventType) {
        handler.handle(event(eventType, 12L));

        verify(reminders).reconcileFarm(12L);
        verifyNoMoreInteractions(reminders);
    }

    private void assertRejected(OutboxEvent event) {
        assertThatIllegalArgumentException().isThrownBy(() -> handler.handle(event));
        verifyNoInteractions(reminders);
    }

    private static OutboxEvent event(String type, Long farmId) {
        var event = new OutboxEvent();
        event.setEventType(type);
        event.setFarmId(farmId);
        return event;
    }
}
