package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.recordPregnancyCheck" – UC-FE12-01 Record Pregnancy Check Result. */
class ReproductionPregnancyCheckUnitTest extends ReproductionTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     D1 was bred (B1) 30 hours ago.
     * Input
     *     PregnancyCheckCommand.result = PREGNANT
     *     PregnancyCheckCommand.linkedBreedingId = B1
     *     PregnancyCheckCommand.checkedAt = 08:00 today
     * Output
     *     EventResult.result = PREGNANT
     *     EventResult.reproStatus = PREGNANT
     *     PregnancyEpisode.linkedBreeding = B1
     */
    @Test
    void recordPregnancyCheckUTCID01_positiveCheckLinkedToBreedingOpensPregnancy() {
        var b = bred(dam, hoursAgo(30));
        var result = repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", b.getId(), null));
        assertThat(result.result()).as("recordPregnancyCheck UTCID01 is failed").isEqualTo("PREGNANT");
        assertThat(result.reproStatus()).as("recordPregnancyCheck UTCID01 is failed").isEqualTo("PREGNANT");
        assertThat(openEpisode(dam).getLinkedBreeding().getId()).as("recordPregnancyCheck UTCID01 is failed").isEqualTo(b.getId());
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     *     D1 was bred (B1) 30 hours ago.
     * Input
     *     PregnancyCheckCommand.result = NOT_PREGNANT
     *     PregnancyCheckCommand.linkedBreedingId = B1
     * Output
     *     EventResult.result = NOT_PREGNANT
     *     EventResult.episode = null
     */
    @Test
    void recordPregnancyCheckUTCID02_negativeCheckLeavesNoPregnancy() {
        var b = bred(dam, hoursAgo(30));
        var result = repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "NOT_PREGNANT", b.getId(), null));
        assertThat(result.result()).as("recordPregnancyCheck UTCID02 is failed").isEqualTo("NOT_PREGNANT");
        assertThat(result.episode()).as("recordPregnancyCheck UTCID02 is failed").isNull();
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     Cow D2 is ACTIVE.
     * Input
     *     cattleId = Call 1: D1
     *     PregnancyCheckCommand.estimatedMonths = Call 1: 9
     *     cattleId = Call 2: D2
     *     PregnancyCheckCommand.estimatedMonths = Call 2: 1
     * Output
     *     EventResult.result = Call 1: PREGNANT
     *     EventResult.result = Call 2: PREGNANT
     */
    @Test
    void recordPregnancyCheckUTCID03_estimatedMonthsBoundsAreAccepted() {
        assertThat(repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", null, 9)).result()).as("recordPregnancyCheck UTCID03 call 1 is failed").isEqualTo("PREGNANT");
        var other = cow();
        assertThat(repro.recordPregnancyCheck(farm.getId(), other.getId(), key(), check(other, hoursAgo(2), "PREGNANT", null, 1)).result()).as("recordPregnancyCheck UTCID03 call 2 is failed").isEqualTo("PREGNANT");
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 was bred (B1) at 05:00 today.
     * Input
     *     PregnancyCheckCommand.checkedAt = 04:00 today
     *     PregnancyCheckCommand.linkedBreedingId = B1
     * Output
     *     exception MSG-FE11-10 (422)
     */
    @Test
    void recordPregnancyCheckUTCID04_checkBeforeTheLinkedBreedingIsRejected() {
        var b = bred(dam, hoursAgo(5));
        assertDomain("recordPregnancyCheck UTCID04", () -> repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(6), "PREGNANT", b.getId(), null)), "MSG-FE11-10");
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 has an OPEN pregnancy.
     * Input
     *     PregnancyCheckCommand.result = NOT_PREGNANT
     * Output
     *     exception MSG-FE12-02 (409)
     */
    @Test
    void recordPregnancyCheckUTCID05_negativeCheckOnAPregnantCowIsRejected() {
        pregnant(dam, hoursAgo(20));
        assertDomain("recordPregnancyCheck UTCID05", () -> repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "NOT_PREGNANT", null, null)), "MSG-FE12-02");
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     PregnancyCheckCommand.estimatedMonths = 10
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordPregnancyCheckUTCID06_estimatedMonthsAboveNineIsRejected() {
        assertDomain("recordPregnancyCheck UTCID06", () -> repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", null, 10)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     PregnancyCheckCommand.result = null
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void recordPregnancyCheckUTCID07_missingResultIsRejected() {
        assertDomain("recordPregnancyCheck UTCID07", () -> repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), null, null, null)), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Steer C1 is ACTIVE.
     * Input
     *     cattleId = C1
     * Output
     *     exception MSG-FE11-11 (422)
     */
    @Test
    void recordPregnancyCheckUTCID08_steerCannotBeChecked() {
        var steer = steer();
        assertDomain("recordPregnancyCheck UTCID08", () -> repro.recordPregnancyCheck(farm.getId(), steer.getId(), key(),
            new ReproductionDtos.PregnancyCheckCommand(cattleVersion(steer), null, hoursAgo(2), null, "PREGNANT", null, null, null, null, null)), "MSG-FE11-11");
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     PregnancyCheckCommand.result = PREGNANT
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void recordPregnancyCheckUTCID09_technicianCannotRecord() {
        actAs(FarmRole.TECHNICIAN);
        assertDomain("recordPregnancyCheck UTCID09", () -> repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", null, 8)), MessageCodes.COM_01);
    }

    /**
     * Test Case ID: UTCID10 (Normal)
     * Precondition
     *     Caller is Manager.
     *     D1 bred 2026-10-26 08:00; positive check (no link) yesterday 04:00.
     * Input
     *     PregnancyCheckCommand.result = PREGNANT
     *     PregnancyCheckCommand.linkedBreedingId = the breeding
     * Output
     *     EpisodeInfo.episodeId = same episode
     *     PregnancyEpisode.linkedBreeding = the breeding
     */
    @Test
    void recordPregnancyCheckUTCID10_secondPositiveCheckConfirmsTheOpenPregnancy() {
        var b = bred(dam, hoursAgo(50));
        Long first = episodeOf(pregnant(dam, hoursAgo(30)));
        var result = repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", b.getId(), null));
        assertThat(result.episode().episodeId()).as("recordPregnancyCheck UTCID10 is failed").isEqualTo(first);
        assertThat(openEpisode(dam).getLinkedBreeding().getId()).as("recordPregnancyCheck UTCID10 is failed").isEqualTo(b.getId());
    }

    /**
     * Test Case ID: UTCID11 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Gestation length 283 days is configured.
     *     D1 bred by AI yesterday 04:00.
     * Input
     *     PregnancyCheckCommand.result = PREGNANT
     *     PregnancyCheckCommand.linkedBreedingId = the breeding
     * Output
     *     EpisodeInfo.expectedDate = 2027-08-06
     *     EpisodeInfo.basis = CONFIRMED
     *     EventResult.parameterMissing = null
     */
    @Test
    void recordPregnancyCheckUTCID11_linkedBreedingGivesTheConfirmedCalvingDate() {
        gestation = 283;
        var b = bred(dam, hoursAgo(30));
        var result = repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", b.getId(), null));
        assertThat(result.episode().expectedDate()).as("recordPregnancyCheck UTCID11 is failed").isEqualTo(java.time.LocalDate.of(2027, 8, 6));
        assertThat(result.episode().basis()).as("recordPregnancyCheck UTCID11 is failed").isEqualTo("CONFIRMED");
        assertThat(result.parameterMissing()).as("recordPregnancyCheck UTCID11 is failed").isNull();
    }

    /**
     * Test Case ID: UTCID12 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Gestation length 283 days is configured.
     *     D1 has an OPEN pregnancy (no breeding, no expected date) since yesterday 04:00.
     * Input
     *     PregnancyCheckCommand.result = PREGNANT
     *     PregnancyCheckCommand.estimatedMonths = 5
     * Output
     *     EpisodeInfo.episodeId = same episode
     *     EpisodeInfo.expectedDate = 2027-03-10
     *     EpisodeInfo.basis = ESTIMATED
     */
    @Test
    void recordPregnancyCheckUTCID12_secondCheckEstimatesTheMissingCalvingDate() {
        gestation = 283;
        Long first = episodeOf(pregnant(dam, hoursAgo(30)));
        var result = repro.recordPregnancyCheck(farm.getId(), dam.getId(), key(), check(dam, hoursAgo(2), "PREGNANT", null, 5));
        assertThat(result.episode().episodeId()).as("recordPregnancyCheck UTCID12 is failed").isEqualTo(first);
        assertThat(result.episode().expectedDate()).as("recordPregnancyCheck UTCID12 is failed").isEqualTo(java.time.LocalDate.of(2027, 3, 10));
        assertThat(result.episode().basis()).as("recordPregnancyCheck UTCID12 is failed").isEqualTo("ESTIMATED");
    }
}
