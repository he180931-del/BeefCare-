package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "CareReadSvc.healthCases" – UC-FE10-01 View Health Cases and Treatment History. */
class HealthCasesUnitTest extends HealthTestBase {

    @Test
    void utcid01_defaultTabListsOpenCasesWithTreatmentCount() {
        var c = open(sick);
        health.recordTreatment(farm.getId(), c.id(), key(), treatment(c.id(), null, "20 ml", 3, 30, null));
        var page = reads.healthCases(farm.getId(), null, null, null, null, null, null, null, null, null, null);
        assertThat(page.items()).singleElement().satisfies(r -> {
            assertThat(r.id()).isEqualTo(c.id());
            assertThat(r.status()).isEqualTo("OPEN");
            assertThat(r.treatmentCount()).isEqualTo(1L);
        });
    }

    @Test
    void utcid02_closedTabListsClosedCases() {
        var c = open(sick);
        health.updateStatus(farm.getId(), c.id(), key(), status(c.id(), "CLOSE", "RECOVERED", null, null));
        var page = reads.healthCases(farm.getId(), "closed", null, null, null, null, null, 0, 20, "caseCode", "asc");
        assertThat(page.items()).extracting(r -> r.outcome()).containsExactly("RECOVERED");
    }

    @Test
    void utcid03_searchByCattleCode() {
        open(sick);
        open(steer());
        var page = reads.healthCases(farm.getId(), "ALL", sick.getDisplayCode(), null, null, null, null, 0, 200, null, null);
        assertThat(page.items()).singleElement().satisfies(r -> assertThat(r.cattleId()).isEqualTo(sick.getId()));
    }

    @Test
    void utcid04_noCasesReturnsEmptyPage() {
        var page = reads.healthCases(farm.getId(), "OPEN", null, null, null, null, null, null, null, null, null);
        assertThat(page.items()).isEmpty();
        assertThat(page.total()).isZero();
    }

    @Test
    void utcid05_unknownTabIsRejected() {
        assertDomain(() -> reads.healthCases(farm.getId(), "PENDING", null, null, null, null, null, null, null, null, null), MessageCodes.COM_10);
    }

    @Test
    void utcid06_periodStartAfterEndIsRejected() {
        assertDomain(() -> reads.healthCases(farm.getId(), "ALL", null, null, null, TODAY, TODAY.minusDays(1), null, null, null, null), MessageCodes.COM_10);
    }

    @Test
    void utcid07_unknownSortIsRejected() {
        assertDomain(() -> reads.healthCases(farm.getId(), "ALL", null, null, null, null, null, null, null, "severity", null), MessageCodes.COM_10);
    }

    @Test
    void utcid08_technicianCanView() {
        open(sick);
        actAs(technician);
        assertThat(reads.healthCases(farm.getId(), null, null, null, null, null, null, null, null, null, null).items()).hasSize(1);
    }
}
