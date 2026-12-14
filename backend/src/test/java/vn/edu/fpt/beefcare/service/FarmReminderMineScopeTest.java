package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.Reminder;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.repository.ReminderRepository;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.FeedReminderView;

class FarmReminderMineScopeTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);
    private static final Instant NOW = Instant.parse("2026-11-26T05:00:00Z");
    private final FarmAccessService access = mock(FarmAccessService.class);
    private final ReminderRepository reminders = mock(ReminderRepository.class);
    private final FeedManagementService feeds = mock(FeedManagementService.class);
    private final EntityManager em = mock(EntityManager.class);
    private final FarmReminderQueryService service = new FarmReminderQueryService(
        access, reminders, feeds, new FarmClock(Clock.fixed(NOW, FarmTimeZones.OFFSET)), em, new ObjectMapper()
    );

    @Test
    void utcid01_marksYesterdaysActiveWeighingReminderOverdue() {
        grant(FarmRole.OWNER);
        rows(reminder("REM-01", TODAY.minusDays(1), "ACTIVE"));

        assertThat(service.mine(12L)).singleElement().satisfies(row -> {
            assertThat(row.ruleType()).isEqualTo("REM-01");
            assertThat(row.urgency()).isEqualTo("OVERDUE");
        });
    }

    @Test
    void utcid02_usesFarmDayForAnInstantStillOnYesterdaysUtcDate() {
        grant(FarmRole.OWNER);
        var row = reminder("REM-01", TODAY, "ACTIVE");
        row.setDueTime(Instant.parse("2026-11-25T17:05:00Z"));
        rows(row);

        assertThat(service.mine(12L)).singleElement().satisfies(view -> assertThat(view.urgency()).isEqualTo("TODAY"));
    }

    @Test
    void utcid03_includesReminderDueOnSeventhDay() {
        grant(FarmRole.OWNER);
        rows(reminder("REM-01", TODAY.plusDays(7), "ACTIVE"));

        assertThat(service.mine(12L)).singleElement().satisfies(row -> assertThat(row.urgency()).isEqualTo("UPCOMING"));
    }

    @Test
    void utcid04_excludesReminderDueOnEighthDay() {
        grant(FarmRole.OWNER);
        rows(reminder("REM-01", TODAY.plusDays(8), "ACTIVE"));
        assertThat(service.mine(12L)).isEmpty();
    }

    @Test
    void utcid05_highlightsPendingCalfReminderAfterFourDays() {
        grant(FarmRole.OWNER);
        var row = reminder("REM-09", TODAY.minusDays(4), "ACTIVE");
        row.setDueTime(NOW.minus(4, ChronoUnit.DAYS));
        row.setSourceType("CALF_OUTCOME");
        rows(row);

        assertThat(service.mine(12L)).singleElement().satisfies(view -> assertThat(view.highlighted()).isTrue());
    }

    @Test
    void utcid06_confirmsCalvingBasisFromPregnancyEpisode() {
        grant(FarmRole.OWNER);
        var row = reminder("REM-05", TODAY, "ACTIVE");
        row.setSourceType("PREGNANCY_EPISODE");
        rows(row);

        assertThat(service.mine(12L)).singleElement().satisfies(view -> assertThat(view.basisLabel()).isEqualTo("CONFIRMED"));
    }

    @Test
    void utcid07_technicianSeesFeedingReminderButNotLowStock() {
        grant(FarmRole.TECHNICIAN);
        when(feeds.feedReminders(12L)).thenReturn(List.of(
            new FeedReminderView("REM-10", 99L, 99L, null, "TA-01", "Low stock", NOW, "ACTIVE"),
            new FeedReminderView("REM-11", 82L, null, 21L, "A-01", "Feeding session not recorded", NOW, "ACTIVE")
        ));

        assertThat(service.mine(12L)).extracting(FarmReminderQueryService.ReminderView::ruleType).containsExactly("REM-11");
    }

    @Test
    void utcid08_excludesResolvedReminder() {
        grant(FarmRole.OWNER);
        rows(reminder("REM-01", TODAY, "RESOLVED"));
        assertThat(service.mine(12L)).isEmpty();
    }

    @Test
    void utcid09_deniesFarmAccessBeforeQueryingSources() {
        when(access.require(12L, FarmAction.VIEW_CATTLE)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));

        assertThatThrownBy(() -> service.mine(12L)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(MessageCodes.COM_01);
            assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        });
        verifyNoInteractions(reminders, feeds, em);
    }

    private void grant(FarmRole role) {
        var farm = new Farm();
        farm.setId(12L);
        when(access.require(12L, FarmAction.VIEW_CATTLE)).thenReturn(new FarmContext(farm, null, role));
        when(em.createQuery(anyString(), any(Class.class))).thenAnswer(call -> mock(TypedQuery.class, RETURNS_SELF));
    }

    private void rows(Reminder... stored) {
        when(reminders.findAllByFarm_IdOrderByDueTimeAscIdAsc(12L)).thenReturn(List.of(stored));
    }

    private static Reminder reminder(String rule, LocalDate due, String status) {
        var reminder = new Reminder();
        reminder.setId(71L);
        reminder.setRuleType(rule);
        reminder.setDueTime(due.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
        reminder.setStatus(status);
        return reminder;
    }
}
