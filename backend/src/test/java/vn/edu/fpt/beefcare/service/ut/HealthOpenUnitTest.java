package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import vn.edu.fpt.beefcare.service.dto.CareDtos;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.HealthCase;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "HealthCmdSvc.open" – UC-FE10-02 Open Health Case. */
class HealthOpenUnitTest extends HealthTestBase {

    @Test
    void utcid01_newCaseIsOpenedWithCodeAndOpeningObservation() {
        var result = health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "40.2", "  Sốt, bỏ ăn, chảy nước mũi  ", "moderate"));
        assertThat(result.status()).isEqualTo("OPEN");
        assertThat(result.caseCode()).isNotBlank();
        assertThat(result.observationId()).isNotNull();
        assertThat(em.find(HealthCase.class, result.id()).getSeverity()).isEqualTo("MODERATE");
    }

    @Test
    void utcid02_temperatureIsOptional() {
        var result = health.open(farm.getId(), key(), openRequest(sick, null, null, "Ho nhẹ", "MILD"));
        assertThat(result.status()).isEqualTo("OPEN");
    }

    @Test
    void utcid03_temperatureBoundsAreAccepted() {
        assertThat(health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "30.0", "Thân nhiệt thấp", "SEVERE")).status()).isEqualTo("OPEN");
        assertThat(health.open(farm.getId(), key(), openRequest(steer(), hoursAgo(2), "45.0", "Sốt rất cao", "SEVERE")).status()).isEqualTo("OPEN");
    }

    @Test
    void utcid04_blankSignsAreRejected() {
        assertDomain(() -> health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "39.0", "   ", "MILD")), MessageCodes.COM_06);
    }

    @Test
    void utcid05_unknownSeverityIsRejected() {
        assertDomain(() -> health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "39.0", "Ho", "CRITICAL")), MessageCodes.COM_06);
    }

    @Test
    void utcid06_temperatureAbove45IsRejected() {
        assertDomain(() -> health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "45.1", "Sốt", "SEVERE")), "MSG-FE10-06");
    }

    @Test
    void utcid07_futureObservationIsRejected() {
        assertDomain(() -> health.open(farm.getId(), key(), openRequest(sick, NOW.plusSeconds(3600), "39.0", "Ho", "MILD")), MessageCodes.COM_07);
    }

    @Test
    void utcid08_missingCattleIsRejected() {
        assertDomain(() -> health.open(farm.getId(), key(), new vn.edu.fpt.beefcare.service.dto.CareDtos.OpenHealthCase(null, null, null, NOW, null, null,
            "Ho", null, false, "MILD", null)), MessageCodes.COM_06);
    }

    @Test
    void utcid09_exitedCattleIsRejected() {
        var gone = exited(steer());
        assertDomain(() -> health.open(farm.getId(), key(), openRequest(gone, hoursAgo(2), "39.0", "Ho", "MILD")), MessageCodes.COM_13);
    }

    @Test
    void utcid10_technicianCannotOpen() {
        actAs(technician);
        assertDomain(() -> health.open(farm.getId(), key(), openRequest(sick, hoursAgo(2), "39.0", "Ho", "MILD")), MessageCodes.COM_01);
    }

    @Test
    void utcid11_observationIsAddedToTheOpenCase() {
        var c = open(sick);
        var result = health.open(farm.getId(), key(), new CareDtos.OpenHealthCase(sick.getId(), c.id(), caseVersion(c.id()), hoursAgo(1), null,
            new BigDecimal("40.8"), "Sốt cao hơn, thở gấp", null, null, "SEVERE", null));
        assertThat(result.id()).isEqualTo(c.id());
        assertThat(result.observationId()).isNotEqualTo(c.observationId());
        assertThat(em.find(HealthCase.class, c.id()).getSeverity()).isEqualTo("SEVERE");
    }

    @Test
    void utcid12_caseOfAnotherAnimalIsRejected() {
        var c = open(steer());
        assertDomain(() -> health.open(farm.getId(), key(), new CareDtos.OpenHealthCase(sick.getId(), c.id(), caseVersion(c.id()), hoursAgo(1), null,
            null, "Ho", null, null, "MILD", null)), MessageCodes.COM_05);
    }
}
