package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.recordEstrus" – UC-FE11-02 Record Estrus Event. */
class ReproductionEstrusUnitTest extends ReproductionTestBase {

    ReproductionDtos.EstrusCommand estrusAt(java.time.Instant at, List<String> signs, Boolean confirm) {
        return new ReproductionDtos.EstrusCommand(cattleVersion(dam), at, null, "Kỹ thuật viên", signs, "Đứng yên cho nhảy", null, confirm);
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     EstrusCommand.observedAt = 06:00 today
     *     EstrusCommand.signs = STANDING, MUCUS
     * Output
     *     EventResult.type = ESTRUS
     *     EventResult.status = VALID
     *     EventResult.reproStatus = IN_ESTRUS
     */
    @Test
    void recordEstrusUTCID01_estrusIsRecordedAndCowIsInEstrus() {
        var result = repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(4), List.of("STANDING", "MUCUS"), null));
        assertThat(result.type()).as("recordEstrus UTCID01 is failed").isEqualTo("ESTRUS");
        assertThat(result.status()).as("recordEstrus UTCID01 is failed").isEqualTo("VALID");
        assertThat(result.reproStatus()).as("recordEstrus UTCID01 is failed").isEqualTo("IN_ESTRUS");
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     EstrusCommand.observedAt = 06:00 today
     *     EstrusCommand.signs = null
     * Output
     *     EventResult.window = null
     *     EventResult.parameterMissing = BREEDING_WINDOW_START_HOURS
     */
    @Test
    void recordEstrusUTCID02_missingBreedingWindowParameterIsReported() {
        var result = repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(4), null, null));
        assertThat(result.window()).as("recordEstrus UTCID02 is failed").isNull();
        assertThat(result.parameterMissing()).as("recordEstrus UTCID02 is failed").isEqualTo("BREEDING_WINDOW_START_HOURS");
    }

    /**
     * Test Case ID: UTCID03 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus at 00:00 today.
     * Input
     *     EstrusCommand.observedAt = 09:00 today
     *     EstrusCommand.confirmDuplicate = Call 1: null
     *     EstrusCommand.confirmDuplicate = Call 2: true
     * Output
     *     EventResult.status = Call 2: VALID
     *     exception Call 1: MSG-FE11-03 (409)
     */
    @Test
    void recordEstrusUTCID03_secondEstrusWithinTwelveHoursNeedsConfirmation() {
        estrus(dam, hoursAgo(10));
        assertDomain("recordEstrus UTCID03 call 1", () -> repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), null, null)), "MSG-FE11-03");
        assertThat(repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), null, true)).status()).as("recordEstrus UTCID03 call 2 is failed").isEqualTo("VALID");
    }

    /**
     * Test Case ID: UTCID04 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus at 21:00 yesterday.
     * Input
     *     EstrusCommand.observedAt = 09:00 today
     * Output
     *     EventResult.status = VALID
     */
    @Test
    void recordEstrusUTCID04_estrusTwelveHoursLaterIsNotADuplicate() {
        estrus(dam, hoursAgo(13));
        assertThat(repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), null, null)).status()).as("recordEstrus UTCID04 is failed").isEqualTo("VALID");
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     EstrusCommand.observedAt = 11:00 today
     * Output
     *     exception MSG-COM-07 (422)
     */
    @Test
    void recordEstrusUTCID05_futureObservationIsRejected() {
        assertDomain("recordEstrus UTCID05", () -> repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(NOW.plusSeconds(3600), null, null)), MessageCodes.COM_07);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     EstrusCommand.signs = JUMPING
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordEstrusUTCID06_unknownSignIsRejected() {
        assertDomain("recordEstrus UTCID06", () -> repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), List.of("JUMPING"), null)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 has an OPEN pregnancy.
     * Input
     *     EstrusCommand.observedAt = 09:00 today
     * Output
     *     exception MSG-FE11-05 (422)
     */
    @Test
    void recordEstrusUTCID07_pregnantCowCannotHaveEstrus() {
        pregnant(dam, hoursAgo(20));
        assertDomain("recordEstrus UTCID07", () -> repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), null, null)), "MSG-FE11-05");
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
    void recordEstrusUTCID08_steerIsNotTracked() {
        var steer = steer();
        assertDomain("recordEstrus UTCID08", () -> repro.recordEstrus(farm.getId(), steer.getId(), key(),
            new ReproductionDtos.EstrusCommand(cattleVersion(steer), hoursAgo(1), null, null, null, null, null, null)), "MSG-FE11-11");
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     EstrusCommand.expectedCattleVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void recordEstrusUTCID09_staleCattleVersionIsRejected() {
        assertDomain("recordEstrus UTCID09", () -> repro.recordEstrus(farm.getId(), dam.getId(), key(),
            new ReproductionDtos.EstrusCommand(cattleVersion(dam) + 1, hoursAgo(1), null, null, null, null, null, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID10 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     EstrusCommand.observedAt = 09:00 today
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void recordEstrusUTCID10_technicianCannotRecord() {
        actAs(FarmRole.TECHNICIAN);
        assertDomain("recordEstrus UTCID10", () -> repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(1), null, null)), MessageCodes.COM_01);
    }

    /**
     * Test Case ID: UTCID11 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Parameter version: breeding window 8–12 h after estrus.
     * Input
     *     EstrusCommand.observedAt = 06:00 today
     * Output
     *     Window.from = 14:00 today
     *     Window.to = 18:00 today
     *     EventResult.parameterMissing = null
     */
    @Test
    void recordEstrusUTCID11_configuredBreedingWindowIsReturned() {
        parameters = "{\"BREEDING_WINDOW_START_HOURS\":8,\"BREEDING_WINDOW_END_HOURS\":12}";
        var result = repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(4), List.of("STANDING"), null));
        assertThat(result.window().from()).as("recordEstrus UTCID11 is failed").isEqualTo(at(TODAY, 14, 0));
        assertThat(result.window().to()).as("recordEstrus UTCID11 is failed").isEqualTo(at(TODAY, 18, 0));
        assertThat(result.parameterMissing()).as("recordEstrus UTCID11 is failed").isNull();
    }

    /**
     * Test Case ID: UTCID12 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Parameter version: window start 8 h, no window end.
     * Input
     *     EstrusCommand.observedAt = 06:00 today
     * Output
     *     EventResult.window = null
     *     EventResult.parameterMissing = BREEDING_WINDOW_END_HOURS
     */
    @Test
    void recordEstrusUTCID12_missingWindowEndIsReported() {
        parameters = "{\"BREEDING_WINDOW_START_HOURS\":8}";
        var result = repro.recordEstrus(farm.getId(), dam.getId(), key(), estrusAt(hoursAgo(4), List.of("STANDING"), null));
        assertThat(result.window()).as("recordEstrus UTCID12 is failed").isNull();
        assertThat(result.parameterMissing()).as("recordEstrus UTCID12 is failed").isEqualTo("BREEDING_WINDOW_END_HOURS");
    }
}
