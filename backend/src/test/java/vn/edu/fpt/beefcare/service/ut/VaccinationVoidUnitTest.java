package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.Vaccination;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.voidRecord" – UC-FE09-06 Void Vaccination Record. */
class VaccinationVoidUnitTest extends VaccinationTestBase {

    @Test
    void utcid01_voidedScheduledDoseReturnsToPlanned() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        Long id = give(herd.get(0), dose(s.id(), herd.get(0), 1)).vaccinationIds().get(0);
        var result = vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), "Ghi nhầm con"));
        assertThat(result.status()).isEqualTo("VOIDED");
        assertThat(dose(s.id(), herd.get(0), 1).getStatus()).isEqualTo("PLANNED");
    }

    @Test
    void utcid02_voidOnAStoppedScheduleCancelsTheDose() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        Long id = give(herd.get(0), dose(s.id(), herd.get(0), 1)).vaccinationIds().get(0);
        vaccination.stopSchedule(farm.getId(), s.id(), key(), scheduleVersion(s.id()), "Kết thúc");
        vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), "Ghi nhầm con"));
        assertThat(dose(s.id(), herd.get(0), 1).getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void utcid03_unscheduledRecordWithoutReasonIsVoided() {
        Long id = give(herd.get(0), null).vaccinationIds().get(0);
        var result = vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), null));
        assertThat(result.status()).isEqualTo("VOIDED");
        assertThat(em.find(Vaccination.class, id)).isNotNull();
    }

    @Test
    void utcid04_staleVersionIsRejected() {
        Long id = give(herd.get(0), null).vaccinationIds().get(0);
        assertDomain(() -> vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id) + 1, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid05_alreadyVoidedRecordIsRejected() {
        Long id = give(herd.get(0), null).vaccinationIds().get(0);
        vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), null));
        assertDomain(() -> vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), null)), MessageCodes.COM_05);
    }

    @Test
    void utcid06_recordOfAnotherFarmIsNotFound() {
        Long id = give(herd.get(0), null).vaccinationIds().get(0);
        Integer version = vaccinationVersion(id);
        var other = farm();
        actAs(memberWithRole(other, vn.edu.fpt.beefcare.domain.enumeration.FarmRole.MANAGER));
        assertDomain(() -> vaccination.voidRecord(other.getId(), id, key(), new CareDtos.VoidRecord(version, null)), MessageCodes.COM_08);
    }

    @Test
    void utcid07_technicianCannotVoid() {
        Long id = give(herd.get(0), null).vaccinationIds().get(0);
        actAs(technician);
        assertDomain(() -> vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), null)), MessageCodes.COM_01);
    }
}
