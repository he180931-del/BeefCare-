package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.service.GrowthOverviewService;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "GrowthOverviewSvc.list" – UC-FE08-02 View Growth and BCS History (cả đàn). */
class GrowthListUnitTest extends CareUnitTestBase {

    @Autowired
    GrowthOverviewService overview;

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Two ACTIVE steers weighed 10-23, one EXITED steer.
     * Input
     *     window = 30
     *     page / size = 0 / 20
     * Output
     *     Page.total = 2
     */
    @Test
    void listUTCID01_onlyActiveCattleAreListed() {
        Cattle a = steer();
        Cattle b = steer();
        exited(steer());
        weight(a, TODAY.minusDays(5), "330");
        weight(b, TODAY.minusDays(5), "310");
        GrowthOverviewService.Page page = overview.list(farm.getId(), null, null, null, null, null, 30, 0, 20, null);
        assertThat(page.total()).as("list UTCID01 is failed").isEqualTo(2);
        assertThat(page.items()).as("list UTCID01 is failed").extracting(GrowthOverviewService.Row::cattleId).containsExactlyInAnyOrder(a.getId(), b.getId());
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Two ACTIVE steers A and B.
     * Input
     *     q = code of A
     *     window = 90
     *     sort = -code
     * Output
     *     Page.total = 1
     *     Row.code = code of A
     */
    @Test
    void listUTCID02_searchByCodeNarrowsTheList() {
        Cattle a = steer();
        steer();
        GrowthOverviewService.Page page = overview.list(farm.getId(), a.getDisplayCode(), null, null, null, null, 90, 0, 20, "-code");
        assertThat(page.total()).as("list UTCID02 is failed").isEqualTo(1);
        assertThat(page.items().get(0).code()).as("list UTCID02 is failed").isEqualTo(a.getDisplayCode());
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     One ACTIVE steer.
     * Input
     *     window = 180
     *     page / size = 0 / 200
     *     sort = code
     * Output
     *     Page.size = 200
     *     Page.windowDays = 180
     */
    @Test
    void listUTCID03_maximumPageSizeIsAccepted() {
        steer();
        GrowthOverviewService.Page page = overview.list(farm.getId(), null, null, null, null, null, 180, 0, 200, "code");
        assertThat(page.size()).as("list UTCID03 is failed").isEqualTo(200);
        assertThat(page.windowDays()).as("list UTCID03 is failed").isEqualTo(180);
    }

    /**
     * Test Case ID: UTCID04 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     Farm F has no animal.
     * Input
     *     window = 30
     *     page / size = 0 / 20
     * Output
     *     Page.total = 0
     *     Page.items = empty
     */
    @Test
    void listUTCID04_emptyHerdReturnsNoRows() {
        GrowthOverviewService.Page page = overview.list(farm.getId(), null, null, null, null, null, 30, 0, 20, null);
        assertThat(page.total()).as("list UTCID04 is failed").isZero();
        assertThat(page.items()).as("list UTCID04 is failed").isEmpty();
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     window = 60
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void listUTCID05_unsupportedWindowIsRejected() {
        assertDomain("list UTCID05", () -> overview.list(farm.getId(), null, null, null, null, null, 60, 0, 20, null), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     window = 30
     *     flag = HEAVY
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void listUTCID06_unknownFlagIsRejected() {
        assertDomain("list UTCID06", () -> overview.list(farm.getId(), null, null, null, null, "HEAVY", 30, 0, 20, null), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     window = 30
     *     page / size = 0 / 201
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void listUTCID07_pageSizeAboveMaximumIsRejected() {
        assertDomain("list UTCID07", () -> overview.list(farm.getId(), null, null, null, null, null, 30, 0, 201, null), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     window = 30
     *     sort = weight
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void listUTCID08_unknownSortIsRejected() {
        assertDomain("list UTCID08", () -> overview.list(farm.getId(), null, null, null, null, null, 30, 0, 20, "weight"), MessageCodes.COM_10);
    }
}
