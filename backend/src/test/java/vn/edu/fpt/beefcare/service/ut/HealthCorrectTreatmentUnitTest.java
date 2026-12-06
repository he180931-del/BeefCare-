package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import vn.edu.fpt.beefcare.domain.Treatment;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "HealthCmdSvc.correctTreatment" – UC-FE10-05 Correct Treatment. */
class HealthCorrectTreatmentUnitTest extends HealthTestBase {

    Long treated() {
        var c = open(sick);
        return health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 3, 30, null)).id();
    }

    CareDtos.CorrectTreatment change(Integer version, String reason, String dose, Integer course, Integer withdrawal) {
        return new CareDtos.CorrectTreatment(version, reason, null, null, dose, null, course, withdrawal, null, null, null);
    }

    @Test
    void utcid01_newWithdrawalMovesTheCattleWithdrawal() {
        Long id = treated();
        var result = health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), "Theo hướng dẫn thú y mới", null, null, 35));
        assertThat(result.withdrawalBefore()).isEqualTo(TODAY.plusDays(32));
        assertThat(result.withdrawalAfter()).isEqualTo(TODAY.plusDays(37));
    }

    @Test
    void utcid02_doseIsCorrectedWithoutReason() {
        Long id = treated();
        var result = health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, "25 ml", null, null));
        assertThat(result.status()).isEqualTo("VALID");
    }

    @Test
    void utcid03_withdrawalZeroEndsOnTheLastDoseDay() {
        Long id = treated();
        var result = health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, null, 1, 0));
        assertThat(result.withdrawalAfter()).isEqualTo(TODAY);
    }

    @Test
    void utcid04_staleVersionIsRejected() {
        Long id = treated();
        assertDomain(() -> health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id) + 1, null, "25 ml", null, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid05_voidedTreatmentCannotBeCorrected() {
        Long id = treated();
        health.voidTreatment(farm.getId(), id, key(), new CareDtos.VoidRecord(treatmentVersion(id), "Ghi nhầm"));
        assertDomain(() -> health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, "25 ml", null, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid06_courseZeroIsRejected() {
        Long id = treated();
        assertDomain(() -> health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, null, 0, null)), MessageCodes.COM_10);
    }

    @Test
    void utcid07_withdrawalAbove365IsRejected() {
        Long id = treated();
        assertDomain(() -> health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, null, null, 366)), MessageCodes.COM_10);
    }

    @Test
    void utcid08_treatmentOfAnotherFarmIsNotFound() {
        Long id = treated();
        var other = farm();
        actAs(memberWithRole(other, vn.edu.fpt.beefcare.domain.enumeration.FarmRole.MANAGER));
        assertDomain(() -> health.correctTreatment(other.getId(), id, key(), change(1, null, "25 ml", null, null)), MessageCodes.COM_08);
    }

    @Test
    void utcid09_courseAbove30IsRejected() {
        Long id = treated();
        assertDomain(() -> health.correctTreatment(farm.getId(), id, key(), change(treatmentVersion(id), null, null, 31, null)), MessageCodes.COM_10);
    }

    @Test
    void utcid10_medicineIsReplacedByAnotherInUse() {
        Long id = treated();
        var other = medicine(14, true);
        health.correctTreatment(farm.getId(), id, key(), new CareDtos.CorrectTreatment(treatmentVersion(id), null, other.id(), null, null, null, null, null, null, null, null));
        assertThat(em.find(Treatment.class, id).getMedicine().getId()).isEqualTo(other.id());
    }

    @Test
    void utcid11_medicineNoLongerInUseIsRejected() {
        Long id = treated();
        var stopped = medicine(14, false);
        assertDomain(() -> health.correctTreatment(farm.getId(), id, key(),
            new CareDtos.CorrectTreatment(treatmentVersion(id), null, stopped.id(), null, null, null, null, null, null, null, null)), MessageCodes.FE18_08);
    }

    @Test
    void utcid12_futureAdministeredAtIsRejected() {
        Long id = treated();
        assertDomain(() -> health.correctTreatment(farm.getId(), id, key(),
            new CareDtos.CorrectTreatment(treatmentVersion(id), null, null, NOW.plusSeconds(3600), null, null, null, null, null, null, null)), MessageCodes.COM_07);
    }
}
