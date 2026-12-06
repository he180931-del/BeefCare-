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

    @Test
    void utcid01_onlyActiveCattleAreListed() {
        Cattle a = steer();
        Cattle b = steer();
        exited(steer());
        weight(a, TODAY.minusDays(5), "330");
        weight(b, TODAY.minusDays(5), "310");
        GrowthOverviewService.Page page = overview.list(farm.getId(), null, null, null, null, null, 30, 0, 20, null);
        assertThat(page.total()).isEqualTo(2);
        assertThat(page.items()).extracting(GrowthOverviewService.Row::cattleId).containsExactlyInAnyOrder(a.getId(), b.getId());
    }

    @Test
    void utcid02_searchByCodeNarrowsTheList() {
        Cattle a = steer();
        steer();
        GrowthOverviewService.Page page = overview.list(farm.getId(), a.getDisplayCode(), null, null, null, null, 90, 0, 20, "-code");
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.items().get(0).code()).isEqualTo(a.getDisplayCode());
    }

    @Test
    void utcid03_maximumPageSizeIsAccepted() {
        steer();
        GrowthOverviewService.Page page = overview.list(farm.getId(), null, null, null, null, null, 180, 0, 200, "code");
        assertThat(page.size()).isEqualTo(200);
        assertThat(page.windowDays()).isEqualTo(180);
    }

    @Test
    void utcid04_emptyHerdReturnsNoRows() {
        GrowthOverviewService.Page page = overview.list(farm.getId(), null, null, null, null, null, 30, 0, 20, null);
        assertThat(page.total()).isZero();
        assertThat(page.items()).isEmpty();
    }

    @Test
    void utcid05_unsupportedWindowIsRejected() {
        assertDomain(() -> overview.list(farm.getId(), null, null, null, null, null, 60, 0, 20, null), MessageCodes.COM_10);
    }

    @Test
    void utcid06_unknownFlagIsRejected() {
        assertDomain(() -> overview.list(farm.getId(), null, null, null, null, "HEAVY", 30, 0, 20, null), MessageCodes.COM_10);
    }

    @Test
    void utcid07_pageSizeAboveMaximumIsRejected() {
        assertDomain(() -> overview.list(farm.getId(), null, null, null, null, null, 30, 0, 201, null), MessageCodes.COM_10);
    }

    @Test
    void utcid08_unknownSortIsRejected() {
        assertDomain(() -> overview.list(farm.getId(), null, null, null, null, null, 30, 0, 20, "weight"), MessageCodes.COM_10);
    }
}
