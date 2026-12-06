package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.recordEstrus" – UC-FE11-02 Record Estrus Event. */
class ReproductionEstrusUnitTest extends ReproductionTestBase {

    ReproductionDtos.EstrusCommand estrusAt(java.time.Instant at, List<String> signs, Boolean confirm) {
        return new ReproductionDtos.EstrusCommand(cattleVersion(dam), at, null, "Kỹ thuật viên", signs, "Đứng yên cho nhảy", null, confirm);
    }

    @Test
    void utcid01_estrusIsRecordedAndCowIsInEstrus() {
        var result = repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(4), List.of("STANDING", "MUCUS"), null));
        assertThat(result.type()).isEqualTo("ESTRUS");
        assertThat(result.status()).isEqualTo("VALID");
        assertThat(result.reproStatus()).isEqualTo("IN_ESTRUS");
    }

    @Test
    void utcid02_missingBreedingWindowParameterIsReported() {
        var result = repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(4), null, null));
        assertThat(result.window()).isNull();
        assertThat(result.parameterMissing()).isEqualTo("BREEDING_WINDOW_START_HOURS");
    }

    @Test
    void utcid03_secondEstrusWithinTwelveHoursNeedsConfirmation() {
        estrus(dam, hoursAgo(10));
        assertDomain(() -> repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), null, null)), "MSG-FE11-03");
        assertThat(repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), null, true)).status()).isEqualTo("VALID");
    }

    @Test
    void utcid04_estrusTwelveHoursLaterIsNotADuplicate() {
        estrus(dam, hoursAgo(13));
        assertThat(repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), null, null)).status()).isEqualTo("VALID");
    }

    @Test
    void utcid05_futureObservationIsRejected() {
        assertDomain(() -> repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(NOW.plusSeconds(3600), null, null)), MessageCodes.COM_07);
    }

    @Test
    void utcid06_unknownSignIsRejected() {
        assertDomain(() -> repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), List.of("JUMPING"), null)), MessageCodes.COM_10);
    }

    @Test
    void utcid07_pregnantCowCannotHaveEstrus() {
        pregnant(dam, hoursAgo(20));
        assertDomain(() -> repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), null, null)), "MSG-FE11-05");
    }

    @Test
    void utcid08_steerIsNotTracked() {
        var steer = steer();
        assertDomain(() -> repro.recordEstrus(farm.getId(), steer.getId(), key(),
            new ReproductionDtos.EstrusCommand(cattleVersion(steer), hoursAgo(1), null, null, null, null, null, null)), "MSG-FE11-11");
    }

    @Test
    void utcid09_staleCattleVersionIsRejected() {
        assertDomain(() -> repro.recordEstrus(farm.getId(), dam.getId(), key(),
            new ReproductionDtos.EstrusCommand(cattleVersion(dam) + 1, hoursAgo(1), null, null, null, null, null, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid10_technicianCannotRecord() {
        actAs(technician);
        assertDomain(() -> repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), null, null)), MessageCodes.COM_01);
    }
}
