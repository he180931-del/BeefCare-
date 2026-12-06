package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.service.GrowthAssessmentService;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.GrowthDtos;

/** Sheet "GrowthSvc.record" – UC-FE08-01 Record Cattle Growth Assessment. */
class GrowthRecordUnitTest extends CareUnitTestBase {

    @Autowired
    GrowthAssessmentService growth;

    GrowthDtos.Measurement measure(java.time.Instant when, String kg, String bcs, boolean acknowledged) {
        return new GrowthDtos.Measurement(when, null, kg == null ? null : kg(kg), bcs == null ? null : kg(bcs), "Cân định kỳ", acknowledged);
    }

    @Test
    void utcid01_scaleWeightAndBcsAreSavedAsMeasured() {
        Cattle steer = steer();
        GrowthDtos.Record saved = growth.record(farm.getId(), steer.getId(), measure(NOW, "340.0", "3.0", false));
        assertThat(saved.weightKg()).isEqualByComparingTo("340.0");
        assertThat(saved.basis()).isEqualTo("MEASURED");
        assertThat(saved.method()).isEqualTo("SCALE");
        assertThat(saved.bcs()).isEqualByComparingTo("3.0");
        assertThat(saved.status()).isEqualTo("VALID");
    }

    @Test
    void utcid02_bcsOnlyIsSavedWithoutWeight() {
        Cattle steer = steer();
        GrowthDtos.Record saved = growth.record(farm.getId(), steer.getId(), measure(NOW, null, "2.5", false));
        assertThat(saved.weightKg()).isNull();
        assertThat(saved.bcs()).isEqualByComparingTo("2.5");
        assertThat(saved.method()).isEqualTo("OTHER");
    }

    @Test
    void utcid03_lowerAndUpperWeightBoundsAreAccepted() {
        Cattle first = steer();
        Cattle second = steer();
        assertThat(growth.record(farm.getId(), first.getId(), measure(NOW, "1", null, false)).weightKg()).isEqualByComparingTo("1");
        assertThat(growth.record(farm.getId(), second.getId(), measure(NOW, "1500", null, false)).weightKg()).isEqualByComparingTo("1500");
    }

    @Test
    void utcid04_changeOfExactlyTwentyPercentIsAccepted() {
        Cattle steer = steer();
        weight(steer, TODAY.minusDays(10), "300");
        GrowthDtos.Record saved = growth.record(farm.getId(), steer.getId(), measure(NOW, "360", null, false));
        assertThat(saved.weightKg()).isEqualByComparingTo("360");
    }

    @Test
    void utcid05_noWeightAndNoBcsIsRejected() {
        Cattle steer = steer();
        assertDomain(() -> growth.record(farm.getId(), steer.getId(), measure(NOW, null, null, false)), "MSG-FE08-02");
    }

    @Test
    void utcid06_weightAboveMaximumIsRejected() {
        Cattle steer = steer();
        assertDomain(() -> growth.record(farm.getId(), steer.getId(), measure(NOW, "1500.1", null, false)), MessageCodes.COM_10);
    }

    @Test
    void utcid07_bcsOffTheHalfStepIsRejected() {
        Cattle steer = steer();
        assertDomain(() -> growth.record(farm.getId(), steer.getId(), measure(NOW, "340", "3.3", false)), MessageCodes.COM_10);
    }

    @Test
    void utcid08_changeAboveTwentyPercentNeedsConfirmation() {
        Cattle steer = steer();
        weight(steer, TODAY.minusDays(10), "300");
        assertDomain(() -> growth.record(farm.getId(), steer.getId(), measure(NOW, "361", null, false)), "MSG-FE08-04");
        assertThat(growth.record(farm.getId(), steer.getId(), measure(NOW, "361", null, true)).weightKg()).isEqualByComparingTo("361");
    }

    @Test
    void utcid09_futureMeasurementIsRejected() {
        Cattle steer = steer();
        assertDomain(() -> growth.record(farm.getId(), steer.getId(), measure(NOW.plusSeconds(3600), "340", null, false)), MessageCodes.COM_07);
    }

    @Test
    void utcid10_technicianCannotRecord() {
        Cattle steer = steer();
        actAs(technician);
        assertDomain(() -> growth.record(farm.getId(), steer.getId(), measure(NOW, "340", null, false)), MessageCodes.COM_01);
    }

    @Test
    void utcid11_exitedCattleIsReadOnly() {
        Cattle steer = exited(steer());
        assertDomain(() -> growth.record(farm.getId(), steer.getId(), measure(NOW, "340", null, false)), MessageCodes.COM_13);
    }
}
