package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.ScheduledDose;
import vn.edu.fpt.beefcare.domain.VaccinationSchedule;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "VaccCmdSvc.stopSchedule" – UC-FE09-03 Stop Vaccination Schedule. */
class VaccinationStopScheduleUnitTest extends VaccinationTestBase {

    @Test
    void utcid01_stopCancelsOpenDosesAndKeepsTrimmedReason() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        var result = vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "  Đổi vắc-xin theo thú y  ");
        assertThat(result.status()).isEqualTo("STOPPED");
        assertThat(em.find(VaccinationSchedule.class, s.id()).getStopReason()).isEqualTo("Đổi vắc-xin theo thú y");
        assertThat(doses(s.id())).extracting(ScheduledDose::getStatus).containsOnly("CANCELLED");
    }

    @Test
    void utcid02_givenDoseStaysDoneAfterStop() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        give(herd.get(0), dose(s.id(), herd.get(0), 1));
        vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Kết thúc đợt tiêm");
        assertThat(dose(s.id(), herd.get(0), 1).getStatus()).isEqualTo("DONE");
        assertThat(dose(s.id(), herd.get(0), 2).getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void utcid03_reasonOf500CharactersIsAccepted() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        var result = vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "x".repeat(500));
        assertThat(result.status()).isEqualTo("STOPPED");
    }

    @Test
    void utcid04_stoppingAStoppedScheduleChangesNothing() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Đổi vắc-xin");
        var again = vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Lần hai");
        assertThat(again.status()).isEqualTo("STOPPED");
        assertThat(em.find(VaccinationSchedule.class, s.id()).getStopReason()).isEqualTo("Đổi vắc-xin");
    }

    @Test
    void utcid05_blankReasonIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        assertDomain(() -> vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "   "), MessageCodes.COM_06);
    }

    @Test
    void utcid06_reasonOf501CharactersIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        assertDomain(() -> vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "x".repeat(501)), MessageCodes.COM_10);
    }

    @Test
    void utcid07_staleVersionIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        assertDomain(() -> vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()) + 1, "Đổi vắc-xin"), MessageCodes.COM_05);
    }

    @Test
    void utcid08_scheduleOfAnotherFarmIsNotFound() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        var other = farm();
        var otherManager = memberWithRole(other, vn.edu.fpt.beefcare.domain.enumeration.FarmRole.MANAGER);
        actAs(otherManager);
        assertDomain(() -> vaccination.stopSchedule(other.getId(), s.id(), key(), scheduleVersion(s.id()), "Đổi vắc-xin"), MessageCodes.COM_08);
    }

    @Test
    void utcid09_technicianCannotStop() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        actAs(technician);
        assertDomain(() -> vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Đổi vắc-xin"), MessageCodes.COM_01);
    }
}
