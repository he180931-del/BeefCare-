package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.ActiveStatus;
import vn.edu.fpt.beefcare.domain.enumeration.AssignmentSource;

/**
 * FE-23 data for the review scenario.  This deliberately uses the persistence
 * model in one transaction: every stock total is the result of a receipt,
 * feeding, adjustment, correction, or void movement.
 */
final class ScenarioFeedSeed {

    private final EntityManager em;
    private final CodeSequenceService codes;
    ScenarioFeedSeed(EntityManager em, CodeSequenceService codes) { this.em = em; this.codes = codes; }

    void create(Farm farm, AppUser owner, Instant asOf, FarmClock clock) {
        long existing = count("select count(f) from FeedItem f where f.farm=:farm and f.code in ('TA-10','TA-11','TA-12')", farm);
        if (existing != 0) { validate(farm, asOf, clock); return; }
        LocalDate today = clock.toFarmDate(asOf);
        TradingPartner supplier = supplier(farm, owner, asOf);
        FeedItem hay = item(farm, ScenarioNames.FEED_HAY, "Cỏ khô voi", "DRY_ROUGHAGE", new BigDecimal("9000"));
        FeedItem silage = item(farm, ScenarioNames.FEED_SILAGE, "Ủ chua ngô", "SILAGE", new BigDecimal("3000"));
        FeedItem concentrate = item(farm, ScenarioNames.FEED_CONCENTRATE, "Cám tinh hỗn hợp", "CONCENTRATE", new BigDecimal("20000"));
        em.flush();

        // Twelve months of receipts at changing prices covering every month over the past year (M-11 .. M-0).
        // One old receipt is voided with a compensating movement, preserving the source history.
        for (int month = 0; month < 12; month++) {
            int monthsAgo = 11 - month;
            LocalDate baseMonth = today.minusMonths(monthsAgo);
            LocalDate date = monthsAgo == 0
                ? today.minusDays(3)
                : baseMonth.withDayOfMonth(Math.min(8, baseMonth.lengthOfMonth()));
            if (date.isAfter(today)) date = today.minusDays(1);
            receipt(farm, owner, supplier, hay, date, 2800, 5200 + month * 80L, month == 1, asOf);
            receipt(farm, owner, supplier, silage, date, 1200, 3200 + month * 40L, false, asOf);
            receipt(farm, owner, supplier, concentrate, date, 1650, 11800 + month * 120L, false, asOf);
        }

        List<Pen> pens = em.createQuery("select p from Pen p where p.farm=:farm and p.code in :codes and p.status=:status order by p.code", Pen.class).setParameter("codes", ScenarioNames.PENS)
            .setParameter("farm", farm).setParameter("status", ActiveStatus.ACTIVE).getResultList();
        if (pens.isEmpty()) throw new IllegalStateException("Scenario feed stage requires the active scenario pens");
        FeedRationVersion old = ration(farm, owner, ScenarioNames.RATION, 1, "Khẩu phần nền", today.minusMonths(12), today.minusDays(61), asOf);
        FeedRationVersion current = ration(farm, owner, ScenarioNames.RATION, 2, "Khẩu phần tăng trưởng", today.minusDays(60), null, asOf);
        component(old, hay, new BigDecimal("0.900"), new BigDecimal("0"));
        component(old, concentrate, new BigDecimal("0.600"), new BigDecimal("0"));
        component(current, hay, new BigDecimal("0.850"), new BigDecimal("0"));
        component(current, concentrate, new BigDecimal("0.700"), new BigDecimal("0"));
        for (Pen pen : pens) { link(old, pen); link(current, pen); }
        em.flush();

        // Preload pen assignments once to avoid hundreds of Hibernate auto-flushes during the 12-month feeding loops.
        java.util.Map<Long, List<PenAssignment>> assignmentsByPen = new java.util.HashMap<>();
        em.createQuery("select a from PenAssignment a where a.farm=:farm", PenAssignment.class)
            .setParameter("farm", farm).getResultList()
            .forEach(a -> assignmentsByPen.computeIfAbsent(a.getPen().getId(), k -> new ArrayList<>()).add(a));

        // Monthly historical feeding sessions for the earlier 10 months (before the 75-day daily log),
        // so full-year 12-month feed consumption and cost reports have data in every month.
        LocalDate dailyStart = today.minusDays(74);
        for (int monthsAgo = 11; monthsAgo >= 2; monthsAgo--) {
            LocalDate baseMonth = today.minusMonths(monthsAgo);
            for (int dayOfMonth : new int[] {12, 24}) {
                LocalDate date = baseMonth.withDayOfMonth(Math.min(dayOfMonth, baseMonth.lengthOfMonth()));
                if (!date.isBefore(dailyStart)) continue;
                for (Pen pen : pens) {
                    int heads = headCountOn(assignmentsByPen, pen.getId(), date);
                    if (heads <= 0) continue;
                    FeedingRecord record = feeding(farm, owner, pen, old, date, heads, asOf);
                    line(record, hay, new BigDecimal("0.900"), heads, hay.getAvgUnitCost(), new BigDecimal("0.98"));
                    line(record, concentrate, new BigDecimal("0.600"), heads, concentrate.getAvgUnitCost(), new BigDecimal("0.98"));
                }
            }
        }

        // One session per pen/day for the most recent 75 days gives a dense daily log;
        // session two intentionally remains unrecorded for the reminder case.
        List<FeedingRecord> records = new ArrayList<>();
        for (int days = 74; days >= 0; days--) {
            LocalDate date = today.minusDays(days);
            for (Pen pen : pens) {
                int heads = headCountOn(assignmentsByPen, pen.getId(), date);
                if (heads <= 0) continue; // closed pens/exited cattle never contribute
                FeedRationVersion ration = date.isBefore(today.minusDays(60)) ? old : current;
                FeedingRecord record = feeding(farm, owner, pen, ration, date, heads, asOf);
                line(record, hay, ration == old ? new BigDecimal("0.900") : new BigDecimal("0.850"), heads, hay.getAvgUnitCost(), new BigDecimal("0.98"));
                line(record, concentrate, ration == old ? new BigDecimal("0.600") : new BigDecimal("0.700"), heads, concentrate.getAvgUnitCost(), new BigDecimal("0.98"));
                records.add(record);
            }
        }
        em.flush();

        // Keep one auditable correction and one void in the history.
        if (records.size() < 4) throw new IllegalStateException("Scenario feed stage produced too few feeding records");
        correct(records.get(records.size() / 3), hay, owner, asOf, new BigDecimal("2.000"));
        voidRecord(records.get(records.size() / 2), concentrate, owner, asOf);
        adjustment(farm, owner, concentrate, today.minusDays(2), asOf, new BigDecimal("-25.000"));
        missedReminder(farm, pens.get(0), current, today, clock);
        em.flush();
        validate(farm, asOf, clock);
    }

    void validate(Farm farm, Instant asOf, FarmClock clock) {
        LocalDate today = clock.toFarmDate(asOf);
        long items = count("select count(f) from FeedItem f where f.farm=:farm and f.code in ('TA-10','TA-11','TA-12')", farm);
        long posted = count("select count(r) from FeedReceipt r where r.farm=:farm and r.status='POSTED'", farm);
        long voided = count("select count(r) from FeedReceipt r where r.farm=:farm and r.status='VOIDED'", farm);
        long movements = count("select count(m) from FeedStockMovement m where m.farm=:farm and m.sourceType in ('FEED_RECEIPT','FEEDING_RECORD','STOCK_ADJUSTMENT')", farm);
        long records = count("select count(r) from FeedingRecord r where r.farm=:farm and r.feedingDate between :from and :to", farm, Map.of("from", today.minusDays(90), "to", today));
        long rations = count("select count(r) from FeedRationVersion r where r.farm=:farm and r.rationCode='KP-01'", farm);
        long low = count("select count(f) from FeedItem f where f.farm=:farm and f.code='TA-12' and f.onHandKg < f.minimumStockKg", farm);
        if (items != 3 || posted < 30 || voided < 1 || movements < 500 || records < 300 || rations < 2)
            throw new IllegalStateException("Feed scenario validation failed: items=" + items + ", posted=" + posted + ", voided=" + voided + ", movements=" + movements + ", records=" + records + ", rations=" + rations + ", low=" + low);
        long future = count("select count(r) from FeedReceipt r where r.farm=:farm and r.receiptDate>:today", farm, Map.of("today", today));
        if (future != 0) throw new IllegalStateException("Feed receipt is in the future");
        long negative = count("select count(f) from FeedItem f where f.farm=:farm and f.onHandKg<0", farm);
        if (negative != 0) throw new IllegalStateException("Feed stock went negative");
    }

    private FeedItem item(Farm farm, String code, String name, String group, BigDecimal minimum) {
        FeedItem f = new FeedItem(); f.setFarm(farm); f.setCode(code); f.setName(name); f.setFeedGroup(group); f.setStockUnit("kg"); f.setPurchaseUnit("kg"); f.setKgPerPurchaseUnit(BigDecimal.ONE); f.setMinimumStockKg(minimum); f.setAvailable(true); f.setOnHandKg(BigDecimal.ZERO.setScale(3)); f.setAvgUnitCost(BigDecimal.ZERO.setScale(2)); em.persist(f); return f;
    }
    private TradingPartner supplier(Farm farm, AppUser owner, Instant at) {
        return em.createQuery("select p from TradingPartner p where p.farm=:farm and p.name=:name", TradingPartner.class).setParameter("farm", farm).setParameter("name", ScenarioNames.FEED_SUPPLIER).getResultStream().findFirst().orElseGet(() -> {
            TradingPartner p = new TradingPartner(); p.setFarm(farm); p.setName(ScenarioNames.FEED_SUPPLIER); p.setSupplier(true); p.setContactPhone("0912 357 864"); p.setAddress("Sơn Tây, Hà Nội"); p.setStatus(ActiveStatus.ACTIVE); p.setCreatedBy(owner); p.setCreatedAt(at); p.setUpdatedAt(at); em.persist(p); return p;
        });
    }
    private void receipt(Farm farm, AppUser owner, TradingPartner supplier, FeedItem feed, LocalDate date, long kg, long price, boolean voided, Instant asOf) {
        FeedReceipt r = new FeedReceipt(); r.setFarm(farm); r.setSupplier(supplier); r.setCode(ScenarioNames.feedReceiptCode(codes, farm, date)); r.setReceiptDate(date); r.setStatus("POSTED"); r.setCreatedBy(owner); r.setPostedBy(owner); r.setCreatedAt(asOf); r.setPostedAt(asOf); r.setTransportFee(0L); r.setInitialPaymentAmount(0L); r.setTotalPayable(Math.multiplyExact(kg, price)); em.persist(r); em.flush();
        FeedReceiptLine l = new FeedReceiptLine(); l.setReceipt(r); l.setFeedItem(feed); l.setFeedCodeSnapshot(feed.getCode()); l.setFeedNameSnapshot(feed.getName()); l.setQuantityPurchase(BigDecimal.valueOf(kg)); l.setPurchaseUnit("kg"); l.setKgReceived(BigDecimal.valueOf(kg).setScale(3)); l.setUnitPrice(price); l.setLineAmount(Math.multiplyExact(kg, price)); l.setUnitCostKg(BigDecimal.valueOf(price).setScale(2)); em.persist(l); em.flush();
        BigDecimal before = feed.getOnHandKg(); BigDecimal after = before.add(l.getKgReceived()).setScale(3); feed.setOnHandKg(after); feed.setAvgUnitCost(before.signum()==0 ? l.getUnitCostKg() : before.multiply(feed.getAvgUnitCost()).add(BigDecimal.valueOf(l.getLineAmount())).divide(after,2,RoundingMode.HALF_UP)); em.persist(feed);
        movement(farm, owner, feed, "RECEIPT", l.getKgReceived(), l.getUnitCostKg(), r.getId(), after, date.atStartOfDay().toInstant(java.time.ZoneOffset.UTC));
        if (voided) { r.setStatus("VOIDED"); r.setVoidReason("Nhập trùng phiếu giao hàng, hủy để ghi lại"); r.setVoidedBy(owner); r.setVoidedAt(asOf); BigDecimal reversed = feed.getOnHandKg().subtract(l.getKgReceived()).setScale(3); feed.setOnHandKg(reversed); em.persist(feed); movement(farm, owner, feed, "RECEIPT_VOID", l.getKgReceived().negate(), l.getUnitCostKg(), r.getId(), reversed, date.plusDays(1).atStartOfDay().toInstant(java.time.ZoneOffset.UTC)); }
    }
    private FeedRationVersion ration(Farm farm, AppUser owner, String code, int version, String name, LocalDate from, LocalDate to, Instant at) { FeedRationVersion r = new FeedRationVersion(); r.setFarm(farm); r.setRationCode(code); r.setVersionNo(version); r.setName(name); r.setHerdGroup("FATTENING"); r.setBasis("Khẩu phần theo khuyến cáo của đại lý, điều chỉnh theo tăng trọng"); r.setEffectiveFrom(from); r.setEffectiveTo(to); r.setStatus("EFFECTIVE"); r.setSessionsPerDay(2); r.setSessionTimes("06:30,15:30"); r.setCreatedBy(owner); r.setCreatedAt(at); r.setEffectiveToManuallySet(false); em.persist(r); return r; }
    private void component(FeedRationVersion ration, FeedItem feed, BigDecimal first, BigDecimal second) { FeedRationComponent c = new FeedRationComponent(); c.setRationVersion(ration); c.setFeedItem(feed); c.setFeedCodeSnapshot(feed.getCode()); c.setFeedNameSnapshot(feed.getName()); c.setSession1(first); c.setSession2(second); c.setSession3(BigDecimal.ZERO); em.persist(c); }
    private void link(FeedRationVersion ration, Pen pen) { FeedRationPen p = new FeedRationPen(); p.setRationVersion(ration); p.setPen(pen); p.setPredecessorSnapshotCaptured(true); p.setPredecessorEffectiveToManuallySet(false); em.persist(p); }
    private static int headCountOn(java.util.Map<Long, List<PenAssignment>> byPen, Long penId, LocalDate day) {
        int count = 0;
        for (PenAssignment a : byPen.getOrDefault(penId, List.of())) {
            if (!a.getFromDate().isAfter(day) && (a.getToDate() == null || !a.getToDate().isBefore(day))) count++;
        }
        return count;
    }
    private FeedingRecord feeding(Farm farm, AppUser owner, Pen pen, FeedRationVersion ration, LocalDate date, int heads, Instant asOf) { FeedingRecord r = new FeedingRecord(); r.setFarm(farm); r.setPen(pen); r.setRationVersion(ration); r.setFeedingDate(date); r.setSessionNo(1); r.setHeadCount(heads); r.setFeedingTime(LocalTime.of(6,30)); r.setFedBy(owner.getFullName()); r.setStatus("VALID"); r.setRecordedBy(owner); r.setRecordedAt(asOf); em.persist(r); return r; }
    private void line(FeedingRecord record, FeedItem feed, BigDecimal perHead, int heads, BigDecimal cost, BigDecimal factor) { BigDecimal planned = perHead.multiply(BigDecimal.valueOf(heads)).setScale(3); BigDecimal actual = planned.multiply(factor).setScale(3,RoundingMode.HALF_UP); BigDecimal before=feed.getOnHandKg(); BigDecimal after=before.subtract(actual).setScale(3); if(after.signum()<0) throw new IllegalStateException("Feed stock exhausted"); feed.setOnHandKg(after); em.persist(feed); FeedingRecordLine l = new FeedingRecordLine(); l.setFeedingRecord(record); l.setFeedItem(feed); l.setFeedCodeSnapshot(feed.getCode()); l.setFeedNameSnapshot(feed.getName()); l.setPlannedKg(planned); l.setActualKg(actual); l.setCostPerKg(cost); l.setTotalCost(actual.multiply(cost).setScale(0,RoundingMode.HALF_UP).longValue()); em.persist(l); movement(record.getFarm(), record.getRecordedBy(), feed, "FEEDING", actual.negate(), cost, record.getId(), after, record.getFeedingDate().atTime(record.getFeedingTime()).toInstant(java.time.ZoneOffset.UTC)); }
    private void correct(FeedingRecord r, FeedItem feed, AppUser owner, Instant at, BigDecimal reduction) { FeedingRecordLine l = em.createQuery("select l from FeedingRecordLine l where l.feedingRecord=:r and l.feedItem=:f", FeedingRecordLine.class).setParameter("r",r).setParameter("f",feed).getSingleResult(); BigDecimal old=l.getActualKg(); BigDecimal now=old.subtract(reduction).max(BigDecimal.ZERO).setScale(3); feed.setOnHandKg(feed.getOnHandKg().add(reduction)); em.persist(feed); l.setActualKg(now); l.setTotalCost(now.multiply(l.getCostPerKg()).setScale(0,RoundingMode.HALF_UP).longValue()); em.persist(l); movement(r.getFarm(),owner,feed,"FEEDING_CORRECTION",reduction,l.getCostPerKg(),r.getId(),feed.getOnHandKg(),at); revision(r.getFarm(),owner,r.getId(),"CORRECT","Ghi nhầm lượng cỏ, sửa theo phiếu xuất kho",at); }
    private void voidRecord(FeedingRecord r, FeedItem feed, AppUser owner, Instant at) { List<FeedingRecordLine> ls=em.createQuery("select l from FeedingRecordLine l where l.feedingRecord=:r",FeedingRecordLine.class).setParameter("r",r).getResultList(); for(FeedingRecordLine l:ls){ FeedItem f=l.getFeedItem(); f.setOnHandKg(f.getOnHandKg().add(l.getActualKg())); em.persist(f); movement(r.getFarm(),owner,f,"FEEDING_VOID",l.getActualKg(),l.getCostPerKg(),r.getId(),f.getOnHandKg(),at); } r.setStatus("VOIDED");r.setVoidReason("Ghi trùng cữ sáng");r.setVoidedBy(owner);r.setVoidedAt(at);em.persist(r);revision(r.getFarm(),owner,r.getId(),"VOID","Ghi trùng cữ sáng",at); }
    private void adjustment(Farm farm, AppUser owner, FeedItem feed, LocalDate date, Instant at, BigDecimal diff) { FeedStockAdjustment a=new FeedStockAdjustment();a.setFarm(farm);a.setCode(ScenarioNames.adjustmentCode(codes, farm, date));a.setCountDate(date);a.setAdjustmentType("SPOILAGE");a.setCountedBy(owner.getFullName());a.setStatus("POSTED");a.setCreatedBy(owner);a.setCreatedAt(at);a.setPostedBy(owner);a.setPostedAt(at);em.persist(a);em.flush();FeedStockAdjustmentLine l=new FeedStockAdjustmentLine();l.setAdjustment(a);l.setFeedItem(feed);l.setFeedCodeSnapshot(feed.getCode());l.setFeedNameSnapshot(feed.getName());l.setSystemKg(feed.getOnHandKg());l.setCountedKg(feed.getOnHandKg().add(diff));l.setDifferenceKg(diff);l.setReason("Cám bị ẩm mốc ở bao dưới cùng");l.setUnitCost(feed.getAvgUnitCost());l.setDifferenceValue(diff.multiply(feed.getAvgUnitCost()).setScale(0,RoundingMode.HALF_UP).longValue());em.persist(l);feed.setOnHandKg(feed.getOnHandKg().add(diff));em.persist(feed);a.setTotalDifferenceKg(diff);a.setTotalValue(l.getDifferenceValue());movement(farm,owner,feed,"ADJUSTMENT",diff,feed.getAvgUnitCost(),a.getId(),feed.getOnHandKg(),at);}
    private void missedReminder(Farm farm, Pen pen, FeedRationVersion ration, LocalDate today, FarmClock clock) { Reminder r=new Reminder();r.setFarm(farm);r.setRuleType("REM-11");r.setSourceRecord("FEEDING_SESSION:"+pen.getCode()+":"+today.minusDays(1));r.setSourceType("FEEDING_SESSION");r.setSourceId(pen.getCode()+":"+today.minusDays(1)+":2");r.setRuleKey(farm.getId()+":FEEDING_SESSION:"+pen.getId()+":"+today.minusDays(1)+":2");r.setDueTime(today.minusDays(1).atTime(LocalTime.of(17,30)).atZone(clock.zone()).toInstant());r.setStatus("ACTIVE");em.persist(r);}
    private void revision(Farm farm, AppUser owner, Long id, String action, String reason, Instant at) { RecordRevision rev=new RecordRevision();rev.setFarm(farm);rev.setSourceType("FeedingRecord");rev.setSourceId(id);rev.setAction(action);rev.setReason(reason);rev.setBeforeSnapshot("{}");rev.setAfterSnapshot("{}");rev.setActor(owner);rev.setChangedAt(at);em.persist(rev); }
    private void movement(Farm farm, AppUser owner, FeedItem feed, String type, BigDecimal qty, BigDecimal cost, Long sourceId, BigDecimal balance, Instant at) { FeedStockMovement m=new FeedStockMovement();m.setFarm(farm);m.setFeedItem(feed);m.setMovementType(type);m.setQuantityKg(qty);m.setUnitCost(cost==null?BigDecimal.ZERO:cost);m.setBalanceAfterKg(balance);m.setSourceType(type.startsWith("RECEIPT")?"FEED_RECEIPT":type.equals("ADJUSTMENT")?"STOCK_ADJUSTMENT":"FEEDING_RECORD");m.setSourceId(sourceId);m.setOccurredAt(at);m.setRecordedBy(owner);em.persist(m); }
    private long count(String q, Farm farm) { return em.createQuery(q,Long.class).setParameter("farm",farm).getSingleResult(); }
    private long count(String q, Farm farm, Map<String,Object> params) { var query=em.createQuery(q,Long.class).setParameter("farm",farm); params.forEach(query::setParameter); return query.getSingleResult(); }
}
