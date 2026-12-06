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

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Owner.
     * Input
     *     Correction.action = CORRECT
     *     Correction.values.weightKg = 350
     *     Correction.reason = Đọc nhầm số trên cân
     *     Correction.expectedVersion = current
     * Output
     *     Record.weightKg = 350
     *     Record.corrected = true
     *     Record.revisions = not empty
     */
    @Test
    void correctUTCID01_correctedWeightKeepsRevision() {
        recorded352();
        actAs(owner);
        GrowthDtos.Record result = growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("CORRECT", values("350"), "Đọc nhầm số trên cân", version()));
        assertThat(result.weightKg()).as("correct UTCID01 is failed").isEqualByComparingTo("350");
        assertThat(result.corrected()).as("correct UTCID01 is failed").isTrue();
        assertThat(result.revisions()).as("correct UTCID01 is failed").isNotEmpty();
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Correction.action = EXCLUDE
     *     Correction.expectedVersion = current
     * Output
     *     Record.status = EXCLUDED
     */
    @Test
    void correctUTCID02_excludedRecordIsKeptButNotValid() {
        recorded352();
        GrowthDtos.Record result = growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("EXCLUDE", null, null, version()));
        assertThat(result.status()).as("correct UTCID02 is failed").isEqualTo("EXCLUDED");
        assertThat(em.find(Growth.class, recorded.id())).as("correct UTCID02 is failed").isNotNull();
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Correction.action = CORRECT
     *     Correction.values.weightKg = 1500
     *     Correction.reason = blank
     *     Correction.expectedVersion = current
     * Output
     *     Record.weightKg = 1500
     */
    @Test
    void correctUTCID03_correctionWithBlankNoteIsAccepted() {
        recorded352();
        GrowthDtos.Record result = growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("CORRECT", values("1500"), "   ", version()));
        assertThat(result.weightKg()).as("correct UTCID03 is failed").isEqualByComparingTo("1500");
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Correction.action = CORRECT
     *     Correction.expectedVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void correctUTCID04_staleVersionIsRejected() {
        recorded352();
        assertDomain("correct UTCID04", () -> growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("CORRECT", values("350"), null, version() + 1)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Correction.action = DELETE
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void correctUTCID05_unknownActionIsRejected() {
        recorded352();
        assertDomain("correct UTCID05", () -> growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("DELETE", null, null, version())), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Correction.action = CORRECT
     *     Correction.values = null
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void correctUTCID06_correctWithoutValuesIsRejected() {
        recorded352();
        assertDomain("correct UTCID06", () -> growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("CORRECT", null, null, version())), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     Correction.action = CORRECT
     *     Correction.values.weightKg = 0
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void correctUTCID07_invalidCorrectedWeightIsRejected() {
        recorded352();
        assertDomain("correct UTCID07", () -> growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("CORRECT", values("0"), null, version())), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Steer C2 is ACTIVE in farm F.
     * Input
     *     cattleId = C2
     *     Correction.action = EXCLUDE
     * Output
     *     exception MSG-COM-08 (404)
     */
    @Test
    void correctUTCID08_recordOfAnotherCattleIsNotFound() {
        recorded352();
        Cattle other = steer();
        assertDomain("correct UTCID08", () -> growth.correct(farm.getId(), other.getId(), recorded.id(),
            new GrowthDtos.Correction("EXCLUDE", null, null, version())), MessageCodes.COM_08);
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     Correction.action = EXCLUDE
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void correctUTCID09_technicianCannotCorrect() {
        recorded352();
        actAs(technician);
        assertDomain("correct UTCID09", () -> growth.correct(farm.getId(), steer.getId(), recorded.id(),
            new GrowthDtos.Correction("EXCLUDE", null, null, version())), MessageCodes.COM_01);
    }
}
