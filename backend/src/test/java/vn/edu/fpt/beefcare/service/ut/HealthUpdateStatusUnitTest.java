package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.HealthCase;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "HealthCmdSvc.updateStatus" – UC-FE10-03 Update Health Case Status and Observation. */
class HealthUpdateStatusUnitTest extends HealthTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CaseStatus.action = KEEP
     *     CaseStatus.progress = IMPROVED
     *     CaseStatus.latestProgress = Đỡ sốt, ăn lại ít cỏ
     *     CaseStatus.observedAt = 09:00 today
     * Output
     *     HealthCaseResult.status = OPEN
     *     HealthCaseResult.observationId = not null
     */
    @Test
    void updateStatusUTCID01_keepAddsAFollowUpAndStaysOpen() {
        var opened = open(sick);
        var result = health.updateStatus(farm.getId(), opened.getId(), key(), status(opened.getId(), "KEEP", null, "IMPROVED", "Đỡ sốt, ăn lại ít cỏ"));
        assertThat(result.status()).as("updateStatus UTCID01 is failed").isEqualTo("OPEN");
        assertThat(result.observationId()).as("updateStatus UTCID01 is failed").isNotNull();
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CaseStatus.action = CLOSE
     *     CaseStatus.outcome = RECOVERED
     * Output
     *     HealthCaseResult.status = CLOSED
     *     HealthCaseResult.outcome = RECOVERED
     */
    @Test
    void updateStatusUTCID02_closeAsRecovered() {
        var opened = open(sick);
        var result = health.updateStatus(farm.getId(), opened.getId(), key(), status(opened.getId(), "CLOSE", "RECOVERED", null, null));
        assertThat(result.status()).as("updateStatus UTCID02 is failed").isEqualTo("CLOSED");
        assertThat(result.outcome()).as("updateStatus UTCID02 is failed").isEqualTo("RECOVERED");
    }

    /**
     * Test Case ID: UTCID03 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CaseStatus.action = Call 1: TO_CHRONIC
     *     CaseStatus.action = Call 2: TO_OPEN
     * Output
     *     HealthCaseResult.status = Call 1: CHRONIC
     *     HealthCaseResult.chronicSince = Call 1: 2026-10-28
     *     HealthCaseResult.status = Call 2: OPEN
     */
    @Test
    void updateStatusUTCID03_toChronicThenBackToOpen() {
        var opened = open(sick);
        var chronic = health.updateStatus(farm.getId(), opened.getId(), key(), status(opened.getId(), "TO_CHRONIC", null, null, null));
        assertThat(chronic.status()).as("updateStatus UTCID03 call 1 is failed").isEqualTo("CHRONIC");
        assertThat(chronic.chronicSince()).as("updateStatus UTCID03 call 1 is failed").isEqualTo(TODAY);
        var reopened = health.updateStatus(farm.getId(), opened.getId(), key(),
            new vn.edu.fpt.beefcare.service.dto.CareDtos.CaseStatus(caseVersion(opened.getId()), "TO_OPEN", null, null, null, null, null, null, null, NOW.minusSeconds(60), null));
        assertThat(reopened.status()).as("updateStatus UTCID03 call 2 is failed").isEqualTo("OPEN");
    }

    /**
     * Test Case ID: UTCID04 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CaseStatus.action = CLOSE
     *     CaseStatus.outcome = DIED
     * Output
     *     HealthCaseResult.status = CLOSED
     *     HealthCaseResult.pendingExitVoucherId = not null
     */
    @Test
    void updateStatusUTCID04_closeAsDiedCreatesPendingExitVoucher() {
        var opened = open(sick);
        var result = health.updateStatus(farm.getId(), opened.getId(), key(), status(opened.getId(), "CLOSE", "DIED", null, null));
        assertThat(result.status()).as("updateStatus UTCID04 is failed").isEqualTo("CLOSED");
        assertThat(result.pendingExitVoucherId()).as("updateStatus UTCID04 is failed").isNotNull();
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CaseStatus.action = KEEP
     *     CaseStatus.progress = null
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void updateStatusUTCID05_keepWithoutProgressIsRejected() {
        var opened = open(sick);
        assertDomain("updateStatus UTCID05", () -> health.updateStatus(farm.getId(), opened.getId(), key(), status(opened.getId(), "KEEP", null, null, "Ăn ít")), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CaseStatus.action = CLOSE
     *     CaseStatus.outcome = null
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void updateStatusUTCID06_closeWithoutOutcomeIsRejected() {
        var opened = open(sick);
        assertDomain("updateStatus UTCID06", () -> health.updateStatus(farm.getId(), opened.getId(), key(), status(opened.getId(), "CLOSE", null, null, null)), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CaseStatus.action = TO_OPEN
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void updateStatusUTCID07_toOpenFromOpenIsRejected() {
        var opened = open(sick);
        assertDomain("updateStatus UTCID07", () -> health.updateStatus(farm.getId(), opened.getId(), key(), status(opened.getId(), "TO_OPEN", null, null, null)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     H1 is CLOSED.
     * Input
     *     CaseStatus.action = KEEP
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void updateStatusUTCID08_closedCaseCannotBeUpdated() {
        var opened = open(sick);
        closed(opened, "RECOVERED");
        assertDomain("updateStatus UTCID08", () -> health.updateStatus(farm.getId(), opened.getId(), key(), status(opened.getId(), "KEEP", null, "IMPROVED", "Ăn tốt")), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CaseStatus.action = KEEP
     *     CaseStatus.observedAt = 04:00 today
     * Output
     *     exception MSG-FE10-07 (422)
     */
    @Test
    void updateStatusUTCID09_updateBeforeTheLatestEntryIsRejected() {
        var opened = open(sick);
        assertDomain("updateStatus UTCID09", () -> health.updateStatus(farm.getId(), opened.getId(), key(),
            new vn.edu.fpt.beefcare.service.dto.CareDtos.CaseStatus(caseVersion(opened.getId()), "KEEP", "Ăn ít", "UNCHANGED", null, null, null, null, null, hoursAgo(6), null)),
            "MSG-FE10-07");
    }

    /**
     * Test Case ID: UTCID10 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CaseStatus.expectedVersion = current + 1
     * Output
     *     HealthCase.status = OPEN (unchanged)
     *     exception MSG-COM-05 (409)
     */
    @Test
    void updateStatusUTCID10_staleVersionIsRejected() {
        var opened = open(sick);
        Integer stale = caseVersion(opened.getId()) + 1;
        assertDomain("updateStatus UTCID10", () -> health.updateStatus(farm.getId(), opened.getId(), key(),
            new vn.edu.fpt.beefcare.service.dto.CareDtos.CaseStatus(stale, "CLOSE", null, null, null, null, "RECOVERED", null, null, hoursAgo(1), null)), MessageCodes.COM_05);
        assertThat(caseById(opened.getId()).getStatus()).as("updateStatus UTCID10 is failed").isEqualTo("OPEN");
    }
}
