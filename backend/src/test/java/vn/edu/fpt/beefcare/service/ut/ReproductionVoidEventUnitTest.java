package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.domain.PregnancyEpisode;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Sheet "ReproCmdSvc.voidEvent" – UC-FE11-04 Void Estrus / Breeding / Pregnancy Check Record. */
class ReproductionVoidEventUnitTest extends ReproductionTestBase {

    @Test
    void utcid01_wrongEstrusIsVoided() {
        var e = estrus(dam, hoursAgo(4));
        var result = repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), "Ghi nhầm bò"));
        assertThat(result.status()).isEqualTo("VOIDED");
    }

    @Test
    void utcid02_voidingTheConfirmingCheckVoidsThePregnancy() {
        var check = pregnant(dam, hoursAgo(4));
        Long episodeId = openEpisode(dam).getId();
        repro.voidEvent(farm.getId(), check.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(check.eventId()), null));
        assertThat(em.find(PregnancyEpisode.class, episodeId).getStatus()).isEqualTo("VOIDED");
    }

    @Test
    void utcid03_reasonOf500CharactersIsAccepted() {
        var e = estrus(dam, hoursAgo(4));
        assertThat(repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), "x".repeat(500))).status())
            .isEqualTo("VOIDED");
    }

    @Test
    void utcid04_estrusWithALinkedBreedingCannotBeVoided() {
        var e = estrus(dam, hoursAgo(10));
        repro.recordBreeding(farm.getId(), dam.getId(), key(), ai(dam, hoursAgo(1), e.eventId()));
        assertDomain(() -> repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), null)), "MSG-FE11-07");
    }

    @Test
    void utcid05_alreadyVoidedEventIsRejected() {
        var e = estrus(dam, hoursAgo(4));
        repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), null));
        assertDomain(() -> repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), null)), MessageCodes.COM_05);
    }

    @Test
    void utcid06_reasonAbove500IsRejected() {
        var e = estrus(dam, hoursAgo(4));
        assertDomain(() -> repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), "x".repeat(501))), MessageCodes.COM_10);
    }

    @Test
    void utcid07_staleVersionIsRejected() {
        var e = estrus(dam, hoursAgo(4));
        assertDomain(() -> repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()) + 1, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid08_technicianCannotVoid() {
        var e = estrus(dam, hoursAgo(4));
        actAs(technician);
        assertDomain(() -> repro.voidEvent(farm.getId(), e.eventId(), key(), new ReproductionDtos.VoidRecord(eventVersion(e.eventId()), null)), MessageCodes.COM_01);
    }
}
