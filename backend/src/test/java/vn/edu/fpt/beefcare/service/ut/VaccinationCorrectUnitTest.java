package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.Vaccination;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.correct" – UC-FE09-06 Correct Vaccination Record. */
class VaccinationCorrectUnitTest extends VaccinationTestBase {

    Long given() {
        return give(herd.get(0), null).vaccinationIds().get(0);
    }

    CareDtos.CorrectVaccination change(Integer version, String dose, Integer withdrawal, String reason) {
        return new CareDtos.CorrectVaccination(version, null, null, null, null, dose, null, null, reason, withdrawal);
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectVaccination.dose = 3 ml
     *     CorrectVaccination.reason = Ghi sai liều
     * Output
     *     VaccinationResult.corrected = true
     *     Vaccination.dose = 3 ml
     */
    @Test
    void correctUTCID01_doseIsCorrectedAndMarked() {
        Long id = given();
        var result = vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), "3 ml", null, "Ghi sai liều"));
        assertThat(result.corrected()).as("correct UTCID01 is failed").isTrue();
        assertThat(em.find(Vaccination.class, id).getDose()).as("correct UTCID01 is failed").isEqualTo("3 ml");
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectVaccination.withdrawalDays = 21
     * Output
     *     VaccinationResult.withdrawalEndDate = 2026-11-18
     */
    @Test
    void correctUTCID02_newWithdrawalMovesTheEndDate() {
        Long id = given();
        var result = vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), null, 21, null));
        assertThat(result.withdrawalEndDate()).as("correct UTCID02 is failed").isEqualTo(TODAY.plusDays(21));
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectVaccination.withdrawalDays = 0
     * Output
     *     VaccinationResult.withdrawalEndDate = null
     */
    @Test
    void correctUTCID03_withdrawalZeroClearsTheEndDate() {
        Long id = given();
        var result = vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), null, 0, null));
        assertThat(result.withdrawalEndDate()).as("correct UTCID03 is failed").isNull();
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectVaccination.expectedVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void correctUTCID04_staleVersionIsRejected() {
        Long id = given();
        assertDomain("correct UTCID04", () -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id) + 1, "3 ml", null, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     V1 is VOIDED.
     * Input
     *     CorrectVaccination.dose = 3 ml
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void correctUTCID05_voidedRecordCannotBeCorrected() {
        Long id = given();
        vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), "Ghi nhầm"));
        assertDomain("correct UTCID05", () -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), "3 ml", null, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectVaccination.dose = 0 ml
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void correctUTCID06_invalidDoseIsRejected() {
        Long id = given();
        assertDomain("correct UTCID06", () -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), "0 ml", null, null)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectVaccination.withdrawalDays = 366
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void correctUTCID07_withdrawalAbove365IsRejected() {
        Long id = given();
        assertDomain("correct UTCID07", () -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), null, 366, null)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectVaccination.reason = 501 characters
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void correctUTCID08_reasonAbove500IsRejected() {
        Long id = given();
        assertDomain("correct UTCID08", () -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), "3 ml", null, "x".repeat(501))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     CorrectVaccination.dose = 3 ml
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void correctUTCID09_technicianCannotCorrect() {
        Long id = given();
        actAs(technician);
        assertDomain("correct UTCID09", () -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), "3 ml", null, null)), MessageCodes.COM_01);
    }

    /**
     * Test Case ID: UTCID10 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Vaccine VY in use, withdrawal 7 d.
     * Input
     *     CorrectVaccination.vaccineId = VY
     * Output
     *     Vaccination.vaccine = VY
     */
    @Test
    void correctUTCID10_vaccineIsReplacedByAnotherInUse() {
        Long id = given();
        var other = vaccine(7, true);
        vaccination.correct(farm.getId(), id, key(), new CareDtos.CorrectVaccination(vaccinationVersion(id), other.id(), null, null, null, null, null, null, null));
        assertThat(em.find(Vaccination.class, id).getVaccine().getId()).as("correct UTCID10 is failed").isEqualTo(other.id());
    }

    /**
     * Test Case ID: UTCID11 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Vaccine VZ no longer in use.
     * Input
     *     CorrectVaccination.vaccineId = VZ
     * Output
     *     exception MSG-FE18-08 (422)
     */
    @Test
    void correctUTCID11_vaccineNoLongerInUseIsRejected() {
        Long id = given();
        var stopped = vaccine(7, false);
        assertDomain("correct UTCID11", () -> vaccination.correct(farm.getId(), id, key(),
            new CareDtos.CorrectVaccination(vaccinationVersion(id), stopped.id(), null, null, null, null, null, null, null)), MessageCodes.FE18_08);
    }

    /**
     * Test Case ID: UTCID12 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectVaccination.administeredAt = 11:00 today
     * Output
     *     exception MSG-COM-07 (400)
     */
    @Test
    void correctUTCID12_futureAdministeredAtIsRejected() {
        Long id = given();
        assertDomain("correct UTCID12", () -> vaccination.correct(farm.getId(), id, key(),
            new CareDtos.CorrectVaccination(vaccinationVersion(id), null, null, NOW.plusSeconds(3600), null, null, null, null, null)), MessageCodes.COM_07);
    }

    /**
     * Test Case ID: UTCID13 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     C1 has a HISTORICAL record dated 2026-08-29.
     * Input
     *     CorrectVaccination.withdrawalDays = 7
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void correctUTCID13_historicalRecordRejectsWithdrawal() {
        Long id = vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.id(), "HISTORICAL", TODAY.minusDays(60), null, null, null, null, null,
            "Thú y xã", java.util.List.of(new CareDtos.VaccinationAnimal(herd.get(0).getId(), null, null)))).vaccinationIds().get(0);
        assertDomain("correct UTCID13", () -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), null, 7, null)), MessageCodes.COM_10);
    }
}
