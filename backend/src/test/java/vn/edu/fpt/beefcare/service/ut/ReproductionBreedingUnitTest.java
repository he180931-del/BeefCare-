package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.LifeStage;
import vn.edu.fpt.beefcare.domain.enumeration.Sex;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.recordBreeding" – UC-FE11-03 Record Breeding Event. */
class ReproductionBreedingUnitTest extends ReproductionTestBase {

    ReproductionDtos.BreedingCommand natural(Long sireId, java.time.Instant at) {
        return new ReproductionDtos.BreedingCommand(cattleVersion(dam), at, null, "NATURAL", "INTERNAL", sireId, null, null, null, null, null, "Local Manager", null, null, null);
    }

    @Test
    void utcid01_aiLinkedToEstrusMakesTheCowBred() {
        var e = estrus(dam, hoursAgo(10));
        var result = repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), e.eventId()));
        assertThat(result.type()).isEqualTo("BREEDING");
        assertThat(result.reproStatus()).isEqualTo("BRED");
        assertThat(result.parameterMissing()).isEqualTo("GESTATION_LENGTH_DAYS");
    }

    @Test
    void utcid02_naturalServiceWithAFarmBull() {
        var bull = cattle(farm, breed, fattening, Sex.MALE, LifeStage.ADULT);
        var result = repro.recordBreeding(farm.getId(), dam.getId(), key(), natural(bull.getId(), hoursAgo(2)));
        assertThat(result.status()).isEqualTo("VALID");
    }

    @Test
    void utcid03_breedingAtTheEstrusTimeIsAccepted() {
        var at = hoursAgo(5);
        var e = estrus(dam, at);
        assertThat(repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, at, e.eventId())).status()).isEqualTo("VALID");
    }

    @Test
    void utcid04_breedingBeforeTheLinkedEstrusIsRejected() {
        var e = estrus(dam, hoursAgo(5));
        assertDomain(() -> repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(6), e.eventId())), "MSG-FE11-10");
    }

    @Test
    void utcid05_estrusOlderThan72HoursCannotBeLinked() {
        var e = estrus(dam, hoursAgo(80));
        assertDomain(() -> repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), e.eventId())), MessageCodes.COM_05);
    }

    @Test
    void utcid06_femaleCannotBeTheSire() {
        var other = cow();
        assertDomain(() -> repro.recordBreeding(farm.getId(), dam.getId(), key(), natural(other.getId(), hoursAgo(2))), "MSG-FE11-04");
    }

    @Test
    void utcid07_missingMethodIsRejected() {
        assertDomain(() -> repro.recordBreeding(farm.getId(), dam.getId(), key(),
            new ReproductionDtos.BreedingCommand(cattleVersion(dam), hoursAgo(1), null, null, "EXTERNAL", null, null, "Brahman", null, null, null, null, null, null, null)),
            MessageCodes.COM_06);
    }

    @Test
    void utcid08_secondBreedingWithinTwelveHoursNeedsConfirmation() {
        bred(dam, hoursAgo(6));
        assertDomain(() -> repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), null)), "MSG-FE11-03");
    }

    @Test
    void utcid09_pregnantCowCannotBeBred() {
        pregnant(dam, hoursAgo(20));
        assertDomain(() -> repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), null)), "MSG-FE11-05");
    }

    @Test
    void utcid10_technicianCannotRecord() {
        actAs(technician);
        assertDomain(() -> repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), null)), MessageCodes.COM_01);
    }
}
