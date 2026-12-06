package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.HealthCase;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "HealthCmdSvc.reopen" – UC-FE10-03 Reopen a closed health case. */
class HealthReopenUnitTest extends HealthTestBase {

    HealthCase closed(String outcome) {
        return closed(open(sick), outcome);
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     H1 is CLOSED as RECOVERED.
     * Input
     *     ReopenCase.reason = '  Sốt lại 39,8 °C  '
     * Output
     *     HealthCaseResult.status = OPEN
     *     HealthCaseResult.outcome = null
     */
    @Test
    void reopenUTCID01_recoveredCaseIsReopened() {
        var c = closed("RECOVERED");
        var result = health.reopen(farm.getId(), c.getId(), key(), new CareDtos.ReopenCase(caseVersion(c.getId()), "  Sốt lại 39,8 °C  "));
        assertThat(result.status()).as("reopen UTCID01 is failed").isEqualTo("OPEN");
        assertThat(result.outcome()).as("reopen UTCID01 is failed").isNull();
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Owner.
     *     H1 is CLOSED as DIED (pending exit voucher).
     * Input
     *     ReopenCase.reason = Bò còn sống
     * Output
     *     HealthCaseResult.status = OPEN
     */
    @Test
    void reopenUTCID02_ownerReopensADiedCaseAndDismissesTheVoucher() {
        var c = closed("DIED");
        actAs(FarmRole.OWNER);
        var result = health.reopen(farm.getId(), c.getId(), key(), new CareDtos.ReopenCase(caseVersion(c.getId()), "Bò còn sống"));
        assertThat(result.status()).as("reopen UTCID02 is failed").isEqualTo("OPEN");
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     H1 is CLOSED as RECOVERED.
     * Input
     *     ReopenCase.reason = 500 characters
     * Output
     *     HealthCaseResult.status = OPEN
     */
    @Test
    void reopenUTCID03_reasonOf500CharactersIsAccepted() {
        var c = closed("RECOVERED");
        assertThat(health.reopen(farm.getId(), c.getId(), key(), new CareDtos.ReopenCase(caseVersion(c.getId()), "x".repeat(500))).status()).as("reopen UTCID03 is failed").isEqualTo("OPEN");
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     H1 is CLOSED as RECOVERED.
     * Input
     *     ReopenCase.reason = blank
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void reopenUTCID04_blankReasonIsRejected() {
        var c = closed("RECOVERED");
        assertDomain("reopen UTCID04", () -> health.reopen(farm.getId(), c.getId(), key(), new CareDtos.ReopenCase(caseVersion(c.getId()), "  ")), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     H1 is CLOSED as RECOVERED.
     * Input
     *     ReopenCase.reason = 501 characters
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void reopenUTCID05_reasonAbove500IsRejected() {
        var c = closed("RECOVERED");
        assertDomain("reopen UTCID05", () -> health.reopen(farm.getId(), c.getId(), key(), new CareDtos.ReopenCase(caseVersion(c.getId()), "x".repeat(501))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Case H1 of C1 OPEN since 05:00 (MODERATE).
     * Input
     *     ReopenCase.reason = Sốt lại
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void reopenUTCID06_openCaseCannotBeReopened() {
        var opened = open(sick);
        assertDomain("reopen UTCID06", () -> health.reopen(farm.getId(), opened.getId(), key(), new CareDtos.ReopenCase(caseVersion(opened.getId()), "Sốt lại")), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     H1 is CLOSED as DIED (pending exit voucher).
     * Input
     *     ReopenCase.reason = Bò còn sống
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void reopenUTCID07_managerCannotReopenADiedCase() {
        var c = closed("DIED");
        assertDomain("reopen UTCID07", () -> health.reopen(farm.getId(), c.getId(), key(), new CareDtos.ReopenCase(caseVersion(c.getId()), "Bò còn sống")), MessageCodes.COM_01);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     H1 is CLOSED as RECOVERED.
     * Input
     *     ReopenCase.expectedVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void reopenUTCID08_staleVersionIsRejected() {
        var c = closed("RECOVERED");
        assertDomain("reopen UTCID08", () -> health.reopen(farm.getId(), c.getId(), key(), new CareDtos.ReopenCase(caseVersion(c.getId()) + 1, "Sốt lại")), MessageCodes.COM_05);
    }
}
