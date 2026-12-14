package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.*;

/**
 * Smaller farms around the demo farm. The demo Owner is Manager of one and Technician of another, so one account shows a
 * different role in each farm (GBR-12, R03/R04: one membership per account and farm), and also owns a farm whose service
 * has expired. Each farm with a herd gets two pens and its cattle from a posted purchase voucher one year before as-of,
 * with QR tags, pen placement, 12 monthly weighings, and a purchase payment; active extra farms also get 12 months of
 * feed receipts, feeding logs, voucher payments, quarterly vaccinations, and quarterly health cases. A newly registered
 * farm has pens only. Service periods are set by {@link ScenarioSubscriptionSeed}. Requires the named accounts
 * ({@link ScenarioAccountSeed}); a farm that already exists is only validated.
 */
final class ScenarioExtraFarmsSeed {
    /** {@code memberRole} is the demo Owner's role in the farm, or null when the demo Owner is not a member. */
    record ExtraFarm(String name, String province, String commune, String ownerEmail, String memberRole, String prefix, String seller, int herdSize) {}

    static final String LUONG_SON = "Trang trại bò Lương Sơn";
    static final String TRANG_BOM = "Trang trại bò Trảng Bom";
    static final String DUC_TRONG = "Trang trại bò Đức Trọng";
    static final String MOC_CHAU = "Trang trại bò Mộc Châu";
    static final String CAM_LO = "Trang trại bò Cam Lộ";
    static final List<ExtraFarm> FARMS = List.of(
        new ExtraFarm(LUONG_SON, "Phú Thọ", "Lương Sơn", "phamthithu@gmail.com", "MANAGER", "LS", "HTX chăn nuôi Lương Sơn", 12),
        new ExtraFarm(TRANG_BOM, "Đồng Nai", "Trảng Bom", "trinhvanlong@gmail.com", "TECHNICIAN", "TB", "Trại giống Thống Nhất", 12),
        new ExtraFarm(DUC_TRONG, "Lâm Đồng", "Đức Trọng", ScenarioAccountSeed.OWNER_EMAIL, null, "DT", "Trại giống Lâm Viên", 8),
        new ExtraFarm(MOC_CHAU, "Sơn La", "Mộc Châu", "trinhvanlong@gmail.com", null, "MC", "HTX bò thịt Mộc Châu", 10),
        new ExtraFarm(CAM_LO, "Quảng Trị", "Cam Lộ", "phamthithu@gmail.com", null, "CL", "", 0)
    );

    private final EntityManager em;
    private final StarterCatalogueService starters;
    private final FarmClock clock;
    private final CodeSequenceService codes;

    ScenarioExtraFarmsSeed(EntityManager em, StarterCatalogueService starters, FarmClock clock, CodeSequenceService codes) {
        this.codes = codes;
        this.em = em;
        this.starters = starters;
        this.clock = clock;
    }

    void ensure(String memberEmail, Instant asOf) {
        AppUser member = account(memberEmail);
        for (ExtraFarm spec : FARMS) {
            Farm farm = em.createQuery("select f from Farm f where f.name=:name", Farm.class).setParameter("name", spec.name()).getResultStream().findFirst().orElse(null);
            if (farm == null) farm = create(spec, account(spec.ownerEmail()), asOf);
            if (spec.memberRole() != null) membership(farm, member, spec.memberRole(), asOf);
            validate(farm, spec);
        }
        em.flush();
    }

    private Farm create(ExtraFarm spec, AppUser owner, Instant asOf) {
        LocalDate today = clock.toFarmDate(asOf), entryDate = today.minusDays(365);
        Instant entryAt = entryDate.atTime(9, 0).atZone(FarmTimeZones.OFFSET).toInstant();
        Farm farm = new Farm();
        farm.setName(spec.name()); farm.setProvince(spec.province()); farm.setCommune(spec.commune());
        farm.setLocation(spec.province() + ", " + spec.commune()); farm.setContact(owner.getPhone()); farm.setContactPerson(owner.getFullName());
        farm.setContactPhone(owner.getPhone()); farm.setServiceStatus("ACTIVE"); farm.setTimeZone(FarmTimeZones.DEFAULT); farm.setExpectedHerdSize("50");
        em.persist(farm); em.flush();
        starters.create(farm, owner, Set.of("LAISIND", "ZEBU-D"));
        LocalDate parametersFrom = entryDate.minusDays(30);
        em.createQuery("select p from FarmParameterVersion p where p.farm=:farm", FarmParameterVersion.class).setParameter("farm", farm).getResultList().forEach(p -> p.setEffectiveFrom(parametersFrom));
        membership(farm, owner, "OWNER", entryAt);

        Pen fattening = pen(farm, owner, "VB-01", "Chuồng vỗ béo 1", 20, entryDate, entryAt);
        Pen breeding = pen(farm, owner, "SS-01", "Chuồng bò sinh sản 1", 10, entryDate, entryAt);
        if (spec.herdSize() == 0) { em.flush(); return farm; } // newly registered: pens set up, no cattle yet
        TradingPartner seller = new TradingPartner(); seller.setFarm(farm); seller.setName(spec.seller()); seller.setSeller(true);
        seller.setStatus(ActiveStatus.ACTIVE); seller.setCreatedBy(owner); seller.setCreatedAt(entryAt); seller.setUpdatedAt(entryAt); em.persist(seller);

        HerdEntryVoucher voucher = new HerdEntryVoucher(); voucher.setFarm(farm); voucher.setCode(ScenarioNames.entryCode(codes, farm, entryDate));
        voucher.setEntryType(EntryType.PURCHASE); voucher.setSeller(seller); voucher.setEntryDate(entryDate); voucher.setPricingBasis(PricingBasis.PER_HEAD);
        voucher.setStatus(EntryVoucherStatus.POSTED); voucher.setCreatedBy(owner); voucher.setPostedBy(owner); voucher.setCreatedAt(entryAt);
        voucher.setUpdatedAt(entryAt); voucher.setPostedAt(entryAt); voucher.setNote("Lô bò nhập đầu tiên"); em.persist(voucher); em.flush();

        List<Breed> breeds = em.createQuery("select b from Breed b where b.farm=:farm and b.available=true order by b.id", Breed.class).setParameter("farm", farm).getResultList();
        ProductionPurpose fatteningPurpose = purpose(farm, PurposeType.FATTENING), breedingPurpose = purpose(farm, PurposeType.BREEDING);
        List<Cattle> herd = new ArrayList<>();
        int fatteningHeads = 0, breedingHeads = 0;
        long amount = 0;
        for (int i = 1; i <= spec.herdSize(); i++) {
            boolean female = i > spec.herdSize() * 2 / 3;
            Cattle cattle = new Cattle(); cattle.setFarm(farm); cattle.setCreatedBy(owner);
            cattle.setDisplayCode(ScenarioNames.cattle(i)); cattle.setEarTagNumber(String.format("%s-%04d", spec.prefix(), i));
            cattle.setSex(female ? Sex.FEMALE : Sex.MALE); cattle.setBirthDate(today.minusMonths(24 + i)); cattle.setBirthDateAccuracy(BirthDateAccuracy.ESTIMATED);
            cattle.setLifeStage(LifeStage.ADULT); cattle.setHerdStatus(HerdStatus.ACTIVE); cattle.setBreed(breeds.get(i % breeds.size()));
            cattle.setPurpose(female ? breedingPurpose : fatteningPurpose); cattle.setDeclaredParity(female ? 1 : 0); cattle.setCreatedAt(entryAt); cattle.setUpdatedAt(entryAt);
            em.persist(cattle); em.flush();
            herd.add(cattle);
            Pen pen = female ? breeding : fattening;
            if (female) breedingHeads++; else fatteningHeads++;
            BigDecimal weight = BigDecimal.valueOf(female ? 300 + i * 4 : 280 + i * 6);
            HerdEntry entry = new HerdEntry(); entry.setFarm(farm); entry.setVoucher(voucher); entry.setLineNo(i); entry.setCattle(cattle); entry.setSource(EntrySource.EXTERNAL);
            entry.setEntryDate(entryDate); entry.setEntryWeightKg(weight); entry.setWeightBasis(WeightBasis.ESTIMATED); entry.setUnitPrice(18_000_000L); entry.setLineAmount(18_000_000L);
            entry.setInitialPen(pen); entry.setStatus(EntryLineStatus.VALID); entry.setCreatedAt(entryAt); entry.setUpdatedAt(entryAt); em.persist(entry); em.flush();
            amount += entry.getLineAmount();
            Growth initial = new Growth(); initial.setCattle(cattle); initial.setCheckDate(entryDate); initial.setEntryTime(entryDate.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
            initial.setObservedAt(initial.getEntryTime()); initial.setMeasuredBy(owner); initial.setMethod("OTHER"); initial.setWeightType("ESTIMATED"); initial.setWeightKg(weight);
            initial.setStatus("VALID"); initial.setSource(Growth.SOURCE_HERD_ENTRY); initial.setHerdEntry(entry); em.persist(initial);
            // Twelve monthly growth checkpoints (M-11 .. M-1 + recent 5d) for continuous 1-year curves.
            BigDecimal dailyGain = female ? new BigDecimal("0.16") : new BigDecimal("0.42");
            List<LocalDate> weighDates = new ArrayList<>();
            for (int monthsAgo = 11; monthsAgo >= 1; monthsAgo--) {
                LocalDate base = today.minusMonths(monthsAgo);
                LocalDate d = base.withDayOfMonth(Math.min(15, base.lengthOfMonth()));
                if (d.isAfter(entryDate) && d.isBefore(today.minusDays(5))) weighDates.add(d);
            }
            weighDates.add(today.minusDays(5));
            for (int idx = 0; idx < weighDates.size(); idx++) {
                LocalDate weighed = weighDates.get(idx);
                long elapsed = Math.max(1L, ChronoUnit.DAYS.between(entryDate, weighed));
                Growth g = new Growth(); g.setCattle(cattle); g.setCheckDate(weighed); g.setEntryTime(weighed.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
                g.setObservedAt(g.getEntryTime()); g.setMeasuredBy(owner); g.setMethod("SCALE"); g.setWeightType("MEASURED");
                g.setWeightKg(weight.add(BigDecimal.valueOf(elapsed).multiply(dailyGain).setScale(2, RoundingMode.HALF_UP)));
                g.setBcsScore(BigDecimal.valueOf(2.5 + ((i + idx) % 3) * 0.5)); g.setStatus("VALID");
                g.setNote(idx == weighDates.size() - 1 ? "Cân định kỳ cuối tháng" : "Cân định kỳ theo tháng");
                em.persist(g);
            }
            PenAssignment assignment = new PenAssignment(); assignment.setFarm(farm); assignment.setCattle(cattle); assignment.setPen(pen); assignment.setFromDate(entryDate);
            assignment.setSource(AssignmentSource.HERD_ENTRY); assignment.setMovedBy(owner); assignment.setRecordedAt(entryAt); assignment.setReason("Xếp chuồng khi nhập"); em.persist(assignment);
            CattleQrTag tag = new CattleQrTag(); tag.setFarm(farm); tag.setCattle(cattle); tag.setTagCode(ScenarioNames.qrTag(farm, i));
            tag.setStatus(QrTagStatus.ACTIVE); tag.setIssuedBy(owner); tag.setIssuedAt(entryAt); em.persist(tag);
        }
        voucher.setCattleAmount(amount);
        recordVoucherPayment(farm, owner, voucher, null, amount, entryDate, "Thanh toán đủ lô bò nhập đầu tiên", entryAt);
        voucher.setAmountPaid(amount);

        // Active extra farms (Lương Sơn & Trảng Bom) get 12 months of linked feed, feeding, payments, vaccinations & health cases.
        if (spec.memberRole() != null) {
            seedExtraFarmFeed(farm, spec, owner, fattening, breeding, fatteningHeads, breedingHeads, entryDate, today, asOf);
            seedExtraFarmVaccinations(farm, owner, herd, today);
            seedExtraFarmHealth(farm, owner, herd, today);
        }

        ScenarioNames.sequenceAtLeast(em, farm, CodeType.CATTLE, 0, spec.herdSize());
        ScenarioNames.sequenceAtLeast(em, farm, CodeType.QR_TAG, 0, spec.herdSize());
        em.flush();
        return farm;
    }

    private void seedExtraFarmFeed(Farm farm, ExtraFarm spec, AppUser owner, Pen fattening, Pen breeding,
                                   int fatteningHeads, int breedingHeads, LocalDate entryDate, LocalDate today, Instant asOf) {
        TradingPartner supplier = new TradingPartner();
        supplier.setFarm(farm); supplier.setName("Đại lý thức ăn " + spec.commune()); supplier.setSupplier(true);
        supplier.setContactPhone("0914 228 660"); supplier.setAddress(spec.commune() + ", " + spec.province());
        supplier.setStatus(ActiveStatus.ACTIVE); supplier.setCreatedBy(owner); supplier.setCreatedAt(asOf); supplier.setUpdatedAt(asOf);
        em.persist(supplier);

        FeedItem hay = extraFeedItem(farm, ScenarioNames.FEED_HAY, "Cỏ khô voi", "DRY_ROUGHAGE", new BigDecimal("250"));
        FeedItem concentrate = extraFeedItem(farm, ScenarioNames.FEED_CONCENTRATE, "Cám tinh hỗn hợp", "CONCENTRATE", new BigDecimal("200"));
        em.flush();

        List<FeedReceipt> receipts = new ArrayList<>();
        for (int month = 0; month < 12; month++) {
            int monthsAgo = 11 - month;
            LocalDate baseMonth = today.minusMonths(monthsAgo);
            LocalDate receiptDate = monthsAgo == 0
                ? today.minusDays(3)
                : baseMonth.withDayOfMonth(Math.min(8, baseMonth.lengthOfMonth()));
            if (receiptDate.isAfter(today)) receiptDate = today.minusDays(1);
            receipts.add(extraFeedReceipt(farm, owner, supplier, hay, receiptDate, 120L, 5200L + month * 70L));
            receipts.add(extraFeedReceipt(farm, owner, supplier, concentrate, receiptDate, 80L, 11800L + month * 100L));
        }
        // Pay all receipts except the newest concentrate receipt so each active extra farm has real cash flow + 1 open payable.
        for (int i = 0; i < receipts.size() - 1; i++) {
            FeedReceipt r = receipts.get(i);
            LocalDate payDate = r.getReceiptDate().plusDays(5).isAfter(today) ? today : r.getReceiptDate().plusDays(5);
            recordVoucherPayment(farm, owner, null, r, r.getTotalPayable(), payDate,
                "Thanh toán tiền thức ăn " + spec.commune(), payDate.atTime(10, 0).atZone(FarmTimeZones.OFFSET).toInstant());
            r.setPaymentRevision(r.getPaymentRevision() + 1);
        }

        FeedRationVersion ration = new FeedRationVersion();
        ration.setFarm(farm); ration.setRationCode(ScenarioNames.RATION); ration.setVersionNo(1);
        ration.setName("Khẩu phần cơ bản"); ration.setHerdGroup("FATTENING");
        ration.setBasis("Khẩu phần chuẩn cho đàn bò " + spec.commune());
        ration.setEffectiveFrom(entryDate); ration.setStatus("EFFECTIVE");
        ration.setSessionsPerDay(2); ration.setSessionTimes("06:30,15:30");
        ration.setCreatedBy(owner); ration.setCreatedAt(entryDate.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
        ration.setEffectiveToManuallySet(false);
        em.persist(ration);
        extraRationComponent(ration, hay, new BigDecimal("0.900"));
        extraRationComponent(ration, concentrate, new BigDecimal("0.600"));
        extraRationPen(ration, fattening);
        extraRationPen(ration, breeding);
        em.flush();

        // Monthly feeding sessions (4 days/month across all 12 months M-11 .. M-0) tied to actual pen head counts.
        for (int monthsAgo = 11; monthsAgo >= 0; monthsAgo--) {
            LocalDate baseMonth = today.minusMonths(monthsAgo);
            for (int day : new int[] {6, 13, 20, 27}) {
                LocalDate feedDate = baseMonth.withDayOfMonth(Math.min(day, baseMonth.lengthOfMonth()));
                if (feedDate.isAfter(today) || feedDate.isBefore(entryDate)) continue;
                extraFeeding(farm, owner, fattening, ration, feedDate, fatteningHeads, hay, concentrate);
                extraFeeding(farm, owner, breeding, ration, feedDate, breedingHeads, hay, concentrate);
            }
        }
        em.flush();
    }

    private void seedExtraFarmVaccinations(Farm farm, AppUser owner, List<Cattle> herd, LocalDate today) {
        List<Vaccine> vaccines = em.createQuery("select v from Vaccine v where v.farm=:farm and v.available=true order by v.id", Vaccine.class)
            .setParameter("farm", farm).getResultList();
        if (vaccines.isEmpty() || herd.isEmpty()) return;
        int[] quartersAgo = {10, 7, 4, 1};
        List<Long> targetIds = herd.stream().map(Cattle::getId).toList();
        for (int q = 0; q < quartersAgo.length; q++) {
            LocalDate base = today.minusMonths(quartersAgo[q]);
            LocalDate dueDate = base.withDayOfMonth(Math.min(15, base.lengthOfMonth()));
            Vaccine vaccine = vaccines.get(q % vaccines.size());
            VaccinationSchedule schedule = new VaccinationSchedule();
            schedule.setFarm(farm); schedule.setVaccine(vaccine);
            schedule.setScheduleName("Tiêm " + vaccine.getName() + " định kỳ quý " + (q + 1) + "/" + dueDate.getYear());
            schedule.setTargetGroup("INDIVIDUALS"); schedule.setFirstDueDate(dueDate);
            schedule.setDoseCount(1); schedule.setIntervalDays(180); schedule.setStatus("COMPLETED");
            schedule.setTargetCriteria(JsonSupport.toJson(new vn.edu.fpt.beefcare.service.dto.CareDtos.ScheduleTarget(List.of(), List.of(), List.of(), targetIds, List.of())));
            em.persist(schedule);
            for (Cattle cow : herd) {
                ScheduledDose dose = new ScheduledDose();
                dose.setSchedule(schedule); dose.setCattle(cow); dose.setDoseNo(1); dose.setDueDate(dueDate); dose.setStatus("DONE");
                em.persist(dose);
                Vaccination v = new Vaccination();
                v.setCattle(cow); v.setVaccine(vaccine); v.setVaccinationDate(dueDate);
                v.setAdministeredAt(dueDate.atTime(8, 0).atZone(FarmTimeZones.OFFSET).toInstant());
                v.setEntryTime(v.getAdministeredAt()); v.setSource("ON_FARM"); v.setVaccinator(owner.getFullName());
                v.setDose("2 ml/con"); v.setRoute("INTRAMUSCULAR");
                v.setBatchNo(String.format("LO%02d%02d-Q%d", dueDate.getMonthValue(), dueDate.getYear() % 100, q + 1));
                v.setStatus("VALID"); v.setWithdrawalDays(0); v.setWithdrawalEndDate(null);
                v.setVaccineNameSnapshot(vaccine.getName());
                em.persist(v);
                dose.setVaccination(v); v.setScheduledDose(dose);
            }
        }
        em.flush();
    }

    private void seedExtraFarmHealth(Farm farm, AppUser owner, List<Cattle> herd, LocalDate today) {
        if (herd.isEmpty()) return;
        Medicine medicine = new Medicine();
        medicine.setFarm(farm); medicine.setCode("TH-10"); medicine.setName("Oxytetracyclin 20% LA");
        medicine.setWithdrawalInfo("14"); medicine.setWithdrawalDays(14); medicine.setAvailable(true);
        em.persist(medicine);

        int[] monthsAgo = {10, 7, 4, 1};
        String[] diagnoses = {
            "Rối loạn tiêu hóa nhẹ sau đổi khẩu phần",
            "Giảm ăn do nắng nóng kéo dài",
            "Trầy xước móng chân sau mưa",
            "Cảm lạnh giao mùa"
        };
        for (int i = 0; i < monthsAgo.length; i++) {
            Cattle cow = herd.get((i * 3) % herd.size());
            LocalDate base = today.minusMonths(monthsAgo[i]);
            LocalDate opened = base.withDayOfMonth(Math.min(18, base.lengthOfMonth()));
            LocalDate closed = opened.plusDays(7).isAfter(today) ? today : opened.plusDays(7);
            HealthCase hc = new HealthCase();
            hc.setCattle(cow); hc.setCaseCode(ScenarioNames.healthCaseCode(codes, farm));
            hc.setOpenedDate(opened); hc.setSeverity("MILD"); hc.setSuspectedDiagnosis(diagnoses[i]);
            hc.setIsSuspectedContagious(false); hc.setStatus("CLOSED"); hc.setOutcome("RECOVERED");
            hc.setClosedDate(closed); hc.setClosedAt(closed.atTime(16, 0).atZone(FarmTimeZones.OFFSET).toInstant());
            hc.setClosedBy(owner);
            em.persist(hc);

            HealthObservation opening = new HealthObservation();
            opening.setHealthCase(hc); opening.setObservedTime(opened.atTime(8, 0).atZone(FarmTimeZones.OFFSET).toInstant());
            opening.setEntryTime(opening.getObservedTime()); opening.setSignsProgress(diagnoses[i] + ", theo dõi tách riêng");
            opening.setProgress("UNCHANGED"); opening.setOpening(true); opening.setSource("ON_FARM");
            opening.setObserver(owner); opening.setRecorder(owner);
            em.persist(opening);

            LocalDate treatDate = opened.plusDays(1);
            Treatment t = new Treatment();
            t.setHealthCase(hc); t.setMedicine(medicine); t.setMedicineNameSnapshot(medicine.getName());
            t.setTreatmentTime(treatDate.atTime(9, 0).atZone(FarmTimeZones.OFFSET).toInstant());
            t.setEntryTime(t.getTreatmentTime()); t.setTreatmentDetail("Điều trị hỗ trợ theo phác đồ thú y");
            t.setDose("Theo chỉ dẫn"); t.setRoute("ORAL"); t.setCourseDays(3); t.setWithdrawalDays(14);
            t.setWithdrawalPeriod("14"); t.setWithdrawalEndDate(treatDate.plusDays(16));
            t.setResult("GIVEN"); t.setStatus("VALID"); t.setPerformer(owner.getFullName());
            em.persist(t);

            HealthObservation follow = new HealthObservation();
            follow.setHealthCase(hc); follow.setObservedTime(closed.atTime(15, 0).atZone(FarmTimeZones.OFFSET).toInstant());
            follow.setEntryTime(follow.getObservedTime()); follow.setSignsProgress("Hồi phục hoàn toàn, ăn uống bình thường");
            follow.setProgress("IMPROVED"); follow.setOpening(false); follow.setSource("ON_FARM");
            follow.setObserver(owner); follow.setRecorder(owner);
            em.persist(follow);
        }
        em.flush();
    }

    private FeedItem extraFeedItem(Farm farm, String code, String name, String group, BigDecimal minimum) {
        FeedItem f = new FeedItem();
        f.setFarm(farm); f.setCode(code); f.setName(name); f.setFeedGroup(group);
        f.setStockUnit("kg"); f.setPurchaseUnit("kg"); f.setKgPerPurchaseUnit(BigDecimal.ONE);
        f.setMinimumStockKg(minimum); f.setAvailable(true);
        f.setOnHandKg(BigDecimal.ZERO.setScale(3)); f.setAvgUnitCost(BigDecimal.ZERO.setScale(2));
        em.persist(f);
        return f;
    }

    private FeedReceipt extraFeedReceipt(Farm farm, AppUser owner, TradingPartner supplier, FeedItem feed, LocalDate date, long kg, long price) {
        Instant at = date.atTime(8, 30).atZone(FarmTimeZones.OFFSET).toInstant();
        FeedReceipt r = new FeedReceipt();
        r.setFarm(farm); r.setSupplier(supplier); r.setCode(ScenarioNames.feedReceiptCode(codes, farm, date));
        r.setReceiptDate(date); r.setStatus("POSTED"); r.setCreatedBy(owner); r.setPostedBy(owner);
        r.setCreatedAt(at); r.setPostedAt(at); r.setTransportFee(0L); r.setInitialPaymentAmount(0L);
        r.setTotalPayable(Math.multiplyExact(kg, price));
        em.persist(r);
        FeedReceiptLine l = new FeedReceiptLine();
        l.setReceipt(r); l.setFeedItem(feed); l.setFeedCodeSnapshot(feed.getCode()); l.setFeedNameSnapshot(feed.getName());
        l.setQuantityPurchase(BigDecimal.valueOf(kg)); l.setPurchaseUnit("kg");
        l.setKgReceived(BigDecimal.valueOf(kg).setScale(3)); l.setUnitPrice(price);
        l.setLineAmount(Math.multiplyExact(kg, price)); l.setUnitCostKg(BigDecimal.valueOf(price).setScale(2));
        em.persist(l);
        BigDecimal before = feed.getOnHandKg();
        BigDecimal after = before.add(l.getKgReceived()).setScale(3);
        feed.setOnHandKg(after);
        feed.setAvgUnitCost(before.signum() == 0 ? l.getUnitCostKg()
            : before.multiply(feed.getAvgUnitCost()).add(BigDecimal.valueOf(l.getLineAmount())).divide(after, 2, RoundingMode.HALF_UP));
        em.persist(feed);
        extraFeedMovement(farm, owner, feed, "RECEIPT", l.getKgReceived(), l.getUnitCostKg(), r.getId(), after, at);
        return r;
    }

    private void extraRationComponent(FeedRationVersion ration, FeedItem feed, BigDecimal session1) {
        FeedRationComponent c = new FeedRationComponent();
        c.setRationVersion(ration); c.setFeedItem(feed); c.setFeedCodeSnapshot(feed.getCode()); c.setFeedNameSnapshot(feed.getName());
        c.setSession1(session1); c.setSession2(BigDecimal.ZERO); c.setSession3(BigDecimal.ZERO);
        em.persist(c);
    }

    private void extraRationPen(FeedRationVersion ration, Pen pen) {
        FeedRationPen p = new FeedRationPen();
        p.setRationVersion(ration); p.setPen(pen); p.setPredecessorSnapshotCaptured(true); p.setPredecessorEffectiveToManuallySet(false);
        em.persist(p);
    }

    private void extraFeeding(Farm farm, AppUser owner, Pen pen, FeedRationVersion ration, LocalDate date, int heads,
                              FeedItem hay, FeedItem concentrate) {
        if (heads <= 0) return;
        Instant at = date.atTime(6, 30).atZone(FarmTimeZones.OFFSET).toInstant();
        FeedingRecord r = new FeedingRecord();
        r.setFarm(farm); r.setPen(pen); r.setRationVersion(ration); r.setFeedingDate(date);
        r.setSessionNo(1); r.setHeadCount(heads); r.setFeedingTime(LocalTime.of(6, 30));
        r.setFedBy(owner.getFullName()); r.setStatus("VALID"); r.setRecordedBy(owner); r.setRecordedAt(at);
        em.persist(r);
        extraFeedingLine(r, owner, hay, new BigDecimal("0.900"), heads, at);
        extraFeedingLine(r, owner, concentrate, new BigDecimal("0.600"), heads, at);
    }

    private void extraFeedingLine(FeedingRecord record, AppUser owner, FeedItem feed, BigDecimal perHead, int heads, Instant at) {
        BigDecimal planned = perHead.multiply(BigDecimal.valueOf(heads)).setScale(3);
        BigDecimal actual = planned.multiply(new BigDecimal("0.98")).setScale(3, RoundingMode.HALF_UP);
        BigDecimal after = feed.getOnHandKg().subtract(actual).setScale(3);
        if (after.signum() < 0) throw new IllegalStateException("Extra farm feed stock exhausted for " + feed.getCode());
        feed.setOnHandKg(after);
        em.persist(feed);
        FeedingRecordLine l = new FeedingRecordLine();
        l.setFeedingRecord(record); l.setFeedItem(feed); l.setFeedCodeSnapshot(feed.getCode()); l.setFeedNameSnapshot(feed.getName());
        l.setPlannedKg(planned); l.setActualKg(actual); l.setCostPerKg(feed.getAvgUnitCost());
        l.setTotalCost(actual.multiply(feed.getAvgUnitCost()).setScale(0, RoundingMode.HALF_UP).longValue());
        em.persist(l);
        extraFeedMovement(record.getFarm(), owner, feed, "FEEDING", actual.negate(), feed.getAvgUnitCost(), record.getId(), after, at);
    }

    private void extraFeedMovement(Farm farm, AppUser owner, FeedItem feed, String type, BigDecimal qty, BigDecimal cost,
                                   Long sourceId, BigDecimal balance, Instant at) {
        FeedStockMovement m = new FeedStockMovement();
        m.setFarm(farm); m.setFeedItem(feed); m.setMovementType(type); m.setQuantityKg(qty);
        m.setUnitCost(cost == null ? BigDecimal.ZERO : cost); m.setBalanceAfterKg(balance);
        m.setSourceType(type.startsWith("RECEIPT") ? "FEED_RECEIPT" : "FEEDING_RECORD");
        m.setSourceId(sourceId); m.setOccurredAt(at); m.setRecordedBy(owner);
        em.persist(m);
    }

    private void recordVoucherPayment(Farm farm, AppUser owner, HerdEntryVoucher entry, FeedReceipt receipt,
                                      long amount, LocalDate date, String note, Instant recordedAt) {
        VoucherPayment p = new VoucherPayment();
        p.setFarm(farm); p.setEntryVoucher(entry); p.setFeedReceipt(receipt);
        p.setDirection(PaymentDirection.PAY); p.setPaymentDate(date); p.setAmount(amount);
        p.setMethod(PaymentMethod.BANK_TRANSFER);
        Long voucherId = entry != null ? entry.getId() : receipt.getId();
        p.setReference(String.format("FT%02d%02d%02d%06d", date.getYear() % 100, date.getMonthValue(), date.getDayOfMonth(), 500000 + (voucherId % 500000)));
        p.setNote(note); p.setStatus(PaymentRecordStatus.RECORDED);
        p.setRecordedBy(owner); p.setRecordedAt(recordedAt);
        em.persist(p);
    }

    private void validate(Farm farm, ExtraFarm spec) {
        long cattle = em.createQuery("select count(c) from Cattle c where c.farm=:farm and c.herdStatus=:active", Long.class).setParameter("farm", farm).setParameter("active", HerdStatus.ACTIVE).getSingleResult();
        long owners = em.createQuery("select count(m) from FarmMembership m where m.farm=:farm and m.role='OWNER' and m.status='ACTIVE' and lower(m.user.email)=:email", Long.class)
            .setParameter("farm", farm).setParameter("email", spec.ownerEmail()).getSingleResult();
        if (cattle < spec.herdSize() || owners != 1) throw new IllegalStateException("Scenario farm " + spec.name() + " is incomplete");
    }

    private Pen pen(Farm farm, AppUser owner, String code, String name, int capacity, LocalDate from, Instant at) {
        Pen pen = new Pen(); pen.setFarm(farm); pen.setCode(code); pen.setName(name); pen.setCapacity(capacity); pen.setStatus(ActiveStatus.ACTIVE); pen.setDescription(name);
        pen.setStatusEffectiveDate(from); pen.setCreatedBy(owner); pen.setCreatedAt(at); pen.setUpdatedAt(at); em.persist(pen); em.flush();
        return pen;
    }

    private void membership(Farm farm, AppUser user, String role, Instant at) {
        long existing = em.createQuery("select count(m) from FarmMembership m where m.farm=:farm and m.user=:user", Long.class).setParameter("farm", farm).setParameter("user", user).getSingleResult();
        if (existing > 0) return;
        FarmMembership membership = new FarmMembership(); membership.setFarm(farm); membership.setUser(user); membership.setRole(role); membership.setStatus("ACTIVE");
        membership.setEffectiveDate(clock.toFarmDate(at)); membership.setJoinedAt(at); em.persist(membership);
    }

    private ProductionPurpose purpose(Farm farm, PurposeType type) {
        return em.createQuery("select p from ProductionPurpose p where p.farm=:farm and p.purposeType=:type", ProductionPurpose.class)
            .setParameter("farm", farm).setParameter("type", type).setMaxResults(1).getSingleResult();
    }

    private AppUser account(String email) {
        return em.createQuery("select a from AppUser a where lower(a.email)=:email", AppUser.class).setParameter("email", email.toLowerCase(Locale.ROOT))
            .getResultStream().findFirst().orElseThrow(() -> new IllegalStateException("Scenario account missing: " + email));
    }
}
