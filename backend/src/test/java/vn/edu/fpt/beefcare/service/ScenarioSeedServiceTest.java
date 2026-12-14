package vn.edu.fpt.beefcare.service;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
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
    /** Test-only shared password of the named scenario accounts. */
    private static final String SHARED_PASSWORD = "test-only-shared-pass";
    ScenarioSeedService seed;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder encoder;
    @Autowired EntityManager em;
    @Autowired CattleStateService cattleState;
    @Autowired FarmClock clock;
    @Autowired StarterCatalogueService starters;
    @Autowired ScenarioReproductionSeed reproduction;
    @Autowired ScenarioExitHistorySeed exitHistory;
    @Autowired CodeSequenceService codes;
    @Autowired ScenarioSubscriptionSeed subscriptions;
    @Autowired AuditService audit;
    @org.junit.jupiter.api.BeforeEach void namedAccountsSeed() {
        seed = new ScenarioSeedService(em, clock, starters, reproduction, exitHistory, encoder, codes, subscriptions, audit, "", ScenarioAccountSeed.OWNER_EMAIL, SHARED_PASSWORD);
    }
    @Test
    @Timeout(60)
    void appliesAndRevalidatesTheOwnedFoundation() {
        var result = seed.run("APPLY", false, true); em.flush(); em.clear();
        assertThat(result.status()).isEqualTo("APPLIED");
        // Named accounts: one shared password, farm roles on the demo farm, platform staff roles.
        var namedEmails = ScenarioAccountSeed.PEOPLE.stream().map(ScenarioAccountSeed.Person::email).toList();
        assertThat(namedEmails).hasSize(11).contains("nguyenvanhung@gmail.com", "vuthihoa@gmail.com", "phamthithu@gmail.com", "ngoquanghuy@gmail.com");
        assertThat(em.createQuery("select count(a) from AppUser a where a.email in :emails and a.accountStatus='ACTIVE' and a.passwordLoginEnabled=true", Long.class).setParameter("emails", namedEmails).getSingleResult()).isEqualTo(11L);
        // One account, four farms, three roles (GBR-12, R03/R04); one of the owned farms has expired.
        assertThat(em.createQuery("select m.farm.name, m.role from FarmMembership m where m.user.email='nguyenvanhung@gmail.com' and m.status='ACTIVE' order by m.role, m.farm.name", Object[].class).getResultList())
            .extracting(row -> row[0] + "=" + row[1]).containsExactly("Trang trại bò Lương Sơn=MANAGER", "Trang trại bò Ba Vì=OWNER", "Trang trại bò Đức Trọng=OWNER", "Trang trại bò Trảng Bom=TECHNICIAN");
        // Service periods: renewal open, active, expired and waiting for the first payment.
        java.time.LocalDate seedDay = clock.toFarmDate(result.asOf());
        java.util.Map<String, Object[]> service = new java.util.HashMap<>();
        em.createQuery("select f.name, f.serviceStatus, s.latestEnd from Subscription s join s.farm f", Object[].class).getResultList().forEach(row -> service.put((String) row[0], row));
        assertThat(service.get("Trang trại bò Ba Vì")[1]).isEqualTo("ACTIVE");
        assertThat(clock.toFarmDate((java.time.Instant) service.get("Trang trại bò Ba Vì")[2])).isBetween(seedDay.plusDays(1), seedDay.plusDays(90));
        assertThat(clock.toFarmDate((java.time.Instant) service.get("Trang trại bò Lương Sơn")[2])).isBetween(seedDay.plusDays(1), seedDay.plusDays(90));
        assertThat(service.get("Trang trại bò Trảng Bom")[1]).isEqualTo("ACTIVE");
        assertThat(service.get("Trang trại bò Đức Trọng")[1]).isEqualTo("EXPIRED");
        assertThat(service.get("Trang trại bò Mộc Châu")[1]).isEqualTo("EXPIRED");
        assertThat(service.get("Trang trại bò Cam Lộ")[1]).isEqualTo("PENDING_PAYMENT");
        assertThat(em.createQuery("select count(p) from PlanVersion p", Long.class).getSingleResult()).isEqualTo(2L);
        assertThat(em.createQuery("select p.receiptCode from Payment p where upper(p.state)='PAID'", String.class).getResultList()).hasSize(8).allMatch(c -> c.matches("RC-\\d{2}-\\d{6}"));
        // Trảng Bom renewed two days after its first year ended: the new period starts on the payment day, not at the old end.
        assertThat(em.createQuery("select count(p) from Payment p where p.subscription.farm.name='Trang trại bò Trảng Bom' and upper(p.state)='PAID' and p.purchasedStart > (select max(q.purchasedEnd) from Payment q where q.subscription=p.subscription and q.id<>p.id)", Long.class).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select count(n) from Notification n where n.category='reconciliation' and n.recipient.email='dothanhson@gmail.com'", Long.class).getSingleResult()).isEqualTo(2L);
        assertThat(em.createQuery("select count(p) from Payment p where upper(p.state)='PENDING' and p.subscription.farm.name='Trang trại bò Cam Lộ'", Long.class).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select count(e) from BankTransferEvidence e where e.reviewStatus='UNMATCHED'", Long.class).getSingleResult()).isEqualTo(2L);
        assertThat(em.createQuery("select count(n) from Notification n where n.recipient.email='nguyenvanhung@gmail.com' and n.category='subscription'", Long.class).getSingleResult()).isGreaterThanOrEqualTo(4L);
        assertThat(em.createQuery("select f.name, count(c) from Cattle c join c.farm f where f.name in ('Trang trại bò Lương Sơn','Trang trại bò Trảng Bom') and c.herdStatus=vn.edu.fpt.beefcare.domain.enumeration.HerdStatus.ACTIVE group by f.name order by f.name", Object[].class).getResultList())
            .extracting(row -> row[0] + "=" + row[1]).containsExactly("Trang trại bò Lương Sơn=12", "Trang trại bò Trảng Bom=12");
        assertThat(em.createQuery("select m.user.email from FarmMembership m where m.farm.name in ('Trang trại bò Lương Sơn','Trang trại bò Trảng Bom') and m.role='OWNER' order by m.user.email", String.class).getResultList())
            .containsExactly("phamthithu@gmail.com", "trinhvanlong@gmail.com");
        assertThat(em.createQuery("select m.role, count(m) from FarmMembership m where m.farm.name='Trang trại bò Ba Vì' and m.status='ACTIVE' and m.user.email in :emails group by m.role order by m.role", Object[].class).setParameter("emails", namedEmails).getResultList())
            .extracting(row -> row[0] + "=" + row[1]).containsExactly("MANAGER=2", "OWNER=1", "TECHNICIAN=3");
        assertThat(em.createQuery("select p.role from PlatformStaffAccess p where p.user.email in :emails and p.status='ACTIVE' order by p.role", String.class).setParameter("emails", namedEmails).getResultList()).containsExactly("CS", "PM", "SA");
        assertThat(em.createQuery("select u from User u where u.login=:login", vn.edu.fpt.beefcare.domain.User.class).setParameter("login", "vuthihoa@gmail.com").getSingleResult())
            .satisfies(user -> assertThat(encoder.matches(SHARED_PASSWORD, user.getPassword())).isTrue())
            .satisfies(user -> assertThat(user.isActivated()).isTrue());
        assertThat(em.createQuery("select f.contactPerson from Farm f where f.name='Trang trại bò Ba Vì'", String.class).getSingleResult()).isEqualTo("Nguyễn Văn Hùng");
        assertThat(cattleState.state(animal("BC-000061")).get("reproductiveStatus")).isEqualTo("IN_ESTRUS");
        assertThat(cattleState.state(animal("BC-000062")).get("reproductiveStatus")).isEqualTo("BRED");
        assertThat(cattleState.state(animal("BC-000063")).get("reproductiveStatus")).isEqualTo("PREGNANT");
        assertThat(cattleState.state(animal("BC-000063")).get("expectedCalvingDate"))
            .isEqualTo(clock.toFarmDate(result.asOf()).plusDays(10));
        assertThat(cattleState.state(animal("BC-000064")).get("reproductiveStatus")).isEqualTo("POST_CALVING");
        assertThat(cattleState.state(animal("BC-000069")).get("reproductiveStatus")).isEqualTo("AWAITING_BREEDING");
        assertThat(seed.run("APPLY", false, true).status()).isEqualTo("NOOP");
        assertThat(seed.run("VALIDATE", false, true).status()).isEqualTo("VALIDATED");
        Farm farm = em.createQuery("select f from Farm f where f.name='Trang trại bò Ba Vì'", Farm.class).getSingleResult();
        var pending = em.createQuery("select o from CalfOutcome o where o.calving.dam.displayCode='BC-000064' and o.calfNo=2", vn.edu.fpt.beefcare.domain.CalfOutcome.class).getSingleResult();
        assertThat(pending.getOutcome()).isEqualTo("LIVE");
        assertThat(pending.getRegistrationState()).isEqualTo("PENDING_CONFIRMATION");
        assertThat(pending.getRegisteredCattle()).isNull();
        assertThat(pending.getProposedPen().getCode()).isEqualTo("BT-01");
        assertThat(em.createQuery("select count(a) from PenAssignment a where a.pen=:pen and a.toDate is null", Long.class)
            .setParameter("pen", pending.getProposedPen()).getSingleResult()).isLessThan(pending.getProposedPen().getCapacity().longValue());
        assertThat(em.createQuery("select count(r) from Reminder r where r.cattle.displayCode='BC-000064' and r.ruleType='REM-09' and r.status='OPEN' and r.sourceRecord=:source", Long.class)
            .setParameter("source", "CALF_OUTCOME:" + pending.getId()).getSingleResult()).isEqualTo(1L);
        var episode = em.createQuery("select p from PregnancyEpisode p where p.cattle.displayCode='BC-000063' and p.status='OPEN'", vn.edu.fpt.beefcare.domain.PregnancyEpisode.class).getSingleResult();
        var calvingReminder = em.createQuery("select r from Reminder r where r.cattle=:cattle and r.ruleType='REM-05' and r.status='ACTIVE' and r.sourceRecord=:source", vn.edu.fpt.beefcare.domain.Reminder.class)
            .setParameter("cattle", episode.getCattle()).setParameter("source", "PREGNANCY_EPISODE:" + episode.getId()).getSingleResult();
        assertThat(clock.toFarmDate(calvingReminder.getDueTime())).isEqualTo(episode.getExpectedCalvingDate());
        assertThat(em.createQuery("select count(c) from Cattle c where c.farm=:farm and c.herdStatus=vn.edu.fpt.beefcare.domain.enumeration.HerdStatus.ACTIVE", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(150L);
        assertThat(em.createQuery("select count(c) from Cattle c where c.farm=:farm and c.displayCode between 'BC-000151' and 'BC-000162' and c.herdStatus=:status", Long.class)
            .setParameter("farm", farm).setParameter("status", HerdStatus.EXITED).getSingleResult()).isEqualTo(12L);
        assertThat(em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and v.status=:status", Long.class)
            .setParameter("farm", farm).setParameter("status", ExitVoucherStatus.CONFIRMED).getSingleResult()).isEqualTo(12L);
        assertThat(em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and v.exitType=:type", Long.class)
            .setParameter("farm", farm).setParameter("type", ExitType.SALE).getSingleResult()).isEqualTo(6L);
        assertThat(em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and v.exitType=:type", Long.class)
            .setParameter("farm", farm).setParameter("type", ExitType.CULL).getSingleResult()).isEqualTo(3L);
        assertThat(em.createQuery("select count(a) from PenAssignment a where a.cattle.farm=:farm and a.cattle.displayCode between 'BC-000151' and 'BC-000162' and a.toDate is null", Long.class)
            .setParameter("farm", farm).getSingleResult()).isZero();
        assertThat(em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and (v.exitDate > :asOf or v.exitDate < :entryDate)", Long.class)
            .setParameter("farm", farm).setParameter("asOf", clock.toFarmDate(result.asOf())).setParameter("entryDate", clock.toFarmDate(result.asOf()).minusDays(400)).getSingleResult()).isZero();
        assertThat(em.createQuery("select count(h) from HealthCase h where h.cattle.farm=:farm", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(22L);
        assertThat(em.createQuery("select count(t) from Treatment t where t.healthCase.cattle.farm=:farm", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(18L);
        assertThat(em.createQuery("select count(g) from Growth g where g.cattle.farm=:farm and g.checkDate < g.cattle.birthDate", Long.class).setParameter("farm", farm).getSingleResult()).isZero();
        assertThat(em.createQuery("select count(e) from HerdEntry e where e.farm=:farm and e.source=vn.edu.fpt.beefcare.domain.enumeration.EntrySource.FARM_BORN and e.calfOutcome.registeredCattle=e.cattle and e.entryDate=e.cattle.birthDate and e.cattle.dam=e.calfOutcome.calving.dam and e.cattle.sire=e.calfOutcome.calving.episode.linkedBreeding.sire", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(3L);
        var bornEntry = em.createQuery("select e from HerdEntry e where e.cattle.displayCode='BC-000148'", vn.edu.fpt.beefcare.domain.HerdEntry.class).getSingleResult();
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
        assertThat(em.createQuery("select count(f) from FeedItem f where f.farm=:farm and f.code in ('TA-10','TA-11','TA-12')", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(3L);
        assertThat(em.createQuery("select count(r) from FeedReceipt r where r.farm=:farm and r.status='POSTED'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(35L);
        assertThat(em.createQuery("select count(r) from FeedReceipt r where r.farm=:farm and r.status='VOIDED'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select count(r) from FeedRationVersion r where r.farm=:farm and r.rationCode='KP-01'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(2L);
        assertThat(em.createQuery("select count(r) from FeedingRecord r where r.farm=:farm and r.feedingDate between :from and :to", Long.class).setParameter("farm", farm).setParameter("from", clock.toFarmDate(result.asOf()).minusDays(90)).setParameter("to", clock.toFarmDate(result.asOf())).getSingleResult()).isGreaterThanOrEqualTo(300L);
        assertThat(em.createQuery("select count(m) from FeedStockMovement m where m.farm=:farm and m.movementType='FEEDING_CORRECTION'", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThan(0L);
        assertThat(em.createQuery("select count(m) from FeedStockMovement m where m.farm=:farm and m.movementType='FEEDING_VOID'", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThan(0L);
        assertThat(em.createQuery("select count(a) from FeedStockAdjustment a where a.farm=:farm and a.status='POSTED'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select count(r) from RecordRevision r where r.farm=:farm and r.sourceType='FeedingRecord'", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThanOrEqualTo(2L);
        assertThat(em.createQuery("select count(r) from Reminder r where r.farm=:farm and r.ruleType='REM-11' and r.status='ACTIVE'", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThan(0L);
        assertThat(em.createQuery("select count(f) from FeedItem f where f.farm=:farm and f.code='TA-12' and f.onHandKg < f.minimumStockKg", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select count(m) from FeedStockMovement m where m.farm=:farm and m.quantityKg<>0", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThan(500L);
        assertThat(em.createQuery("select count(f) from FeedItem f where f.farm=:farm and f.onHandKg<0", Long.class).setParameter("farm", farm).getSingleResult()).isZero();
        assertThat(em.createQuery("select p.effectiveFrom from FarmParameterVersion p where p.farm=:farm", java.time.LocalDate.class).setParameter("farm", farm).getSingleResult()).isEqualTo(clock.toFarmDate(result.asOf()).minusDays(400));
        assertThat(em.createQuery("select count(e) from ReproductionEvent e where e.cattle.farm=:farm", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(27L);
        // PostgreSQL ck_entry_purchase_seller (not run on H2): a posted PURCHASE voucher has a seller.
        assertThat(em.createQuery("select count(v) from HerdEntryVoucher v where v.farm=:farm and v.entryType=vn.edu.fpt.beefcare.domain.enumeration.EntryType.PURCHASE and v.status<>vn.edu.fpt.beefcare.domain.enumeration.EntryVoucherStatus.DRAFT and v.seller is null", Long.class)
            .setParameter("farm", farm).getSingleResult()).isZero();
        // RPT-07 reads an end weight within 7 days of the period end, so every fattening animal is weighed shortly before as-of.
        assertThat(em.createQuery("select count(c) from Cattle c where c.farm=:farm and c.herdStatus=vn.edu.fpt.beefcare.domain.enumeration.HerdStatus.ACTIVE and c.purpose.purposeType=vn.edu.fpt.beefcare.domain.enumeration.PurposeType.FATTENING and not exists (select g from Growth g where g.cattle=c and g.status='VALID' and g.weightKg is not null and g.checkDate>=:recent)", Long.class)
            .setParameter("farm", farm).setParameter("recent", clock.toFarmDate(result.asOf()).minusDays(7)).getSingleResult()).isZero();
        // The 30-day dashboard gain needs two weights in the period at least 14 days apart.
        assertThat(em.createQuery("select count(c) from Cattle c where c.farm=:farm and c.herdStatus=vn.edu.fpt.beefcare.domain.enumeration.HerdStatus.ACTIVE and c.purpose.purposeType=vn.edu.fpt.beefcare.domain.enumeration.PurposeType.FATTENING and (select count(g) from Growth g where g.cattle=c and g.status='VALID' and g.weightKg is not null and g.checkDate between :from and :recent) = 0", Long.class)
            .setParameter("farm", farm).setParameter("from", clock.toFarmDate(result.asOf()).minusDays(29)).setParameter("recent", clock.toFarmDate(result.asOf()).minusDays(14)).getSingleResult()).isZero();
        // Dense 75-day daily feeding log plus monthly historical sessions across the past 12 months.
        assertThat(em.createQuery("select count(r) from FeedingRecord r where r.farm=:farm and r.status='VALID'", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThan(400L);
        assertThat(em.createQuery("select count(r) from FeedingRecord r where r.farm=:farm and r.status='VOIDED'", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(1L);
        // Payments: the cash flow has sources, cached paid / collected amounts match the RECORDED rows, some debts stay open.
        java.time.LocalDate asOfDate = clock.toFarmDate(result.asOf());
        assertThat(em.createQuery("select count(p) from VoucherPayment p where p.farm=:farm", Long.class).setParameter("farm", farm).getSingleResult()).isGreaterThanOrEqualTo(40L);
        assertThat(em.createQuery("select count(p) from VoucherPayment p where p.farm=:farm and p.paymentDate between :from and :to", Long.class)
            .setParameter("farm", farm).setParameter("from", asOfDate.minusDays(29)).setParameter("to", asOfDate).getSingleResult()).isGreaterThan(0L);
        var latestPurchase = em.createQuery("select v from HerdEntryVoucher v where v.farm=:farm and v.entryType=vn.edu.fpt.beefcare.domain.enumeration.EntryType.PURCHASE order by v.entryDate desc", vn.edu.fpt.beefcare.domain.HerdEntryVoucher.class).setParameter("farm", farm).setMaxResults(1).getSingleResult();
        assertThat(latestPurchase.getOutstandingAmount()).isEqualTo(latestPurchase.getTotalPayable() - latestPurchase.getTotalPayable() / 2 - latestPurchase.getTotalPayable() / 4);
        var lastSale = em.createQuery("select v from HerdExitVoucher v where v.farm=:farm and v.exitType=vn.edu.fpt.beefcare.domain.enumeration.ExitType.SALE order by v.exitDate desc", HerdExitVoucher.class).setParameter("farm", farm).setMaxResults(1).getSingleResult();
        assertThat(lastSale.getOutstandingAmount()).isPositive();
        assertThat(em.createQuery("select count(r) from FeedReceipt r where r.farm=:farm and r.status='POSTED' and not exists (select p from VoucherPayment p where p.feedReceipt=r)", Long.class).setParameter("farm", farm).getSingleResult()).isEqualTo(1L);
        // A handful of overdue doses, not a third of the herd.
        assertThat(em.createQuery("select count(d) from ScheduledDose d where d.cattle.farm=:farm and d.status='PLANNED' and d.dueDate < :today", Long.class)
            .setParameter("farm", farm).setParameter("today", asOfDate).getSingleResult()).isBetween(5L, 12L);
        // Codes in the formats the application issues, and sequences that continue after them.
        assertThat(em.createQuery("select v.code from HerdEntryVoucher v where v.farm=:farm", String.class).setParameter("farm", farm).getResultList()).isNotEmpty().allMatch(c -> c.matches("PN-\\d{4}-\\d{4}"));
        assertThat(em.createQuery("select v.code from HerdExitVoucher v where v.farm=:farm", String.class).setParameter("farm", farm).getResultList()).hasSize(12).allMatch(c -> c.matches("PX-\\d{4}-\\d{4}"));
        assertThat(em.createQuery("select r.code from FeedReceipt r where r.farm=:farm", String.class).setParameter("farm", farm).getResultList()).hasSize(36).allMatch(c -> c.matches("PNK-\\d{4}-\\d{4}"));
        assertThat(em.createQuery("select a.code from FeedStockAdjustment a where a.farm=:farm", String.class).setParameter("farm", farm).getResultList()).allMatch(c -> c.matches("ĐCK-\\d{4}-\\d{4}"));
        assertThat(em.createQuery("select h.caseCode from HealthCase h where h.cattle.farm=:farm", String.class).setParameter("farm", farm).getResultList()).hasSize(22).allMatch(c -> c.matches("HC-\\d{4}"));
        assertThat(em.createQuery("select t.tagCode from CattleQrTag t where t.farm=:farm", String.class).setParameter("farm", farm).getResultList()).allMatch(c -> c.startsWith("QR-" + farm.getId() + "-"));
        assertThat(em.createQuery("select s.lastValue from CodeSequence s where s.farmId=:farm and s.codeType=vn.edu.fpt.beefcare.domain.enumeration.CodeType.CATTLE", Long.class).setParameter("farm", farm.getId()).getSingleResult()).isEqualTo(162L);
        assertThat(codes.nextCattleCode(farm.getId())).isEqualTo("BC-000163");
        assertThat(em.createQuery("select count(p) from Pen p where p.farm=:farm and (p.code like '%DEMO%' or p.name like '%Demo%')", Long.class).setParameter("farm", farm).getSingleResult()).isZero();
        // A FEED_HISTORY ledger seeded before payments existed gets them once.
        em.createQuery("delete from VoucherPayment p where p.farm=:farm").setParameter("farm", farm).executeUpdate(); em.clear();
        assertThat(seed.run("APPLY", false, true).status()).isEqualTo("APPLIED");
        assertThat(seed.run("APPLY", false, true).status()).isEqualTo("NOOP");
        em.clear();
        Cattle recovered = animal("BC-000001"), chronic = animal("BC-000005"), treated = animal("BC-000009");
        assertThat(cattleState.state(recovered).get("healthState")).isEqualTo("HEALTHY");
        assertThat(cattleState.state(chronic).get("healthState")).isEqualTo("MONITORING");
        assertThat(cattleState.state(treated).get("healthState")).isEqualTo("UNDER_TREATMENT");
        assertThat(cattleState.state(treated).get("withdrawalEndDate")).isNotNull();
        // Full 12-month interconnected history across Ba Vì, extra farms, and platform support/announcements.
        var entryMonths = em.createQuery("select v.entryDate from HerdEntryVoucher v where v.farm=:farm", java.time.LocalDate.class)
            .setParameter("farm", farm).getResultList().stream().map(java.time.YearMonth::from).distinct().count();
        assertThat(entryMonths).isGreaterThanOrEqualTo(12L);
        var growthMonths = em.createQuery("select g.checkDate from Growth g where g.cattle=:c and g.status='VALID'", java.time.LocalDate.class)
            .setParameter("c", animal("BC-000061")).getResultList().stream().map(java.time.YearMonth::from).distinct().count();
        assertThat(growthMonths).isGreaterThanOrEqualTo(12L);
        var fatteningGrowthMonths = em.createQuery("select g.checkDate from Growth g where g.cattle=:c and g.status='VALID'", java.time.LocalDate.class)
            .setParameter("c", animal("BC-000001")).getResultList().stream().map(java.time.YearMonth::from).distinct().count();
        assertThat(fatteningGrowthMonths).isGreaterThanOrEqualTo(11L);
        var exitMonths = em.createQuery("select v.exitDate from HerdExitVoucher v where v.farm=:farm", java.time.LocalDate.class)
            .setParameter("farm", farm).getResultList().stream().map(java.time.YearMonth::from).distinct().count();
        assertThat(exitMonths).isEqualTo(12L);
        var receiptMonths = em.createQuery("select r.receiptDate from FeedReceipt r where r.farm=:farm", java.time.LocalDate.class)
            .setParameter("farm", farm).getResultList().stream().map(java.time.YearMonth::from).distinct().count();
        assertThat(receiptMonths).isEqualTo(12L);
        var feedingMonths = em.createQuery("select r.feedingDate from FeedingRecord r where r.farm=:farm", java.time.LocalDate.class)
            .setParameter("farm", farm).getResultList().stream().map(java.time.YearMonth::from).distinct().count();
        assertThat(feedingMonths).isGreaterThanOrEqualTo(12L);
        assertThat(em.createQuery("select count(s) from VaccinationSchedule s where s.farm=:farm", Long.class)
            .setParameter("farm", farm).getSingleResult()).isEqualTo(14L);
        var vaccinationMonths = em.createQuery("select v.vaccinationDate from Vaccination v where v.cattle.farm=:farm and v.status='VALID'", java.time.LocalDate.class)
            .setParameter("farm", farm).getResultList().stream().map(java.time.YearMonth::from).distinct().count();
        assertThat(vaccinationMonths).isGreaterThanOrEqualTo(12L);
        var healthMonths = em.createQuery("select h.openedDate from HealthCase h where h.cattle.farm=:farm", java.time.LocalDate.class)
            .setParameter("farm", farm).getResultList().stream().map(java.time.YearMonth::from).distinct().count();
        assertThat(healthMonths).isGreaterThanOrEqualTo(12L);
        var reproMonths = em.createQuery("select e.eventTime from ReproductionEvent e where e.cattle.farm=:farm", java.time.Instant.class)
            .setParameter("farm", farm).getResultList().stream().map(t -> java.time.YearMonth.from(clock.toFarmDate(t))).distinct().count();
        assertThat(reproMonths).isGreaterThanOrEqualTo(12L);
        assertThat(em.createQuery("select count(v) from AnnouncementVersion v where v.announcement.farm=:farm", Long.class)
            .setParameter("farm", farm).getSingleResult()).isEqualTo(11L);
        assertThat(em.createQuery("select count(t) from SupportTicket t where t.status='CLOSED'", Long.class)
            .getSingleResult()).isEqualTo(11L);
        assertThat(em.createQuery("select count(ir) from InternalRequest ir where ir.state='DONE'", Long.class)
            .getSingleResult()).isEqualTo(5L);
        // Active extra farms (Lương Sơn & Trảng Bom) also have 12-month growth, feed, payment, vaccination & health history.
        for (String extraName : java.util.List.of(ScenarioExtraFarmsSeed.LUONG_SON, ScenarioExtraFarmsSeed.TRANG_BOM)) {
            Farm extraFarm = em.createQuery("select f from Farm f where f.name=:name", Farm.class).setParameter("name", extraName).getSingleResult();
            assertThat(em.createQuery("select r.receiptDate from FeedReceipt r where r.farm=:farm", java.time.LocalDate.class)
                .setParameter("farm", extraFarm).getResultList().stream().map(java.time.YearMonth::from).distinct().count()).isEqualTo(12L);
            assertThat(em.createQuery("select r.feedingDate from FeedingRecord r where r.farm=:farm", java.time.LocalDate.class)
                .setParameter("farm", extraFarm).getResultList().stream().map(java.time.YearMonth::from).distinct().count()).isEqualTo(12L);
            assertThat(em.createQuery("select count(p) from VoucherPayment p where p.farm=:farm", Long.class)
                .setParameter("farm", extraFarm).getSingleResult()).isGreaterThanOrEqualTo(20L);
            assertThat(em.createQuery("select count(s) from VaccinationSchedule s where s.farm=:farm", Long.class)
                .setParameter("farm", extraFarm).getSingleResult()).isEqualTo(4L);
            assertThat(em.createQuery("select count(h) from HealthCase h where h.cattle.farm=:farm", Long.class)
                .setParameter("farm", extraFarm).getSingleResult()).isEqualTo(4L);
        }
        // Edge-case fixtures seeded directly in code: pen criteria, cattle profile change, PENDING/EXPIRED invitations, SUSPENDED account.
        assertThat(em.createQuery("select count(v) from PenCriteriaVersion v where v.farm=:farm", Long.class)
            .setParameter("farm", farm).getSingleResult()).isEqualTo(2L);
        assertThat(animal("BC-000001").getEarTagNumber()).isEqualTo("BV-TAI-001");
        assertThat(em.createQuery("select count(h) from CattleProfileChange h where h.cattle=:c", Long.class)
            .setParameter("c", animal("BC-000001")).getSingleResult()).isEqualTo(1L);
        assertThat(em.createQuery("select i.status from FarmInvitation i where i.farm=:farm order by i.status", String.class)
            .setParameter("farm", farm).getResultList()).containsExactly("EXPIRED", "PENDING");
        var suspended = em.createQuery("select a from AppUser a where a.email=:email", AppUser.class)
            .setParameter("email", ScenarioAccountSeed.SUSPENDED_EMAIL).getSingleResult();
        assertThat(suspended.getAccountStatus()).isEqualTo("SUSPENDED");
        assertThat(em.createQuery("select count(c) from AppUserStatusChange c where c.account=:acc and c.action='SUSPEND'", Long.class)
            .setParameter("acc", suspended).getSingleResult()).isEqualTo(1L);
        var ledger = em.find(vn.edu.fpt.beefcare.domain.ScenarioSeedRun.class, result.runId());
        ledger.setStatus("FOUNDATION"); em.flush();
        assertThatThrownBy(() -> seed.run("APPLY", false, true)).isInstanceOf(IllegalStateException.class).hasMessageContaining("Legacy FOUNDATION");
        assertThat(ledger.getStatus()).isEqualTo("FOUNDATION");
    }
    @Test void fixedAsOfIsRetainedAndRealClockStillAdvances() {
        AppUser owner = new AppUser(); owner.setEmail("owner@beefcare.test"); owner.setFullName("Demo Owner"); owner.setAccountStatus("ACTIVE"); em.persist(owner); em.flush();
        var asOf = clock.now().minus(java.time.Duration.ofDays(120)).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var datedSeed = new ScenarioSeedService(em, clock, starters, reproduction, exitHistory, encoder, codes, subscriptions, audit, asOf.toString(), "owner@beefcare.test", "");
        var applied = datedSeed.run("APPLY", false, true); em.flush(); em.clear();
        assertThat(applied.asOf()).isEqualTo(asOf);
        assertThat(datedSeed.run("APPLY", false, true).asOf()).isEqualTo(asOf);
        assertThat(animal("BC-000148").getBirthDate()).isEqualTo(clock.toFarmDate(asOf.minus(java.time.Duration.ofDays(10))));
        assertThat(cattleState.state(animal("BC-000061")).get("reproductiveStatus")).isEqualTo("AWAITING_BREEDING");
        assertThat(cattleState.state(animal("BC-000064")).get("reproductiveStatus")).isEqualTo("AWAITING_BREEDING");
    }
    private Cattle animal(String code) { return em.createQuery("select c from Cattle c where c.farm.name='Trang trại bò Ba Vì' and c.displayCode=:code", Cattle.class).setParameter("code", code).getSingleResult(); }
}
