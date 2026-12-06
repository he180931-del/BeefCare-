package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.schedules" – UC-FE09-01 View Vaccination Schedules. */
class VaccinationSchedulesUnitTest extends VaccinationTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Schedule S1: 2 doses, 28 days apart, C1–C3.
     * Input
     *     farmId = F
     * Output
     *     VaccinationScheduleView.status = ACTIVE
     *     VaccinationScheduleView.doses = 6 items
     *     VaccinationScheduleView.completed = false
     */
    @Test
    void schedulesUTCID01_activeScheduleIsListedWithItsDoses() {
        var created = schedule("Tiêm THT tháng 10", 2, 28, herd);
        List<CareDtos.VaccinationScheduleView> views = vaccination.schedules(farm.getId());
        assertThat(views).as("schedules UTCID01 is failed").singleElement().satisfies(v -> {
            assertThat(v.id()).as("schedules UTCID01 is failed").isEqualTo(created.getId());
            assertThat(v.status()).as("schedules UTCID01 is failed").isEqualTo("ACTIVE");
            assertThat(v.dosesOf()).as("schedules UTCID01 is failed").hasSize(6);
            assertThat(v.completed()).as("schedules UTCID01 is failed").isFalse();
        });
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Schedule S1 was stopped with reason 'Đổi vắc-xin'.
     * Input
     *     farmId = F
     * Output
     *     VaccinationScheduleView.status = STOPPED
     *     VaccinationScheduleView.stopReason = Đổi vắc-xin
     */
    @Test
    void schedulesUTCID02_stoppedScheduleShowsItsReason() {
        var created = schedule("Tiêm THT tháng 10", 1, 28, herd);
        stopped(created, "Đổi vắc-xin");
        assertThat(vaccination.schedules(farm.getId())).as("schedules UTCID02 is failed").singleElement().satisfies(v -> {
            assertThat(v.status()).as("schedules UTCID02 is failed").isEqualTo("STOPPED");
            assertThat(v.stopReason()).as("schedules UTCID02 is failed").isEqualTo("Đổi vắc-xin");
        });
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     Schedule S1: 1 dose for C1, dose given.
     * Input
     *     farmId = F
     * Output
     *     VaccinationScheduleView.completed = true
     */
    @Test
    void schedulesUTCID03_scheduleWithAllDosesGivenIsCompleted() {
        var created = schedule("Tiêm THT một con", 1, 28, List.of(herd.get(0)));
        give(herd.get(0), dose(created.getId(), herd.get(0), 1));
        assertThat(vaccination.schedules(farm.getId())).as("schedules UTCID03 is failed").singleElement().satisfies(v -> assertThat(v.completed()).as("schedules UTCID03 is failed").isTrue());
    }

    /**
     * Test Case ID: UTCID04 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     farmId = F
     * Output
     *     List<VaccinationScheduleView> = empty
     */
    @Test
    void schedulesUTCID04_farmWithoutSchedulesReturnsEmptyList() {
        assertThat(vaccination.schedules(farm.getId())).as("schedules UTCID04 is failed").isEmpty();
    }

    /**
     * Test Case ID: UTCID05 (Normal)
     * Precondition
     *     Caller is Technician.
     *     Schedule S1 exists.
     * Input
     *     farmId = F
     * Output
     *     List<VaccinationScheduleView> = 1 item
     */
    @Test
    void schedulesUTCID05_technicianCanView() {
        schedule("Tiêm THT tháng 10", 1, 28, herd);
        actAs(FarmRole.TECHNICIAN);
        assertThat(vaccination.schedules(farm.getId())).as("schedules UTCID05 is failed").hasSize(1);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is not a member of farm F.
     * Input
     *     farmId = F
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void schedulesUTCID06_nonMemberIsDenied() {
        actAsOutsider();
        assertDomain("schedules UTCID06", () -> vaccination.schedules(farm.getId()), MessageCodes.COM_01);
    }
}
