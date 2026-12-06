package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.editSchedule" – UC-FE09-03 Update Vaccination Schedule. */
class VaccinationEditScheduleUnitTest extends VaccinationTestBase {

    CareDtos.EditVaccinationSchedule edit(Integer version, String name, Integer interval, Integer doseCount) {
        return new CareDtos.EditVaccinationSchedule(version, name, null, null, interval, null, doseCount, null, null);
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     EditVaccinationSchedule.intervalDays = 30
     *     EditVaccinationSchedule.expectedVersion = current
     * Output
     *     VaccinationScheduleResult.plannedDoseCount = 6
     *     ScheduledDose.dueDate = dose 2 = 2026-11-27
     */
    @Test
    void editScheduleUTCID01_newIntervalRedatesOpenDoses() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        var result = vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), null, 30, null));
        assertThat(result.plannedDoseCount()).as("editSchedule UTCID01 is failed").isEqualTo(6);
        assertThat(dose(s.id(), herd.get(0), 2).getDueDate()).as("editSchedule UTCID01 is failed").isEqualTo(TODAY.plusDays(30));
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     EditVaccinationSchedule.name = '  Tiêm THT đợt 2  '
     * Output
     *     VaccinationScheduleResult.name = Tiêm THT đợt 2
     */
    @Test
    void editScheduleUTCID02_renameIsSaved() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        var result = vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), "  Tiêm THT đợt 2  ", null, null));
        assertThat(result.name()).as("editSchedule UTCID02 is failed").isEqualTo("Tiêm THT đợt 2");
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     EditVaccinationSchedule.doseCount = 1
     * Output
     *     VaccinationScheduleResult.plannedDoseCount = 3
     *     ScheduledDose.status = dose 2 = CANCELLED
     */
    @Test
    void editScheduleUTCID03_lowerDoseCountCancelsExtraOpenDoses() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        var result = vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), null, null, 1));
        assertThat(result.plannedDoseCount()).as("editSchedule UTCID03 is failed").isEqualTo(3);
        assertThat(dose(s.id(), herd.get(0), 2).getStatus()).as("editSchedule UTCID03 is failed").isEqualTo("CANCELLED");
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     EditVaccinationSchedule.expectedVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void editScheduleUTCID04_staleVersionIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        assertDomain("editSchedule UTCID04", () -> vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()) + 1, null, 30, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     S1 is STOPPED.
     * Input
     *     EditVaccinationSchedule.intervalDays = 30
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void editScheduleUTCID05_stoppedScheduleCannotBeEdited() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Đổi vắc-xin");
        assertDomain("editSchedule UTCID05", () -> vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), null, 30, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Dose 1 of C1 is DONE.
     * Input
     *     EditVaccinationSchedule.intervalDays = 30
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void editScheduleUTCID06_intervalIsLockedAfterADoseIsGiven() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        give(herd.get(0), dose(s.id(), herd.get(0), 1));
        assertDomain("editSchedule UTCID06", () -> vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), null, 30, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     EditVaccinationSchedule.intervalDays = 0
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void editScheduleUTCID07_intervalZeroIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        assertDomain("editSchedule UTCID07", () -> vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), null, 0, null)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     ACTIVE schedule 'Tiêm LMLM tháng 10' exists.
     * Input
     *     EditVaccinationSchedule.name = Tiêm LMLM tháng 10
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void editScheduleUTCID08_nameOfAnotherActiveScheduleIsRejected() {
        schedule("Tiêm LMLM tháng 10", 1, 28, List.of(herd.get(1)));
        var s = schedule("Tiêm THT tháng 10", 1, 28, List.of(herd.get(0)));
        assertDomain("editSchedule UTCID08", () -> vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), "Tiêm LMLM tháng 10", null, null)), MessageCodes.COM_05);
    }
}
