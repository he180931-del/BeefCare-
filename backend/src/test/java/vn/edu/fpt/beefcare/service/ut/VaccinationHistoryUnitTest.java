package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Sheet "CareReadSvc.vaccinationHistory" – UC-FE09-05 View Vaccination History. */
class VaccinationHistoryUnitTest extends VaccinationTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     C1 and C2 vaccinated today with VX.
     * Input
     *     from / to = null / null
     * Output
     *     List<VaccinationHistoryRow> = 2 items
     *     VaccinationHistoryRow.vaccineName = Vắc-xin Tụ huyết trùng
     */
    @Test
    void vaccinationHistoryUTCID01_recordsInTheDefaultPeriodAreListed() {
        give(herd.get(0), null);
        give(herd.get(1), null);
        assertThat(reads.vaccinationHistory(farm.getId(), null, null, null, null, null, null)).as("vaccinationHistory UTCID01 is failed")
            .hasSize(2)
            .allSatisfy(r -> assertThat(r.vaccineName()).as("vaccinationHistory UTCID01 is failed").isEqualTo("Vắc-xin Tụ huyết trùng"));
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     *     C1 and C2 vaccinated today with VX.
     * Input
     *     search = code of C2
     *     vaccineId = VX
     *     source = ON_FARM
     * Output
     *     VaccinationHistoryRow.cattleId = C2 (single row)
     */
    @Test
    void vaccinationHistoryUTCID02_searchByCattleCodeAndVaccineFilters() {
        give(herd.get(0), null);
        give(herd.get(1), null);
        assertThat(reads.vaccinationHistory(farm.getId(), herd.get(1).getDisplayCode(), tht.getId(), "ON_FARM", null, null, null)).as("vaccinationHistory UTCID02 is failed")
            .singleElement().satisfies(r -> assertThat(r.cattleId()).as("vaccinationHistory UTCID02 is failed").isEqualTo(herd.get(1).getId()));
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     C1 vaccinated today.
     * Input
     *     from / to = 2026-10-28 / 2026-10-28
     * Output
     *     List<VaccinationHistoryRow> = 1 item
     */
    @Test
    void vaccinationHistoryUTCID03_singleDayPeriodIsAccepted() {
        give(herd.get(0), null);
        assertThat(reads.vaccinationHistory(farm.getId(), null, null, null, TODAY, TODAY, null)).as("vaccinationHistory UTCID03 is failed").hasSize(1);
    }

    /**
     * Test Case ID: UTCID04 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     C1 vaccinated today with VX; vaccine VX3 unused.
     * Input
     *     vaccineId = VX3
     * Output
     *     List<VaccinationHistoryRow> = empty
     */
    @Test
    void vaccinationHistoryUTCID04_otherVaccineFilterReturnsEmpty() {
        give(herd.get(0), null);
        var other = vaccine(0, true);
        assertThat(reads.vaccinationHistory(farm.getId(), null, other.getId(), null, null, null, null)).as("vaccinationHistory UTCID04 is failed").isEmpty();
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     from / to = 2026-10-28 / 2026-10-27
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void vaccinationHistoryUTCID05_periodWithStartAfterEndIsRejected() {
        assertDomain("vaccinationHistory UTCID05", () -> reads.vaccinationHistory(farm.getId(), null, null, null, TODAY, TODAY.minusDays(1), null), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     source = IMPORTED
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void vaccinationHistoryUTCID06_unknownSourceIsRejected() {
        assertDomain("vaccinationHistory UTCID06", () -> reads.vaccinationHistory(farm.getId(), null, null, "IMPORTED", null, null, null), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Normal)
     * Precondition
     *     Caller is Technician.
     *     C1 vaccinated today.
     * Input
     *     from / to = null / null
     * Output
     *     List<VaccinationHistoryRow> = 1 item
     */
    @Test
    void vaccinationHistoryUTCID07_technicianCanView() {
        give(herd.get(0), null);
        actAs(FarmRole.TECHNICIAN);
        assertThat(reads.vaccinationHistory(farm.getId(), null, null, null, null, null, null)).as("vaccinationHistory UTCID07 is failed").hasSize(1);
    }
}
