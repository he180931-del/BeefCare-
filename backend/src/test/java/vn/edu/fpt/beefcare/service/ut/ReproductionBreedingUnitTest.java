package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.enumeration.LifeStage;
import vn.edu.fpt.beefcare.domain.enumeration.Sex;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.recordBreeding" – UC-FE11-03 Record Breeding Event. */
class ReproductionBreedingUnitTest extends ReproductionTestBase {

    ReproductionDtos.BreedingCommand natural(Long sireId, java.time.Instant at) {
        return new ReproductionDtos.BreedingCommand(cattleVersion(dam), at, null, "NATURAL", "INTERNAL", sireId, null, null, null, null, null, "Local Manager", null, null, null);
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus E1 at 00:00 today.
     * Input
     *     BreedingCommand.method = AI
     *     BreedingCommand.bredAt = 09:00 today
     *     BreedingCommand.semenCode = BRA-2026-0115
     *     BreedingCommand.linkedEstrusId = E1
     * Output
     *     EventResult.type = BREEDING
     *     EventResult.reproStatus = BRED
     *     EventResult.parameterMissing = GESTATION_LENGTH_DAYS
     */
    @Test
    void recordBreedingUTCID01_aiLinkedToEstrusMakesTheCowBred() {
        var e = estrus(dam, hoursAgo(10));
        var result = repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), e.getId()));
        assertThat(result.type()).as("recordBreeding UTCID01 is failed").isEqualTo("BREEDING");
        assertThat(result.reproStatus()).as("recordBreeding UTCID01 is failed").isEqualTo("BRED");
        assertThat(result.parameterMissing()).as("recordBreeding UTCID01 is failed").isEqualTo("GESTATION_LENGTH_DAYS");
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Bull B1 (male, adult) is ACTIVE.
     * Input
     *     BreedingCommand.method = NATURAL
     *     BreedingCommand.sireSource = INTERNAL
     *     BreedingCommand.sireCattleId = B1
     * Output
     *     EventResult.status = VALID
     */
    @Test
    void recordBreedingUTCID02_naturalServiceWithAFarmBull() {
        var bull = steer();
        bull.setLifeStage(LifeStage.ADULT);
        var result = repro.recordBreeding(farm.getId(), dam.getId(), key(), natural(bull.getId(), hoursAgo(2)));
        assertThat(result.status()).as("recordBreeding UTCID02 is failed").isEqualTo("VALID");
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus E1 at 05:00 today.
     * Input
     *     BreedingCommand.bredAt = 05:00 today
     *     BreedingCommand.linkedEstrusId = E1
     * Output
     *     EventResult.status = VALID
     */
    @Test
    void recordBreedingUTCID03_breedingAtTheEstrusTimeIsAccepted() {
        var at = hoursAgo(5);
        var e = estrus(dam, at);
        assertThat(repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, at, e.getId())).status()).as("recordBreeding UTCID03 is failed").isEqualTo("VALID");
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus E1 at 05:00 today.
     * Input
     *     BreedingCommand.bredAt = 04:00 today
     *     BreedingCommand.linkedEstrusId = E1
     * Output
     *     exception MSG-FE11-10 (422)
     */
    @Test
    void recordBreedingUTCID04_breedingBeforeTheLinkedEstrusIsRejected() {
        var e = estrus(dam, hoursAgo(5));
        assertDomain("recordBreeding UTCID04", () -> repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(6), e.getId())), "MSG-FE11-10");
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus E1 80 hours ago.
     * Input
     *     BreedingCommand.bredAt = 09:00 today
     *     BreedingCommand.linkedEstrusId = E1
     * Output
     *     exception MSG-COM-05 (422)
     */
    @Test
    void recordBreedingUTCID05_estrusOlderThan72HoursCannotBeLinked() {
        var e = estrus(dam, hoursAgo(80));
        assertDomain("recordBreeding UTCID05", () -> repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), e.getId())), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Cow D2 is ACTIVE.
     * Input
     *     BreedingCommand.method = NATURAL
     *     BreedingCommand.sireCattleId = D2
     * Output
     *     exception MSG-FE11-04 (422)
     */
    @Test
    void recordBreedingUTCID06_femaleCannotBeTheSire() {
        var other = cow();
        assertDomain("recordBreeding UTCID06", () -> repro.recordBreeding(farm.getId(), dam.getId(), key(), natural(other.getId(), hoursAgo(2))), "MSG-FE11-04");
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     BreedingCommand.method = null
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void recordBreedingUTCID07_missingMethodIsRejected() {
        assertDomain("recordBreeding UTCID07", () -> repro.recordBreeding(farm.getId(), dam.getId(), key(),
            new ReproductionDtos.BreedingCommand(cattleVersion(dam), hoursAgo(1), null, null, "EXTERNAL", null, null, "Brahman", null, null, null, null, null, null, null)),
            MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 was bred at 04:00 today.
     * Input
     *     BreedingCommand.bredAt = 09:00 today
     *     BreedingCommand.confirmDuplicate = null
     * Output
     *     exception MSG-FE11-03 (409)
     */
    @Test
    void recordBreedingUTCID08_secondBreedingWithinTwelveHoursNeedsConfirmation() {
        bred(dam, hoursAgo(6));
        assertDomain("recordBreeding UTCID08", () -> repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), null)), "MSG-FE11-03");
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 has an OPEN pregnancy.
     * Input
     *     BreedingCommand.bredAt = 09:00 today
     * Output
     *     exception MSG-FE11-05 (422)
     */
    @Test
    void recordBreedingUTCID09_pregnantCowCannotBeBred() {
        pregnant(dam, hoursAgo(20));
        assertDomain("recordBreeding UTCID09", () -> repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), null)), "MSG-FE11-05");
    }

    /**
     * Test Case ID: UTCID10 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     BreedingCommand.bredAt = 09:00 today
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void recordBreedingUTCID10_technicianCannotRecord() {
        actAs(FarmRole.TECHNICIAN);
        assertDomain("recordBreeding UTCID10", () -> repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), null)), MessageCodes.COM_01);
    }
}
