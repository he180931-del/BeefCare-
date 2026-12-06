package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.recordCalving" – UC-FE12-03 Record Calving Event and Outcome. */
class ReproductionCalvingUnitTest extends ReproductionTestBase {

    @Test
    void utcid01_liveDraftCalfClosesThePregnancy() {
        pregnant(dam, hoursAgo(48));
        var result = repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(liveDraftCalf("26"))));
        assertThat(result.status()).isEqualTo("VALID");
        assertThat(result.calves()).singleElement().satisfies(c -> {
            assertThat(c.outcome()).isEqualTo("LIVE");
            assertThat(c.registration()).isEqualTo("PENDING_CONFIRMATION");
        });
        assertThat(result.episodeId()).isNotNull();
    }

    @Test
    void utcid02_stillbornCalfNeedsNoPen() {
        pregnant(dam, hoursAgo(48));
        var stillborn = new ReproductionDtos.CalfCommand("STILLBORN", "UNKNOWN", null, null, null, null, null, null, null);
        var result = repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(stillborn)));
        assertThat(result.calves()).singleElement().satisfies(c -> assertThat(c.outcome()).isEqualTo("STILLBORN"));
    }

    @Test
    void utcid03_birthWeightBoundsAreAccepted() {
        pregnant(dam, hoursAgo(48));
        var result = repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(liveDraftCalf("1"), liveDraftCalf("80"))));
        assertThat(result.calves()).hasSize(2);
    }

    @Test
    void utcid04_noCalfIsRejected() {
        pregnant(dam, hoursAgo(48));
        assertDomain(() -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of())), "MSG-FE12-06");
    }

    @Test
    void utcid05_birthWeightAbove80IsRejected() {
        pregnant(dam, hoursAgo(48));
        assertDomain(() -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(liveDraftCalf("80.1")))), "MSG-FE12-07");
    }

    @Test
    void utcid06_birthBeforeTheConfirmingCheckIsRejected() {
        pregnant(dam, hoursAgo(10));
        assertDomain(() -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(11), List.of(liveDraftCalf("26")))), "MSG-FE11-10");
    }

    @Test
    void utcid07_liveCalfWithoutPenIsRejected() {
        pregnant(dam, hoursAgo(48));
        var noPen = new ReproductionDtos.CalfCommand("LIVE", "MALE", null, null, null, null, null, "DRAFT", null);
        assertDomain(() -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(noPen))), MessageCodes.COM_06);
    }

    @Test
    void utcid08_moreThanFourCalvesIsRejected() {
        pregnant(dam, hoursAgo(48));
        var five = List.of(liveDraftCalf("20"), liveDraftCalf("20"), liveDraftCalf("20"), liveDraftCalf("20"), liveDraftCalf("20"));
        assertDomain(() -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), five)), MessageCodes.COM_10);
    }

    @Test
    void utcid09_secondCalvingWithin30DaysIsRejected() {
        pregnant(dam, hoursAgo(48));
        repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(5), List.of(liveDraftCalf("26"))));
        assertDomain(() -> repro.recordCalving(farm.getId(), key(),
            new ReproductionDtos.CalvingCommand(dam.getId(), cattleVersion(dam), null, null, true, hoursAgo(1), null, null, null, null, null, false, List.of(liveDraftCalf("25")))),
            "MSG-FE12-12");
    }

    @Test
    void utcid10_technicianCannotRecord() {
        pregnant(dam, hoursAgo(48));
        actAs(technician);
        assertDomain(() -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(liveDraftCalf("26")))), MessageCodes.COM_01);
    }

    @Test
    void utcid11_pregnancyOfAnotherCowIsNotFound() {
        var other = cow();
        pregnant(other, hoursAgo(48));
        Long episodeId = openEpisode(other).getId();
        assertDomain(() -> repro.recordCalving(farm.getId(), key(), new ReproductionDtos.CalvingCommand(dam.getId(), cattleVersion(dam), episodeId, null, null,
            hoursAgo(3), null, null, "Local Manager", "NORMAL", null, false, List.of(liveDraftCalf("26")))), MessageCodes.COM_08);
    }

    @Test
    void utcid12_unknownOutcomeIsRejected() {
        pregnant(dam, hoursAgo(48));
        var calf = new ReproductionDtos.CalfCommand("TWIN", "FEMALE", null, null, null, calfPen.getId(), null, "DRAFT", null);
        assertDomain(() -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(calf))), MessageCodes.COM_10);
    }

    @Test
    void utcid13_calvingWithoutTrackedPregnancyHasNoEpisode() {
        var result = repro.recordCalving(farm.getId(), key(), new ReproductionDtos.CalvingCommand(dam.getId(), cattleVersion(dam), null, null, true,
            hoursAgo(3), null, null, "Local Manager", "NORMAL", null, false, List.of(liveDraftCalf("26"))));
        assertThat(result.status()).isEqualTo("VALID");
        assertThat(result.episodeId()).isNull();
    }
}
