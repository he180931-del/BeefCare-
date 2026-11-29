package vn.edu.fpt.beefcare.service;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.ServiceIntegrationTest;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.HerdExitVoucher;
import vn.edu.fpt.beefcare.domain.enumeration.ExitType;
import vn.edu.fpt.beefcare.domain.enumeration.ExitVoucherStatus;
import vn.edu.fpt.beefcare.domain.enumeration.HerdStatus;
@org.springframework.test.context.TestExecutionListeners(listeners = { org.springframework.test.context.support.DependencyInjectionTestExecutionListener.class, org.springframework.test.context.transaction.TransactionalTestExecutionListener.class })
@ServiceIntegrationTest
@Transactional
class ScenarioSeedServiceTest {
    @Autowired ScenarioSeedService seed;
    @Autowired EntityManager em;
    @Autowired CattleStateService cattleState;
    @Autowired FarmClock clock;
    @Autowired StarterCatalogueService starters;
    @Autowired ScenarioReproductionSeed reproduction;
    @Autowired ScenarioExitHistorySeed exitHistory;
    @Test void appliesAndRevalidatesTheOwnedFoundation() {
        AppUser owner = new AppUser(); owner.setEmail("owner@beefcare.test"); owner.setFullName("Demo Owner"); owner.setAccountStatus("ACTIVE"); em.persist(owner); em.flush();
        var result = seed.run("APPLY", false, true); em.flush(); em.clear();
        assertThat(result.status()).isEqualTo("APPLIED");
        assertThat(cattleState.state(animal("DEMO-C-0061")).get("reproductiveStatus")).isEqualTo("IN_ESTRUS");
        assertThat(cattleState.state(animal("DEMO-C-0062")).get("reproductiveStatus")).isEqualTo("BRED");
        assertThat(cattleState.state(animal("DEMO-C-0063")).get("reproductiveStatus")).isEqualTo("PREGNANT");
        assertThat(cattleState.state(animal("DEMO-C-0063")).get("expectedCalvingDate"))
            .isEqualTo(clock.toFarmDate(result.asOf()).plusDays(10));
        assertThat(cattleState.state(animal("DEMO-C-0064")).get("reproductiveStatus")).isEqualTo("POST_CALVING");
        assertThat(cattleState.state(animal("DEMO-C-0069")).get("reproductiveStatus")).isEqualTo("AWAITING_BREEDING");
        assertThat(seed.run("APPLY", false, true).status()).isEqualTo("NOOP");
        assertThat(seed.run("VALIDATE", false, true).status()).isEqualTo("VALIDATED");
        Farm farm = em.createQuery("select f from Farm f where f.name='BeefCare Review Demo Farm'", Farm.class).getSingleResult();
        var pending = em.createQuery("select o from CalfOutcome o where o.calving.dam.displayCode='DEMO-C-0064' and o.calfNo=2", vn.edu.fpt.beefcare.domain.CalfOutcome.class).getSingleResult();
        assertThat(pending.getOutcome()).isEqualTo("LIVE");
        assertThat(pending.getRegistrationState()).isEqualTo("PENDING_CONFIRMATION");
        assertThat(pending.getRegisteredCattle()).isNull();
        assertThat(pending.getProposedPen().getCode()).isEqualTo("DEMO-YOUNG");
        assertThat(em.createQuery("select count(a) from PenAssignment a where a.pen=:pen and a.toDate is null", Long.class)
            .setParameter("pen", pending.getProposedPen()).getSingleResult()).isLessThan(pending.getProposedPen().getCapacity().longValue());
        assertThat(em.createQuery("select count(r) from Reminder r where r.cattle.displayCode='DEMO-C-0064' and r.ruleType='REM-09' and r.status='OPEN' and r.sourceRecord=:source", Long.class)
            .setParameter("source", "CALF_OUTCOME:" + pending.getId()).getSingleResult()).isEqualTo(1L);
        var episode = em.createQuery("select p from PregnancyEpisode p where p.cattle.displayCode='DEMO-C-0063' and p.status='OPEN'", vn.edu.fpt.beefcare.domain.PregnancyEpisode.class).getSingleResult();
        var calvingReminder = em.createQuery("select r from Reminder r where r.cattle=:cattle and r.ruleType='REM-05' and r.status='ACTIVE' and r.sourceRecord=:source", vn.edu.fpt.beefcare.domain.Reminder.class)
            .setParameter("cattle", episode.getCattle()).setParameter("source", "PREGNANCY_EPISODE:" + episode.getId()).getSingleResult();
        assertThat(clock.toFarmDate(calvingReminder.getDueTime())).isEqualTo(episode.getExpectedCalvingDate());
        assertThat(em.createQuery("select count(c) from Cattle c where c.farm=:farm and c.herdStatus=vn.edu.fpt.beefcare.domain.enumeration.HerdStatus.ACTIVE", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(150L);
        assertThat(em.createQuery("select count(c) from Cattle c where c.farm=:farm and c.displayCode like 'DEMO-EXIT-C-%' and c.herdStatus=:status", Long.class)
            .setParameter("farm", farm).setParameter("status", HerdStatus.EXITED).getSingleResult()).isEqualTo(12L);
        assertThat(em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and v.code like 'PX-DEMO-EXIT-%' and v.status=:status", Long.class)
            .setParameter("farm", farm).setParameter("status", ExitVoucherStatus.CONFIRMED).getSingleResult()).isEqualTo(12L);
        assertThat(em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and v.code like 'PX-DEMO-EXIT-%' and v.exitType=:type", Long.class)
            .setParameter("farm", farm).setParameter("type", ExitType.SALE).getSingleResult()).isEqualTo(6L);
        assertThat(em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and v.code like 'PX-DEMO-EXIT-%' and v.exitType=:type", Long.class)
            .setParameter("farm", farm).setParameter("type", ExitType.CULL).getSingleResult()).isEqualTo(3L);
        assertThat(em.createQuery("select count(a) from PenAssignment a where a.cattle.farm=:farm and a.cattle.displayCode like 'DEMO-EXIT-C-%' and a.toDate is null", Long.class)
            .setParameter("farm", farm).getSingleResult()).isZero();
        assertThat(em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and v.code like 'PX-DEMO-EXIT-%' and (v.exitDate > :asOf or v.exitDate < :entryDate)", Long.class)
            .setParameter("farm", farm).setParameter("asOf", clock.toFarmDate(result.asOf())).setParameter("entryDate", clock.toFarmDate(result.asOf()).minusDays(400)).getSingleResult()).isZero();
        assertThat(em.createQuery("select count(h) from HealthCase h where h.cattle.farm=:farm", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(12L);
        assertThat(em.createQuery("select count(t) from Treatment t where t.healthCase.cattle.farm=:farm", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(8L);
        assertThat(em.createQuery("select count(g) from Growth g where g.cattle.farm=:farm and g.checkDate < g.cattle.birthDate", Long.class).setParameter("farm", farm).getSingleResult()).isZero();
        assertThat(em.createQuery("select count(e) from HerdEntry e where e.farm=:farm and e.source=vn.edu.fpt.beefcare.domain.enumeration.EntrySource.FARM_BORN and e.calfOutcome.registeredCattle=e.cattle and e.entryDate=e.cattle.birthDate and e.cattle.dam=e.calfOutcome.calving.dam and e.cattle.sire=e.calfOutcome.calving.episode.linkedBreeding.sire", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(3L);
        var bornEntry = em.createQuery("select e from HerdEntry e where e.cattle.displayCode='DEMO-C-0148'", vn.edu.fpt.beefcare.domain.HerdEntry.class).getSingleResult();
        assertThat(bornEntry.getCalfOutcome().getCalving().getId()).isEqualTo(pending.getCalving().getId());
        assertThat(em.createQuery("select count(e) from HerdEntry e where e.calfOutcome=:pending", Long.class)
            .setParameter("pending", pending).getSingleResult()).isZero();
        assertThat(EntryVoucherRules.dataOf(bornEntry).calfOutcomeId()).isEqualTo(bornEntry.getCalfOutcome().getId());
        assertThat(bornEntry.getVoucher().getCattleAmount()).isZero();
        assertThat(bornEntry.getEntryWeightKg()).isEqualByComparingTo(bornEntry.getCalfOutcome().getBirthWeight());
        var pairs = em.createQuery("select e, h from ReproductionEvent e join HerdEntry h on h.cattle=e.cattle where e.cattle.farm=:farm", Object[].class).setParameter("farm", farm).getResultList();
        assertThat(pairs).allSatisfy(pair -> assertThat(clock.toFarmDate(((vn.edu.fpt.beefcare.domain.ReproductionEvent) pair[0]).getEventTime())).isAfterOrEqualTo(((vn.edu.fpt.beefcare.domain.HerdEntry) pair[1]).getEntryDate()));
        assertThat(em.createQuery("select count(p) from PregnancyEpisode p where p.cattle.farm=:farm and (p.confirmingCheck.linkedEvent<>p.linkedBreeding or p.confirmingCheck.eventTime<p.linkedBreeding.eventTime)", Long.class).setParameter("farm", farm).getSingleResult()).isZero();
        assertThat(em.createQuery("select count(p) from PregnancyEpisode p where p.cattle.farm=:farm and p.status='OPEN'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(3L);
        assertThat(em.createQuery("select count(p) from PregnancyEpisode p where p.cattle.farm=:farm and p.status='CALVED'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(3L);
        assertThat(em.createQuery("select count(f) from FeedItem f where f.farm=:farm and f.code like 'TA-DEMO-%'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(3L);
        assertThat(em.createQuery("select count(r) from FeedReceipt r where r.farm=:farm and r.code like 'DEMO-FEED-REC-%' and r.status='POSTED'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(35L);
        assertThat(em.createQuery("select count(r) from FeedReceipt r where r.farm=:farm and r.code like 'DEMO-FEED-REC-%' and r.status='VOIDED'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select count(r) from FeedRationVersion r where r.farm=:farm and r.rationCode='KP-DEMO'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(2L);
        assertThat(em.createQuery("select count(r) from FeedingRecord r where r.farm=:farm and r.feedingDate between :from and :to", Long.class).setParameter("farm", farm).setParameter("from", clock.toFarmDate(result.asOf()).minusDays(90)).setParameter("to", clock.toFarmDate(result.asOf())).getSingleResult()).isGreaterThanOrEqualTo(300L);
        assertThat(em.createQuery("select count(m) from FeedStockMovement m where m.farm=:farm and m.movementType='FEEDING_CORRECTION'", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThan(0L);
        assertThat(em.createQuery("select count(m) from FeedStockMovement m where m.farm=:farm and m.movementType='FEEDING_VOID'", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThan(0L);
        assertThat(em.createQuery("select count(a) from FeedStockAdjustment a where a.farm=:farm and a.status='POSTED'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select count(r) from RecordRevision r where r.farm=:farm and r.sourceType='FeedingRecord'", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThanOrEqualTo(2L);
        assertThat(em.createQuery("select count(r) from Reminder r where r.farm=:farm and r.ruleType='REM-11' and r.status='ACTIVE'", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThan(0L);
        assertThat(em.createQuery("select count(f) from FeedItem f where f.farm=:farm and f.code='TA-DEMO-03' and f.onHandKg < f.minimumStockKg", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select count(m) from FeedStockMovement m where m.farm=:farm and m.quantityKg<>0", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThan(500L);
        assertThat(em.createQuery("select count(f) from FeedItem f where f.farm=:farm and f.onHandKg<0", Long.class).setParameter("farm", farm).getSingleResult()).isZero();
        assertThat(em.createQuery("select p.effectiveFrom from FarmParameterVersion p where p.farm=:farm", java.time.LocalDate.class).setParameter("farm", farm).getSingleResult()).isEqualTo(clock.toFarmDate(result.asOf()).minusDays(400));
        assertThat(em.createQuery("select count(e) from ReproductionEvent e where e.cattle.farm=:farm", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(24L);
        Cattle recovered = animal("DEMO-C-0001"), chronic = animal("DEMO-C-0005"), treated = animal("DEMO-C-0009");
        assertThat(cattleState.state(recovered).get("healthState")).isEqualTo("HEALTHY");
        assertThat(cattleState.state(chronic).get("healthState")).isEqualTo("MONITORING");
        assertThat(cattleState.state(treated).get("healthState")).isEqualTo("UNDER_TREATMENT");
        assertThat(cattleState.state(treated).get("withdrawalEndDate")).isNotNull();
        var ledger = em.find(vn.edu.fpt.beefcare.domain.ScenarioSeedRun.class, result.runId());
        ledger.setStatus("FOUNDATION"); em.flush();
        assertThatThrownBy(() -> seed.run("APPLY", false, true)).isInstanceOf(IllegalStateException.class).hasMessageContaining("Legacy FOUNDATION");
        assertThat(ledger.getStatus()).isEqualTo("FOUNDATION");
    }
    @Test void fixedAsOfIsRetainedAndRealClockStillAdvances() {
        AppUser owner = new AppUser(); owner.setEmail("owner@beefcare.test"); owner.setFullName("Demo Owner"); owner.setAccountStatus("ACTIVE"); em.persist(owner); em.flush();
        var asOf = clock.now().minus(java.time.Duration.ofDays(120)).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var datedSeed = new ScenarioSeedService(em, clock, starters, reproduction, exitHistory, asOf.toString(), "owner@beefcare.test");
        var applied = datedSeed.run("APPLY", false, true); em.flush(); em.clear();
        assertThat(applied.asOf()).isEqualTo(asOf);
        assertThat(datedSeed.run("APPLY", false, true).asOf()).isEqualTo(asOf);
        assertThat(animal("DEMO-C-0148").getBirthDate()).isEqualTo(clock.toFarmDate(asOf.minus(java.time.Duration.ofDays(10))));
        assertThat(cattleState.state(animal("DEMO-C-0061")).get("reproductiveStatus")).isEqualTo("AWAITING_BREEDING");
        assertThat(cattleState.state(animal("DEMO-C-0064")).get("reproductiveStatus")).isEqualTo("AWAITING_BREEDING");
    }
    private Cattle animal(String code) { return em.createQuery("select c from Cattle c where c.displayCode=:code", Cattle.class).setParameter("code", code).getSingleResult(); }
}
