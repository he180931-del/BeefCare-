package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import vn.edu.fpt.beefcare.domain.Treatment;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "HealthCmdSvc.correctTreatment" – UC-FE10-05 Correct Treatment. */
class HealthCorrectTreatmentUnitTest extends HealthTestBase {

    Long treated() {
        var c = open(sick);
        return health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 3, 30, null)).id();
    }

    CareDtos.CorrectTreatment change(Integer version, String reason, String dose, Integer course, Integer withdrawal) {
        return new CareDtos.CorrectTreatment(version, reason, null, null, dose, null, course, withdrawal, null, null, null);
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectTreatment.withdrawalDays = 35
     *     CorrectTreatment.reason = Theo hướng dẫn thú y mới
     * Output
     *     RecordStatus.withdrawalBefore = 2026-11-29
     *     RecordStatus.withdrawalAfter = 2026-12-04
     */
    @Test
    void correctTreatmentUTCID01_newWithdrawalMovesTheCattleWithdrawal() {
        Long id = treated();
        var result = health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), "Theo hướng dẫn thú y mới", null, null, 35));
        assertThat(result.withdrawalBefore()).as("correctTreatment UTCID01 is failed").isEqualTo(TODAY.plusDays(32));
        assertThat(result.withdrawalAfter()).as("correctTreatment UTCID01 is failed").isEqualTo(TODAY.plusDays(37));
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectTreatment.dose = 25 ml
     *     CorrectTreatment.reason = null
     * Output
     *     RecordStatus.status = VALID
     */
    @Test
    void correctTreatmentUTCID02_doseIsCorrectedWithoutReason() {
        Long id = treated();
        var result = health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, "25 ml", null, null));
        assertThat(result.status()).as("correctTreatment UTCID02 is failed").isEqualTo("VALID");
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectTreatment.courseDays = 1
     *     CorrectTreatment.withdrawalDays = 0
     * Output
     *     RecordStatus.withdrawalAfter = 2026-10-28
     */
    @Test
    void correctTreatmentUTCID03_withdrawalZeroEndsOnTheLastDoseDay() {
        Long id = treated();
        var result = health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, null, 1, 0));
        assertThat(result.withdrawalAfter()).as("correctTreatment UTCID03 is failed").isEqualTo(TODAY);
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectTreatment.expectedVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void correctTreatmentUTCID04_staleVersionIsRejected() {
        Long id = treated();
        assertDomain("correctTreatment UTCID04", () -> health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id) + 1, null, "25 ml", null, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     T1 is VOIDED.
     * Input
     *     CorrectTreatment.dose = 25 ml
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void correctTreatmentUTCID05_voidedTreatmentCannotBeCorrected() {
        Long id = treated();
        health.voidTreatment(farm.getId(), id, key(), new CareDtos.VoidRecord(treatmentVersion(id), "Ghi nhầm"));
        assertDomain("correctTreatment UTCID05", () -> health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, "25 ml", null, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectTreatment.courseDays = 0
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void correctTreatmentUTCID06_courseZeroIsRejected() {
        Long id = treated();
        assertDomain("correctTreatment UTCID06", () -> health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, null, 0, null)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectTreatment.withdrawalDays = 366
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void correctTreatmentUTCID07_withdrawalAbove365IsRejected() {
        Long id = treated();
        assertDomain("correctTreatment UTCID07", () -> health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, null, null, 366)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager of farm G only.
     * Input
     *     farmId = G
     *     treatmentId = T1
     * Output
     *     exception MSG-COM-08 (404)
     */
    @Test
    void correctTreatmentUTCID08_treatmentOfAnotherFarmIsNotFound() {
        Long id = treated();
        var other = farm();
        actAs(memberWithRole(other, vn.edu.fpt.beefcare.domain.enumeration.FarmRole.MANAGER));
        assertDomain("correctTreatment UTCID08", () -> health.correctTreatment(other.getId(), id, key(), change(1, null, "25 ml", null, null)), MessageCodes.COM_08);
    }

    /**
     * Test Case ID: UTCID09 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectTreatment.courseDays = 31
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void correctTreatmentUTCID09_courseAbove30IsRejected() {
        Long id = treated();
        assertDomain("correctTreatment UTCID09", () -> health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, null, 31, null)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID10 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Medicine PT in use, withdrawal 14 d.
     * Input
     *     CorrectTreatment.medicineId = PT
     * Output
     *     Treatment.medicine = PT
     */
    @Test
    void correctTreatmentUTCID10_medicineIsReplacedByAnotherInUse() {
        Long id = treated();
        var other = medicine(14, true);
        health.correctTreatment(farm.getId(), id, key(), new CareDtos.CorrectTreatment(treatmentVersion(id), null, other.id(), null, null, null, null, null, null, null, null));
        assertThat(em.find(Treatment.class, id).getMedicine().getId()).as("correctTreatment UTCID10 is failed").isEqualTo(other.id());
    }

    /**
     * Test Case ID: UTCID11 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Medicine PX no longer in use.
     * Input
     *     CorrectTreatment.medicineId = PX
     * Output
     *     exception MSG-FE18-08 (422)
     */
    @Test
    void correctTreatmentUTCID11_medicineNoLongerInUseIsRejected() {
        Long id = treated();
        var stopped = medicine(14, false);
        assertDomain("correctTreatment UTCID11", () -> health.correctTreatment(farm.getId(), id, key(),
            new CareDtos.CorrectTreatment(treatmentVersion(id), null, stopped.id(), null, null, null, null, null, null, null, null)), MessageCodes.FE18_08);
    }

    /**
     * Test Case ID: UTCID12 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CorrectTreatment.administeredAt = 11:00 today
     * Output
     *     exception MSG-COM-07 (400)
     */
    @Test
    void correctTreatmentUTCID12_futureAdministeredAtIsRejected() {
        Long id = treated();
        assertDomain("correctTreatment UTCID12", () -> health.correctTreatment(farm.getId(), id, key(),
            new CareDtos.CorrectTreatment(treatmentVersion(id), null, null, NOW.plusSeconds(3600), null, null, null, null, null, null, null)), MessageCodes.COM_07);
    }
}
