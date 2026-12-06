package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.CalfOutcome;
import vn.edu.fpt.beefcare.domain.PregnancyEpisode;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.voidCalving" – UC-FE12-04 Void Calving Record. */
class ReproductionVoidCalvingUnitTest extends ReproductionTestBase {

    ReproductionDtos.CalvingResult calved() {
        pregnant(dam, hoursAgo(48));
        return repro.recordCalving(farm.getId(), key(), calving(dam, hoursAgo(3), List.of(liveDraftCalf("26"))));
    }

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     calvingId = K1
     *     VoidRecord.reason = Ghi nhầm mẹ
     * Output
     *     CalvingResult.status = VOIDED
     *     PregnancyEpisode.status = OPEN
     *     CalfOutcome.status = VOIDED
     */
    @Test
    void voidCalvingUTCID01_voidReopensThePregnancyAndVoidsTheDraftCalf() {
        var c = calved();
        var result = repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), "Ghi nhầm mẹ"));
        assertThat(result.status()).as("voidCalving UTCID01 is failed").isEqualTo("VOIDED");
        assertThat(em.find(PregnancyEpisode.class, c.episodeId()).getStatus()).as("voidCalving UTCID01 is failed").isEqualTo("OPEN");
        assertThat(em.find(CalfOutcome.class, c.calves().get(0).calfId()).getStatus()).as("voidCalving UTCID01 is failed").isEqualTo("VOIDED");
    }

    /**
     * Test Case ID: UTCID02 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     calvingId = K1
     *     VoidRecord.reason = null
     * Output
     *     CalvingResult.status = VOIDED
     */
    @Test
    void voidCalvingUTCID02_reasonIsOptional() {
        var c = calved();
        assertThat(repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), null)).status()).as("voidCalving UTCID02 is failed").isEqualTo("VOIDED");
    }

    /**
     * Test Case ID: UTCID03 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus at 09:00 today (after the birth).
     * Input
     *     calvingId = K1
     * Output
     *     exception MSG-FE11-07 (409)
     */
    @Test
    void voidCalvingUTCID03_eventAfterTheBirthBlocksTheVoid() {
        var c = calved();
        estrus(dam, hoursAgo(1));
        assertDomain("voidCalving UTCID03", () -> repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), null)), "MSG-FE11-07");
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     K1 is VOIDED.
     * Input
     *     calvingId = K1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void voidCalvingUTCID04_alreadyVoidedCalvingIsRejected() {
        var c = calved();
        repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), null));
        assertDomain("voidCalving UTCID04", () -> repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     calvingId = K1
     *     VoidRecord.expectedVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void voidCalvingUTCID05_staleVersionIsRejected() {
        var c = calved();
        assertDomain("voidCalving UTCID05", () -> repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()) + 1, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     * Input
     *     calvingId = K1
     *     VoidRecord.reason = 501 characters
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void voidCalvingUTCID06_reasonAbove500IsRejected() {
        var c = calved();
        assertDomain("voidCalving UTCID06", () -> repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), "x".repeat(501))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Technician.
     * Input
     *     calvingId = K1
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void voidCalvingUTCID07_technicianCannotVoid() {
        var c = calved();
        actAs(technician);
        assertDomain("voidCalving UTCID07", () -> repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), null)), MessageCodes.COM_01);
    }
}
