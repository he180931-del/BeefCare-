package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.ScheduledDose;
import vn.edu.fpt.beefcare.domain.VaccinationSchedule;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "VaccCmdSvc.stopSchedule" – UC-FE09-03 Stop Vaccination Schedule. */
class VaccinationStopScheduleUnitTest extends VaccinationTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     S1 has 2 doses per animal.
     * Input
     *     reason = '  Đổi vắc-xin theo thú y  '
     *     expectedVersion = current
     * Output
     *     VaccinationScheduleResult.status = STOPPED
     *     VaccinationSchedule.stopReason = Đổi vắc-xin theo thú y
     *     ScheduledDose.status = all CANCELLED
     */
    @Test
    void stopScheduleUTCID01_stopCancelsOpenDosesAndKeepsTrimmedReason() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        var result = vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "  Đổi vắc-xin theo thú y  ");
        assertThat(result.status()).as("stopSchedule UTCID01 is failed").isEqualTo("STOPPED");
        assertThat(em.find(VaccinationSchedule.class, s.id()).getStopReason()).as("stopSchedule UTCID01 is failed").isEqualTo("Đổi vắc-xin theo thú y");
        assertThat(doses(s.id())).as("stopSchedule UTCID01 is failed").extracting(ScheduledDose::getStatus).containsOnly("CANCELLED");
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     *     S1 has 2 doses per animal; dose 1 of C1 is DONE.
     * Input
     *     reason = Kết thúc đợt tiêm
     * Output
     *     ScheduledDose.status = C1 dose 1 DONE, dose 2 CANCELLED
     */
    @Test
    void stopScheduleUTCID02_givenDoseStaysDoneAfterStop() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        give(herd.get(0), dose(s.id(), herd.get(0), 1));
        vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Kết thúc đợt tiêm");
        assertThat(dose(s.id(), herd.get(0), 1).getStatus()).as("stopSchedule UTCID02 is failed").isEqualTo("DONE");
        assertThat(dose(s.id(), herd.get(0), 2).getStatus()).as("stopSchedule UTCID02 is failed").isEqualTo("CANCELLED");
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     reason = 500 characters
     * Output
     *     VaccinationScheduleResult.status = STOPPED
     */
    @Test
    void stopScheduleUTCID03_reasonOf500CharactersIsAccepted() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        var result = vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "x".repeat(500));
        assertThat(result.status()).as("stopSchedule UTCID03 is failed").isEqualTo("STOPPED");
    }

    /**
     * Test Case ID: UTCID04 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     S1 is STOPPED with reason 'Đổi vắc-xin'.
     * Input
     *     reason = Lần hai
     * Output
     *     VaccinationScheduleResult.status = STOPPED
     *     VaccinationSchedule.stopReason = Đổi vắc-xin
     */
    @Test
    void stopScheduleUTCID04_stoppingAStoppedScheduleChangesNothing() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Đổi vắc-xin");
        var again = vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Lần hai");
        assertThat(again.status()).as("stopSchedule UTCID04 is failed").isEqualTo("STOPPED");
        assertThat(em.find(VaccinationSchedule.class, s.id()).getStopReason()).as("stopSchedule UTCID04 is failed").isEqualTo("Đổi vắc-xin");
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     reason = blank
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void stopScheduleUTCID05_blankReasonIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        assertDomain("stopSchedule UTCID05", () -> vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "   "), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     reason = 501 characters
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void stopScheduleUTCID06_reasonOf501CharactersIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        assertDomain("stopSchedule UTCID06", () -> vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "x".repeat(501)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     expectedVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void stopScheduleUTCID07_staleVersionIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        assertDomain("stopSchedule UTCID07", () -> vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()) + 1, "Đổi vắc-xin"), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager of farm G only.
     * Input
     *     farmId = G
     *     scheduleId = S1
     * Output
     *     exception MSG-COM-08 (404)
     */
    @Test
    void stopScheduleUTCID08_scheduleOfAnotherFarmIsNotFound() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        var other = farm();
        var otherManager = memberWithRole(other, vn.edu.fpt.beefcare.domain.enumeration.FarmRole.MANAGER);
        actAs(otherManager);
        assertDomain("stopSchedule UTCID08", () -> vaccination.stopSchedule(other.getId(), s.id(), key(), scheduleVersion(s.id()), "Đổi vắc-xin"), MessageCodes.COM_08);
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     reason = Đổi vắc-xin
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void stopScheduleUTCID09_technicianCannotStop() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        actAs(technician);
        assertDomain("stopSchedule UTCID09", () -> vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Đổi vắc-xin"), MessageCodes.COM_01);
    }
}
