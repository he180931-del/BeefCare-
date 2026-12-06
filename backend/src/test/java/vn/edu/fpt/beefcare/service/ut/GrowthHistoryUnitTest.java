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

    @Test
    void utcid01_latestValidWeightAndAllRecordsAreReturned() {
        Cattle steer = steer();
        weight(steer, TODAY.minusDays(40), "300");
        weight(steer, TODAY.minusDays(10), "330");
        GrowthDtos.Summary summary = growth.history(farm.getId(), steer.getId(), 90);
        assertThat(summary.currentWeight().weightKg()).isEqualByComparingTo("330");
        assertThat(summary.measurements()).isEqualTo(2);
        assertThat(summary.records()).hasSize(2);
        assertThat(summary.windowDays()).isEqualTo(90);
    }

    @Test
    void utcid02_technicianCanViewHistory() {
        Cattle steer = steer();
        weight(steer, TODAY.minusDays(10), "330");
        actAs(technician);
        assertThat(growth.history(farm.getId(), steer.getId(), 30).measurements()).isEqualTo(1);
    }

    @Test
    void utcid03_cattleWithoutRecordsHasNoCurrentWeight() {
        Cattle steer = steer();
        GrowthDtos.Summary summary = growth.history(farm.getId(), steer.getId(), 180);
        assertThat(summary.currentWeight()).isNull();
        assertThat(summary.measurements()).isZero();
        assertThat(summary.records()).isEmpty();
    }

    @Test
    void utcid04_excludedRecordIsNotTheCurrentWeight() {
        Cattle steer = steer();
        weight(steer, TODAY.minusDays(20), "320");
        Growth wrong = weight(steer, TODAY.minusDays(5), "500");
        wrong.setStatus("EXCLUDED");
        save(wrong);
        GrowthDtos.Summary summary = growth.history(farm.getId(), steer.getId(), 90);
        assertThat(summary.currentWeight().weightKg()).isEqualByComparingTo("320");
    }

    @Test
    void utcid05_unsupportedWindowIsRejected() {
        Cattle steer = steer();
        assertDomain(() -> growth.history(farm.getId(), steer.getId(), 45), MessageCodes.COM_10);
    }

    @Test
    void utcid06_cattleOfAnotherFarmIsNotFound() {
        var otherFarm = farm();
        Cattle foreign = cattle(otherFarm, breed(otherFarm), purpose(otherFarm, vn.edu.fpt.beefcare.domain.enumeration.PurposeType.FATTENING),
            vn.edu.fpt.beefcare.domain.enumeration.Sex.MALE, vn.edu.fpt.beefcare.domain.enumeration.LifeStage.YOUNG_STOCK);
        assertDomain(() -> growth.history(farm.getId(), foreign.getId(), 90), MessageCodes.COM_08);
    }

    @Test
    void utcid07_nonMemberIsDenied() {
        Cattle steer = steer();
        actAs(user());
        assertDomain(() -> growth.history(farm.getId(), steer.getId(), 90), MessageCodes.COM_01);
    }
}
