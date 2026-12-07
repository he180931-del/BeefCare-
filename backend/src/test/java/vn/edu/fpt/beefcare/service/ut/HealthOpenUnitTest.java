package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import vn.edu.fpt.beefcare.service.dto.CareDtos;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.HealthCase;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "HealthCmdSvc.open" – UC-FE10-02 Open Health Case. */
class HealthOpenUnitTest extends HealthTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     OpenHealthCase.observedAt = 08:00 today
     *     OpenHealthCase.temperatureC = 40.2
     *     OpenHealthCase.signs = '  Sốt, bỏ ăn, chảy nước mũi  '
     *     OpenHealthCase.severity = moderate
     * Output
     *     HealthCaseResult.status = OPEN
     *     HealthCaseResult.caseCode = not blank
     *     HealthCase.severity = MODERATE
     */
    @Test
    void openUTCID01_newCaseIsOpenedWithCodeAndOpeningObservation() {
        var result = health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "40.2", "  Sốt, bỏ ăn, chảy nước mũi  ", "moderate"));
        assertThat(result.status()).as("open UTCID01 is failed").isEqualTo("OPEN");
        assertThat(result.caseCode()).as("open UTCID01 is failed").isNotBlank();
        assertThat(result.observationId()).as("open UTCID01 is failed").isNotNull();
        assertThat(caseById(result.id()).getSeverity()).as("open UTCID01 is failed").isEqualTo("MODERATE");
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     OpenHealthCase.observedAt = null (now)
     *     OpenHealthCase.temperatureC = null
     *     OpenHealthCase.severity = MILD
     * Output
     *     HealthCaseResult.status = OPEN
     */
    @Test
    void openUTCID02_temperatureIsOptional() {
        var result = health.open(farm.getId(), key(), openRequest(sick, null, null, "Ho nhẹ", "MILD"));
        assertThat(result.status()).as("open UTCID02 is failed").isEqualTo("OPEN");
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     Steer C2 is ACTIVE.
     * Input
     *     OpenHealthCase.cattleId = Call 1: C1
     *     OpenHealthCase.temperatureC = Call 1: 30.0
     *     OpenHealthCase.cattleId = Call 2: C2
     *     OpenHealthCase.temperatureC = Call 2: 45.0
     * Output
     *     HealthCaseResult.status = Call 1: OPEN
     *     HealthCaseResult.status = Call 2: OPEN
     */
    @Test
    void openUTCID03_temperatureBoundsAreAccepted() {
        assertThat(health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "30.0", "Thân nhiệt thấp", "SEVERE")).status()).as("open UTCID03 call 1 is failed").isEqualTo("OPEN");
        assertThat(health.open(farm.getId(), key(), openRequest(steer(), hoursAgo(2), "45.0", "Sốt rất cao", "SEVERE")).status()).as("open UTCID03 call 2 is failed").isEqualTo("OPEN");
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     OpenHealthCase.signs = blank
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void openUTCID04_blankSignsAreRejected() {
        assertDomain("open UTCID04", () -> health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "39.0", "   ", "MILD")), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     OpenHealthCase.severity = CRITICAL
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void openUTCID05_unknownSeverityIsRejected() {
        assertDomain("open UTCID05", () -> health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "39.0", "Ho", "CRITICAL")), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     OpenHealthCase.temperatureC = 45.1
     * Output
     *     exception MSG-FE10-06 (422)
     */
    @Test
    void openUTCID06_temperatureAbove45IsRejected() {
        assertDomain("open UTCID06", () -> health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "45.1", "Sốt", "SEVERE")), "MSG-FE10-06");
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     OpenHealthCase.observedAt = 11:00 today
     * Output
     *     exception MSG-COM-07 (422)
     */
    @Test
    void openUTCID07_futureObservationIsRejected() {
        assertDomain("open UTCID07", () -> health.open(farm.getId(), key(), openRequest(sick, NOW.plusSeconds(3600), "39.0", "Ho", "MILD")), MessageCodes.COM_07);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     OpenHealthCase.cattleId = null
     * Output
     *     exception MSG-COM-06 (400)
     */
    @Test
    void openUTCID08_missingCattleIsRejected() {
        assertDomain("open UTCID08", () -> health.open(farm.getId(), key(), new vn.edu.fpt.beefcare.service.dto.CareDtos.OpenHealthCase(null, null, null, NOW, null, null,
            "Ho", null, false, "MILD", null)), MessageCodes.COM_06);
    }

    /**
     * Test Case ID: UTCID09 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Steer C9 is EXITED.
     * Input
     *     OpenHealthCase.cattleId = C9
     * Output
     *     exception MSG-COM-13 (422)
     */
    @Test
    void openUTCID09_exitedCattleIsRejected() {
        var gone = exited(steer());
        assertDomain("open UTCID09", () -> health.open(farm.getId(), key(), openRequest(gone, hoursAgo(2), "39.0", "Ho", "MILD")), MessageCodes.COM_13);
    }

    /**
     * Test Case ID: UTCID10 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     OpenHealthCase.cattleId = C1
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void openUTCID10_technicianCannotOpen() {
        actAs(FarmRole.TECHNICIAN);
        assertDomain("open UTCID10", () -> health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "39.0", "Ho", "MILD")), MessageCodes.COM_01);
    }

    /**
     * Test Case ID: UTCID11 (Normal)
     * Precondition
     *     Caller is Manager.
     *     Case H1 of C1 OPEN since 05:00 (MODERATE).
     * Input
     *     OpenHealthCase.existingCaseId = H1
     *     OpenHealthCase.observedAt = 09:00 today
     *     OpenHealthCase.severity = SEVERE
     * Output
     *     HealthCaseResult.id = H1
     *     HealthCase.severity = SEVERE
     */
    @Test
    void openUTCID11_observationIsAddedToTheOpenCase() {
        var c = open(sick);
        var result = health.open(farm.getId(), key(), new CareDtos.OpenHealthCase(sick.getId(), c.getId(), caseVersion(c.getId()), hoursAgo(1), null,
            new BigDecimal("40.8"), "Sốt cao hơn, thở gấp", null, null, "SEVERE", null));
        assertThat(result.id()).as("open UTCID11 is failed").isEqualTo(c.getId());
        assertThat(result.observationId()).as("open UTCID11 is failed").isNotEqualTo(openingOf(c).getId());
        assertThat(caseById(c.getId()).getSeverity()).as("open UTCID11 is failed").isEqualTo("SEVERE");
    }

    /**
     * Test Case ID: UTCID12 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Case H2 of steer C2 is OPEN.
     * Input
     *     OpenHealthCase.cattleId = C1
     *     OpenHealthCase.existingCaseId = H2
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void openUTCID12_caseOfAnotherAnimalIsRejected() {
        var c = open(steer());
        assertDomain("open UTCID12", () -> health.open(farm.getId(), key(), new CareDtos.OpenHealthCase(sick.getId(), c.getId(), caseVersion(c.getId()), hoursAgo(1), null,
            null, "Ho", null, null, "MILD", null)), MessageCodes.COM_05);
    }
}
