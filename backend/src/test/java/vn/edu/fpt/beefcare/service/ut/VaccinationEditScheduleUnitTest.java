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

    @Test
    void utcid01_newIntervalRedatesOpenDoses() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        var result = vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), null, 30, null));
        assertThat(result.plannedDoseCount()).isEqualTo(6);
        assertThat(dose(s.id(), herd.get(0), 2).getDueDate()).isEqualTo(TODAY.plusDays(30));
    }

    @Test
    void utcid02_renameIsSaved() {
        var s = schedule("Tiêm THT tháng 10", 1, 28, herd);
        var result = vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), "  Tiêm THT đợt 2  ", null, null));
        assertThat(result.name()).isEqualTo("Tiêm THT đợt 2");
    }

    @Test
    void utcid03_lowerDoseCountCancelsExtraOpenDoses() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        var result = vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), null, null, 1));
        assertThat(result.plannedDoseCount()).isEqualTo(3);
        assertThat(dose(s.id(), herd.get(0), 2).getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void utcid04_staleVersionIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        assertDomain(() -> vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()) + 1, null, 30, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid05_stoppedScheduleCannotBeEdited() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Đổi vắc-xin");
        assertDomain(() -> vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), null, 30, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid06_intervalIsLockedAfterADoseIsGiven() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        give(herd.get(0), dose(s.id(), herd.get(0), 1));
        assertDomain(() -> vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), null, 30, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid07_intervalZeroIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        assertDomain(() -> vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), null, 0, null)), MessageCodes.COM_10);
    }

    @Test
    void utcid08_nameOfAnotherActiveScheduleIsRejected() {
        schedule("Tiêm LMLM tháng 10", 1, 28, List.of(herd.get(1)));
        var s = schedule("Tiêm THT tháng 10", 1, 28, List.of(herd.get(0)));
        assertDomain(() -> vaccination.editSchedule(farm.getId(), s.id(), key(), edit(scheduleVersion(s.id()), "Tiêm LMLM tháng 10", null, null)), MessageCodes.COM_05);
    }
}
