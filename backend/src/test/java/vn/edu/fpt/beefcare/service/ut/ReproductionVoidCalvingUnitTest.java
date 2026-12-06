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

    @Test
    void utcid01_voidReopensThePregnancyAndVoidsTheDraftCalf() {
        var c = calved();
        var result = repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), "Ghi nhầm mẹ"));
        assertThat(result.status()).isEqualTo("VOIDED");
        assertThat(em.find(PregnancyEpisode.class, c.episodeId()).getStatus()).isEqualTo("OPEN");
        assertThat(em.find(CalfOutcome.class, c.calves().get(0).calfId()).getStatus()).isEqualTo("VOIDED");
    }

    @Test
    void utcid02_reasonIsOptional() {
        var c = calved();
        assertThat(repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), null)).status()).isEqualTo("VOIDED");
    }

    @Test
    void utcid03_eventAfterTheBirthBlocksTheVoid() {
        var c = calved();
        estrus(dam, hoursAgo(1));
        assertDomain(() -> repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), null)), "MSG-FE11-07");
    }

    @Test
    void utcid04_alreadyVoidedCalvingIsRejected() {
        var c = calved();
        repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), null));
        assertDomain(() -> repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), null)), MessageCodes.COM_05);
    }

    @Test
    void utcid05_staleVersionIsRejected() {
        var c = calved();
        assertDomain(() -> repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()) + 1, null)), MessageCodes.COM_05);
    }

    @Test
    void utcid06_reasonAbove500IsRejected() {
        var c = calved();
        assertDomain(() -> repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), "x".repeat(501))), MessageCodes.COM_10);
    }

    @Test
    void utcid07_technicianCannotVoid() {
        var c = calved();
        actAs(technician);
        assertDomain(() -> repro.voidCalving(farm.getId(), c.calvingId(), key(), new ReproductionDtos.VoidRecord(calvingVersion(c.calvingId()), null)), MessageCodes.COM_01);
    }
}
