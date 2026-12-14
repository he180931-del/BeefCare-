package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.HerdStatus;
import vn.edu.fpt.beefcare.repository.PenAssignmentRepository;
import vn.edu.fpt.beefcare.repository.ReminderRepository;

class ReminderReconciliationServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-29T12:00:00Z");
    private static final String WEIGHING_SOURCE = "CATTLE:21:WEIGHT:101:P7";
    private static final String WEIGHING_KEY = "12:REM-01:CATTLE:" + WEIGHING_SOURCE;
    private final EntityManager em = mock(EntityManager.class);
    private final ReminderRepository reminders = mock(ReminderRepository.class);
    private final FarmClock clock = mock(FarmClock.class);
    private final Farm farm = new Farm();
    private final Cattle cattle = new Cattle();
    private final ReminderReconciliationService service = new ReminderReconciliationService(
        em, reminders, mock(PenAssignmentRepository.class), mock(ReceptionCriteriaService.class), clock, new ObjectMapper()
    );

    @Test
    void utcid01_createsReminderThirtyDaysFromWeightDate() {
        activeFarm();
        activeAnimalWithWeighingInterval();
        latestWeight(101L, "2026-10-01");

        service.reconcileFarm(12L);

        Reminder created = savedReminder();
        assertThat(created.getRuleKey()).isEqualTo(WEIGHING_KEY);
        assertThat(created.getDueTime().atZone(FarmTimeZones.OFFSET).toLocalDate()).isEqualTo(LocalDate.parse("2026-10-31"));
        assertThat(created.getParameterSnapshot()).contains("\"id\":7", "\"WEIGHING_INTERVAL_DAYS\":30");
    }

    @Test
    void utcid02_reusesMatchingReminder() {
        activeFarm();
        activeAnimalWithWeighingInterval();
        latestWeight(101L, "2026-10-01");
        Reminder existing = activeReminder("REM-01", "CATTLE", WEIGHING_SOURCE);
        when(reminders.findByRuleKey(WEIGHING_KEY)).thenReturn(Optional.of(existing));
        when(reminders.findAllByFarm_IdOrderByDueTimeAscIdAsc(12L)).thenReturn(List.of(existing));

        service.reconcileFarm(12L);

        assertThat(existing.getDueTime().atZone(FarmTimeZones.OFFSET).toLocalDate()).isEqualTo(LocalDate.parse("2026-10-31"));
        assertThat(existing.getStatus()).isEqualTo("ACTIVE");
        verify(reminders, never()).save(any());
    }

    @Test
    void utcid03_resolvesOldReminderWhenAValidWeightReplacesItsSource() {
        activeFarm();
        activeAnimalWithWeighingInterval();
        latestWeight(102L, "2026-10-25");
        Reminder old = activeReminder("REM-01", "CATTLE", WEIGHING_SOURCE);
        when(reminders.findAllByFarm_IdOrderByDueTimeAscIdAsc(12L)).thenReturn(List.of(old));

        service.reconcileFarm(12L);

        assertThat(old.getStatus()).isEqualTo("RESOLVED");
        Reminder replacement = savedReminder();
        assertThat(replacement.getSourceId()).isEqualTo("CATTLE:21:WEIGHT:102:P7");
        assertThat(replacement.getDueTime().atZone(FarmTimeZones.OFFSET).toLocalDate()).isEqualTo(LocalDate.parse("2026-11-24"));
    }

    @Test
    void utcid04_omitsWeighingReminderWithoutInterval() {
        activeFarm();
        activeAnimal();
        latestWeight(101L, "2026-10-01");

        service.reconcileFarm(12L);

        verify(reminders, never()).save(any());
    }

    @Test
    void utcid05_createsActiveReminderForZeroStock() {
        activeFarm();
        rows(FeedItem.class, List.of(feedAt(0)));

        service.reconcileFarm(12L);

        assertThat(savedReminder()).satisfies(reminder -> {
            assertThat(reminder.getRuleType()).isEqualTo("REM-10");
            assertThat(reminder.getSourceId()).isEqualTo("FEED_ITEM:99");
            assertThat(reminder.getStatus()).isEqualTo("ACTIVE");
            assertThat(reminder.getDueTime()).isEqualTo(NOW);
        });
    }

    @Test
    void utcid06_resolvesStockReminderAfterReplenishment() {
        activeFarm();
        FeedItem replenished = feedAt(60);
        rows(FeedItem.class, List.of(replenished));
        when(em.find(FeedItem.class, 99L)).thenReturn(replenished);
        Reminder existing = activeReminder("REM-10", "FEED_ITEM", "FEED_ITEM:99");
        when(reminders.findAllByFarm_IdOrderByDueTimeAscIdAsc(12L)).thenReturn(List.of(existing));

        service.reconcileFarm(12L);

        assertThat(existing.getStatus()).isEqualTo("RESOLVED");
        verify(reminders, never()).save(any());
    }

    @Test
    void utcid07_ignoresAnAbsentFarm() {
        service.reconcileFarm(99L);

        verify(em).find(Farm.class, 99L, LockModeType.PESSIMISTIC_WRITE);
        verifyNoMoreInteractions(em);
        verifyNoInteractions(reminders);
    }

    private void activeFarm() {
        ReflectionTestUtils.setField(farm, "id", 12L);
        when(em.find(Farm.class, 12L, LockModeType.PESSIMISTIC_WRITE)).thenReturn(farm);
        when(clock.now()).thenReturn(NOW);
        when(clock.zone()).thenReturn(FarmTimeZones.OFFSET);
        when(em.createQuery(anyString(), any(Class.class))).thenAnswer(invocation -> mock(TypedQuery.class, RETURNS_SELF));
    }

    private void activeAnimal() {
        cattle.setId(21L);
        cattle.setHerdStatus(HerdStatus.ACTIVE);
        rows(Cattle.class, List.of(cattle));
    }

    private void activeAnimalWithWeighingInterval() {
        activeAnimal();
        var parameter = new FarmParameterVersion();
        ReflectionTestUtils.setField(parameter, "id", 7L);
        parameter.setVersionNo(1);
        parameter.setParameterValues("{\"WEIGHING_INTERVAL_DAYS\":30}");
        rows(FarmParameterVersion.class, List.of(parameter));
    }

    private void latestWeight(long id, String day) {
        rows(Object[].class, List.<Object[]>of(new Object[] { id, LocalDate.parse(day) }));
    }

    @SuppressWarnings("unchecked")
    private <T> void rows(Class<T> type, List<T> values) {
        TypedQuery<T> query = mock(TypedQuery.class, RETURNS_SELF);
        when(query.getResultList()).thenReturn(values);
        when(em.createQuery(anyString(), eq(type))).thenReturn(query);
    }

    private Reminder savedReminder() {
        var captor = ArgumentCaptor.forClass(Reminder.class);
        verify(reminders).save(captor.capture());
        return captor.getValue();
    }

    private Reminder activeReminder(String rule, String sourceType, String sourceId) {
        var reminder = new Reminder();
        reminder.setRuleType(rule);
        reminder.setSourceType(sourceType);
        reminder.setSourceId(sourceId);
        reminder.setRuleKey("12:" + rule + ":" + sourceType + ":" + sourceId);
        reminder.setStatus("ACTIVE");
        if ("CATTLE".equals(sourceType)) reminder.setCattle(cattle);
        return reminder;
    }

    private FeedItem feedAt(int kg) {
        var feed = new FeedItem();
        feed.setId(99L);
        feed.setAvailable(true);
        feed.setMinimumStockKg(BigDecimal.valueOf(50));
        feed.setOnHandKg(BigDecimal.valueOf(kg));
        return feed;
    }
}
