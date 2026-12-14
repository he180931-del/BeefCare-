package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.ScheduledDose;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.createSchedule" – UC-FE09-02 Create Vaccination Schedule. */
class VaccinationCreateScheduleUnitTest extends VaccinationTestBase {

    CareDtos.CreateVaccinationSchedule request(String name, Long vaccineId, java.time.LocalDate first, Integer doses, Integer interval, List<Long> cattle) {
        return new CareDtos.CreateVaccinationSchedule(name, vaccineId, first, doses, interval, null, cattle);
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CreateVaccinationSchedule.name = Tiêm THT tháng 10
     *     CreateVaccinationSchedule.doseCount = 2
     *     CreateVaccinationSchedule.intervalDays = 28
     *     CreateVaccinationSchedule.firstDueDate = 2026-10-28
     *     CreateVaccinationSchedule.cattleIds = C1, C2, C3
     * Output
     *     VaccinationScheduleResult.status = ACTIVE
     *     VaccinationScheduleResult.targetCount = 3
     *     VaccinationScheduleResult.plannedDoseCount = 6
     *     ScheduledDose[dose 1].dueDate = 2026-10-28
     *     ScheduledDose[dose 2].dueDate = 2026-11-25
     */
    @Test
    void createScheduleUTCID01_twoDosesArePlannedForEachCattle() {
        var result = vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT tháng 10", tht.getId(), TODAY, 2, 28, ids(herd)));
        assertThat(result.status()).as("createSchedule UTCID01 is failed").isEqualTo("ACTIVE");
        assertThat(result.targetCount()).as("createSchedule UTCID01 is failed").isEqualTo(3);
        assertThat(result.plannedDoseCount()).as("createSchedule UTCID01 is failed").isEqualTo(6);
        assertThat(dosesOf(result.id())).as("createSchedule UTCID01 is failed").extracting(ScheduledDose::getDueDate).containsOnly(TODAY, TODAY.plusDays(28));
        for (var c : herd) {
            assertThat(dose(result.id(), c, 1).getDueDate()).as("createSchedule UTCID01 dose 1 is failed").isEqualTo(TODAY);
            assertThat(dose(result.id(), c, 2).getDueDate()).as("createSchedule UTCID01 dose 2 is failed").isEqualTo(TODAY.plusDays(28));
        }
    }

    /**
     * Test Case ID: UTCID02 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CreateVaccinationSchedule.doseCount = 10
     *     CreateVaccinationSchedule.intervalDays = 365
     *     CreateVaccinationSchedule.firstDueDate = null (today)
     *     CreateVaccinationSchedule.cattleIds = C1
     * Output
     *     VaccinationScheduleResult.plannedDoseCount = 10
     *     ScheduledDose.dueDate = dose 1 = 2026-10-28
     */
    @Test
    void createScheduleUTCID02_maximumDoseCountAndIntervalAreAccepted() {
        var result = vaccination.createSchedule(farm.getId(), key(), request("Tiêm 10 mũi", tht.getId(), null, 10, 365, ids(herd.subList(0, 1))));
        assertThat(result.plannedDoseCount()).as("createSchedule UTCID02 is failed").isEqualTo(10);
        assertThat(dose(result.id(), herd.get(0), 1).getDueDate()).as("createSchedule UTCID02 is failed").isEqualTo(TODAY);
    }

    /**
     * Test Case ID: UTCID03 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CreateVaccinationSchedule.name = blank
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void createScheduleUTCID03_blankNameIsRejected() {
        assertDomain("createSchedule UTCID03", () -> vaccination.createSchedule(farm.getId(), key(), request("   ", tht.getId(), TODAY, 1, 28, ids(herd))), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     ACTIVE schedule 'Tiêm THT tháng 10' exists.
     * Input
     *     CreateVaccinationSchedule.name = tiêm tht THÁNG 10
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void createScheduleUTCID04_duplicateActiveNameIsRejected() {
        schedule("Tiêm THT tháng 10", 1, 28, herd);
        assertDomain("createSchedule UTCID04", () -> vaccination.createSchedule(farm.getId(), key(), request("tiêm tht THÁNG 10", tht.getId(), TODAY, 1, 28, ids(herd))), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CreateVaccinationSchedule.doseCount = 11
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void createScheduleUTCID05_doseCountAboveTenIsRejected() {
        assertDomain("createSchedule UTCID05", () -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm 11 mũi", tht.getId(), TODAY, 11, 28, ids(herd))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CreateVaccinationSchedule.intervalDays = 0
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void createScheduleUTCID06_intervalZeroIsRejected() {
        assertDomain("createSchedule UTCID06", () -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT", tht.getId(), TODAY, 2, 0, ids(herd))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CreateVaccinationSchedule.firstDueDate = 2026-10-27
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void createScheduleUTCID07_firstDueDateInThePastIsRejected() {
        assertDomain("createSchedule UTCID07", () -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT", tht.getId(), TODAY.minusDays(1), 1, 28, ids(herd))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Vaccine VX2 is not in use.
     * Input
     *     CreateVaccinationSchedule.vaccineId = VX2
     * Output
     *     exception MSG-FE18-08 (422)
     */
    @Test
    void createScheduleUTCID08_vaccineNoLongerInUseIsRejected() {
        var stopped = vaccine(0, false);
        assertDomain("createSchedule UTCID08", () -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm VX cũ", stopped.getId(), TODAY, 1, 28, ids(herd))), MessageCodes.FE18_08);
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CreateVaccinationSchedule.cattleIds = empty
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void createScheduleUTCID09_emptyTargetIsRejected() {
        assertDomain("createSchedule UTCID09", () -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT", tht.getId(), TODAY, 1, 28, List.of())), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID10 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Steer C9 is EXITED.
     * Input
     *     CreateVaccinationSchedule.cattleIds = C9
     * Output
     *     exception MSG-COM-13 (422)
     */
    @Test
    void createScheduleUTCID10_exitedCattleCannotBeTargeted() {
        var gone = exited(steer());
        assertDomain("createSchedule UTCID10", () -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT", tht.getId(), TODAY, 1, 28, List.of(gone.getId()))), MessageCodes.COM_13);
    }

    /**
     * Test Case ID: UTCID11 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     CreateVaccinationSchedule.name = Tiêm THT
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void createScheduleUTCID11_technicianCannotCreate() {
        actAs(FarmRole.TECHNICIAN);
        assertDomain("createSchedule UTCID11", () -> vaccination.createSchedule(farm.getId(), key(), request("Tiêm THT", tht.getId(), TODAY, 1, 28, ids(herd))), MessageCodes.COM_01);
    }
}
