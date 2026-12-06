package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "HealthCmdSvc.recordTreatment" – UC-FE10-04 Record Treatment. */
class HealthTreatmentUnitTest extends HealthTestBase {

    @Test
    void utcid01_threeDayCourseSetsWithdrawalEnd() {
        var c = open(sick);
        var result = health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 3, 30, null));
        assertThat(result.withdrawalEndDate()).isEqualTo(TODAY.plusDays(32));
        assertThat(result.cattleWithdrawalEndDate()).isEqualTo(TODAY.plusDays(32));
        assertThat(result.courseDays()).isEqualTo(3);
    }

    @Test
    void utcid02_defaultsComeFromTheMedicine() {
        var c = open(sick);
        var result = health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", null, null, null));
        assertThat(result.courseDays()).isEqualTo(1);
        assertThat(result.withdrawalEndDate()).isEqualTo(TODAY.plusDays(30));
    }

    @Test
    void utcid03_treatmentReturnsAChronicCaseToOpen() {
        var c = open(sick);
        health.updateStatus(farm.getId(), c.id(), key(), status(c.id(), "TO_CHRONIC", null, null, null));
        var result = health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 1, 30, null));
        assertThat(result.returnedToOpen()).isTrue();
        assertThat(result.caseStatus()).isEqualTo("OPEN");
    }

    @Test
    void utcid04_maintenanceTreatmentKeepsTheCaseChronic() {
        var c = open(sick);
        health.updateStatus(farm.getId(), c.id(), key(), status(c.id(), "TO_CHRONIC", null, null, null));
        var result = health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 1, 7, false));
        assertThat(result.returnedToOpen()).isFalse();
        assertThat(result.caseStatus()).isEqualTo("CHRONIC");
    }

    @Test
    void utcid05_courseAndWithdrawalBoundsAreAccepted() {
        var c = open(sick);
        var result = health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 30, 365, null));
        assertThat(result.withdrawalEndDate()).isEqualTo(TODAY.plusDays(29 + 365));
    }

    @Test
    void utcid06_missingMedicineIsRejected() {
        var c = open(sick);
        assertDomain(() -> health.recordTreatment(farm.getId(), c.id(), key(),
            new CareDtos.TreatmentCommand(caseVersion(c.id()), null, null, "20 ml", "INTRAMUSCULAR", 1, 30, null, "Local Manager", null, null)), MessageCodes.COM_06);
    }

    @Test
    void utcid07_courseAbove30DaysIsRejected() {
        var c = open(sick);
        assertDomain(() -> health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 31, 30, null)), MessageCodes.COM_10);
    }

    @Test
    void utcid08_medicineNoLongerInUseIsRejected() {
        var c = open(sick);
        var old = medicine(28, false);
        assertDomain(() -> health.recordTreatment(farm.getId(), c.id(), key(),
            new CareDtos.TreatmentCommand(caseVersion(c.id()), old.id(), null, "10 ml", "INTRAMUSCULAR", 1, null, null, "Local Manager", null, null)), MessageCodes.FE18_08);
    }

    @Test
    void utcid09_blankDoseIsRejected() {
        var c = open(sick);
        assertDomain(() -> health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, " ", 1, 30, null)), MessageCodes.COM_06);
    }

    @Test
    void utcid10_closedCaseCannotBeTreated() {
        var c = open(sick);
        health.updateStatus(farm.getId(), c.id(), key(), status(c.id(), "CLOSE", "RECOVERED", null, null));
        assertDomain(() -> health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 1, 30, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid11_technicianCannotTreat() {
        var c = open(sick);
        actAs(technician);
        assertDomain(() -> health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 1, 30, null)), MessageCodes.COM_01);
    }
}
