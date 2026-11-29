package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.ServiceIntegrationTest;
import vn.edu.fpt.beefcare.domain.Growth;
import vn.edu.fpt.beefcare.domain.HerdEntry;
import vn.edu.fpt.beefcare.domain.RecordRevision;
import vn.edu.fpt.beefcare.domain.enumeration.WeightBasis;
import vn.edu.fpt.beefcare.service.dto.EntryActionRequests;
import vn.edu.fpt.beefcare.service.dto.GrowthDtos;
import vn.edu.fpt.beefcare.support.HerdEntryTestBase;

/**
 * D92: cân trên phiếu nhập thành lần cân đầu tiên "Cân lúc nhập" của bò – tính vào cân hiện tại và ADG, chỉ sửa / hủy
 * qua phiếu nhập, không chặn việc hủy nhập.
 */
@ServiceIntegrationTest
@Transactional
class EntryWeighingFlowTest extends HerdEntryTestBase {

    @Autowired
    GrowthAssessmentService growth;

    @Autowired
    CattleEventProbe probe;

    private HerdEntry post(String tag, String kg) {
        var result = createAndPost(List.of(line(tag, penA, kg, 1)), 0L, 0L);
        return em.find(HerdEntry.class, result.voucher().lines().get(0).id());
    }

    private List<Growth> weighings(Long cattleId) {
        return em.createQuery("select g from Growth g where g.cattle.id=:c order by g.id", Growth.class).setParameter("c", cattleId).getResultList();
    }

    /** Thay đổi chỉ gồm ngày nhập, cân và cơ sở cân của dòng. */
    private static EntryActionRequests.Changes weightChange(LocalDate entryDate, String kg, WeightBasis basis) {
        return new EntryActionRequests.Changes(entryDate, null, null, null, kg == null ? null : new BigDecimal(kg), basis, null, null, null, null, null, null,
            null, null, null);
    }

    private GrowthDtos.Measurement scale(String kg) {
        return new GrowthDtos.Measurement(clock.instant(), null, "SCALE", new BigDecimal(kg), null, null, null, null, false);
    }

    @Test
    void postingRecordsTheEntryWeightAsTheFirstWeighing() {
        HerdEntry entry = post("W1", "300");

        Growth first = weighings(entry.getCattle().getId()).get(0);
        assertThat(weighings(entry.getCattle().getId())).hasSize(1);
        assertThat(first.getSource()).isEqualTo(Growth.SOURCE_HERD_ENTRY);
        assertThat(first.getHerdEntry()).isEqualTo(entry);
        assertThat(first.getCheckDate()).isEqualTo(entry.getEntryDate());
        assertThat(first.getWeightKg()).isEqualByComparingTo("300");
        assertThat(first.getWeightType()).isEqualTo("MEASURED");
        assertThat(first.getMethod()).isEqualTo("SCALE");
        assertThat(first.getStatus()).isEqualTo("VALID");
        assertThat(first.getMeasuredBy()).isNotNull();

        GrowthDtos.Summary summary = growth.summary(entry.getCattle(), 90);
        assertThat(summary.currentWeight().weightKg()).isEqualByComparingTo("300");
        assertThat(summary.records()).singleElement().satisfies(r -> assertThat(r.source()).isEqualTo("HERD_ENTRY"));
    }

    @Test
    void adgStartsFromTheEntryWeighingAndMovesWithTheEntryDate() {
        HerdEntry entry = post("W2", "300");
        correct(entry.getId(), new EntryActionRequests.CorrectEntryRequest("Ghi nhầm ngày nhập", null, null, weightChange(TODAY.minusDays(30), null, null)));
        assertThat(weighings(entry.getCattle().getId()).get(0).getCheckDate()).isEqualTo(TODAY.minusDays(30));

        actAs(manager);
        growth.record(farm.getId(), entry.getCattle().getId(), scale("330"));

        // (330 − 300) ÷ 30 ngày: lần cân đầu kỳ là "Cân lúc nhập".
        assertThat(growth.summary(entry.getCattle(), 90).adg()).isEqualByComparingTo("1.000");
    }

    @Test
    void correctingTheEntryWeightUpdatesTheSameWeighingWithARevision() {
        HerdEntry entry = post("W3", "300");
        Long id = weighings(entry.getCattle().getId()).get(0).getId();

        correct(entry.getId(), new EntryActionRequests.CorrectEntryRequest("Cân lại trên xe", null, null, weightChange(null, "320", WeightBasis.ESTIMATED)));

        assertThat(weighings(entry.getCattle().getId())).singleElement().satisfies(g -> {
            assertThat(g.getId()).isEqualTo(id);
            assertThat(g.getWeightKg()).isEqualByComparingTo("320");
            assertThat(g.getWeightType()).isEqualTo("ESTIMATED");
            assertThat(g.getMethod()).isEqualTo("OTHER");
            assertThat(g.isCorrected()).isTrue();
            assertThat(g.getCorrectionReason()).isEqualTo("Cân lại trên xe");
        });
        List<RecordRevision> history = em
            .createQuery("select r from RecordRevision r where r.sourceType='GROWTH_ASSESSMENT' and r.sourceId=:id", RecordRevision.class)
            .setParameter("id", id)
            .getResultList();
        assertThat(history).hasSize(1);
    }

    @Test
    void theEntryWeighingIsReadOnlyInTheGrowthTab() {
        HerdEntry entry = post("W4", "300");
        Growth first = weighings(entry.getCattle().getId()).get(0);

        actAs(manager);
        assertThatThrownBy(() ->
            growth.correct(farm.getId(), entry.getCattle().getId(), first.getId(), new GrowthDtos.Correction("EXCLUDE", null, null, first.getVersion()))
        )
            .isInstanceOf(DomainException.class)
            .satisfies(e -> assertThat(((DomainException) e).getCode()).isEqualTo("MSG-FE08-07"));
        assertThat(first.getStatus()).isEqualTo("VALID");
    }

    @Test
    void theEntryWeighingDoesNotBlockVoidingAndIsVoidedWithTheEntry() {
        var result = createAndPost(List.of(line("W5", penA, "300", 1), line("W6", penA, "310", 1)), 0L, 0L);
        HerdEntry entry = em.find(HerdEntry.class, result.voucher().lines().get(0).id());
        Long cattleId = entry.getCattle().getId();
        assertThat(probe.events(cattleId)).isEmpty();

        voidEntry(entry.getId(), new EntryActionRequests.VoidRequest("Nhập nhầm con", null));

        assertThat(weighings(cattleId)).singleElement().satisfies(g -> assertThat(g.getStatus()).isEqualTo("VOIDED"));
    }

    @Test
    void aManualWeighingStillCountsAsACareEvent() {
        HerdEntry entry = post("W7", "300");
        actAs(manager);
        growth.record(farm.getId(), entry.getCattle().getId(), scale("305"));

        assertThat(probe.events(entry.getCattle().getId())).extracting(CattleEventProbe.Event::type).containsExactly("WEIGHT");
    }

    @Test
    void manualWeighingsStayManual() {
        HerdEntry entry = post("W8", "300");
        actAs(manager);
        GrowthDtos.Record manual = growth.record(farm.getId(), entry.getCattle().getId(), scale("305"));

        assertThat(manual.source()).isEqualTo(Growth.SOURCE_MANUAL);
        assertThat(em.find(Growth.class, manual.id()).getHerdEntry()).isNull();
    }
}
