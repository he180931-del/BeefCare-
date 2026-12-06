package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "CareReadSvc.vaccinationHistory" – UC-FE09-05 View Vaccination History. */
class VaccinationHistoryUnitTest extends VaccinationTestBase {

    @Test
    void utcid01_recordsInTheDefaultPeriodAreListed() {
        give(herd.get(0), null);
        give(herd.get(1), null);
        assertThat(reads.vaccinationHistory(farm.getId(), null, null, null, null, null, null))
            .hasSize(2)
            .allSatisfy(r -> assertThat(r.vaccineName()).isEqualTo("Vắc-xin Tụ huyết trùng"));
    }

    @Test
    void utcid02_searchByCattleCodeAndVaccineFilters() {
        give(herd.get(0), null);
        give(herd.get(1), null);
        assertThat(reads.vaccinationHistory(farm.getId(), herd.get(1).getDisplayCode(), tht.id(), "ON_FARM", null, null, null))
            .singleElement().satisfies(r -> assertThat(r.cattleId()).isEqualTo(herd.get(1).getId()));
    }

    @Test
    void utcid03_singleDayPeriodIsAccepted() {
        give(herd.get(0), null);
        assertThat(reads.vaccinationHistory(farm.getId(), null, null, null, TODAY, TODAY, null)).hasSize(1);
    }

    @Test
    void utcid04_otherVaccineFilterReturnsEmpty() {
        give(herd.get(0), null);
        var other = vaccine(0, true);
        assertThat(reads.vaccinationHistory(farm.getId(), null, other.id(), null, null, null, null)).isEmpty();
    }

    @Test
    void utcid05_periodWithStartAfterEndIsRejected() {
        assertDomain(() -> reads.vaccinationHistory(farm.getId(), null, null, null, TODAY, TODAY.minusDays(1), null), MessageCodes.COM_10);
    }

    @Test
    void utcid06_unknownSourceIsRejected() {
        assertDomain(() -> reads.vaccinationHistory(farm.getId(), null, null, "IMPORTED", null, null, null), MessageCodes.COM_10);
    }

    @Test
    void utcid07_technicianCanView() {
        give(herd.get(0), null);
        actAs(technician);
        assertThat(reads.vaccinationHistory(farm.getId(), null, null, null, null, null, null)).hasSize(1);
    }
}
