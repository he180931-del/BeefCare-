package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.ScheduledDose;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.createSchedule" – UC-FE09-02 Create Vaccination Schedule. */
class VaccinationCreateScheduleUnitTest extends VaccinationTestBase {

    CareDtos.CreateVaccinationSchedule request(String name, Long vaccineId, java.time.LocalDate first, Integer doses, Integer interval, List<Long> cattle) {
        return new CareDtos.CreateVaccinationSchedule(name, vaccineId, first, doses, interval, null, cattle);
    }

    @Test
    void utcid01_twoDosesArePlannedForEachCattle() {
        var result = vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT tháng 10", tht.id(), TODAY, 2, 28, ids(herd)));
        assertThat(result.status()).isEqualTo("ACTIVE");
        assertThat(result.targetCount()).isEqualTo(3);
        assertThat(result.plannedDoseCount()).isEqualTo(6);
        assertThat(doses(result.id())).extracting(ScheduledDose::getDueDate).containsOnly(TODAY, TODAY.plusDays(28));
    }

    @Test
    void utcid02_maximumDoseCountAndIntervalAreAccepted() {
        var result = vaccination.createSchedule(farm.getId(), key(), request("Tiêm 10 mũi", tht.id(), null, 10, 365, ids(herd.subList(0, 1))));
        assertThat(result.plannedDoseCount()).isEqualTo(10);
        assertThat(dose(result.id(), herd.get(0), 1).getDueDate()).isEqualTo(TODAY);
    }

    @Test
    void utcid03_blankNameIsRejected() {
        assertDomain(() -> vaccination.createSchedule(farm.getId(), key(), request("   ", tht.id(), TODAY, 1, 28, ids(herd))), MessageCodes.COM_06);
    }

    @Test
    void utcid04_duplicateActiveNameIsRejected() {
        schedule("Tiêm THT tháng 10", 1, 28, herd);
        assertDomain(() -> vaccination.createSchedule(farm.getId(), key(), request("tiêm tht THÁNG 10", tht.id(), TODAY, 1, 28, ids(herd))), MessageCodes.COM_05);
    }

    @Test
    void utcid05_doseCountAboveTenIsRejected() {
        assertDomain(() -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm 11 mũi", tht.id(), TODAY, 11, 28, ids(herd))), MessageCodes.COM_10);
    }

    @Test
    void utcid06_intervalZeroIsRejected() {
        assertDomain(() -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT", tht.id(), TODAY, 2, 0, ids(herd))), MessageCodes.COM_10);
    }

    @Test
    void utcid07_firstDueDateInThePastIsRejected() {
        assertDomain(() -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT", tht.id(), TODAY.minusDays(1), 1, 28, ids(herd))), MessageCodes.COM_10);
    }

    @Test
    void utcid08_vaccineNoLongerInUseIsRejected() {
        var stopped = vaccine(0, false);
        assertDomain(() -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm VX cũ", stopped.id(), TODAY, 1, 28, ids(herd))), MessageCodes.FE18_08);
    }

    @Test
    void utcid09_emptyTargetIsRejected() {
        assertDomain(() -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT", tht.id(), TODAY, 1, 28, List.of())), MessageCodes.COM_10);
    }

    @Test
    void utcid10_exitedCattleCannotBeTargeted() {
        var gone = exited(steer());
        assertDomain(() -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT", tht.id(), TODAY, 1, 28, List.of(gone.getId()))), MessageCodes.COM_13);
    }

    @Test
    void utcid11_technicianCannotCreate() {
        actAs(technician);
        assertDomain(() -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT", tht.id(), TODAY, 1, 28, ids(herd))), MessageCodes.COM_01);
    }
}
