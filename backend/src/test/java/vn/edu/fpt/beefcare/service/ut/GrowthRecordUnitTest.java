package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.GrowthDtos;

/** Sheet "GrowthSvc.record" – UC-FE08-01 Record Cattle Growth Assessment. */
class GrowthRecordUnitTest extends GrowthTestBase {


    GrowthDtos.Measurement measure(java.time.Instant when, String kg, String bcs, boolean acknowledged) {
        return new GrowthDtos.Measurement(when, null, kg == null ? null : kg(kg), bcs == null ? null : kg(bcs), "Cân định kỳ", acknowledged);
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Measurement.weightKg = 340.0
     *     Measurement.bcs = 3.0
     *     Measurement.measuredAt = 10:00 today
     * Output
     *     Record.weightKg = 340.0
     *     Record.basis = MEASURED
     *     Record.method = SCALE
     *     Record.status = VALID
     */
    @Test
    void recordUTCID01_scaleWeightAndBcsAreSavedAsMeasured() {
        Cattle steer = steer();
        GrowthDtos.Record saved = growth.record(farm.getId(), steer.getId(), measure(NOW, "340.0", "3.0", false));
        assertThat(saved.weightKg()).as("record UTCID01 is failed").isEqualByComparingTo("340.0");
        assertThat(saved.basis()).as("record UTCID01 is failed").isEqualTo("MEASURED");
        assertThat(saved.method()).as("record UTCID01 is failed").isEqualTo("SCALE");
        assertThat(saved.bcs()).as("record UTCID01 is failed").isEqualByComparingTo("3.0");
        assertThat(saved.status()).as("record UTCID01 is failed").isEqualTo("VALID");
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Measurement.weightKg = null
     *     Measurement.bcs = 2.5
     *     Measurement.measuredAt = 10:00 today
     * Output
     *     Record.weightKg = null
     *     Record.method = OTHER
     */
    @Test
    void recordUTCID02_bcsOnlyIsSavedWithoutWeight() {
        Cattle steer = steer();
        GrowthDtos.Record saved = growth.record(farm.getId(), steer.getId(), measure(NOW, null, "2.5", false));
        assertThat(saved.weightKg()).as("record UTCID02 is failed").isNull();
        assertThat(saved.bcs()).as("record UTCID02 is failed").isEqualByComparingTo("2.5");
        assertThat(saved.method()).as("record UTCID02 is failed").isEqualTo("OTHER");
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     Steers C1 and C2 are ACTIVE with no weighing.
     * Input
     *     cattleId = Call 1: C1
     *     Measurement.weightKg = Call 1: 1
     *     cattleId = Call 2: C2
     *     Measurement.weightKg = Call 2: 1500
     *     Measurement.measuredAt = 10:00 today
     * Output
     *     Record.weightKg = Call 1: 1
     *     Record.status = Call 1: VALID
     *     Record.weightKg = Call 2: 1500
     *     Record.status = Call 2: VALID
     */
    @Test
    void recordUTCID03_lowerAndUpperWeightBoundsAreAccepted() {
        Cattle first = steer();
        Cattle second = steer();
        var call1 = growth.record(farm.getId(), first.getId(), measure(NOW, "1", null, false));
        assertThat(call1.weightKg()).as("record UTCID03 call 1 is failed").isEqualByComparingTo("1");
        assertThat(call1.status()).as("record UTCID03 call 1 is failed").isEqualTo("VALID");
        var call2 = growth.record(farm.getId(), second.getId(), measure(NOW, "1500", null, false));
        assertThat(call2.weightKg()).as("record UTCID03 call 2 is failed").isEqualByComparingTo("1500");
        assertThat(call2.status()).as("record UTCID03 call 2 is failed").isEqualTo("VALID");
    }

    /**
     * Test Case ID: UTCID04 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     C1 has a VALID weighing of 300 kg on 2026-10-18.
     * Input
     *     Measurement.weightKg = 360
     *     Measurement.measuredAt = 10:00 today
     * Output
     *     Record.weightKg = 360
     */
    @Test
    void recordUTCID04_changeOfExactlyTwentyPercentIsAccepted() {
        Cattle steer = steer();
        weight(steer, TODAY.minusDays(10), "300");
        GrowthDtos.Record saved = growth.record(farm.getId(), steer.getId(), measure(NOW, "360", null, false));
        assertThat(saved.weightKg()).as("record UTCID04 is failed").isEqualByComparingTo("360");
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Measurement.weightKg = null
     *     Measurement.bcs = null
     * Output
     *     exception MSG-FE08-02 (422)
     */
    @Test
    void recordUTCID05_noWeightAndNoBcsIsRejected() {
        Cattle steer = steer();
        assertDomain("record UTCID05", () -> growth.record(farm.getId(), steer.getId(), measure(NOW, null, null, false)), "MSG-FE08-02");
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Measurement.weightKg = 1500.1
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordUTCID06_weightAboveMaximumIsRejected() {
        Cattle steer = steer();
        assertDomain("record UTCID06", () -> growth.record(farm.getId(), steer.getId(), measure(NOW, "1500.1", null, false)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Measurement.weightKg = 340
     *     Measurement.bcs = 3.3
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void recordUTCID07_bcsOffTheHalfStepIsRejected() {
        Cattle steer = steer();
        assertDomain("record UTCID07", () -> growth.record(farm.getId(), steer.getId(), measure(NOW, "340", "3.3", false)), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     C1 has a VALID weighing of 300 kg on 2026-10-18.
     * Input
     *     Measurement.weightKg = 361
     *     Measurement.acknowledgedLargeChange = Call 1: false
     *     Measurement.acknowledgedLargeChange = Call 2: true
     * Output
     *     Record.weightKg = Call 2: 361
     *     exception Call 1: MSG-FE08-04 (422)
     */
    @Test
    void recordUTCID08_changeAboveTwentyPercentNeedsConfirmation() {
        Cattle steer = steer();
        weight(steer, TODAY.minusDays(10), "300");
        assertDomain("record UTCID08 call 1", () -> growth.record(farm.getId(), steer.getId(), measure(NOW, "361", null, false)), "MSG-FE08-04");
        assertThat(growth.record(farm.getId(), steer.getId(), measure(NOW, "361", null, true)).weightKg()).as("record UTCID08 call 2 is failed").isEqualByComparingTo("361");
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Measurement.weightKg = 340
     *     Measurement.measuredAt = 11:00 today
     * Output
     *     exception MSG-COM-07 (422)
     */
    @Test
    void recordUTCID09_futureMeasurementIsRejected() {
        Cattle steer = steer();
        assertDomain("record UTCID09", () -> growth.record(farm.getId(), steer.getId(), measure(NOW.plusSeconds(3600), "340", null, false)), MessageCodes.COM_07);
    }

    /**
     * Test Case ID: UTCID10 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     Measurement.weightKg = 340
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void recordUTCID10_technicianCannotRecord() {
        Cattle steer = steer();
        actAs(FarmRole.TECHNICIAN);
        assertDomain("record UTCID10", () -> growth.record(farm.getId(), steer.getId(), measure(NOW, "340", null, false)), MessageCodes.COM_01);
    }

    /**
     * Test Case ID: UTCID11 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     C1 is EXITED on 2026-10-20.
     * Input
     *     Measurement.weightKg = 340
     * Output
     *     exception MSG-COM-13 (422)
     */
    @Test
    void recordUTCID11_exitedCattleIsReadOnly() {
        Cattle steer = exited(steer());
        assertDomain("record UTCID11", () -> growth.record(farm.getId(), steer.getId(), measure(NOW, "340", null, false)), MessageCodes.COM_13);
    }
}
