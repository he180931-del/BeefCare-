package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "CareReadSvc.healthCases" – UC-FE10-01 View Health Cases and Treatment History. */
class HealthCasesUnitTest extends HealthTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     C1 has OPEN case H1 with one treatment.
     * Input
     *     tab = null
     * Output
     *     HealthCaseRow.status = OPEN
     *     HealthCaseRow.treatmentCount = 1
     */
    @Test
    void healthCasesUTCID01_defaultTabListsOpenCasesWithTreatmentCount() {
        var c = open(sick);
        health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 3, 30, null));
        var page = reads.healthCases(farm.getId(), null, null, null, null, null, null, null, null, null, null);
        assertThat(page.items()).as("healthCases UTCID01 is failed").singleElement().satisfies(r -> {
            assertThat(r.id()).as("healthCases UTCID01 is failed").isEqualTo(c.id());
            assertThat(r.status()).as("healthCases UTCID01 is failed").isEqualTo("OPEN");
            assertThat(r.treatmentCount()).as("healthCases UTCID01 is failed").isEqualTo(1L);
        });
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     *     H1 is CLOSED as RECOVERED.
     * Input
     *     tab = closed
     *     sort / dir = caseCode / asc
     * Output
     *     HealthCaseRow.outcome = RECOVERED
     */
    @Test
    void healthCasesUTCID02_closedTabListsClosedCases() {
        var c = open(sick);
        health.updateStatus(farm.getId(), c.id(), key(), status(c.id(), "CLOSE", "RECOVERED", null, null));
        var page = reads.healthCases(farm.getId(), "closed", null, null, null, null, null, 0, 20, "caseCode", "asc");
        assertThat(page.items()).as("healthCases UTCID02 is failed").extracting(r -> r.outcome()).containsExactly("RECOVERED");
    }

    /**
     * Test Case ID: UTCID03 (Normal)
     * Precondition
     *     Caller is Manager.
     *     C1 and C2 each have an OPEN case.
     * Input
     *     tab = ALL
     *     search = code of C1
     *     size = 200
     * Output
     *     HealthCaseRow.cattleId = C1 (single row)
     */
    @Test
    void healthCasesUTCID03_searchByCattleCode() {
        open(sick);
        open(steer());
        var page = reads.healthCases(farm.getId(), "ALL", sick.getDisplayCode(), null, null, null, null, 0, 200, null, null);
        assertThat(page.items()).as("healthCases UTCID03 is failed").singleElement().satisfies(r -> assertThat(r.cattleId()).as("healthCases UTCID03 is failed").isEqualTo(sick.getId()));
    }

    /**
     * Test Case ID: UTCID04 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     tab = OPEN
     * Output
     *     HealthCasePage.items = empty
     *     HealthCasePage.total = 0
     */
    @Test
    void healthCasesUTCID04_noCasesReturnsEmptyPage() {
        var page = reads.healthCases(farm.getId(), "OPEN", null, null, null, null, null, null, null, null, null);
        assertThat(page.items()).as("healthCases UTCID04 is failed").isEmpty();
        assertThat(page.total()).as("healthCases UTCID04 is failed").isZero();
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     tab = PENDING
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void healthCasesUTCID05_unknownTabIsRejected() {
        assertDomain("healthCases UTCID05", () -> reads.healthCases(farm.getId(), "PENDING", null, null, null, null, null, null, null, null, null), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     from / to = 2026-10-28 / 2026-10-27
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void healthCasesUTCID06_periodStartAfterEndIsRejected() {
        assertDomain("healthCases UTCID06", () -> reads.healthCases(farm.getId(), "ALL", null, null, null, TODAY, TODAY.minusDays(1), null, null, null, null), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     sort = severity
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void healthCasesUTCID07_unknownSortIsRejected() {
        assertDomain("healthCases UTCID07", () -> reads.healthCases(farm.getId(), "ALL", null, null, null, null, null, null, null, "severity", null), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID08 (Normal)
     * Precondition
     *     Caller is Technician.
     *     C1 has OPEN case H1.
     * Input
     *     tab = null
     * Output
     *     HealthCasePage.items = 1 item
     */
    @Test
    void healthCasesUTCID08_technicianCanView() {
        open(sick);
        actAs(technician);
        assertThat(reads.healthCases(farm.getId(), null, null, null, null, null, null, null, null, null, null).items()).as("healthCases UTCID08 is failed").hasSize(1);
    }
}
