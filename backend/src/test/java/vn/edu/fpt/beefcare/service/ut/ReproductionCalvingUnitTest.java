package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.CalfOutcome;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.recordCalving" – UC-FE12-03 Record Calving Event and Outcome. */
class ReproductionCalvingUnitTest extends ReproductionTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CalvingCommand.birthAt = 07:00 today
     *     CalfCommand.outcome = LIVE
     *     CalfCommand.birthWeightKg = 26
     *     CalfCommand.penId = P1
     *     CalfCommand.registration = DRAFT
     * Output
     *     CalvingResult.status = VALID
     *     CalfResult.registration = PENDING_CONFIRMATION
     *     CalvingResult.episodeId = P1
     */
    @Test
    void recordCalvingUTCID01_liveDraftCalfClosesThePregnancy() {
        pregnant(dam, hoursAgo(48));
        var result = repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(liveDraftCalf("26"))));
        assertThat(result.status()).as("recordCalving UTCID01 is failed").isEqualTo("VALID");
        assertThat(result.calves()).as("recordCalving UTCID01 is failed").singleElement().satisfies(c -> {
            assertThat(c.outcome()).as("recordCalving UTCID01 is failed").isEqualTo("LIVE");
            assertThat(c.registration()).as("recordCalving UTCID01 is failed").isEqualTo("PENDING_CONFIRMATION");
        });
        assertThat(result.episodeId()).as("recordCalving UTCID01 is failed").isNotNull();
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CalfCommand.outcome = STILLBORN
     *     CalfCommand.penId = null
     * Output
     *     CalfResult.outcome = STILLBORN
     */
    @Test
    void recordCalvingUTCID02_stillbornCalfNeedsNoPen() {
        pregnant(dam, hoursAgo(48));
        var stillborn = new ReproductionDtos.CalfCommand("STILLBORN", "UNKNOWN", null, null, null, null, null, null, null);
        var result = repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(stillborn)));
        assertThat(result.calves()).as("recordCalving UTCID02 is failed").singleElement().satisfies(c -> assertThat(c.outcome()).as("recordCalving UTCID02 is failed").isEqualTo("STILLBORN"));
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CalfCommand[1].birthWeightKg = 1
     *     CalfCommand[2].birthWeightKg = 80
     * Output
     *     CalfResult[1].status = VALID
     *     CalfResult[2].status = VALID
     *     CalfOutcome[1].birthWeight = 1
     *     CalfOutcome[2].birthWeight = 80
     */
    @Test
    void recordCalvingUTCID03_birthWeightBoundsAreAccepted() {
        pregnant(dam, hoursAgo(48));
        var result = repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(liveDraftCalf("1"), liveDraftCalf("80"))));
        assertThat(result.calves()).as("recordCalving UTCID03 is failed").extracting(ReproductionDtos.CalfResult::status).containsExactly("VALID", "VALID");
        assertThat(calves).as("recordCalving UTCID03 is failed").extracting(CalfOutcome::getBirthWeight)
            .usingElementComparator(java.math.BigDecimal::compareTo).containsExactly(new java.math.BigDecimal("1"), new java.math.BigDecimal("80"));
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CalvingCommand.calves = empty
     * Output
     *     exception MSG-FE12-06 (422)
     */
    @Test
    void recordCalvingUTCID04_noCalfIsRejected() {
        pregnant(dam, hoursAgo(48));
        assertDomain("recordCalving UTCID04", () -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of())), "MSG-FE12-06");
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CalfCommand.birthWeightKg = 80.1
     * Output
     *     exception MSG-FE12-07 (422)
     */
    @Test
    void recordCalvingUTCID05_birthWeightAbove80IsRejected() {
        pregnant(dam, hoursAgo(48));
        assertDomain("recordCalving UTCID05", () -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(liveDraftCalf("80.1")))), "MSG-FE12-07");
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     P1 was confirmed 10 hours ago.
     * Input
     *     CalvingCommand.birthAt = 11 hours ago
     * Output
     *     exception MSG-FE11-10 (422)
     */
    @Test
    void recordCalvingUTCID06_birthBeforeTheConfirmingCheckIsRejected() {
        pregnant(dam, hoursAgo(10));
        assertDomain("recordCalving UTCID06", () -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(11), List.of(liveDraftCalf("26")))), "MSG-FE11-10");
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CalfCommand.outcome = LIVE
     *     CalfCommand.penId = null
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void recordCalvingUTCID07_liveCalfWithoutPenIsRejected() {
        pregnant(dam, hoursAgo(48));
        var noPen = new ReproductionDtos.CalfCommand("LIVE", "MALE", null, null, null, null, null, "DRAFT", null);
        assertDomain("recordCalving UTCID07", () -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(noPen))), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CalvingCommand.calves = 5 live calves
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordCalvingUTCID08_moreThanFourCalvesIsRejected() {
        pregnant(dam, hoursAgo(48));
        var five = List.of(liveDraftCalf("20"), liveDraftCalf("20"), liveDraftCalf("20"), liveDraftCalf("20"), liveDraftCalf("20"));
        assertDomain("recordCalving UTCID08", () -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), five)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 calved 5 hours ago.
     * Input
     *     CalvingCommand.noTrackedPregnancy = true
     *     CalvingCommand.birthAt = 09:00 today
     * Output
     *     exception MSG-FE12-12 (409)
     */
    @Test
    void recordCalvingUTCID09_secondCalvingWithin30DaysIsRejected() {
        pregnant(dam, hoursAgo(48));
        calvedAt(dam, hoursAgo(5));
        assertDomain("recordCalving UTCID09", () -> repro.recordCalving(farm.getId(), key(),
            new ReproductionDtos.CalvingCommand(dam.getId(), cattleVersion(dam), null, null, true, hoursAgo(1), null, null, null, null, null, false, List.of(liveDraftCalf("25")))),
            "MSG-FE12-12");
    }

    /**
     * Test Case ID: UTCID10 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     CalfCommand.outcome = LIVE
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void recordCalvingUTCID10_technicianCannotRecord() {
        pregnant(dam, hoursAgo(48));
        actAs(FarmRole.TECHNICIAN);
        assertDomain("recordCalving UTCID10", () -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(liveDraftCalf("26")))), MessageCodes.COM_01);
    }

    /**
     * Test Case ID: UTCID11 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Cow D2 has an OPEN pregnancy E2.
     * Input
     *     CalvingCommand.damId = D1
     *     CalvingCommand.episodeId = E2
     * Output
     *     exception MSG-COM-08 (404)
     */
    @Test
    void recordCalvingUTCID11_pregnancyOfAnotherCowIsNotFound() {
        var other = cow();
        pregnant(other, hoursAgo(48));
        Long episodeId = openEpisode(other).getId();
        assertDomain("recordCalving UTCID11", () -> repro.recordCalving(farm.getId(), key(), new ReproductionDtos.CalvingCommand(dam.getId(), cattleVersion(dam), episodeId, null, null,
            hoursAgo(3), null, null, "Local Manager", "NORMAL", null, false, List.of(liveDraftCalf("26")))), MessageCodes.COM_08);
    }

    /**
     * Test Case ID: UTCID12 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     CalfCommand.outcome = TWIN
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordCalvingUTCID12_unknownOutcomeIsRejected() {
        pregnant(dam, hoursAgo(48));
        var calf = new ReproductionDtos.CalfCommand("TWIN", "FEMALE", null, null, null, calfPen.getId(), null, "DRAFT", null);
        assertDomain("recordCalving UTCID12", () -> repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(calf))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID13 (Normal)
     * Precondition
     *     Caller is Manager.
     *     D1 has no pregnancy.
     * Input
     *     CalvingCommand.noTrackedPregnancy = true
     *     CalfCommand.outcome = LIVE
     * Output
     *     CalvingResult.status = VALID
     *     CalvingResult.episodeId = null
     */
    @Test
    void recordCalvingUTCID13_calvingWithoutTrackedPregnancyHasNoEpisode() {
        var result = repro.recordCalving(farm.getId(), key(), new ReproductionDtos.CalvingCommand(dam.getId(), cattleVersion(dam), null, null, true,
            hoursAgo(3), null, null, "Local Manager", "NORMAL", null, false, List.of(liveDraftCalf("26"))));
        assertThat(result.status()).as("recordCalving UTCID13 is failed").isEqualTo("VALID");
        assertThat(result.episodeId()).as("recordCalving UTCID13 is failed").isNull();
    }
}
