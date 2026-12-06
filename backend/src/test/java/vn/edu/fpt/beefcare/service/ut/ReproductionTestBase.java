package vn.edu.fpt.beefcare.service.ut;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import vn.edu.fpt.beefcare.domain.CalvingEvent;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.PregnancyEpisode;
import vn.edu.fpt.beefcare.domain.ReproductionEvent;
import vn.edu.fpt.beefcare.service.ReproductionCommandService;
import vn.edu.fpt.beefcare.service.ReproductionReadService;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/** Dữ liệu chung FE-11 / FE-12: một bò cái trưởng thành mục đích sinh sản, chưa có sự kiện sinh sản. */
abstract class ReproductionTestBase extends CareUnitTestBase {

    @Autowired
    protected ReproductionCommandService repro;

    @Autowired
    protected ReproductionReadService reproReads;

    protected Cattle dam;
    protected vn.edu.fpt.beefcare.domain.Pen calfPen;

    @BeforeEach
    void breedingCow() {
        dam = cow();
        calfPen = pen(farm, "CH-BE" + next(), 10);
    }

    protected ReproductionDtos.EventResult estrus(Cattle cattle, Instant at) {
        return repro.recordEstrus(farm.getId(), cattle.getId(), key(),
            new ReproductionDtos.EstrusCommand(cattleVersion(cattle), at, null, "Kỹ thuật viên", List.of("STANDING", "MUCUS"), "Đứng yên cho nhảy", null, null));
    }

    protected ReproductionDtos.BreedingCommand ai(Cattle cattle, Instant at, Long linkedEstrusId) {
        return new ReproductionDtos.BreedingCommand(cattleVersion(cattle), at, null, "AI", null, null, null, "Brahman đỏ", "BRA-2026-0115", "Trạm tinh TD",
            null, "Local Manager", linkedEstrusId, null, null);
    }

    protected ReproductionDtos.EventResult bred(Cattle cattle, Instant at) {
        return repro.recordBreeding(farm.getId(), cattle.getId(), key(), ai(cattle, at, null));
    }

    protected ReproductionDtos.PregnancyCheckCommand check(Cattle cattle, Instant at, String result, Long breedingId, Integer months) {
        return new ReproductionDtos.PregnancyCheckCommand(cattleVersion(cattle), breedingId, at, null, result, "ULTRASOUND", months, null, "Local Manager", null);
    }

    protected ReproductionDtos.EventResult pregnant(Cattle cattle, Instant at) {
        return repro.recordPregnancyCheck(farm.getId(), cattle.getId(), key(), check(cattle, at, "PREGNANT", null, 8));
    }

    protected PregnancyEpisode openEpisode(Cattle cattle) {
        em.flush();
        return em.createQuery("select p from PregnancyEpisode p where p.cattle.id=:c and upper(p.status)='OPEN'", PregnancyEpisode.class)
            .setParameter("c", cattle.getId()).getSingleResult();
    }

    protected ReproductionDtos.CalfCommand liveDraftCalf(String weight) {
        return new ReproductionDtos.CalfCommand("LIVE", "FEMALE", weight == null ? null : new BigDecimal(weight), null, null, calfPen.getId(), null, "DRAFT", null);
    }

    protected ReproductionDtos.CalvingCommand calving(Cattle cattle, Instant birth, List<ReproductionDtos.CalfCommand> calves) {
        return new ReproductionDtos.CalvingCommand(cattle.getId(), cattleVersion(cattle), null, null, null, birth, null, null, "Local Manager", "NORMAL", null, false, calves);
    }

    protected Integer eventVersion(Long id) {
        em.flush();
        return versionOf(ReproductionEvent.class, id);
    }

    protected Integer calvingVersion(Long id) {
        em.flush();
        return versionOf(CalvingEvent.class, id);
    }
}
