package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.PregnancyEpisode;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.updatePregnancy" – UC-FE12-02 Update Pregnancy Status. */
class ReproductionUpdatePregnancyUnitTest extends ReproductionTestBase {

    PregnancyEpisode episode;

    void pregnantCow() {
        pregnant(dam, hoursAgo(20));
        episode = openEpisode(dam);
    }

    ReproductionDtos.PregnancyUpdateCommand update(Integer version, String type, java.time.Instant at, String details) {
        return new ReproductionDtos.PregnancyUpdateCommand(version, type, at, null, details, null);
    }

    Integer version() {
        em.flush();
        return versionOf(PregnancyEpisode.class, episode.getId());
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     PregnancyUpdateCommand.type = OBSERVATION
     *     PregnancyUpdateCommand.occurredAt = 08:00 today
     *     PregnancyUpdateCommand.details = Bụng to dần, ăn uống bình thường
     * Output
     *     PregnancyUpdateResult.type = OBSERVATION
     *     PregnancyUpdateResult.episodeStatus = OPEN
     */
    @Test
    void updatePregnancyUTCID01_observationKeepsThePregnancyOpen() {
        pregnantCow();
        var result = repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "OBSERVATION", hoursAgo(2), "Bụng to dần, ăn uống bình thường"));
        assertThat(result.type()).as("updatePregnancy UTCID01 is failed").isEqualTo("OBSERVATION");
        assertThat(result.episodeStatus()).as("updatePregnancy UTCID01 is failed").isEqualTo("OPEN");
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     PregnancyUpdateCommand.type = LOSS
     *     PregnancyUpdateCommand.details = Sẩy thai sáng sớm
     * Output
     *     PregnancyUpdateResult.episodeStatus = not OPEN
     *     PregnancyUpdateResult.reproStatus = not PREGNANT
     */
    @Test
    void updatePregnancyUTCID02_lossEndsThePregnancy() {
        pregnantCow();
        var result = repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "LOSS", hoursAgo(2), "Sẩy thai sáng sớm"));
        assertThat(result.episodeStatus()).as("updatePregnancy UTCID02 is failed").isNotEqualTo("OPEN");
        assertThat(result.reproStatus()).as("updatePregnancy UTCID02 is failed").isNotEqualTo("PREGNANT");
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     PregnancyUpdateCommand.type = COMPLICATION
     *     PregnancyUpdateCommand.occurredAt = 14:00 yesterday
     * Output
     *     PregnancyUpdateResult.status = VALID
     */
    @Test
    void updatePregnancyUTCID03_updateAtTheConfirmationTimeIsAccepted() {
        pregnantCow();
        assertThat(repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "COMPLICATION", hoursAgo(20), "Phù chân")).status()).as("updatePregnancy UTCID03 is failed").isEqualTo("VALID");
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     PregnancyUpdateCommand.occurredAt = 13:00 yesterday
     * Output
     *     exception MSG-FE11-10 (422)
     */
    @Test
    void updatePregnancyUTCID04_updateBeforeTheConfirmingCheckIsRejected() {
        pregnantCow();
        assertDomain("updatePregnancy UTCID04", () -> repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "OBSERVATION", hoursAgo(21), "Theo dõi")), "MSG-FE11-10");
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     PregnancyUpdateCommand.type = ABORTION
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void updatePregnancyUTCID05_unknownTypeIsRejected() {
        pregnantCow();
        assertDomain("updatePregnancy UTCID05", () -> repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "ABORTION", hoursAgo(2), "Theo dõi")), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     PregnancyUpdateCommand.details = blank
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void updatePregnancyUTCID06_blankDetailsAreRejected() {
        pregnantCow();
        assertDomain("updatePregnancy UTCID06", () -> repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "OBSERVATION", hoursAgo(2), "  ")), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     P1 was closed by a LOSS update.
     * Input
     *     PregnancyUpdateCommand.type = OBSERVATION
     * Output
     *     exception MSG-FE12-12 (409)
     */
    @Test
    void updatePregnancyUTCID07_closedPregnancyCannotBeUpdated() {
        pregnantCow();
        repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "LOSS", hoursAgo(2), "Sẩy thai"));
        assertDomain("updatePregnancy UTCID07", () -> repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "OBSERVATION", hoursAgo(1), "Theo dõi")), "MSG-FE12-12");
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     PregnancyUpdateCommand.type = OBSERVATION
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void updatePregnancyUTCID08_technicianCannotUpdate() {
        pregnantCow();
        actAs(technician);
        assertDomain("updatePregnancy UTCID08", () -> repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "OBSERVATION", hoursAgo(2), "Theo dõi")), MessageCodes.COM_01);
    }
}
