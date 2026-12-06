package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.HealthCase;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "HealthCmdSvc.updateStatus" – UC-FE10-03 Update Health Case Status and Observation. */
class HealthUpdateStatusUnitTest extends HealthTestBase {

    @Test
    void utcid01_keepAddsAFollowUpAndStaysOpen() {
        var opened = open(sick);
        var result = health.updateStatus(farm.getId(), opened.id(), key(), status(opened.id(), "KEEP", null, "IMPROVED", "Đỡ sốt, ăn lại ít cỏ"));
        assertThat(result.status()).isEqualTo("OPEN");
        assertThat(result.observationId()).isNotNull();
    }

    @Test
    void utcid02_closeAsRecovered() {
        var opened = open(sick);
        var result = health.updateStatus(farm.getId(), opened.id(), key(), status(opened.id(), "CLOSE", "RECOVERED", null, null));
        assertThat(result.status()).isEqualTo("CLOSED");
        assertThat(result.outcome()).isEqualTo("RECOVERED");
    }

    @Test
    void utcid03_toChronicThenBackToOpen() {
        var opened = open(sick);
        var chronic = health.updateStatus(farm.getId(), opened.id(), key(), status(opened.id(), "TO_CHRONIC", null, null, null));
        assertThat(chronic.status()).isEqualTo("CHRONIC");
        assertThat(chronic.chronicSince()).isEqualTo(TODAY);
        var reopened = health.updateStatus(farm.getId(), opened.id(), key(),
            new vn.edu.fpt.beefcare.service.dto.CareDtos.CaseStatus(caseVersion(opened.id()), "TO_OPEN", null, null, null, null, null, null, null, NOW.minusSeconds(60), null));
        assertThat(reopened.status()).isEqualTo("OPEN");
    }

    @Test
    void utcid04_closeAsDiedCreatesPendingExitVoucher() {
        var opened = open(sick);
        var result = health.updateStatus(farm.getId(), opened.id(), key(), status(opened.id(), "CLOSE", "DIED", null, null));
        assertThat(result.status()).isEqualTo("CLOSED");
        assertThat(result.pendingExitVoucherId()).isNotNull();
    }

    @Test
    void utcid05_keepWithoutProgressIsRejected() {
        var opened = open(sick);
        assertDomain(() -> health.updateStatus(farm.getId(), opened.id(), key(), status(opened.id(), "KEEP", null, null, "Ăn ít")), MessageCodes.COM_06);
    }

    @Test
    void utcid06_closeWithoutOutcomeIsRejected() {
        var opened = open(sick);
        assertDomain(() -> health.updateStatus(farm.getId(), opened.id(), key(), status(opened.id(), "CLOSE", null, null, null)), MessageCodes.COM_06);
    }

    @Test
    void utcid07_toOpenFromOpenIsRejected() {
        var opened = open(sick);
        assertDomain(() -> health.updateStatus(farm.getId(), opened.id(), key(), status(opened.id(), "TO_OPEN", null, null, null)), MessageCodes.COM_10);
    }

    @Test
    void utcid08_closedCaseCannotBeUpdated() {
        var opened = open(sick);
        health.updateStatus(farm.getId(), opened.id(), key(), status(opened.id(), "CLOSE", "RECOVERED", null, null));
        assertDomain(() -> health.updateStatus(farm.getId(), opened.id(), key(), status(opened.id(), "KEEP", null, "IMPROVED", "Ăn tốt")), MessageCodes.COM_05);
    }

    @Test
    void utcid09_updateBeforeTheLatestEntryIsRejected() {
        var opened = open(sick);
        assertDomain(() -> health.updateStatus(farm.getId(), opened.id(), key(),
            new vn.edu.fpt.beefcare.service.dto.CareDtos.CaseStatus(caseVersion(opened.id()), "KEEP", "Ăn ít", "UNCHANGED", null, null, null, null, null, hoursAgo(6), null)),
            "MSG-FE10-07");
    }

    @Test
    void utcid10_staleVersionIsRejected() {
        var opened = open(sick);
        Integer stale = caseVersion(opened.id()) + 1;
        assertDomain(() -> health.updateStatus(farm.getId(), opened.id(), key(),
            new vn.edu.fpt.beefcare.service.dto.CareDtos.CaseStatus(stale, "CLOSE", null, null, null, null, "RECOVERED", null, null, hoursAgo(1), null)), MessageCodes.COM_05);
        assertThat(em.find(HealthCase.class, opened.id()).getStatus()).isEqualTo("OPEN");
    }
}
