package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.*;
import vn.edu.fpt.beefcare.service.dto.FarmDashboardDtos.ReportRequest;
import vn.edu.fpt.beefcare.service.dto.FarmDashboardDtos.ReportView;

class FarmReportScopeTest {

    private static final LocalDate FROM = LocalDate.of(2026, 10, 1);
    private static final LocalDate TO = FROM.plusDays(30);
    private final EntityManager em = mock(EntityManager.class);
    private final FarmAccessService access = mock(FarmAccessService.class);
    private final Farm farm = new Farm();
    private final FarmClock clock = new FarmClock(Clock.fixed(Instant.parse("2026-11-26T05:00:00Z"), FarmTimeZones.OFFSET));
    private final FarmReportService service = new FarmReportService(em, access, clock);

    @BeforeEach
    void allowFarmReports() {
        farm.setId(12L);
        when(access.require(12L, FarmAction.VIEW_REPORTS)).thenReturn(new FarmContext(farm, null, FarmRole.OWNER));
        when(em.createQuery(anyString(), any(Class.class))).thenAnswer(call -> mock(TypedQuery.class, RETURNS_SELF));
    }

    @Test void utcid01_herdCountsAnimalPresentAtEndAndExcludesExitedAnimal() {
        var present = animal(1);
        var exited = animal(2);
        exited.setExitDate(TO.minusDays(1));
        cattle(List.of(present, exited));
        entryDates(FROM.minusDays(10));

        assertSummary(report("RPT-01"), "RPT-01", "headAtEnd", 1L);
    }

    @Test void utcid02_herdIsEmptyWhenNoAnimalQualifiesAtPeriodEnd() {
        var late = animal(1);
        cattle(List.of(late));
        entryDates(TO.plusDays(1));

        assertSummary(report("RPT-01"), "RPT-01", "headAtEnd", 0L);
    }

    @Test void utcid03_growthSummarizesWeightsAndDailyGain() {
        var animal = animal(1);
        rows(Growth.class, "g.checkDate between", List.of(weight(animal, FROM, 300), weight(animal, TO, 330)));

        var report = report("RPT-02");

        assertSummary(report, "RPT-02", "validWeighings", 2);
        assertThat((BigDecimal) report.summary().get("averageGroupWeightKg")).isEqualByComparingTo("315");
        assertThat((BigDecimal) report.summary().get("averageADGKgPerDay")).isEqualByComparingTo("1");
    }

    @Test void utcid04_countsScheduledDosesAndValidOnFarmVaccinations() {
        var animal = animal(1);
        var schedule = new VaccinationSchedule();
        schedule.setScheduleName("October plan");
        rows(ScheduledDose.class, "d.dueDate between", List.of(dose(animal, schedule, FROM.plusDays(1)), dose(animal, schedule, TO)));
        var vaccine = new Vaccine();
        vaccine.setName("Test vaccine");
        var shot = new Vaccination();
        shot.setCattle(animal);
        shot.setVaccine(vaccine);
        shot.setVaccinationDate(FROM.plusDays(1));
        shot.setStatus("VALID");
        shot.setSource("ON_FARM");
        rows(Vaccination.class, "upper(v.source)='ON_FARM'", List.of(shot));

        var report = report("RPT-03");
        assertSummary(report, "RPT-03", "doses", 2);
        assertThat(report.summary()).containsEntry("onFarmVaccinations", 1);
    }

    @Test void utcid05_countsOpenedCaseAndTwoTreatments() {
        var health = new HealthCase();
        health.setOpenedDate(FROM);
        health.setCattle(animal(1));
        rows(HealthCase.class, "h.openedDate between", List.of(health));
        rows(Treatment.class, "t.treatmentTime>=:from", List.of(treatment(health, 1), treatment(health, 2)));

        var report = report("RPT-04");
        assertSummary(report, "RPT-04", "openedCases", 1);
        assertThat(report.summary()).containsEntry("treatments", 2);
    }

    @Test void utcid06_excludesInconclusiveResultFromConceptionDenominator() {
        var cattle = animal(1);
        var breedings = new ArrayList<ReproductionEvent>();
        var checks = new ArrayList<ReproductionEvent>();
        var results = List.of("PREGNANT", "PREGNANT", "NOT_PREGNANT", "INCONCLUSIVE");
        for (int i = 0; i < results.size(); i++) {
            var breeding = reproduction(i + 1, cattle, "BREEDING", i + 1);
            var check = reproduction(i + 11, cattle, "PREGNANCY_CHECK", i + 20);
            check.setLinkedEvent(breeding);
            check.setResult(results.get(i));
            breedings.add(breeding);
            checks.add(check);
        }
        rows(ReproductionEvent.class, "upper(e.type)='BREEDING'", breedings);
        rows(ReproductionEvent.class, "upper(e.type)='PREGNANCY_CHECK'", checks);

        var report = report("RPT-05");

        assertThat(report.reportType()).isEqualTo("RPT-05");
        var metric = (Map<?, ?>) report.summary().get("overallConceptionRate");
        assertThat(metric.get("numerator")).isEqualTo(2L);
        assertThat(metric.get("denominator")).isEqualTo(3L);
        assertThat((BigDecimal) metric.get("value")).isEqualByComparingTo("0.6667");
    }

    @Test void utcid07_withholdsAverageForOnlyTwoCalvingIntervals() {
        var dam = animal(1);
        rows(CalvingEvent.class, "c.birthTime<:until and upper", List.of(
            calving(dam, FROM.minusYears(1)), calving(dam, FROM.plusDays(1)), calving(dam, FROM.plusDays(29))
        ));

        var metric = (Map<?, ?>) report("RPT-05").summary().get("averageCalvingIntervalDays");

        assertThat(metric.get("value")).isNull();
        assertThat(metric.get("n")).isEqualTo(2);
        assertThat(metric.get("status")).isEqualTo("INSUFFICIENT_DATA");
    }

    @Test void utcid08_countsEntriesExitsAndPenMovesSeparately() {
        var cattle = animal(1);
        var entry = new HerdEntry();
        entry.setCattle(cattle);
        entry.setEntryDate(FROM);
        entry.setStatus(EntryLineStatus.VALID);
        var voucher = new HerdExitVoucher();
        voucher.setExitDate(TO);
        voucher.setStatus(ExitVoucherStatus.CONFIRMED);
        var exit = new HerdExit();
        exit.setCattle(cattle);
        exit.setVoucher(voucher);
        exit.setStatus(ExitLineStatus.CONFIRMED);
        rows(HerdEntry.class, "e.entryDate between", List.of(entry));
        rows(HerdExit.class, "e.voucher.exitDate between", List.of(exit));
        rows(PenAssignment.class, "a.source=:source", List.of(move(cattle, "A-01", 2), move(cattle, "A-02", 3)));

        var report = report("RPT-06");

        assertSummary(report, "RPT-06", "entries", 1);
        assertThat(report.summary()).containsEntry("exits", 1).containsEntry("penMoves", 2);
    }

    @Test void utcid09_excludesFatteningAnimalWithNoUsableStartingWeight() {
        var cattle = animal(1);
        cattle(List.of(cattle));
        entryDates(FROM.minusDays(10));
        when(em.find(ProductionPurpose.class, 5L)).thenReturn(cattle.getPurpose());
        rows(Growth.class, "g.cattle.id=:id", List.of(weight(cattle, TO, 330)));

        var report = report("RPT-07");

        assertSummary(report, "RPT-07", "cattleIncluded", 0);
        assertThat(report.summary()).containsEntry("insufficientWeights", 1);
    }

    @Test void utcid10_allowsExactlyTwentyFourMonths() {
        assertSummary(service.report(12L, request("RPT-01", TO.minusMonths(24), TO)), "RPT-01", "headAtEnd", 0L);
    }

    @Test void utcid11_requiresStartDate() {
        rejects(request("RPT-01", null, TO), MessageCodes.COM_06, 400, "field", "reportCriteria");
    }

    @Test void utcid12_rejectsReversedPeriod() {
        rejects(request("RPT-01", TO.plusDays(1), TO), MessageCodes.COM_11, 400, "field", "period");
    }

    @Test void utcid13_rejectsPeriodOneDayBeyondTwentyFourMonths() {
        rejects(request("RPT-01", TO.minusMonths(24).minusDays(1), TO), MessageCodes.COM_10, 422, "maximumMonths", 24);
    }

    @Test void utcid14_rejectsUnknownReportType() {
        rejects(request("RPT-99", FROM, TO), MessageCodes.COM_10, 400, "field", "reportType");
    }

    @Test void utcid15_deniesTechnicianWithoutReportAccess() {
        when(access.require(12L, FarmAction.VIEW_REPORTS)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));
        rejects(request("RPT-01", FROM, TO), MessageCodes.COM_01, 403, null, null);
    }

    private static void assertSummary(ReportView report, String type, String key, Object value) {
        assertThat(report.reportType()).isEqualTo(type);
        assertThat(report.summary()).containsEntry(key, value);
    }

    private void rejects(ReportRequest request, String code, int status, String parameter, Object value) {
        assertThatThrownBy(() -> service.report(12L, request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus().value()).isEqualTo(status);
            if (parameter != null) assertThat(error.getParams()).containsEntry(parameter, value);
        });
        verifyNoInteractions(em);
    }

    private ReportView report(String code) {
        return service.report(12L, request(code, FROM, TO));
    }

    private static ReportRequest request(String code, LocalDate from, LocalDate to) {
        return new ReportRequest(code, from, to, List.of(), List.of(), List.of(), List.of());
    }

    private void cattle(List<Cattle> list) {
        rows(Cattle.class, "c.herdStatus<>:voided", list);
    }

    private void entryDates(LocalDate date) {
        var query = rows(LocalDate.class, "min(e.entryDate)", List.of());
        when(query.getSingleResult()).thenReturn(date);
    }

    @SuppressWarnings("unchecked")
    private <T> TypedQuery<T> rows(Class<T> type, String jpql, List<T> values) {
        TypedQuery<T> query = mock(TypedQuery.class, RETURNS_SELF);
        when(query.getResultList()).thenReturn(values);
        when(em.createQuery(contains(jpql), eq(type))).thenReturn(query);
        return query;
    }

    private Cattle animal(long id) {
        var cattle = new Cattle();
        cattle.setId(id);
        cattle.setFarm(farm);
        cattle.setLifeStage(LifeStage.ADULT);
        var breed = new Breed();
        breed.setName("Test breed");
        cattle.setBreed(breed);
        var purpose = new ProductionPurpose();
        purpose.setId(5L);
        purpose.setName("Fattening");
        purpose.setFarm(farm);
        purpose.setPurposeType(PurposeType.FATTENING);
        cattle.setPurpose(purpose);
        return cattle;
    }

    private static Growth weight(Cattle cattle, LocalDate day, int kg) {
        var record = new Growth();
        record.setCattle(cattle);
        record.setCheckDate(day);
        record.setWeightKg(BigDecimal.valueOf(kg));
        record.setStatus("VALID");
        return record;
    }

    private static ScheduledDose dose(Cattle animal, VaccinationSchedule schedule, LocalDate day) {
        var dose = new ScheduledDose();
        dose.setCattle(animal);
        dose.setSchedule(schedule);
        dose.setDueDate(day);
        dose.setStatus("PLANNED");
        return dose;
    }

    private static Treatment treatment(HealthCase health, int offset) {
        var treatment = new Treatment();
        treatment.setHealthCase(health);
        treatment.setTreatmentTime(atFarmDay(FROM.plusDays(offset)));
        treatment.setStatus("VALID");
        return treatment;
    }

    private static ReproductionEvent reproduction(long id, Cattle cattle, String type, int offset) {
        var event = new ReproductionEvent();
        event.setId(id);
        event.setCattle(cattle);
        event.setType(type);
        event.setEventTime(atFarmDay(FROM.plusDays(offset)));
        event.setStatus("VALID");
        return event;
    }

    private static CalvingEvent calving(Cattle cattle, LocalDate day) {
        var event = new CalvingEvent();
        event.setDam(cattle);
        event.setBirthTime(atFarmDay(day));
        event.setStatus("VALID");
        return event;
    }

    private static PenAssignment move(Cattle cattle, String penCode, int offset) {
        var pen = new Pen();
        pen.setCode(penCode);
        var move = new PenAssignment();
        move.setCattle(cattle);
        move.setPen(pen);
        move.setFromDate(FROM.plusDays(offset));
        move.setSource(AssignmentSource.MOVE);
        return move;
    }

    private static Instant atFarmDay(LocalDate date) {
        return date.atTime(12, 0).atZone(FarmTimeZones.OFFSET).toInstant();
    }
}
