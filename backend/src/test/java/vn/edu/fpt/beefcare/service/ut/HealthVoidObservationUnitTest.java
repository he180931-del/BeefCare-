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

    @Test
    void utcid01_followUpIsVoidedWithReason() {
        var c = open(sick);
        Long id = followUp(c.id());
        var result = health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), "Ghi nhầm con"));
        assertThat(result.status()).isEqualTo("VOIDED");
        assertThat(result.caseStatus()).isEqualTo("OPEN");
    }

    @Test
    void utcid02_reasonIsOptional() {
        var c = open(sick);
        Long id = followUp(c.id());
        assertThat(health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), null)).status()).isEqualTo("VOIDED");
    }

    @Test
    void utcid03_openingObservationCannotBeVoided() {
        var c = open(sick);
        assertDomain(() -> health.voidObservation(farm.getId(), c.observationId(), key(), new CareDtos.VoidRecord(observationVersion(c.observationId()), null)), "MSG-FE10-13");
    }

    @Test
    void utcid04_alreadyVoidedFollowUpIsRejected() {
        var c = open(sick);
        Long id = followUp(c.id());
        health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), null));
        assertDomain(() -> health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), null)), MessageCodes.COM_05);
    }

    @Test
    void utcid05_staleVersionIsRejected() {
        var c = open(sick);
        Long id = followUp(c.id());
        assertDomain(() -> health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id) + 1, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid06_reasonAbove500IsRejected() {
        var c = open(sick);
        Long id = followUp(c.id());
        assertDomain(() -> health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), "x".repeat(501))), MessageCodes.COM_10);
    }

    @Test
    void utcid07_technicianCannotVoid() {
        var c = open(sick);
        Long id = followUp(c.id());
        actAs(technician);
        assertDomain(() -> health.voidObservation(farm.getId(), id, key(), new CareDtos.VoidRecord(observationVersion(id), null)), MessageCodes.COM_01);
    }
}
