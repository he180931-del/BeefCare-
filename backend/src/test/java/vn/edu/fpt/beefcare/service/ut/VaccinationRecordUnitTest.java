package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.Vaccination;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.record" – UC-FE09-04 Record Vaccination. */
class VaccinationRecordUnitTest extends VaccinationTestBase {

    CareDtos.RecordVaccinations onFarm(Integer withdrawal, String dose, List<CareDtos.VaccinationAnimal> animals) {
        return new CareDtos.RecordVaccinations(tht.getId(), "ON_FARM", null, NOW.minusSeconds(600), null, dose, null, withdrawal, "Local Manager", animals);
    }

    List<CareDtos.VaccinationAnimal> animals(int count) {
        return herd.subList(0, count).stream().map(c -> new CareDtos.VaccinationAnimal(c.getId(), null, null)).toList();
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Schedule S1 (2 doses) for C1–C3.
     * Input
     *     RecordVaccinations.source = ON_FARM
     *     RecordVaccinations.animals = dose 1 of C1–C3
     *     RecordVaccinations.administeredAt = 09:50 today
     * Output
     *     VaccinationBatchResult.vaccinatedCount = 3
     *     ScheduledDose.status = DONE
     *     Vaccination.withdrawalEndDate = 2026-11-11
     *     Vaccination.dose = 2 ml
     */
    @Test
    void recordUTCID01_scheduledBatchMarksDosesDoneAndSetsWithdrawal() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        List<CareDtos.VaccinationAnimal> batch = herd.stream().map(c -> {
            var d = dose(s.getId(), c, 1);
            return new CareDtos.VaccinationAnimal(c.getId(), d.getId(), d.getVersion());
        }).toList();
        var result = vaccination.record(farm.getId(), key(), onFarm(null, null, batch));
        assertThat(result.vaccinatedCount()).as("record UTCID01 is failed").isEqualTo(3);
        assertThat(dose(s.getId(), herd.get(0), 1).getStatus()).as("record UTCID01 is failed").isEqualTo("DONE");
        Vaccination saved = vaccinationById(result.vaccinationIds().get(0));
        assertThat(saved.getWithdrawalEndDate()).as("record UTCID01 is failed").isEqualTo(TODAY.plusDays(14));
        assertThat(saved.getDose()).as("record UTCID01 is failed").isEqualTo("2 ml");
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     RecordVaccinations.source = HISTORICAL
     *     RecordVaccinations.vaccinationDate = 2026-08-29
     *     RecordVaccinations.withdrawalDays = 14
     * Output
     *     Vaccination.source = HISTORICAL
     *     Vaccination.withdrawalEndDate = null
     */
    @Test
    void recordUTCID02_historicalRecordHasNoWithdrawal() {
        var result = vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.getId(), "HISTORICAL", TODAY.minusDays(60), null, null, null, null, 14,
            "Thú y xã", animals(1)));
        Vaccination saved = vaccinationById(result.vaccinationIds().get(0));
        assertThat(saved.getSource()).as("record UTCID02 is failed").isEqualTo("HISTORICAL");
        assertThat(saved.getWithdrawalEndDate()).as("record UTCID02 is failed").isNull();
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     RecordVaccinations.withdrawalDays = 365
     * Output
     *     Vaccination.withdrawalEndDate = 2027-10-28
     */
    @Test
    void recordUTCID03_withdrawalOf365DaysIsAccepted() {
        var result = vaccination.record(farm.getId(), key(), onFarm(365, null, animals(1)));
        assertThat(vaccinationById(result.vaccinationIds().get(0)).getWithdrawalEndDate()).as("record UTCID03 is failed").isEqualTo(TODAY.plusDays(365));
    }

    /**
     * Test Case ID: UTCID04 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     Steer C9 is EXITED.
     * Input
     *     RecordVaccinations.animals = C1, C9
     * Output
     *     VaccinationBatchResult.vaccinatedCount = 1
     *     SkippedAnimal.messageCode = MSG-COM-13
     */
    @Test
    void recordUTCID04_exitedCattleIsSkippedAndTheBatchContinues() {
        var gone = exited(steer());
        var animals = List.of(new CareDtos.VaccinationAnimal(herd.get(0).getId(), null, null), new CareDtos.VaccinationAnimal(gone.getId(), null, null));
        var result = vaccination.record(farm.getId(), key(), onFarm(null, null, animals));
        assertThat(result.vaccinatedCount()).as("record UTCID04 is failed").isEqualTo(1);
        assertThat(result.skipped()).as("record UTCID04 is failed").singleElement().satisfies(s -> assertThat(s.messageCode()).as("record UTCID04 is failed").isEqualTo(MessageCodes.COM_13));
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     RecordVaccinations.withdrawalDays = 366
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordUTCID05_withdrawalAbove365IsRejected() {
        assertDomain("record UTCID05", () -> vaccination.record(farm.getId(), key(), onFarm(366, null, animals(1))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     RecordVaccinations.administeredAt = 11:00 today
     * Output
     *     exception MSG-COM-07 (422)
     */
    @Test
    void recordUTCID06_futureTimeIsRejected() {
        assertDomain("record UTCID06", () -> vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.getId(), "ON_FARM", null, NOW.plusSeconds(3600), null, null, null, null,
            "Local Manager", animals(1))), MessageCodes.COM_07);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     RecordVaccinations.animals = empty
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void recordUTCID07_emptyAnimalListIsRejected() {
        assertDomain("record UTCID07", () -> vaccination.record(farm.getId(), key(), onFarm(null, null, List.of())), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     RecordVaccinations.source = IMPORTED
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordUTCID08_unknownSourceIsRejected() {
        assertDomain("record UTCID08", () -> vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.getId(), "IMPORTED", null, NOW, null, null, null, null,
            "Local Manager", animals(1))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Vaccine VX2 is not in use.
     * Input
     *     RecordVaccinations.vaccineId = VX2
     * Output
     *     exception MSG-FE18-08 (422)
     */
    @Test
    void recordUTCID09_vaccineNoLongerInUseIsRejected() {
        var stopped = vaccine(0, false);
        assertDomain("record UTCID09", () -> vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(stopped.getId(), "ON_FARM", null, NOW, null, null, null, null,
            "Local Manager", animals(1))), MessageCodes.FE18_08);
    }

    /**
     * Test Case ID: UTCID10 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     RecordVaccinations.dose = hai ml
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordUTCID10_invalidDoseTextIsRejected() {
        assertDomain("record UTCID10", () -> vaccination.record(farm.getId(), key(), onFarm(null, "hai ml", animals(1))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID11 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     RecordVaccinations.animals = C1
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void recordUTCID11_technicianCannotRecord() {
        actAs(FarmRole.TECHNICIAN);
        assertDomain("record UTCID11", () -> vaccination.record(farm.getId(), key(), onFarm(null, null, animals(1))), MessageCodes.COM_01);
    }

    /**
     * Test Case ID: UTCID12 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     RecordVaccinations.batchNo = 51 characters
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordUTCID12_batchNoAbove50IsRejected() {
        assertDomain("record UTCID12", () -> vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.getId(), "ON_FARM", null, NOW.minusSeconds(600), "L".repeat(51),
            null, null, null, "Local Manager", animals(1))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID13 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     RecordVaccinations.animals = C1, C1
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordUTCID13_sameAnimalTwiceIsRejected() {
        var twice = List.of(new CareDtos.VaccinationAnimal(herd.get(0).getId(), null, null), new CareDtos.VaccinationAnimal(herd.get(0).getId(), null, null));
        assertDomain("record UTCID13", () -> vaccination.record(farm.getId(), key(), onFarm(null, null, twice)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID14 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Schedule S1 (2 doses, 28 d) for C1, C2, C3.
     * Input
     *     VaccinationAnimal.cattleId = C1
     *     VaccinationAnimal.scheduledDoseId = dose 1 of C2
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordUTCID14_doseScheduledForAnotherAnimalIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        var d = dose(s.getId(), herd.get(1), 1);
        var wrong = List.of(new CareDtos.VaccinationAnimal(herd.get(0).getId(), d.getId(), d.getVersion()));
        assertDomain("record UTCID14", () -> vaccination.record(farm.getId(), key(), onFarm(null, null, wrong)), MessageCodes.COM_10);
    }
}
