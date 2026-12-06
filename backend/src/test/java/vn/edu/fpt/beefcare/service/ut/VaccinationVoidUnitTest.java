package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.Vaccination;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.voidRecord" – UC-FE09-06 Void Vaccination Record. */
class VaccinationVoidUnitTest extends VaccinationTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Dose 1 of C1 in ACTIVE schedule S1 was given (V1).
     * Input
     *     VoidRecord.reason = Ghi nhầm con
     *     VoidRecord.expectedVersion = current
     * Output
     *     VaccinationResult.status = VOIDED
     *     ScheduledDose.status = PLANNED
     */
    @Test
    void voidRecordUTCID01_voidedScheduledDoseReturnsToPlanned() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        Long id = give(herd.get(0), dose(s.id(), herd.get(0), 1)).vaccinationIds().get(0);
        var result = vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), "Ghi nhầm con"));
        assertThat(result.status()).as("voidRecord UTCID01 is failed").isEqualTo("VOIDED");
        assertThat(dose(s.id(), herd.get(0), 1).getStatus()).as("voidRecord UTCID01 is failed").isEqualTo("PLANNED");
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Dose 1 of C1 was given (V1); S1 is then STOPPED.
     * Input
     *     VoidRecord.reason = Ghi nhầm con
     * Output
     *     ScheduledDose.status = CANCELLED
     */
    @Test
    void voidRecordUTCID02_voidOnAStoppedScheduleCancelsTheDose() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        Long id = give(herd.get(0), dose(s.id(), herd.get(0), 1)).vaccinationIds().get(0);
        vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Kết thúc");
        vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), "Ghi nhầm con"));
        assertThat(dose(s.id(), herd.get(0), 1).getStatus()).as("voidRecord UTCID02 is failed").isEqualTo("CANCELLED");
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     C1 has an unscheduled record V1.
     * Input
     *     VoidRecord.reason = null
     * Output
     *     VaccinationResult.status = VOIDED
     */
    @Test
    void voidRecordUTCID03_unscheduledRecordWithoutReasonIsVoided() {
        Long id = give(herd.get(0), null).vaccinationIds().get(0);
        var result = vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), null));
        assertThat(result.status()).as("voidRecord UTCID03 is failed").isEqualTo("VOIDED");
        assertThat(em.find(Vaccination.class, id)).as("voidRecord UTCID03 is failed").isNotNull();
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     C1 has an unscheduled record V1.
     * Input
     *     VoidRecord.expectedVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void voidRecordUTCID04_staleVersionIsRejected() {
        Long id = give(herd.get(0), null).vaccinationIds().get(0);
        assertDomain("voidRecord UTCID04", () -> vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id) + 1, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     V1 is VOIDED.
     * Input
     *     VoidRecord.expectedVersion = current
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void voidRecordUTCID05_alreadyVoidedRecordIsRejected() {
        Long id = give(herd.get(0), null).vaccinationIds().get(0);
        vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), null));
        assertDomain("voidRecord UTCID05", () -> vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager of farm G only.
     *     C1 has an unscheduled record V1.
     * Input
     *     farmId = G
     *     vaccinationId = V1
     * Output
     *     exception MSG-COM-08 (404)
     */
    @Test
    void voidRecordUTCID06_recordOfAnotherFarmIsNotFound() {
        Long id = give(herd.get(0), null).vaccinationIds().get(0);
        Integer version = vaccinationVersion(id);
        var other = farm();
        actAs(memberWithRole(other, vn.edu.fpt.beefcare.domain.enumeration.FarmRole.MANAGER));
        assertDomain("voidRecord UTCID06", () -> vaccination.voidRecord(other.getId(), id, key(), new CareDtos.VoidRecord(version, null)), MessageCodes.COM_08);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Technician.
     *     C1 has an unscheduled record V1.
     * Input
     *     VoidRecord.expectedVersion = current
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void voidRecordUTCID07_technicianCannotVoid() {
        Long id = give(herd.get(0), null).vaccinationIds().get(0);
        actAs(technician);
        assertDomain("voidRecord UTCID07", () -> vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), null)), MessageCodes.COM_01);
    }
}
