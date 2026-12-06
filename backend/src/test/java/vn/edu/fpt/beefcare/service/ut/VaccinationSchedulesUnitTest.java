package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.schedules" – UC-FE09-01 View Vaccination Schedules. */
class VaccinationSchedulesUnitTest extends VaccinationTestBase {

    @Test
    void utcid01_activeScheduleIsListedWithItsDoses() {
        var created = schedule("Tiêm THT tháng 10", 2, 28, herd);
        List<CareDtos.VaccinationScheduleView> views = vaccination.schedules(farm.getId());
        assertThat(views).singleElement().satisfies(v -> {
            assertThat(v.id()).isEqualTo(created.id());
            assertThat(v.status()).isEqualTo("ACTIVE");
            assertThat(v.doses()).hasSize(6);
            assertThat(v.completed()).isFalse();
        });
    }

    @Test
    void utcid02_stoppedScheduleShowsItsReason() {
        var created = schedule("Tiêm THT tháng 10", 1, 28, herd);
        vaccination.stopSchedule(farm.getId(), created.id(), key(), scheduleVersion(created.id()), "Đổi vắc-xin");
        assertThat(vaccination.schedules(farm.getId())).singleElement().satisfies(v -> {
            assertThat(v.status()).isEqualTo("STOPPED");
            assertThat(v.stopReason()).isEqualTo("Đổi vắc-xin");
        });
    }

    @Test
    void utcid03_scheduleWithAllDosesGivenIsCompleted() {
        var created = schedule("Tiêm THT một con", 1, 28, List.of(herd.get(0)));
        give(herd.get(0), dose(created.id(), herd.get(0), 1));
        assertThat(vaccination.schedules(farm.getId())).singleElement().satisfies(v -> assertThat(v.completed()).isTrue());
    }

    @Test
    void utcid04_farmWithoutSchedulesReturnsEmptyList() {
        assertThat(vaccination.schedules(farm.getId())).isEmpty();
    }

    @Test
    void utcid05_technicianCanView() {
        schedule("Tiêm THT tháng 10", 1, 28, herd);
        actAs(technician);
        assertThat(vaccination.schedules(farm.getId())).hasSize(1);
    }

    @Test
    void utcid06_nonMemberIsDenied() {
        actAs(user());
        assertDomain(() -> vaccination.schedules(farm.getId()), MessageCodes.COM_01);
    }
}
