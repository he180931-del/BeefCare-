package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.ServiceIntegrationTest;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Breed;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.HealthCase;
import vn.edu.fpt.beefcare.domain.HealthObservation;
import vn.edu.fpt.beefcare.domain.Pen;
import vn.edu.fpt.beefcare.domain.PenAssignment;
import vn.edu.fpt.beefcare.domain.PregnancyEpisode;
import vn.edu.fpt.beefcare.domain.ProductionPurpose;
import vn.edu.fpt.beefcare.domain.Reminder;
import vn.edu.fpt.beefcare.domain.ScheduledDose;
import vn.edu.fpt.beefcare.domain.Treatment;
import vn.edu.fpt.beefcare.domain.Vaccination;
import vn.edu.fpt.beefcare.domain.enumeration.AssignmentSource;
import vn.edu.fpt.beefcare.domain.enumeration.ExitLineStatus;
import vn.edu.fpt.beefcare.domain.enumeration.ExitVoucherStatus;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.enumeration.HerdStatus;
import vn.edu.fpt.beefcare.domain.enumeration.LifeStage;
import vn.edu.fpt.beefcare.domain.enumeration.PurposeType;
import vn.edu.fpt.beefcare.domain.enumeration.Sex;
import vn.edu.fpt.beefcare.service.dto.CareDtos;
import vn.edu.fpt.beefcare.service.dto.CattleDtos;
import vn.edu.fpt.beefcare.support.DomainTestSupport;

/**
 * Verifies exact parity between the batch-loaded read paths (Cattle list, Vaccination schedules/history,
 * and cattle-scoped Reminders) and the canonical single-entity read paths on real H2 + Liquibase schema.
 */
@ServiceIntegrationTest
@Transactional
class CattleVaccinationBatchParityTest extends DomainTestSupport {

    @Autowired
    CattleProfileService cattleProfiles;

    @Autowired
    FarmReminderQueryService reminderQueries;

    @Autowired
    VaccinationCommandService vaccination;

    @Autowired
    CareCatalogueCommandService catalogue;

    @Autowired
    CareReadService careReads;

    Farm farm;
    AppUser owner;
    AppUser manager;
    Breed breed;
    ProductionPurpose breeding;
    ProductionPurpose fattening;
    Pen penA;
    CareDtos.CatalogueItem vaccine;

    @BeforeEach
    void setUpFarm() {
        farm = farm();
        owner = memberWithRole(farm, FarmRole.OWNER);
        manager = memberWithRole(farm, FarmRole.MANAGER);
        breed = breed(farm);
        breeding = purpose(farm, PurposeType.BREEDING);
        fattening = purpose(farm, PurposeType.FATTENING);
        penA = pen(farm, "PA" + next(), 20);
        clock.set(TODAY.atTime(10, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toInstant());
        actAs(manager);
        vaccine = catalogue.saveVaccine(
            farm.getId(),
            null,
            key(),
            new CareDtos.VaccineCommand(null, "FMD" + next(), "LMLM", "Lở mồm long móng", "Navetco", "2 ml", "SC", 21, 6, true)
        );
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private void assignOpenPen(Cattle cow, Pen pen) {
        PenAssignment pa = new PenAssignment();
        pa.setFarm(farm);
        pa.setCattle(cow);
        pa.setPen(pen);
        pa.setFromDate(TODAY.minusDays(15));
        pa.setSource(AssignmentSource.HERD_ENTRY);
        pa.setMovedBy(manager);
        pa.setRecordedAt(clock.instant());
        save(pa);
    }

    @Test
    void cattleListBatchProjectionMatchesSingleCattleGetAcrossRichStates() {
        Cattle cowA = cattle(farm, breed, breeding, Sex.FEMALE, LifeStage.ADULT);
        Cattle cowB = cattle(farm, breed, fattening, Sex.MALE, LifeStage.YOUNG_STOCK);
        Cattle cowC = cattle(farm, breed, fattening, Sex.MALE, LifeStage.ADULT);
        cowC.setHerdStatus(HerdStatus.EXITED);
        cowC.setExitDate(TODAY.minusDays(1));
        save(cowC);

        assignOpenPen(cowA, penA);
        assignOpenPen(cowB, penA);

        // Weights for ADG + latest weight
        weight(cowA, TODAY.minusDays(30), "310.00");
        weight(cowA, TODAY.minusDays(2), "340.00");
        weight(cowB, TODAY.minusDays(5), "220.00");

        // Cow A: open pregnancy + open health case + valid treatment with withdrawal
        PregnancyEpisode ep = new PregnancyEpisode();
        ep.setCattle(cowA);
        ep.setParity(1);
        ep.setStatus("OPEN");
        ep.setExpectedCalvingDate(TODAY.plusDays(90));
        ep.setExpectedBasis("CONFIRMED");
        save(ep);

        HealthCase hc = new HealthCase();
        hc.setCattle(cowA);
        hc.setOpenedDate(TODAY.minusDays(3));
        hc.setStatus("OPEN");
        hc.setCaseCode("HC-" + next());
        hc.setIsSuspectedContagious(true);
        save(hc);

        Treatment tr = new Treatment();
        tr.setHealthCase(hc);
        tr.setTreatmentTime(clock.instant().minusSeconds(3600));
        tr.setEntryTime(clock.instant());
        tr.setTreatmentDetail("Kháng sinh");
        tr.setDose("10 ml");
        tr.setRoute("IM");
        tr.setWithdrawalPeriod("14 ngày");
        tr.setWithdrawalEndDate(TODAY.plusDays(14));
        tr.setResult("ONGOING");
        tr.setStatus("VALID");
        tr.setUpdatedAt(clock.instant());
        save(tr);

        // Cow B: overdue scheduled dose, then pending exit
        var sched = vaccination.createSchedule(
            farm.getId(),
            key(),
            new CareDtos.CreateVaccinationSchedule("LMLM Batch", vaccine.id(), TODAY, 1, 1, null, List.of(cowB.getId()))
        );
        ScheduledDose dose = em.createQuery("select d from ScheduledDose d where d.schedule.id = :id", ScheduledDose.class)
            .setParameter("id", sched.id())
            .getSingleResult();
        dose.setDueDate(TODAY.minusDays(2));
        dose.setStatus("PENDING");

        var exitVoucher = exitVoucher(farm, manager, partner(farm, manager, false, true), 0L, 0L, ExitVoucherStatus.PENDING);
        exitLine(exitVoucher, cowB, 1, ExitLineStatus.PENDING);

        em.flush();
        em.clear();

        CattleDtos.Page page = cattleProfiles.list(farm.getId(), null, "ALL", null, null, null, null, null, null, null, 0, 25, null, null);
        assertThat(page.total()).isEqualTo(3);
        assertThat(page.counts()).containsEntry("ACTIVE", 2L).containsEntry("EXITED", 1L);

        Map<Long, CattleDtos.Profile> listed = page.items().stream().collect(Collectors.toMap(CattleDtos.Profile::id, Function.identity()));
        for (Cattle cow : List.of(cowA, cowB, cowC)) {
            CattleDtos.Profile expected = cattleProfiles.get(farm.getId(), cow.getId());
            CattleDtos.Profile actual = listed.get(cow.getId());
            assertThat(actual).isNotNull();
            assertThat(actual.penId()).isEqualTo(expected.penId());
            assertThat(actual.penCode()).isEqualTo(expected.penCode());
            assertThat(actual.penSince()).isEqualTo(expected.penSince());
            if (expected.latestWeightKg() == null) {
                assertThat(actual.latestWeightKg()).isNull();
            } else {
                assertThat(actual.latestWeightKg()).isEqualByComparingTo(expected.latestWeightKg());
            }
            if (expected.adg90() == null) {
                assertThat(actual.adg90()).isNull();
            } else {
                assertThat(actual.adg90()).isEqualByComparingTo(expected.adg90());
            }
            assertThat(actual.healthState()).isEqualTo(expected.healthState());
            assertThat(actual.suspectedContagious()).isEqualTo(expected.suspectedContagious());
            assertThat(actual.withdrawalActive()).isEqualTo(expected.withdrawalActive());
            assertThat(actual.withdrawalEndDate()).isEqualTo(expected.withdrawalEndDate());
            assertThat(actual.vaccinationOverdue()).isEqualTo(expected.vaccinationOverdue());
            assertThat(actual.reproductiveStatus()).isEqualTo(expected.reproductiveStatus());
            assertThat(actual.expectedCalvingDate()).isEqualTo(expected.expectedCalvingDate());
            assertThat(actual.expectedBasis()).isEqualTo(expected.expectedBasis());
            assertThat(actual.breedingEligible()).isEqualTo(expected.breedingEligible());
            assertThat(actual.failedBreedingConditions()).isEqualTo(expected.failedBreedingConditions());
            assertThat(actual.weightBasis()).isEqualTo(expected.weightBasis());
            assertThat(actual.latestWeightDate()).isEqualTo(expected.latestWeightDate());
            assertThat(actual.latestBcs()).isEqualTo(expected.latestBcs());
            assertThat(actual.exitPending()).isEqualTo(expected.exitPending());
            assertThat(actual.herdGroup()).isEqualTo(expected.herdGroup());
            // Detail-only fields stay null on the list projection (identical to projection(..., detail=false)).
            assertThat(actual.canUpdate()).isNull();
        }

        // Verify filtered list queries still work with batch path
        CattleDtos.Page withdrawalOnly = cattleProfiles.list(
            farm.getId(), null, "ACTIVE", null, null, null, null, null, "MEAT_WITHDRAWAL", null, 0, 25, null, true
        );
        assertThat(withdrawalOnly.items()).extracting(CattleDtos.Profile::id).containsExactly(cowA.getId());
    }

    @Test
    void farmRemindersForCattleReturnsOnlyTargetCattleRemindersAndEnforcesFarmScope() {
        Cattle cowA = cattle(farm, breed, breeding, Sex.FEMALE, LifeStage.ADULT);
        Cattle cowB = cattle(farm, breed, fattening, Sex.MALE, LifeStage.YOUNG_STOCK);

        Reminder remA = new Reminder();
        remA.setFarm(farm);
        remA.setCattle(cowA);
        remA.setRuleType("REM-06");
        remA.setSourceRecord("Dose A");
        remA.setSourceType("SCHEDULED_DOSE");
        remA.setSourceId("1001");
        remA.setRuleKey("REM-06:A:" + next());
        remA.setDueTime(TODAY.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
        remA.setStatus("ACTIVE");
        save(remA);

        Reminder remB = new Reminder();
        remB.setFarm(farm);
        remB.setCattle(cowB);
        remB.setRuleType("REM-06");
        remB.setSourceRecord("Dose B");
        remB.setSourceType("SCHEDULED_DOSE");
        remB.setSourceId("1002");
        remB.setRuleKey("REM-06:B:" + next());
        remB.setDueTime(TODAY.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
        remB.setStatus("ACTIVE");
        save(remB);

        em.flush();
        em.clear();

        List<FarmReminderQueryService.ReminderView> forA = reminderQueries.forCattle(farm.getId(), cowA.getId());
        assertThat(forA).isNotEmpty();
        assertThat(forA).allSatisfy(row -> assertThat(row.cattleId()).isEqualTo(cowA.getId()));
        assertThat(forA).extracting(FarmReminderQueryService.ReminderView::sourceId).contains("1001").doesNotContain("1002");

        // Cross-farm isolation: manager of farm A cannot query another farm's reminders
        Farm otherFarm = farm();
        assertThatThrownBy(() -> reminderQueries.forCattle(otherFarm.getId(), cowA.getId()))
            .isInstanceOf(DomainException.class);
    }

    @Test
    void vaccinationSchedulesAndHistoryBatchLoadTargetCodesAndReactionCases() {
        Cattle cowA = cattle(farm, breed, fattening, Sex.MALE, LifeStage.YOUNG_STOCK);
        Cattle cowB = cattle(farm, breed, fattening, Sex.MALE, LifeStage.YOUNG_STOCK);
        assignOpenPen(cowA, penA);
        assignOpenPen(cowB, penA);

        CareDtos.VaccinationScheduleResult created = vaccination.createSchedule(
            farm.getId(),
            key(),
            new CareDtos.CreateVaccinationSchedule(
                "LMLM Pen A",
                vaccine.id(),
                TODAY,
                1,
                1,
                null,
                List.of(),
                List.of(penA.getId()),
                List.of(),
                List.of(),
                List.of(cowB.getId())
            )
        );
        assertThat(created.targetCount()).isEqualTo(1);

        Long vaccA = vaccination.record(
            farm.getId(),
            key(),
            new CareDtos.RecordVaccinations(
                vaccine.id(),
                "ON_FARM",
                null,
                clock.instant().minusSeconds(1800),
                null,
                "2 ml",
                "SC",
                21,
                "Manager",
                List.of(new CareDtos.VaccinationAnimal(cowA.getId(), null, null))
            )
        ).vaccinationIds().get(0);

        Long vaccB = vaccination.record(
            farm.getId(),
            key(),
            new CareDtos.RecordVaccinations(
                vaccine.id(),
                "ON_FARM",
                null,
                clock.instant().minusSeconds(900),
                null,
                "2 ml",
                "SC",
                21,
                "Manager",
                List.of(new CareDtos.VaccinationAnimal(cowB.getId(), null, null))
            )
        ).vaccinationIds().get(0);

        // Attach a post-vaccination reaction observation linking vaccB -> HealthCase
        HealthCase reactionCase = new HealthCase();
        reactionCase.setCattle(cowB);
        reactionCase.setOpenedDate(TODAY);
        reactionCase.setStatus("OPEN");
        reactionCase.setCaseCode("HC-REACT-" + next());
        reactionCase.setIsSuspectedContagious(false);
        save(reactionCase);

        HealthObservation obs = new HealthObservation();
        obs.setHealthCase(reactionCase);
        obs.setVaccination(em.find(Vaccination.class, vaccB));
        obs.setObservedTime(clock.instant());
        obs.setEntryTime(clock.instant());
        obs.setSignsProgress("Sưng nhẹ chỗ tiêm");
        obs.setStatus("VALID");
        obs.setUpdatedAt(clock.instant());
        save(obs);

        em.flush();
        em.clear();

        List<CareDtos.VaccinationScheduleView> views = vaccination.schedules(farm.getId());
        assertThat(views).singleElement().satisfies(view -> {
            assertThat(view.id()).isEqualTo(created.id());
            assertThat(view.vaccineName()).isEqualTo("LMLM");
            assertThat(view.doses()).hasSize(1);
            assertThat(view.target().penCodes()).containsExactly(penA.getCode());
            assertThat(view.target().excludedCattleCodes()).containsExactly(cowB.getDisplayCode());
        });

        List<CareDtos.VaccinationHistoryRow> cowBHistory = careReads.vaccinationHistory(
            farm.getId(), null, null, null, null, null, cowB.getId()
        );
        assertThat(cowBHistory).singleElement().satisfies(row -> {
            assertThat(row.id()).isEqualTo(vaccB);
            assertThat(row.reactionCaseId()).isEqualTo(reactionCase.getId());
            assertThat(row.reactionCaseCode()).isEqualTo(reactionCase.getCaseCode());
        });

        List<CareDtos.VaccinationHistoryRow> cowAHistory = careReads.vaccinationHistory(
            farm.getId(), null, null, null, null, null, cowA.getId()
        );
        assertThat(cowAHistory).singleElement().satisfies(row -> {
            assertThat(row.id()).isEqualTo(vaccA);
            assertThat(row.reactionCaseId()).isNull();
            assertThat(row.reactionCaseCode()).isNull();
        });
    }
}
