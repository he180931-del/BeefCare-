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

    @Test
    void utcid01_observationKeepsThePregnancyOpen() {
        pregnantCow();
        var result = repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "OBSERVATION", hoursAgo(2), "Bụng to dần, ăn uống bình thường"));
        assertThat(result.type()).isEqualTo("OBSERVATION");
        assertThat(result.episodeStatus()).isEqualTo("OPEN");
    }

    @Test
    void utcid02_lossEndsThePregnancy() {
        pregnantCow();
        var result = repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "LOSS", hoursAgo(2), "Sẩy thai sáng sớm"));
        assertThat(result.episodeStatus()).isNotEqualTo("OPEN");
        assertThat(result.reproStatus()).isNotEqualTo("PREGNANT");
    }

    @Test
    void utcid03_updateAtTheConfirmationTimeIsAccepted() {
        pregnantCow();
        assertThat(repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "COMPLICATION", hoursAgo(20), "Phù chân")).status()).isEqualTo("VALID");
    }

    @Test
    void utcid04_updateBeforeTheConfirmingCheckIsRejected() {
        pregnantCow();
        assertDomain(() -> repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "OBSERVATION", hoursAgo(21), "Theo dõi")), "MSG-FE11-10");
    }

    @Test
    void utcid05_unknownTypeIsRejected() {
        pregnantCow();
        assertDomain(() -> repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "ABORTION", hoursAgo(2), "Theo dõi")), MessageCodes.COM_10);
    }

    @Test
    void utcid06_blankDetailsAreRejected() {
        pregnantCow();
        assertDomain(() -> repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "OBSERVATION", hoursAgo(2), "  ")), MessageCodes.COM_06);
    }

    @Test
    void utcid07_closedPregnancyCannotBeUpdated() {
        pregnantCow();
        repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "LOSS", hoursAgo(2), "Sẩy thai"));
        assertDomain(() -> repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "OBSERVATION", hoursAgo(1), "Theo dõi")), "MSG-FE12-12");
    }

    @Test
    void utcid08_technicianCannotUpdate() {
        pregnantCow();
        actAs(technician);
        assertDomain(() -> repro.updatePregnancy(farm.getId(), episode.getId(), key(), update(version(), "OBSERVATION", hoursAgo(2), "Theo dõi")), MessageCodes.COM_01);
    }
}
