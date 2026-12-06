package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.Growth;
import vn.edu.fpt.beefcare.service.GrowthAssessmentService;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.GrowthDtos;

/** Sheet "GrowthSvc.correct" – UC-FE08-03 Correct Growth Assessment Record. */
class GrowthCorrectUnitTest extends CareUnitTestBase {

    @Autowired
    GrowthAssessmentService growth;

    Cattle steer;
    GrowthDtos.Record recorded;

    void recorded352() {
        steer = steer();
        recorded = growth.record(farm.getId(), steer.getId(),
            new GrowthDtos.Measurement(NOW.minusSeconds(3600), null, kg("352"), kg("3"), null, false));
        em.flush();
    }

    Integer version() {
        return versionOf(Growth.class, recorded.id());
    }

    GrowthDtos.Measurement values(String kg) {
        return new GrowthDtos.Measurement(NOW.minusSeconds(3600), null, kg(kg), kg("3"), null, false);
    }

    @Test
    void utcid01_correctedWeightKeepsRevision() {
        recorded352();
        actAs(owner);
        GrowthDtos.Record result = growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("CORRECT", values("350"), "Đọc nhầm số trên cân", version()));
        assertThat(result.weightKg()).isEqualByComparingTo("350");
        assertThat(result.corrected()).isTrue();
        assertThat(result.revisions()).isNotEmpty();
    }

    @Test
    void utcid02_excludedRecordIsKeptButNotValid() {
        recorded352();
        GrowthDtos.Record result = growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("EXCLUDE", null, null, version()));
        assertThat(result.status()).isEqualTo("EXCLUDED");
        assertThat(em.find(Growth.class, recorded.id())).isNotNull();
    }

    @Test
    void utcid03_correctionWithBlankNoteIsAccepted() {
        recorded352();
        GrowthDtos.Record result = growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("CORRECT", values("1500"), "   ", version()));
        assertThat(result.weightKg()).isEqualByComparingTo("1500");
    }

    @Test
    void utcid04_staleVersionIsRejected() {
        recorded352();
        assertDomain(() -> growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("CORRECT", values("350"), null, version() + 1)), MessageCodes.COM_05);
    }

    @Test
    void utcid05_unknownActionIsRejected() {
        recorded352();
        assertDomain(() -> growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("DELETE", null, null, version())), MessageCodes.COM_10);
    }

    @Test
    void utcid06_correctWithoutValuesIsRejected() {
        recorded352();
        assertDomain(() -> growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("CORRECT", null, null, version())), MessageCodes.COM_06);
    }

    @Test
    void utcid07_invalidCorrectedWeightIsRejected() {
        recorded352();
        assertDomain(() -> growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("CORRECT", values("0"), null, version())), MessageCodes.COM_10);
    }

    @Test
    void utcid08_recordOfAnotherCattleIsNotFound() {
        recorded352();
        Cattle other = steer();
        assertDomain(() -> growth.correct(farm.getId(), other.getId(), recorded.id(),
            new GrowthDtos.Correction("EXCLUDE", null, null, version())), MessageCodes.COM_08);
    }

    @Test
    void utcid09_technicianCannotCorrect() {
        recorded352();
        actAs(technician);
        assertDomain(() -> growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("EXCLUDE", null, null, version())), MessageCodes.COM_01);
    }
}
