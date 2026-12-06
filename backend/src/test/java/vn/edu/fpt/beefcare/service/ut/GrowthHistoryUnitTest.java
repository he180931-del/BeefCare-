package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.Growth;
import vn.edu.fpt.beefcare.service.GrowthAssessmentService;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.GrowthDtos;

/** Sheet "GrowthSvc.history" – UC-FE08-02 View Growth and BCS History (một con). */
class GrowthHistoryUnitTest extends CareUnitTestBase {

    @Autowired
    GrowthAssessmentService growth;

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     C1 weighed 300 kg (2026-09-18) and 330 kg (2026-10-18).
     * Input
     *     cattleId = C1
     *     window = 90
     * Output
     *     Summary.currentWeight.weightKg = 330
     *     Summary.measurements = 2
     *     Summary.windowDays = 90
     */
    @Test
    void historyUTCID01_latestValidWeightAndAllRecordsAreReturned() {
        Cattle steer = steer();
        weight(steer, TODAY.minusDays(40), "300");
        weight(steer, TODAY.minusDays(10), "330");
        GrowthDtos.Summary summary = growth.history(farm.getId(), steer.getId(), 90);
        assertThat(summary.currentWeight().weightKg()).as("history UTCID01 is failed").isEqualByComparingTo("330");
        assertThat(summary.measurements()).as("history UTCID01 is failed").isEqualTo(2);
        assertThat(summary.records()).as("history UTCID01 is failed").hasSize(2);
        assertThat(summary.windowDays()).as("history UTCID01 is failed").isEqualTo(90);
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Technician.
     *     C1 weighed 330 kg (2026-10-18).
     * Input
     *     cattleId = C1
     *     window = 30
     * Output
     *     Summary.measurements = 1
     */
    @Test
    void historyUTCID02_technicianCanViewHistory() {
        Cattle steer = steer();
        weight(steer, TODAY.minusDays(10), "330");
        actAs(technician);
        assertThat(growth.history(farm.getId(), steer.getId(), 30).measurements()).as("history UTCID02 is failed").isEqualTo(1);
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     cattleId = C1
     *     window = 180
     * Output
     *     Summary.currentWeight = null
     *     Summary.measurements = 0
     *     Summary.records = empty
     */
    @Test
    void historyUTCID03_cattleWithoutRecordsHasNoCurrentWeight() {
        Cattle steer = steer();
        GrowthDtos.Summary summary = growth.history(farm.getId(), steer.getId(), 180);
        assertThat(summary.currentWeight()).as("history UTCID03 is failed").isNull();
        assertThat(summary.measurements()).as("history UTCID03 is failed").isZero();
        assertThat(summary.records()).as("history UTCID03 is failed").isEmpty();
    }

    /**
     * Test Case ID: UTCID04 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     C1: 320 kg VALID (10-08), 500 kg EXCLUDED (10-23).
     * Input
     *     cattleId = C1
     *     window = 90
     * Output
     *     Summary.currentWeight.weightKg = 320
     */
    @Test
    void historyUTCID04_excludedRecordIsNotTheCurrentWeight() {
        Cattle steer = steer();
        weight(steer, TODAY.minusDays(20), "320");
        Growth wrong = weight(steer, TODAY.minusDays(5), "500");
        wrong.setStatus("EXCLUDED");
        save(wrong);
        GrowthDtos.Summary summary = growth.history(farm.getId(), steer.getId(), 90);
        assertThat(summary.currentWeight().weightKg()).as("history UTCID04 is failed").isEqualByComparingTo("320");
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     cattleId = C1
     *     window = 45
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void historyUTCID05_unsupportedWindowIsRejected() {
        Cattle steer = steer();
        assertDomain("history UTCID05", () -> growth.history(farm.getId(), steer.getId(), 45), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Animal X belongs to farm G only.
     * Input
     *     cattleId = X
     *     window = 90
     * Output
     *     exception MSG-COM-08 (404)
     */
    @Test
    void historyUTCID06_cattleOfAnotherFarmIsNotFound() {
        var otherFarm = farm();
        Cattle foreign = cattle(otherFarm, breed(otherFarm), purpose(otherFarm, vn.edu.fpt.beefcare.domain.enumeration.PurposeType.FATTENING),
            vn.edu.fpt.beefcare.domain.enumeration.Sex.MALE, vn.edu.fpt.beefcare.domain.enumeration.LifeStage.YOUNG_STOCK);
        assertDomain("history UTCID06", () -> growth.history(farm.getId(), foreign.getId(), 90), MessageCodes.COM_08);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is not a member of farm F.
     * Input
     *     cattleId = C1
     *     window = 90
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void historyUTCID07_nonMemberIsDenied() {
        Cattle steer = steer();
        actAs(user());
        assertDomain("history UTCID07", () -> growth.history(farm.getId(), steer.getId(), 90), MessageCodes.COM_01);
    }
}
