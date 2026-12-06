package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.Vaccination;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "VaccCmdSvc.correct" – UC-FE09-06 Correct Vaccination Record. */
class VaccinationCorrectUnitTest extends VaccinationTestBase {

    Long given() {
        return give(herd.get(0), null).vaccinationIds().get(0);
    }

    CareDtos.CorrectVaccination change(Integer version, String dose, Integer withdrawal, String reason) {
        return new CareDtos.CorrectVaccination(version, null, null, null, null, dose, null, null, reason, withdrawal);
    }

    @Test
    void utcid01_doseIsCorrectedAndMarked() {
        Long id = given();
        var result = vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), "3 ml", null, "Ghi sai liều"));
        assertThat(result.corrected()).isTrue();
        assertThat(em.find(Vaccination.class, id).getDose()).isEqualTo("3 ml");
    }

    @Test
    void utcid02_newWithdrawalMovesTheEndDate() {
        Long id = given();
        var result = vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), null, 21, null));
        assertThat(result.withdrawalEndDate()).isEqualTo(TODAY.plusDays(21));
    }

    @Test
    void utcid03_withdrawalZeroClearsTheEndDate() {
        Long id = given();
        var result = vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), null, 0, null));
        assertThat(result.withdrawalEndDate()).isNull();
    }

    @Test
    void utcid04_staleVersionIsRejected() {
        Long id = given();
        assertDomain(() -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id) + 1, "3 ml", null, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid05_voidedRecordCannotBeCorrected() {
        Long id = given();
        vaccination.voidRecord(farm.getId(), id, key(), new CareDtos.VoidRecord(vaccinationVersion(id), "Ghi nhầm"));
        assertDomain(() -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), "3 ml", null, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid06_invalidDoseIsRejected() {
        Long id = given();
        assertDomain(() -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), "0 ml", null, null)), MessageCodes.COM_10);
    }

    @Test
    void utcid07_withdrawalAbove365IsRejected() {
        Long id = given();
        assertDomain(() -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), null, 366, null)), MessageCodes.COM_10);
    }

    @Test
    void utcid08_reasonAbove500IsRejected() {
        Long id = given();
        assertDomain(() -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), "3 ml", null, "x".repeat(501))), MessageCodes.COM_10);
    }

    @Test
    void utcid09_technicianCannotCorrect() {
        Long id = given();
        actAs(technician);
        assertDomain(() -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), "3 ml", null, null)), MessageCodes.COM_01);
    }

    @Test
    void utcid10_vaccineIsReplacedByAnotherInUse() {
        Long id = given();
        var other = vaccine(7, true);
        vaccination.correct(farm.getId(), id, key(), new CareDtos.CorrectVaccination(vaccinationVersion(id), other.id(), null, null, null, null, null, null, null));
        assertThat(em.find(Vaccination.class, id).getVaccine().getId()).isEqualTo(other.id());
    }

    @Test
    void utcid11_vaccineNoLongerInUseIsRejected() {
        Long id = given();
        var stopped = vaccine(7, false);
        assertDomain(() -> vaccination.correct(farm.getId(), id, key(),
            new CareDtos.CorrectVaccination(vaccinationVersion(id), stopped.id(), null, null, null, null, null, null, null)), MessageCodes.FE18_08);
    }

    @Test
    void utcid12_futureAdministeredAtIsRejected() {
        Long id = given();
        assertDomain(() -> vaccination.correct(farm.getId(), id, key(),
            new CareDtos.CorrectVaccination(vaccinationVersion(id), null, null, NOW.plusSeconds(3600), null, null, null, null, null)), MessageCodes.COM_07);
    }

    @Test
    void utcid13_historicalRecordRejectsWithdrawal() {
        Long id = vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.id(), "HISTORICAL", TODAY.minusDays(60), null, null, null, null, null,
            "Thú y xã", java.util.List.of(new CareDtos.VaccinationAnimal(herd.get(0).getId(), null, null)))).vaccinationIds().get(0);
        assertDomain(() -> vaccination.correct(farm.getId(), id, key(), change(vaccinationVersion(id), null, 7, null)), MessageCodes.COM_10);
    }
}
