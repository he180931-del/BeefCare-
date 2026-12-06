package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "HealthCmdSvc.recordTreatment" – UC-FE10-04 Record Treatment. */
class HealthTreatmentUnitTest extends HealthTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     TreatmentCommand.dose = 20 ml
     *     TreatmentCommand.courseDays = 3
     *     TreatmentCommand.withdrawalDays = 30
     * Output
     *     TreatmentResult.withdrawalEndDate = 2026-11-29
     *     TreatmentResult.cattleWithdrawalEndDate = 2026-11-29
     *     TreatmentResult.courseDays = 3
     */
    @Test
    void recordTreatmentUTCID01_threeDayCourseSetsWithdrawalEnd() {
        var c = open(sick);
        var result = health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 3, 30, null));
        assertThat(result.withdrawalEndDate()).as("recordTreatment UTCID01 is failed").isEqualTo(TODAY.plusDays(32));
        assertThat(result.cattleWithdrawalEndDate()).as("recordTreatment UTCID01 is failed").isEqualTo(TODAY.plusDays(32));
        assertThat(result.courseDays()).as("recordTreatment UTCID01 is failed").isEqualTo(3);
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     TreatmentCommand.courseDays = null
     *     TreatmentCommand.withdrawalDays = null
     * Output
     *     TreatmentResult.courseDays = 1
     *     TreatmentResult.withdrawalEndDate = 2026-11-27
     */
    @Test
    void recordTreatmentUTCID02_defaultsComeFromTheMedicine() {
        var c = open(sick);
        var result = health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", null, null, null));
        assertThat(result.courseDays()).as("recordTreatment UTCID02 is failed").isEqualTo(1);
        assertThat(result.withdrawalEndDate()).as("recordTreatment UTCID02 is failed").isEqualTo(TODAY.plusDays(30));
    }

    /**
     * Test Case ID: UTCID03 (Normal)
     * Precondition
     *     Caller is Manager.
     *     H1 is CHRONIC.
     * Input
     *     TreatmentCommand.returnToOpen = null
     * Output
     *     TreatmentResult.returnedToOpen = true
     *     TreatmentResult.caseStatus = OPEN
     */
    @Test
    void recordTreatmentUTCID03_treatmentReturnsAChronicCaseToOpen() {
        var c = open(sick);
        health.updateStatus(farm.getId(), c.id(), key(), status(c.id(), "TO_CHRONIC", null, null, null));
        var result = health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 1, 30, null));
        assertThat(result.returnedToOpen()).as("recordTreatment UTCID03 is failed").isTrue();
        assertThat(result.caseStatus()).as("recordTreatment UTCID03 is failed").isEqualTo("OPEN");
    }

    /**
     * Test Case ID: UTCID04 (Normal)
     * Precondition
     *     Caller is Manager.
     *     H1 is CHRONIC.
     * Input
     *     TreatmentCommand.returnToOpen = false
     * Output
     *     TreatmentResult.returnedToOpen = false
     *     TreatmentResult.caseStatus = CHRONIC
     */
    @Test
    void recordTreatmentUTCID04_maintenanceTreatmentKeepsTheCaseChronic() {
        var c = open(sick);
        health.updateStatus(farm.getId(), c.id(), key(), status(c.id(), "TO_CHRONIC", null, null, null));
        var result = health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 1, 7, false));
        assertThat(result.returnedToOpen()).as("recordTreatment UTCID04 is failed").isFalse();
        assertThat(result.caseStatus()).as("recordTreatment UTCID04 is failed").isEqualTo("CHRONIC");
    }

    /**
     * Test Case ID: UTCID05 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     TreatmentCommand.courseDays = 30
     *     TreatmentCommand.withdrawalDays = 365
     * Output
     *     TreatmentResult.withdrawalEndDate = 2027-11-27
     */
    @Test
    void recordTreatmentUTCID05_courseAndWithdrawalBoundsAreAccepted() {
        var c = open(sick);
        var result = health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 30, 365, null));
        assertThat(result.withdrawalEndDate()).as("recordTreatment UTCID05 is failed").isEqualTo(TODAY.plusDays(29 + 365));
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     TreatmentCommand.medicineId = null
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void recordTreatmentUTCID06_missingMedicineIsRejected() {
        var c = open(sick);
        assertDomain("recordTreatment UTCID06", () -> health.recordTreatment(farm.getId(), c.id(), key(),
            new CareDtos.TreatmentCommand(caseVersion(c.id()), null, null, "20 ml", "INTRAMUSCULAR", 1, 30, null, "Local Manager", null, null)), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     TreatmentCommand.courseDays = 31
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordTreatmentUTCID07_courseAbove30DaysIsRejected() {
        var c = open(sick);
        assertDomain("recordTreatment UTCID07", () -> health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 31, 30, null)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Medicine OLD is not in use.
     * Input
     *     TreatmentCommand.medicineId = OLD
     * Output
     *     exception MSG-FE18-08 (422)
     */
    @Test
    void recordTreatmentUTCID08_medicineNoLongerInUseIsRejected() {
        var c = open(sick);
        var old = medicine(28, false);
        assertDomain("recordTreatment UTCID08", () -> health.recordTreatment(farm.getId(), c.id(), key(),
            new CareDtos.TreatmentCommand(caseVersion(c.id()), old.id(), null, "10 ml", "INTRAMUSCULAR", 1, null, null, "Local Manager", null, null)), MessageCodes.FE18_08);
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     TreatmentCommand.dose = blank
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void recordTreatmentUTCID09_blankDoseIsRejected() {
        var c = open(sick);
        assertDomain("recordTreatment UTCID09", () -> health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, " ", 1, 30, null)), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID10 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     H1 is CLOSED.
     * Input
     *     TreatmentCommand.dose = 20 ml
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void recordTreatmentUTCID10_closedCaseCannotBeTreated() {
        var c = open(sick);
        health.updateStatus(farm.getId(), c.id(), key(), status(c.id(), "CLOSE", "RECOVERED", null, null));
        assertDomain("recordTreatment UTCID10", () -> health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 1, 30, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID11 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     TreatmentCommand.dose = 20 ml
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void recordTreatmentUTCID11_technicianCannotTreat() {
        var c = open(sick);
        actAs(technician);
        assertDomain("recordTreatment UTCID11", () -> health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 1, 30, null)), MessageCodes.COM_01);
    }
}
