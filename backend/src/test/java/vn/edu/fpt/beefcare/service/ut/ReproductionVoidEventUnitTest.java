package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.PregnancyEpisode;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.voidEvent" – UC-FE11-04 Void Estrus / Breeding / Pregnancy Check Record. */
class ReproductionVoidEventUnitTest extends ReproductionTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus E1 at 06:00 today.
     * Input
     *     eventId = E1
     *     VoidRecord.reason = Ghi nhầm bò
     * Output
     *     EventResult.status = VOIDED
     */
    @Test
    void voidEventUTCID01_wrongEstrusIsVoided() {
        var e = estrus(dam, hoursAgo(4));
        var result = repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), "Ghi nhầm bò"));
        assertThat(result.status()).as("voidEvent UTCID01 is failed").isEqualTo("VOIDED");
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     *     PREGNANT check K1 (06:00) opened pregnancy P1.
     * Input
     *     eventId = K1
     *     VoidRecord.reason = null
     * Output
     *     PregnancyEpisode.status = VOIDED
     */
    @Test
    void voidEventUTCID02_voidingTheConfirmingCheckVoidsThePregnancy() {
        var check = pregnant(dam, hoursAgo(4));
        Long episodeId = openEpisode(dam).getId();
        repro.voidEvent(farm.getId(), check.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(check.eventId()), null));
        assertThat(em.find(PregnancyEpisode.class, episodeId).getStatus()).as("voidEvent UTCID02 is failed").isEqualTo("VOIDED");
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus E1 at 06:00 today.
     * Input
     *     eventId = E1
     *     VoidRecord.reason = 500 characters
     * Output
     *     EventResult.status = VOIDED
     */
    @Test
    void voidEventUTCID03_reasonOf500CharactersIsAccepted() {
        var e = estrus(dam, hoursAgo(4));
        assertThat(repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), "x".repeat(500))).status()).as("voidEvent UTCID03 is failed")
            .isEqualTo("VOIDED");
    }

    /**
     * Test Case ID: UTCID04 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus E1 (00:00) linked to breeding at 09:00.
     * Input
     *     eventId = E1
     * Output
     *     exception MSG-FE11-07 (409)
     */
    @Test
    void voidEventUTCID04_estrusWithALinkedBreedingCannotBeVoided() {
        var e = estrus(dam, hoursAgo(10));
        repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), e.eventId()));
        assertDomain("voidEvent UTCID04", () -> repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), null)), "MSG-FE11-07");
    }

    /**
     * Test Case ID: UTCID05 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     E1 is VOIDED.
     * Input
     *     eventId = E1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void voidEventUTCID05_alreadyVoidedEventIsRejected() {
        var e = estrus(dam, hoursAgo(4));
        repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), null));
        assertDomain("voidEvent UTCID05", () -> repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus E1 at 06:00 today.
     * Input
     *     eventId = E1
     *     VoidRecord.reason = 501 characters
     * Output
     *     exception MSG-COM-10 (400)
     */
    @Test
    void voidEventUTCID06_reasonAbove500IsRejected() {
        var e = estrus(dam, hoursAgo(4));
        assertDomain("voidEvent UTCID06", () -> repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), "x".repeat(501))), MessageCodes.COM_10);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus E1 at 06:00 today.
     * Input
     *     eventId = E1
     *     VoidRecord.expectedVersion = current + 1
     * Output
     *     exception MSG-COM-05 (409)
     */
    @Test
    void voidEventUTCID07_staleVersionIsRejected() {
        var e = estrus(dam, hoursAgo(4));
        assertDomain("voidEvent UTCID07", () -> repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()) + 1, null)), MessageCodes.COM_05);
    }

    /**
     * Test Case ID: UTCID08 (Abnormal)
     * Precondition
     *     Caller is Technician.
     *     D1 has estrus E1 at 06:00 today.
     * Input
     *     eventId = E1
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void voidEventUTCID08_technicianCannotVoid() {
        var e = estrus(dam, hoursAgo(4));
        actAs(technician);
        assertDomain("voidEvent UTCID08", () -> repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), null)), MessageCodes.COM_01);
    }
}
