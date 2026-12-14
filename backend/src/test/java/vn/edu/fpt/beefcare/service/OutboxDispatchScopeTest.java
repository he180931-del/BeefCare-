package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.edu.fpt.beefcare.domain.OutboxEvent;
import vn.edu.fpt.beefcare.repository.OutboxEventRepository;

class OutboxDispatchScopeTest {

    private static final String TYPE = "FARM_REMINDER_SOURCE_CHANGED";
    private final OutboxEventRepository events = mock(OutboxEventRepository.class);
    private final OutboxEventHandler handler = mock(OutboxEventHandler.class);

    @Test
    void utcid01_marksSuccessfullyHandledEventPublished() throws Exception {
        var event = dueEvent();
        claimAndReload(event);

        dispatch(handler);

        verify(handler).handle(event);
        assertThat(event.getPublishedAt()).isNotNull();
        assertThat(event.getClaimedUntil()).isNull();
        assertThat(event.getLastError()).isNull();
    }

    @Test
    void utcid02_schedulesRetryAndReleasesLeaseAfterFailure() throws Exception {
        var event = dueEvent();
        var originallyAvailable = event.getAvailableAt();
        claimAndReload(event);
        doThrow(new IllegalStateException("Simulated handler failure")).when(handler).handle(event);

        dispatch(handler);

        verify(handler).handle(event);
        assertThat(event.getPublishedAt()).isNull();
        assertThat(event.getClaimedUntil()).isNull();
        assertThat(event.getLastError()).isEqualTo("IllegalStateException");
        assertThat(event.getAvailableAt()).isAfter(originallyAvailable);
    }

    @Test
    void utcid03_doesNotClaimUnhandledEvents() throws Exception {
        when(events.findDueEventTypes(any())).thenReturn(List.of("UNKNOWN"));

        dispatch(handler);

        verify(events, never()).claim(any(), any(), any());
        verify(events, never()).findDueByEventTypeIn(any(), any(), any());
        verify(handler, never()).handle(any());
    }

    @Test
    void utcid04_doesNotDispatchAnEventClaimedByAnotherWorker() throws Exception {
        var event = dueEvent();
        Instant lease = event.getClaimedUntil();

        dispatch(handler);

        verify(events).claim(eq(501L), any(), any());
        verify(handler, never()).handle(any());
        assertThat(event.getClaimedUntil()).isEqualTo(lease);
    }

    @Test
    void utcid05_marksMultipleMatchingHandlersAsRetryableConfigurationError() throws Exception {
        var event = dueEvent();
        var second = mock(OutboxEventHandler.class);
        when(second.supports(TYPE)).thenReturn(true);
        when(events.findById(501L)).thenReturn(Optional.of(event));

        dispatch(handler, second);

        verify(handler, never()).handle(any());
        verify(second, never()).handle(any());
        verify(events, never()).claim(any(), any(), any());
        assertThat(event.getPublishedAt()).isNull();
        assertThat(event.getLastError()).isEqualTo("IllegalStateException");
    }

    private void dispatch(OutboxEventHandler... handlers) {
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        new OutboxService(events, new ObjectMapper(), List.of(handlers), transactions).dispatchDueEvents();
    }

    private OutboxEvent dueEvent() {
        var event = new OutboxEvent();
        ReflectionTestUtils.setField(event, "id", 501L);
        event.setEventType(TYPE);
        event.setAvailableAt(Instant.now().minusSeconds(60));
        event.setClaimedUntil(Instant.now().plusSeconds(120));
        event.setLastError("Previous failure");
        when(handler.supports(TYPE)).thenReturn(true);
        when(events.findDueEventTypes(any())).thenReturn(List.of(TYPE));
        when(events.findDueByEventTypeIn(eq(List.of(TYPE)), any(Instant.class), any(Pageable.class))).thenReturn(List.of(event));
        return event;
    }

    private void claimAndReload(OutboxEvent event) {
        when(events.claim(eq(501L), any(), any())).thenReturn(1);
        when(events.findById(501L)).thenReturn(Optional.of(event));
    }
}
