package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.*;
import vn.edu.fpt.beefcare.service.dto.FarmDashboardDtos.DashboardRequest;
import vn.edu.fpt.beefcare.service.dto.FarmDashboardDtos.DashboardView;

class FarmDashboardScopeTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);
    private static final LocalDate FROM = LocalDate.of(2026, 10, 1);
    private static final LocalDate TO = FROM.plusDays(30);
    private final EntityManager em = mock(EntityManager.class);
    private final FarmAccessService access = mock(FarmAccessService.class);
    private final FarmClock clock = new FarmClock(Clock.fixed(Instant.parse("2026-11-26T05:00:00Z"), FarmTimeZones.OFFSET));
    private final FarmDashboardService service = new FarmDashboardService(em, access, clock, new ObjectMapper());

    @BeforeEach
    void farm() {
        var farm = new Farm();
        farm.setId(12L);
        farm.setName("Farm A");
        farm.setServiceStatus("ACTIVE");
        when(access.require(12L, FarmAction.VIEW_REPORTS)).thenReturn(new FarmContext(farm, null, FarmRole.OWNER));
        when(em.createQuery(anyString(), any(Class.class))).thenAnswer(call -> mock(TypedQuery.class, RETURNS_SELF));
    }

    @Test void utcid01_countsOnlyActiveCattleOfTheRequestedFarm() {
        var selected = LongStream.rangeClosed(1, 10).mapToObj(id -> animal(id, LifeStage.ADULT)).toList();
        var activeQuery = cattle(selected);

        var dashboard = dashboard();

        assertThat(dashboard.activeCattle()).isEqualTo(10);
        assertThat(indicator(dashboard, "M01").get("count")).isEqualTo(10);
        verify(activeQuery).setParameter("farm", 12L);
        verify(activeQuery).setParameter("status", HerdStatus.ACTIVE);
    }

    @Test void utcid02_weanedCalfClassificationTakesPriorityOverSirePurpose() {
        var calf = animal(1L, LifeStage.WEANED_CALF);
        var purpose = new ProductionPurpose();
        purpose.setPurposeType(PurposeType.SIRE);
        calf.setPurpose(purpose);
        cattle(List.of(calf));

        var byGroup = (Map<?, ?>) indicator(dashboard(), "M05").get("byHerdGroup");
        assertThat(byGroup.get("CALVES")).isEqualTo(1L);
        assertThat(byGroup.get("BREEDING_BULLS")).isEqualTo(0L);
    }

    @Test void utcid03_calculatesOneKgPerDayForThirtyDays() {
        weights(30, 330);
        assertAdg(1, "1");
    }

    @Test void utcid04_includesFourteenDaySampleAtTheThreshold() {
        weights(14, 314);
        assertAdg(1, "1");
    }

    @Test void utcid05_excludesThirteenDaySample() {
        weights(13, 313);
        assertAdg(0, null);
    }

    @Test void utcid06_filtersIndicatorsByPenAndKeepsAllFarmActiveTotal() {
        var first = animal(1, LifeStage.ADULT);
        var second = animal(2, LifeStage.ADULT);
        cattle(List.of(first, second));
        rows(PenAssignment.class, "a.toDate is null order by", List.of(assignment(first, 21), assignment(second, 22)));

        var result = service.dashboard(12L, request(FROM, TO, 21L));

        assertThat(result.activeCattle()).isEqualTo(2);
        assertThat(indicator(result, "M01").get("count")).isEqualTo(1);
    }

    @Test void utcid07_defaultsToThirtyDaysAndReturnsNoGrowthForEmptyHerd() {
        cattle(List.of());
        var result = service.dashboard(12L, request(null, null, null));
        assertThat(result.activeCattle()).isZero();
        assertThat(indicator(result, "M06").get("sampleCount")).isEqualTo(0);
        assertThat(indicator(result, "M06").get("averageKgPerDay")).isNull();

        // With an empty herd the query cannot run. Repeat the default input with one active animal to observe bindings.
        cattle(List.of(animal(1, LifeStage.ADULT)));
        var growthQuery = rows(Growth.class, "g.checkDate between", List.of());
        service.dashboard(12L, request(null, null, null));
        verify(growthQuery).setParameter("from", TODAY.minusDays(29));
        verify(growthQuery).setParameter("to", TODAY);
    }

    @Test void utcid08_rejectsReversedPeriod() {
        rejects(FROM.plusMonths(1), TO, MessageCodes.COM_10, 400, "field", "period");
    }

    @Test void utcid09_rejectsPeriodBeyondTwentyFourMonths() {
        rejects(FROM.minusYears(2), FROM.plusDays(1), MessageCodes.COM_10, 422, "maximumMonths", 24);
    }

    @Test void utcid10_deniesTechnicianWithoutReportsPermission() {
        when(access.require(12L, FarmAction.VIEW_REPORTS)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));
        rejects(FROM, TO, MessageCodes.COM_01, 403, null, null);
    }

    @Test void defaultsTheReportingPeriodWhenTheRequestIsNull() {
        cattle(List.of(animal(1, LifeStage.ADULT)));
        var growthQuery = rows(Growth.class, "g.checkDate between", List.of());

        var result = service.dashboard(12L, null);

        assertThat(result.activeCattle()).isEqualTo(1);
        verify(growthQuery).setParameter("from", TODAY.minusDays(29));
        verify(growthQuery).setParameter("to", TODAY);
    }

    @Test void countsAnimalsUnderTreatmentAndOnWithdrawalSeparately() {
        var treated = animal(1, LifeStage.ADULT);
        var monitored = animal(2, LifeStage.ADULT);
        var healthy = animal(3, LifeStage.ADULT);
        cattle(List.of(treated, monitored, healthy));
        rows(Object[].class, "count(h) from HealthCase", List.of(new Object[] {1L, 1L}, new Object[] {2L, 1L}));
        rows(Object[].class, "count(distinct h.id)", List.<Object[]>of(new Object[] {1L, 1L}));
        rows(Object[].class, "max(t.withdrawalEndDate)", List.of(
            new Object[] {1L, TODAY}, new Object[] {2L, TODAY.minusDays(1)}));

        var health = indicator(dashboard(), "M02");

        assertThat(health.get("attentionCount")).isEqualTo(2L);
        assertThat(health.get("underTreatment")).isEqualTo(1L);
        assertThat(health.get("activeWithdrawal")).isEqualTo(1L);
    }

    @Test void countsOverdueWeighingFromTheLastWeightOrTheEntryDate() {
        var alreadyOverdue = animal(1, LifeStage.ADULT);
        var newlyDue = animal(2, LifeStage.ADULT);
        var neverWeighed = animal(3, LifeStage.ADULT);
        cattle(List.of(alreadyOverdue, newlyDue, neverWeighed));
        var parameters = new FarmParameterVersion();
        parameters.setParameterValues("{\"WEIGHING_INTERVAL_DAYS\":14}");
        rows(FarmParameterVersion.class, "p.effectiveFrom<=:date", List.of(parameters));
        rows(Growth.class, "g.weightKg is not null order by", List.of(
            weight(alreadyOverdue, TODAY.minusDays(15), 300), weight(newlyDue, TODAY.minusDays(14), 310)));
        rows(Object[].class, "min(e.entryDate)", List.<Object[]>of(new Object[] {3L, TODAY.minusDays(16)}));

        assertThat(indicator(dashboard(), "M07").get("overdueCount")).isEqualTo(2L);
    }

    private void rejects(LocalDate from, LocalDate to, String code, int status, String parameter, Object value) {
        assertThatThrownBy(() -> service.dashboard(12L, request(from, to, null))).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus().value()).isEqualTo(status);
            if (parameter != null) assertThat(error.getParams()).containsEntry(parameter, value);
        });
        verifyNoInteractions(em);
    }

    private void weights(int days, int endKg) {
        var animal = animal(1, LifeStage.ADULT);
        cattle(List.of(animal));
        rows(Growth.class, "g.checkDate between", List.of(weight(animal, FROM, 300), weight(animal, FROM.plusDays(days), endKg)));
    }

    private void assertAdg(int count, String kg) {
        var row = indicator(dashboard(), "M06");
        assertThat(row.get("sampleCount")).isEqualTo(count);
        var result = (BigDecimal) row.get("averageKgPerDay");
        if (kg == null) assertThat(result).isNull();
        else assertThat(result).isEqualByComparingTo(kg);
    }

    private DashboardView dashboard() {
        return service.dashboard(12L, request(FROM, TO, null));
    }

    private TypedQuery<Cattle> cattle(List<Cattle> list) {
        return rows(Cattle.class, "c.herdStatus=:status", list);
    }

    @SuppressWarnings("unchecked")
    private <T> TypedQuery<T> rows(Class<T> type, String jpql, List<T> result) {
        TypedQuery<T> query = mock(TypedQuery.class, RETURNS_SELF);
        when(query.getResultList()).thenReturn(result);
        when(em.createQuery(contains(jpql), eq(type))).thenReturn(query);
        return query;
    }

    private static Map<?, ?> indicator(DashboardView view, String key) {
        return (Map<?, ?>) view.indicators().get(key);
    }

    private static DashboardRequest request(LocalDate from, LocalDate to, Long pen) {
        return new DashboardRequest(from, to, pen, null, null);
    }

    private static Cattle animal(long id, LifeStage stage) {
        var cattle = new Cattle();
        cattle.setId(id);
        cattle.setHerdStatus(HerdStatus.ACTIVE);
        cattle.setLifeStage(stage);
        cattle.setSex(Sex.MALE);
        return cattle;
    }

    private static Growth weight(Cattle animal, LocalDate day, int kg) {
        var growth = new Growth();
        growth.setCattle(animal);
        growth.setCheckDate(day);
        growth.setWeightKg(BigDecimal.valueOf(kg));
        growth.setStatus("VALID");
        return growth;
    }

    private static PenAssignment assignment(Cattle cattle, long penId) {
        var pen = new Pen();
        pen.setId(penId);
        var assignment = new PenAssignment();
        assignment.setCattle(cattle);
        assignment.setPen(pen);
        assignment.setFromDate(FROM);
        return assignment;
    }
}
