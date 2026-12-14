package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.Growth;
import vn.edu.fpt.beefcare.domain.HerdEntry;
import vn.edu.fpt.beefcare.domain.HerdEntryVoucher;
import vn.edu.fpt.beefcare.domain.HerdExit;
import vn.edu.fpt.beefcare.domain.HerdExitVoucher;
import vn.edu.fpt.beefcare.domain.Pen;
import vn.edu.fpt.beefcare.domain.PenAssignment;
import vn.edu.fpt.beefcare.domain.Reminder;
import vn.edu.fpt.beefcare.domain.TradingPartner;
import vn.edu.fpt.beefcare.domain.HealthCase;
import vn.edu.fpt.beefcare.domain.PregnancyEpisode;
import vn.edu.fpt.beefcare.domain.ScheduledDose;
import vn.edu.fpt.beefcare.domain.enumeration.ActiveStatus;
import vn.edu.fpt.beefcare.domain.enumeration.AssignmentSource;
import vn.edu.fpt.beefcare.domain.enumeration.BirthDateAccuracy;
import vn.edu.fpt.beefcare.domain.enumeration.EntryLineStatus;
import vn.edu.fpt.beefcare.domain.enumeration.EntrySource;
import vn.edu.fpt.beefcare.domain.enumeration.EntryType;
import vn.edu.fpt.beefcare.domain.enumeration.ExitLineStatus;
import vn.edu.fpt.beefcare.domain.enumeration.ExitType;
import vn.edu.fpt.beefcare.domain.enumeration.ExitVoucherStatus;
import vn.edu.fpt.beefcare.domain.enumeration.HerdStatus;
import vn.edu.fpt.beefcare.domain.enumeration.LifeStage;
import vn.edu.fpt.beefcare.domain.enumeration.LossKind;
import vn.edu.fpt.beefcare.domain.enumeration.PaymentMethod;
import vn.edu.fpt.beefcare.domain.enumeration.PricingBasis;
import vn.edu.fpt.beefcare.domain.enumeration.PurposeType;
import vn.edu.fpt.beefcare.domain.enumeration.Sex;
import vn.edu.fpt.beefcare.domain.enumeration.WeightBasis;

/** Adds a small, fully confirmed exit ledger without reducing the active review herd. */
@Service
class ScenarioExitHistorySeed {
    private static final int EXIT_COUNT = 12;
    /** A voucher of the exit history: one of its lines is one of the 12 historical cattle. */
    private static final String SEEDED = "exists (select sl from HerdExit sl where sl.voucher=v and " + ScenarioNames.exitHistory("sl.cattle") + ")";
    private final EntityManager em;
    private final FarmClock clock;
    private final PenAssignmentService penAssignments;
    private final AuditService audit;
    private final CodeSequenceService codes;

    ScenarioExitHistorySeed(EntityManager em, FarmClock clock, PenAssignmentService penAssignments, AuditService audit, CodeSequenceService codes) {
        this.codes = codes;
        this.em = em;
        this.clock = clock;
        this.penAssignments = penAssignments;
        this.audit = audit;
    }

    void create(Farm farm, AppUser owner, Instant asOf) {
        long vouchers = em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and " + SEEDED, Long.class)
            .setParameter("farm", farm).getSingleResult();
        if (vouchers == EXIT_COUNT) {
            validate(farm);
            return;
        }
        if (vouchers != 0) throw new IllegalStateException("Partial exit-history stage exists; refusing to guess or duplicate it");

        LocalDate today = clock.toFarmDate(asOf);
        LocalDate entryDate = today.minusDays(400);
        Pen penA = pen(farm, ScenarioNames.PEN_FATTENING_A);
        Pen penB = pen(farm, ScenarioNames.PEN_FATTENING_B);
        TradingPartner buyer = buyer(farm, owner, asOf);
        TradingPartner seller = seller(farm, owner, asOf);
        var breed = em.createQuery("select b from Breed b where b.farm=:farm and b.available=true order by b.id", vn.edu.fpt.beefcare.domain.Breed.class)
            .setParameter("farm", farm).setMaxResults(1).getSingleResult();
        var purpose = em.createQuery("select p from ProductionPurpose p where p.farm=:farm and p.purposeType=:type", vn.edu.fpt.beefcare.domain.ProductionPurpose.class)
            .setParameter("farm", farm).setParameter("type", PurposeType.FATTENING).setMaxResults(1).getSingleResult();

        HerdEntryVoucher entryVoucher = new HerdEntryVoucher();
        entryVoucher.setFarm(farm); entryVoucher.setEntryType(EntryType.PURCHASE);
        entryVoucher.setEntryDate(entryDate); entryVoucher.setCode(ScenarioNames.entryCode(codes, farm, entryDate)); entryVoucher.setSeller(seller); entryVoucher.setPricingBasis(PricingBasis.PER_HEAD);
        entryVoucher.setCattleAmount(240_000_000L); entryVoucher.setTransportFee(0L); entryVoucher.setAmountPaid(240_000_000L);
        entryVoucher.setPaymentMethod(PaymentMethod.BANK_TRANSFER); entryVoucher.setStatus(vn.edu.fpt.beefcare.domain.enumeration.EntryVoucherStatus.POSTED);
        entryVoucher.setCreatedBy(owner); entryVoucher.setPostedBy(owner); entryVoucher.setCreatedAt(asOf); entryVoucher.setUpdatedAt(asOf); entryVoucher.setPostedAt(asOf);
        entryVoucher.setNote("Lô bò vỗ béo đã xuất bán năm nay"); entryVoucher.setQuarantineCertNo("KD-HN-" + entryDate.getYear() + "-0398"); entryVoucher.setVehiclePlate("29C-402.77");
        em.persist(entryVoucher); em.flush();

        for (int i = 1; i <= EXIT_COUNT; i++) {
            Cattle cattle = new Cattle();
            cattle.setFarm(farm); cattle.setCreatedBy(owner); cattle.setDisplayCode(ScenarioNames.exitedCattle(i));
            cattle.setEarTagNumber(ScenarioNames.earTag(ScenarioNames.ACTIVE_HERD + i)); cattle.setSex(i % 3 == 0 ? Sex.FEMALE : Sex.MALE);
            cattle.setBirthDate(today.minusMonths(24L + i)); cattle.setBirthDateAccuracy(BirthDateAccuracy.ESTIMATED);
            cattle.setLifeStage(LifeStage.ADULT); cattle.setHerdStatus(HerdStatus.ACTIVE); cattle.setBreed(breed); cattle.setPurpose(purpose);
            cattle.setDeclaredParity(i % 3 == 0 ? 2 : 0); cattle.setCreatedAt(asOf); cattle.setUpdatedAt(asOf); em.persist(cattle); em.flush();

            Pen pen = i % 2 == 0 ? penB : penA;
            BigDecimal weight = BigDecimal.valueOf(360 + i * 4L);
            HerdEntry entry = new HerdEntry(); entry.setFarm(farm); entry.setVoucher(entryVoucher); entry.setLineNo(i); entry.setCattle(cattle);
            entry.setSource(EntrySource.EXTERNAL); entry.setEntryDate(entryDate); entry.setEntryWeightKg(weight); entry.setWeightBasis(WeightBasis.MEASURED);
            entry.setUnitPrice(20_000_000L); entry.setLineAmount(20_000_000L); entry.setInitialPen(pen); entry.setStatus(EntryLineStatus.VALID);
            entry.setCreatedAt(asOf); entry.setUpdatedAt(asOf); em.persist(entry); em.flush();

            Growth growth = new Growth(); growth.setCattle(cattle); growth.setCheckDate(entryDate); growth.setEntryTime(entryDate.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
            growth.setObservedAt(growth.getEntryTime()); growth.setMeasuredBy(owner); growth.setMethod("SCALE"); growth.setWeightType("MEASURED");
            growth.setWeightKg(weight); growth.setStatus("VALID"); growth.setSource(Growth.SOURCE_HERD_ENTRY); growth.setHerdEntry(entry); em.persist(growth);

            PenAssignment assignment = new PenAssignment(); assignment.setFarm(farm); assignment.setCattle(cattle); assignment.setPen(pen); assignment.setFromDate(entryDate);
            assignment.setSource(AssignmentSource.HERD_ENTRY); assignment.setMovedBy(owner); assignment.setRecordedAt(asOf); assignment.setReason("Xếp chuồng khi nhập trại"); em.persist(assignment);
            em.flush();

            ExitSpec spec = spec(i, today);
            // Add monthly intermediate weighings between entry and exit so exited cattle also show smooth growth history.
            for (LocalDate mDate = entryDate.plusMonths(1); mDate.isBefore(spec.date); mDate = mDate.plusMonths(1)) {
                long elapsed = ChronoUnit.DAYS.between(entryDate, mDate);
                long span = Math.max(1L, ChronoUnit.DAYS.between(entryDate, spec.date));
                BigDecimal prog = BigDecimal.valueOf(35L * elapsed / span);
                Growth mg = new Growth(); mg.setCattle(cattle); mg.setCheckDate(mDate); mg.setEntryTime(mDate.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
                mg.setObservedAt(mg.getEntryTime()); mg.setMeasuredBy(owner); mg.setMethod("SCALE"); mg.setWeightType("MEASURED");
                mg.setWeightKg(weight.add(prog)); mg.setBcsScore(new BigDecimal("3.0")); mg.setStatus("VALID"); mg.setNote("Cân định kỳ theo tháng"); em.persist(mg);
            }
            HerdExitVoucher voucher = voucher(farm, owner, buyer, asOf, spec);
            HerdExit line = new HerdExit(); line.setFarm(farm); line.setVoucher(voucher); line.setLineNo(1); line.setCattle(cattle);
            line.setExitWeightKg(spec.loss ? null : weight.add(BigDecimal.valueOf(35))); line.setWeightBasis(spec.loss ? null : WeightBasis.MEASURED);
            line.setUnitPrice(spec.loss ? null : spec.amount); line.setLineAmount(spec.loss ? 0L : spec.amount); line.setLastPen(pen);
            line.setStatus(ExitLineStatus.CONFIRMED); line.setCheckResults(JsonSupport.toJson(Map.of("exitDate", spec.date.toString())));
            line.setCreatedAt(asOf); line.setUpdatedAt(asOf); em.persist(line); em.flush();

            penAssignments.closeAssignment(cattle, spec.date);
            cattle.setHerdStatus(HerdStatus.EXITED); cattle.setExitType(spec.type); cattle.setExitDate(spec.date); em.persist(cattle);
            if (i == 1) addFutureCancellationFixtures(farm, cattle, spec.date);
            cancelFuture(cattle, spec.date);
            closeCare(cattle, owner, spec.date, asOf);
            voucher.setStatus(ExitVoucherStatus.CONFIRMED); voucher.setConfirmedBy(owner); voucher.setConfirmedAt(asOf); voucher.setUpdatedAt(asOf);
            em.flush();
            Instant exitInstant = spec.date.atTime(10, 0).atZone(FarmTimeZones.OFFSET).toInstant();
            audit.logAt(farm, owner, "EXIT_CONFIRM", "HerdExitVoucher", voucher.getId(),
                Map.of("code", voucher.getCode(), "cattle", cattle.getDisplayCode(), "exitDate", spec.date), exitInstant);
        }
        em.flush();
        validate(farm);
    }

    void validate(Farm farm) {
        long exited = em.createQuery("select count(c) from Cattle c where c.farm=:farm and " + ScenarioNames.exitHistory("c") + " and c.herdStatus=:status", Long.class)
            .setParameter("farm", farm).setParameter("status", HerdStatus.EXITED).getSingleResult();
        if (exited != EXIT_COUNT) throw new IllegalStateException("Expected 12 EXITED history cattle, got " + exited);
        long confirmed = em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and " + SEEDED + " and v.status=:status", Long.class)
            .setParameter("farm", farm).setParameter("status", ExitVoucherStatus.CONFIRMED).getSingleResult();
        if (confirmed != EXIT_COUNT) throw new IllegalStateException("Expected 12 confirmed exit vouchers, got " + confirmed);
        for (ExitType type : List.of(ExitType.SALE, ExitType.CULL, ExitType.DEATH, ExitType.OTHER)) {
            long count = em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and " + SEEDED + " and v.exitType=:type", Long.class)
                .setParameter("farm", farm).setParameter("type", type).getSingleResult();
            long expected = type == ExitType.SALE ? 6 : type == ExitType.CULL ? 3 : type == ExitType.DEATH ? 2 : 1;
            if (count != expected) throw new IllegalStateException("Exit type " + type + " expected " + expected + ", got " + count);
        }
        long openPens = em.createQuery("select count(a) from PenAssignment a where a.cattle.farm=:farm and " + ScenarioNames.exitHistory("a.cattle") + " and a.toDate is null", Long.class)
            .setParameter("farm", farm).getSingleResult();
        if (openPens != 0) throw new IllegalStateException("Exited cattle still have open pen assignments");
        long badDates = em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and " + SEEDED + " and v.exitDate > :today", Long.class)
            .setParameter("farm", farm).setParameter("today", clock.today()).getSingleResult();
        if (badDates != 0) throw new IllegalStateException("Exit date is in the future");
        long badLines = em.createQuery("select count(l) from HerdExit l where l.voucher.farm=:farm and " + ScenarioNames.exitHistory("l.cattle") + " and l.status<>:status", Long.class)
            .setParameter("farm", farm).setParameter("status", ExitLineStatus.CONFIRMED).getSingleResult();
        if (badLines != 0) throw new IllegalStateException("Exit history contains non-confirmed lines");
        long badAmounts = em.createQuery("select count(v) from HerdExitVoucher v where v.farm=:farm and " + SEEDED + " and ((v.exitType in ('SALE','CULL') and v.cattleAmount<=0) or (v.exitType='DEATH' and v.cattleAmount<>0))", Long.class)
            .setParameter("farm", farm).getSingleResult();
        if (badAmounts != 0) throw new IllegalStateException("Exit history voucher amounts are inconsistent with type");
        long badOrder = em.createQuery("select count(l) from HerdExit l join HerdEntry e on e.cattle=l.cattle where l.voucher.farm=:farm and " + ScenarioNames.exitHistory("l.cattle") + " and l.voucher.exitDate<e.entryDate", Long.class)
            .setParameter("farm", farm).getSingleResult();
        if (badOrder != 0) throw new IllegalStateException("Exit date precedes source entry date");
        long cancelledDose = em.createQuery("select count(d) from ScheduledDose d where d.cattle.farm=:farm and d.cattle.displayCode='" + ScenarioNames.exitedCattle(1) + "' and d.status='CANCELLED'", Long.class)
            .setParameter("farm", farm).getSingleResult();
        long cancelledReminder = em.createQuery("select count(r) from Reminder r where r.farm=:farm and r.cattle.displayCode='" + ScenarioNames.exitedCattle(1) + "' and r.status='CANCELLED'", Long.class)
            .setParameter("farm", farm).getSingleResult();
        if (cancelledDose == 0 || cancelledReminder == 0) throw new IllegalStateException("Exit history did not cancel its future dose and reminder");
    }

    private HerdExitVoucher voucher(Farm farm, AppUser owner, TradingPartner buyer, Instant asOf, ExitSpec spec) {
        HerdExitVoucher v = new HerdExitVoucher(); v.setFarm(farm); v.setCode(ScenarioNames.exitCode(codes, farm, spec.date)); v.setExitType(spec.type); v.setExitDate(spec.date);
        v.setReportedBy(owner); v.setCreatedAt(asOf); v.setUpdatedAt(asOf); v.setStatus(ExitVoucherStatus.DRAFT);
        v.setPricingBasis(spec.loss ? null : PricingBasis.PER_HEAD); v.setBuyer(spec.loss || spec.type == ExitType.OTHER ? null : buyer);
        v.setDestination(spec.type == ExitType.OTHER ? ScenarioNames.PROCESSING_PARTNER : null);
        v.setTransportCertNo(spec.loss ? null : String.format("VC-%d-%03d", spec.date.getYear(), 140 + spec.index));
        v.setVehiclePlate(spec.loss ? null : String.format("29C-%03d.%02d", 300 + spec.index * 7, 10 + spec.index * 3));
        v.setNotes(switch (spec.type) {
            case SALE -> "Bán bò vỗ béo đạt trọng lượng xuất chuồng";
            case CULL -> "Loại thải bò kém tăng trọng";
            case DEATH -> "Bò chết, đã báo thú y xã";
            default -> "Chuyển cơ sở chế biến theo hợp đồng";
        });
        v.setLossKind(spec.loss ? LossKind.DIED : null); v.setDeathCause(spec.loss ? (spec.index % 2 == 0 ? "Chướng hơi dạ cỏ cấp tính" : "Viêm phổi nặng không đáp ứng điều trị") : null);
        v.setCarcassDisposal(spec.loss ? "Tiêu hủy bằng chôn lấp có vôi bột theo hướng dẫn thú y xã" : null);
        v.setCattleAmount(spec.loss ? 0L : spec.amount); v.setDeductions(0L); v.setAmountCollected(0L); v.setPaymentMethod(spec.loss ? null : PaymentMethod.BANK_TRANSFER);
        v.setCollectionDueDate(spec.loss ? null : spec.date.plusDays(30)); em.persist(v); em.flush(); return v;
    }

    private void cancelFuture(Cattle cattle, LocalDate date) {
        em.createQuery("update ScheduledDose d set d.status='CANCELLED' where d.cattle=:c and d.status in ('PLANNED','DEFERRED') and d.dueDate>:date")
            .setParameter("c", cattle).setParameter("date", date).executeUpdate();
        Instant cutoff = date.plusDays(1).atStartOfDay(clock.zone()).toInstant();
        em.createQuery("update Reminder r set r.status='CANCELLED' where r.cattle=:c and r.status='ACTIVE' and r.dueTime>=:cutoff")
            .setParameter("c", cattle).setParameter("cutoff", cutoff).executeUpdate();
    }

    private void addFutureCancellationFixtures(Farm farm, Cattle cattle, LocalDate exitDate) {
        var schedule = em.createQuery("select s from VaccinationSchedule s where s.farm=:farm and s.id=(select min(x.id) from VaccinationSchedule x where x.farm=:farm)", vn.edu.fpt.beefcare.domain.VaccinationSchedule.class)
            .setParameter("farm", farm).setMaxResults(1).getResultStream().findFirst().orElse(null);
        if (schedule != null) {
            ScheduledDose dose = new ScheduledDose(); dose.setSchedule(schedule); dose.setCattle(cattle); dose.setDoseNo(1); dose.setDueDate(exitDate.plusDays(14)); dose.setStatus("PLANNED"); em.persist(dose);
        }
        Reminder reminder = new Reminder(); reminder.setFarm(farm); reminder.setCattle(cattle); reminder.setRuleType("REM-02");
        reminder.setSourceRecord("EXIT-SEED:" + cattle.getDisplayCode()); reminder.setSourceType("EXIT_SEED"); reminder.setSourceId(cattle.getDisplayCode());
        reminder.setRuleKey(farm.getId() + ":EXIT_SEED:" + cattle.getDisplayCode()); reminder.setDueTime(exitDate.plusDays(14).atStartOfDay(clock.zone()).toInstant()); reminder.setStatus("ACTIVE"); em.persist(reminder);
        em.flush();
    }

    private void closeCare(Cattle cattle, AppUser owner, LocalDate date, Instant asOf) {
        em.createQuery("select h from HealthCase h where h.cattle=:c and h.status in ('OPEN','CHRONIC')", HealthCase.class)
            .setParameter("c", cattle).getResultList().forEach(h -> { h.setStatus("CLOSED"); h.setOutcome("CLOSED_BY_EXIT"); h.setClosedDate(date); h.setClosedAt(asOf); h.setClosedBy(owner); });
        em.createQuery("select p from PregnancyEpisode p where p.cattle=:c and p.status='OPEN'", PregnancyEpisode.class)
            .setParameter("c", cattle).getResultList().forEach(p -> { p.setStatus("LOST"); p.setCloseReason("DAM_EXITED"); p.setClosedDate(date); });
    }

    private Pen pen(Farm farm, String code) { return em.createQuery("select p from Pen p where p.farm=:farm and p.code=:code", Pen.class).setParameter("farm", farm).setParameter("code", code).getSingleResult(); }

    private TradingPartner buyer(Farm farm, AppUser owner, Instant at) {
        return partner(farm, owner, at, ScenarioNames.BEEF_BUYER, false, true);
    }

    private TradingPartner seller(Farm farm, AppUser owner, Instant at) {
        return partner(farm, owner, at, ScenarioNames.HISTORICAL_SELLER, true, false);
    }

    private TradingPartner partner(Farm farm, AppUser owner, Instant at, String name, boolean seller, boolean buyer) {
        return em.createQuery("select p from TradingPartner p where p.farm=:farm and p.name=:name", TradingPartner.class).setParameter("farm", farm).setParameter("name", name)
            .getResultStream().findFirst().orElseGet(() -> { TradingPartner p = new TradingPartner(); p.setFarm(farm); p.setName(name); p.setSeller(seller); p.setBuyer(buyer); p.setStatus(ActiveStatus.ACTIVE); p.setCreatedBy(owner); p.setCreatedAt(at); p.setUpdatedAt(at); em.persist(p); em.flush(); return p; });
    }

    private static ExitSpec spec(int index, LocalDate today) {
        // Spread all 12 confirmed exits across 12 consecutive months (1 per month over the past year),
        // preserving exact type counts (6 SALE, 3 CULL, 2 DEATH, 1 OTHER) with the latest SALE in the current month.
        ExitType[] monthlyTypes = {
            ExitType.SALE, ExitType.CULL, ExitType.SALE, ExitType.DEATH,
            ExitType.SALE, ExitType.CULL, ExitType.SALE, ExitType.OTHER,
            ExitType.CULL, ExitType.DEATH, ExitType.SALE, ExitType.SALE,
        };
        ExitType type = monthlyTypes[index - 1];
        boolean loss = type == ExitType.DEATH;
        long amount = type == ExitType.SALE ? 23_000_000L + index * 150_000L : type == ExitType.CULL ? 15_000_000L + index * 100_000L : 0L;
        int monthsAgo = EXIT_COUNT - index;
        LocalDate date = monthsAgo == 0
            ? today.minusDays(5)
            : today.minusMonths(monthsAgo).withDayOfMonth(Math.min(18, today.minusMonths(monthsAgo).lengthOfMonth()));
        if (date.isAfter(today)) date = today.minusDays(2);
        return new ExitSpec(index, type, date, amount, loss);
    }

    private record ExitSpec(int index, ExitType type, LocalDate date, long amount, boolean loss) {}
}
