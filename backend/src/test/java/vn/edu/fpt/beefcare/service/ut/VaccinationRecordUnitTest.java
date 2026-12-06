package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.Vaccination;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.record" – UC-FE09-04 Record Vaccination. */
class VaccinationRecordUnitTest extends VaccinationTestBase {

    CareDtos.RecordVaccinations onFarm(Integer withdrawal, String dose, List<CareDtos.VaccinationAnimal> animals) {
        return new CareDtos.RecordVaccinations(tht.id(), "ON_FARM", null, NOW.minusSeconds(600), null, dose, null, withdrawal, "Local Manager", animals);
    }

    List<CareDtos.VaccinationAnimal> animals(int count) {
        return herd.subList(0, count).stream().map(c -> new CareDtos.VaccinationAnimal(c.getId(), null, null)).toList();
    }

    @Test
    void utcid01_scheduledBatchMarksDosesDoneAndSetsWithdrawal() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        List<CareDtos.VaccinationAnimal> batch = herd.stream().map(c -> {
            var d = dose(s.id(), c, 1);
            return new CareDtos.VaccinationAnimal(c.getId(), d.getId(), d.getVersion());
        }).toList();
        var result = vaccination.record(farm.getId(), key(), onFarm(null, null, batch));
        assertThat(result.vaccinatedCount()).isEqualTo(3);
        assertThat(dose(s.id(), herd.get(0), 1).getStatus()).isEqualTo("DONE");
        Vaccination saved = em.find(Vaccination.class, result.vaccinationIds().get(0));
        assertThat(saved.getWithdrawalEndDate()).isEqualTo(TODAY.plusDays(14));
        assertThat(saved.getDose()).isEqualTo("2 ml");
    }

    @Test
    void utcid02_historicalRecordHasNoWithdrawal() {
        var result = vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.id(), "HISTORICAL", TODAY.minusDays(60), null, null, null, null, 14,
            "Thú y xã", animals(1)));
        Vaccination saved = em.find(Vaccination.class, result.vaccinationIds().get(0));
        assertThat(saved.getSource()).isEqualTo("HISTORICAL");
        assertThat(saved.getWithdrawalEndDate()).isNull();
    }

    @Test
    void utcid03_withdrawalOf365DaysIsAccepted() {
        var result = vaccination.record(farm.getId(), key(), onFarm(365, null, animals(1)));
        assertThat(em.find(Vaccination.class, result.vaccinationIds().get(0)).getWithdrawalEndDate()).isEqualTo(TODAY.plusDays(365));
    }

    @Test
    void utcid04_exitedCattleIsSkippedAndTheBatchContinues() {
        var gone = exited(steer());
        var animals = List.of(new CareDtos.VaccinationAnimal(herd.get(0).getId(), null, null), new CareDtos.VaccinationAnimal(gone.getId(), null, null));
        var result = vaccination.record(farm.getId(), key(), onFarm(null, null, animals));
        assertThat(result.vaccinatedCount()).isEqualTo(1);
        assertThat(result.skipped()).singleElement().satisfies(s -> assertThat(s.messageCode()).isEqualTo(MessageCodes.COM_13));
    }

    @Test
    void utcid05_withdrawalAbove365IsRejected() {
        assertDomain(() -> vaccination.record(farm.getId(), key(), onFarm(366, null, animals(1))), MessageCodes.COM_10);
    }

    @Test
    void utcid06_futureTimeIsRejected() {
        assertDomain(() -> vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.id(), "ON_FARM", null, NOW.plusSeconds(3600), null, null, null, null,
            "Local Manager", animals(1))), MessageCodes.COM_07);
    }

    @Test
    void utcid07_emptyAnimalListIsRejected() {
        assertDomain(() -> vaccination.record(farm.getId(), key(), onFarm(null, null, List.of())), MessageCodes.COM_06);
    }

    @Test
    void utcid08_unknownSourceIsRejected() {
        assertDomain(() -> vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.id(), "IMPORTED", null, NOW, null, null, null, null,
            "Local Manager", animals(1))), MessageCodes.COM_10);
    }

    @Test
    void utcid09_vaccineNoLongerInUseIsRejected() {
        var stopped = vaccine(0, false);
        assertDomain(() -> vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(stopped.id(), "ON_FARM", null, NOW, null, null, null, null,
            "Local Manager", animals(1))), MessageCodes.FE18_08);
    }

    @Test
    void utcid10_invalidDoseTextIsRejected() {
        assertDomain(() -> vaccination.record(farm.getId(), key(), onFarm(null, "hai ml", animals(1))), MessageCodes.COM_10);
    }

    @Test
    void utcid11_technicianCannotRecord() {
        actAs(technician);
        assertDomain(() -> vaccination.record(farm.getId(), key(), onFarm(null, null, animals(1))), MessageCodes.COM_01);
    }

    @Test
    void utcid12_batchNoAbove50IsRejected() {
        assertDomain(() -> vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.id(), "ON_FARM", null, NOW.minusSeconds(600), "L".repeat(51),
            null, null, null, "Local Manager", animals(1))), MessageCodes.COM_10);
    }

    @Test
    void utcid13_sameAnimalTwiceIsRejected() {
        var twice = List.of(new CareDtos.VaccinationAnimal(herd.get(0).getId(), null, null), new CareDtos.VaccinationAnimal(herd.get(0).getId(), null, null));
        assertDomain(() -> vaccination.record(farm.getId(), key(), onFarm(null, null, twice)), MessageCodes.COM_10);
    }

    @Test
    void utcid14_doseScheduledForAnotherAnimalIsRejected() {
        var s = schedule("Tiêm THT tháng 10", 2, 28, herd);
        var d = dose(s.id(), herd.get(1), 1);
        var wrong = List.of(new CareDtos.VaccinationAnimal(herd.get(0).getId(), d.getId(), d.getVersion()));
        assertDomain(() -> vaccination.record(farm.getId(), key(), onFarm(null, null, wrong)), MessageCodes.COM_10);
    }
}
