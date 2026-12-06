package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.recordPregnancyCheck" – UC-FE12-01 Record Pregnancy Check Result. */
class ReproductionPregnancyCheckUnitTest extends ReproductionTestBase {

    @Test
    void utcid01_positiveCheckLinkedToBreedingOpensPregnancy() {
        var b = bred(dam, hoursAgo(30));
        var result = repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", b.eventId(), null));
        assertThat(result.result()).isEqualTo("PREGNANT");
        assertThat(result.reproStatus()).isEqualTo("PREGNANT");
        assertThat(openEpisode(dam).getLinkedBreeding().getId()).isEqualTo(b.eventId());
    }

    @Test
    void utcid02_negativeCheckLeavesNoPregnancy() {
        var b = bred(dam, hoursAgo(30));
        var result = repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "NOT_PREGNANT", b.eventId(), null));
        assertThat(result.result()).isEqualTo("NOT_PREGNANT");
        assertThat(result.episode()).isNull();
    }

    @Test
    void utcid03_estimatedMonthsBoundsAreAccepted() {
        assertThat(repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", null, 9)).result()).isEqualTo("PREGNANT");
        var other = cow();
        assertThat(repro.recordPregnancyCheck(farm.getId(), other.getId(), key(), check(other, hoursAgo(2), "PREGNANT", null, 1)).result()).isEqualTo("PREGNANT");
    }

    @Test
    void utcid04_checkBeforeTheLinkedBreedingIsRejected() {
        var b = bred(dam, hoursAgo(5));
        assertDomain(() -> repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(6), "PREGNANT", b.eventId(), null)), "MSG-FE11-10");
    }

    @Test
    void utcid05_negativeCheckOnAPregnantCowIsRejected() {
        pregnant(dam, hoursAgo(20));
        assertDomain(() -> repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "NOT_PREGNANT", null, null)), "MSG-FE12-02");
    }

    @Test
    void utcid06_estimatedMonthsAboveNineIsRejected() {
        assertDomain(() -> repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", null, 10)), MessageCodes.COM_10);
    }

    @Test
    void utcid07_missingResultIsRejected() {
        assertDomain(() -> repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), null, null, null)), MessageCodes.COM_06);
    }

    @Test
    void utcid08_steerCannotBeChecked() {
        var steer = steer();
        assertDomain(() -> repro.recordPregnancyCheck(farm.getId(), steer.getId(), key(),
            new ReproductionDtos.PregnancyCheckCommand(cattleVersion(steer), null, hoursAgo(2), null, "PREGNANT", null, null, null, null, null)), "MSG-FE11-11");
    }

    @Test
    void utcid09_technicianCannotRecord() {
        actAs(technician);
        assertDomain(() -> repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", null, 8)), MessageCodes.COM_01);
    }

    @Test
    void utcid10_secondPositiveCheckConfirmsTheOpenPregnancy() {
        var b = bred(dam, hoursAgo(50));
        Long first = pregnant(dam, hoursAgo(30)).episode().episodeId();
        var result = repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", b.eventId(), null));
        assertThat(result.episode().episodeId()).isEqualTo(first);
        assertThat(openEpisode(dam).getLinkedBreeding().getId()).isEqualTo(b.eventId());
    }
}
