package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.HealthObservation;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "HealthCmdSvc.voidObservation" – UC-FE10-05 Void Follow-up. */
class HealthVoidObservationUnitTest extends HealthTestBase {

    Integer observationVersion(Long id) {
        em.flush();
        return versionOf(HealthObservation.class, id);
    }

    Long followUp(Long caseId) {
        return health.updateStatus(farm.getId(), caseId, key(), status(caseId, "KEEP", null, "IMPROVED", "Đỡ sốt")).observationId();
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     observationId = O2
     *     VoidRecord.reason = Ghi nhầm con
     * Output
     *     RecordStatus.status = VOIDED
     *     RecordStatus.caseStatus = OPEN
     */
    @Test
    void voidObservationUTCID01_followUpIsVoidedWithReason() {
        var c = open(sick);
        Long id = followUp(c.id());
        var result = health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), "Ghi nhầm con"));
        assertThat(result.status()).as("voidObservation UTCID01 is failed").isEqualTo("VOIDED");
        assertThat(result.caseStatus()).as("voidObservation UTCID01 is failed").isEqualTo("OPEN");
    }

    /**
     * Test Case ID: UTCID02 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     observationId = O2
     *     VoidRecord.reason = null
     * Output
     *     RecordStatus.status = VOIDED
     */
    @Test
    void voidObservationUTCID02_reasonIsOptional() {
        var c = open(sick);
        Long id = followUp(c.id());
        assertThat(health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), null)).status()).as("voidObservation UTCID02 is failed").isEqualTo("VOIDED");
    }

    /**
     * Test Case ID: UTCID03 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     observationId = opening observation of H1
     * Output
     *     exception MSG-FE10-13 (409)
     */
    @Test
    void voidObservationUTCID03_openingObservationCannotBeVoided() {
        var c = open(sick);
        assertDomain("voidObservation UTCID03", () -> health.voidObservation(farm.getId(), c.observationId(), key(), new CareDtos.VoidRecord(observationVersion(c.observationId()), null)), "MSG-FE10-13");
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     O2 is VOIDED.
     * Input
     *     observationId = O2
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void voidObservationUTCID04_alreadyVoidedFollowUpIsRejected() {
        var c = open(sick);
        Long id = followUp(c.id());
        health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), null));
        assertDomain("voidObservation UTCID04", () -> health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     observationId = O2
     *     VoidRecord.expectedVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void voidObservationUTCID05_staleVersionIsRejected() {
        var c = open(sick);
        Long id = followUp(c.id());
        assertDomain("voidObservation UTCID05", () -> health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id) + 1, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     observationId = O2
     *     VoidRecord.reason = 501 characters
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void voidObservationUTCID06_reasonAbove500IsRejected() {
        var c = open(sick);
        Long id = followUp(c.id());
        assertDomain("voidObservation UTCID06", () -> health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), "x".repeat(501))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     observationId = O2
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void voidObservationUTCID07_technicianCannotVoid() {
        var c = open(sick);
        Long id = followUp(c.id());
        actAs(technician);
        assertDomain("voidObservation UTCID07", () -> health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), null)), MessageCodes.COM_01);
    }
}
