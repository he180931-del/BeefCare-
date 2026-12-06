package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "HealthCmdSvc.reopen" – UC-FE10-03 Reopen a closed health case. */
class HealthReopenUnitTest extends HealthTestBase {

    CareDtos.HealthCaseResult closed(String outcome) {
        var opened = open(sick);
        health.updateStatus(farm.getId(), opened.id(), key(), status(opened.id(), "CLOSE", outcome, null, null));
        return opened;
    }

    @Test
    void utcid01_recoveredCaseIsReopened() {
        var c = closed("RECOVERED");
        var result = health.reopen(farm.getId(), c.id(), key(), new CareDtos.ReopenCase(caseVersion(c.id()), "  Sốt lại 39,8 °C  "));
        assertThat(result.status()).isEqualTo("OPEN");
        assertThat(result.outcome()).isNull();
    }

    @Test
    void utcid02_ownerReopensADiedCaseAndDismissesTheVoucher() {
        var c = closed("DIED");
        actAs(owner);
        var result = health.reopen(farm.getId(), c.id(), key(), new CareDtos.ReopenCase(caseVersion(c.id()), "Bò còn sống"));
        assertThat(result.status()).isEqualTo("OPEN");
    }

    @Test
    void utcid03_reasonOf500CharactersIsAccepted() {
        var c = closed("RECOVERED");
        assertThat(health.reopen(farm.getId(), c.id(), key(), new CareDtos.ReopenCase(caseVersion(c.id()), "x".repeat(500))).status()).isEqualTo("OPEN");
    }

    @Test
    void utcid04_blankReasonIsRejected() {
        var c = closed("RECOVERED");
        assertDomain(() -> health.reopen(farm.getId(), c.id(), key(), new CareDtos.ReopenCase(caseVersion(c.id()), "  ")), MessageCodes.COM_06);
    }

    @Test
    void utcid05_reasonAbove500IsRejected() {
        var c = closed("RECOVERED");
        assertDomain(() -> health.reopen(farm.getId(), c.id(), key(), new CareDtos.ReopenCase(caseVersion(c.id()), "x".repeat(501))), MessageCodes.COM_10);
    }

    @Test
    void utcid06_openCaseCannotBeReopened() {
        var opened = open(sick);
        assertDomain(() -> health.reopen(farm.getId(), opened.id(), key(), new CareDtos.ReopenCase(caseVersion(opened.id()), "Sốt lại")), MessageCodes.COM_05);
    }

    @Test
    void utcid07_managerCannotReopenADiedCase() {
        var c = closed("DIED");
        assertDomain(() -> health.reopen(farm.getId(), c.id(), key(), new CareDtos.ReopenCase(caseVersion(c.id()), "Bò còn sống")), MessageCodes.COM_01);
    }

    @Test
    void utcid08_staleVersionIsRejected() {
        var c = closed("RECOVERED");
        assertDomain(() -> health.reopen(farm.getId(), c.id(), key(), new CareDtos.ReopenCase(caseVersion(c.id()) + 1, "Sốt lại")), MessageCodes.COM_05);
    }
}
