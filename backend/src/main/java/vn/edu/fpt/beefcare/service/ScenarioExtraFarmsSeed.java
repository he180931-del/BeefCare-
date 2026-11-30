package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.*;

/**
 * Smaller farms around the demo farm. The demo Owner is Manager of one and Technician of another, so one account shows a
 * different role in each farm (GBR-12, R03/R04: one membership per account and farm), and also owns a farm whose service
 * has expired. Each farm with a herd gets two pens and its cattle from one posted purchase voucher, with QR tags, pen
 * placement and two weighings; a newly registered farm has pens only. Service periods are set by
 * {@link ScenarioSubscriptionSeed}. Requires the named accounts ({@link ScenarioAccountSeed}); a farm that already exists
 * is only validated.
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
        LocalDate today = clock.toFarmDate(asOf), entryDate = today.minusDays(45);
        Farm farm = new Farm();
        farm.setName(spec.name()); farm.setProvince(spec.province()); farm.setCommune(spec.commune());
        farm.setLocation(spec.province() + ", " + spec.commune()); farm.setContact(owner.getPhone()); farm.setContactPerson(owner.getFullName());
        farm.setContactPhone(owner.getPhone()); farm.setServiceStatus("ACTIVE"); farm.setTimeZone(FarmTimeZones.DEFAULT); farm.setExpectedHerdSize("50");
        em.persist(farm); em.flush();
        starters.create(farm, owner, Set.of("LAISIND", "ZEBU-D"));
        LocalDate parametersFrom = entryDate.minusDays(30);
        em.createQuery("select p from FarmParameterVersion p where p.farm=:farm", FarmParameterVersion.class).setParameter("farm", farm).getResultList().forEach(p -> p.setEffectiveFrom(parametersFrom));
        em.createQuery("select p from ReminderParameter p where p.farm=:farm", ReminderParameter.class).setParameter("farm", farm).getResultList().forEach(p -> p.setEffectiveFrom(parametersFrom));
        membership(farm, owner, "OWNER", asOf);

        Pen fattening = pen(farm, owner, "VB-01", "Chuồng vỗ béo 1", 20, entryDate, asOf);
        Pen breeding = pen(farm, owner, "SS-01", "Chuồng bò sinh sản 1", 10, entryDate, asOf);
        if (spec.herdSize() == 0) { em.flush(); return farm; } // newly registered: pens set up, no cattle yet
        TradingPartner seller = new TradingPartner(); seller.setFarm(farm); seller.setName(spec.seller()); seller.setSeller(true);
        seller.setStatus(ActiveStatus.ACTIVE); seller.setCreatedBy(owner); seller.setCreatedAt(asOf); seller.setUpdatedAt(asOf); em.persist(seller);

        HerdEntryVoucher voucher = new HerdEntryVoucher(); voucher.setFarm(farm); voucher.setCode(ScenarioNames.entryCode(codes, farm, entryDate));
        voucher.setEntryType(EntryType.PURCHASE); voucher.setSeller(seller); voucher.setEntryDate(entryDate); voucher.setPricingBasis(PricingBasis.PER_HEAD);
        voucher.setStatus(EntryVoucherStatus.POSTED); voucher.setCreatedBy(owner); voucher.setPostedBy(owner); voucher.setCreatedAt(asOf);
        voucher.setUpdatedAt(asOf); voucher.setPostedAt(asOf); voucher.setNote("Lô bò nhập đầu tiên"); em.persist(voucher); em.flush();

        List<Breed> breeds = em.createQuery("select b from Breed b where b.farm=:farm and b.available=true order by b.id", Breed.class).setParameter("farm", farm).getResultList();
        ProductionPurpose fatteningPurpose = purpose(farm, PurposeType.FATTENING), breedingPurpose = purpose(farm, PurposeType.BREEDING);
        long amount = 0;
        for (int i = 1; i <= spec.herdSize(); i++) {
            boolean female = i > spec.herdSize() * 2 / 3;
            Cattle cattle = new Cattle(); cattle.setFarm(farm); cattle.setCreatedBy(owner);
            cattle.setDisplayCode(ScenarioNames.cattle(i)); cattle.setEarTagNumber(String.format("%s-%04d", spec.prefix(), i));
            cattle.setSex(female ? Sex.FEMALE : Sex.MALE); cattle.setBirthDate(today.minusMonths(24 + i)); cattle.setBirthDateAccuracy(BirthDateAccuracy.ESTIMATED);
            cattle.setLifeStage(LifeStage.ADULT); cattle.setHerdStatus(HerdStatus.ACTIVE); cattle.setBreed(breeds.get(i % breeds.size()));
            cattle.setPurpose(female ? breedingPurpose : fatteningPurpose); cattle.setDeclaredParity(female ? 1 : 0); cattle.setCreatedAt(asOf); cattle.setUpdatedAt(asOf);
            em.persist(cattle); em.flush();
            Pen pen = female ? breeding : fattening;
            BigDecimal weight = BigDecimal.valueOf(female ? 300 + i * 4 : 280 + i * 6);
            HerdEntry entry = new HerdEntry(); entry.setFarm(farm); entry.setVoucher(voucher); entry.setLineNo(i); entry.setCattle(cattle); entry.setSource(EntrySource.EXTERNAL);
            entry.setEntryDate(entryDate); entry.setEntryWeightKg(weight); entry.setWeightBasis(WeightBasis.ESTIMATED); entry.setUnitPrice(18_000_000L); entry.setLineAmount(18_000_000L);
            entry.setInitialPen(pen); entry.setStatus(EntryLineStatus.VALID); entry.setCreatedAt(asOf); entry.setUpdatedAt(asOf); em.persist(entry); em.flush();
            amount += entry.getLineAmount();
            Growth initial = new Growth(); initial.setCattle(cattle); initial.setCheckDate(entryDate); initial.setEntryTime(entryDate.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
            initial.setObservedAt(initial.getEntryTime()); initial.setMeasuredBy(owner); initial.setMethod("OTHER"); initial.setWeightType("ESTIMATED"); initial.setWeightKg(weight);
            initial.setStatus("VALID"); initial.setSource(Growth.SOURCE_HERD_ENTRY); initial.setHerdEntry(entry); em.persist(initial);
            LocalDate weighed = today.minusDays(5);
            Growth recent = new Growth(); recent.setCattle(cattle); recent.setCheckDate(weighed); recent.setEntryTime(weighed.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
            recent.setObservedAt(recent.getEntryTime()); recent.setMeasuredBy(owner); recent.setMethod("SCALE"); recent.setWeightType("MEASURED");
            recent.setWeightKg(weight.add(BigDecimal.valueOf(female ? 14 : 26))); recent.setBcsScore(new BigDecimal("3.0")); recent.setStatus("VALID"); em.persist(recent);
            PenAssignment assignment = new PenAssignment(); assignment.setFarm(farm); assignment.setCattle(cattle); assignment.setPen(pen); assignment.setFromDate(entryDate);
            assignment.setSource(AssignmentSource.HERD_ENTRY); assignment.setMovedBy(owner); assignment.setRecordedAt(asOf); assignment.setReason("Xếp chuồng khi nhập"); em.persist(assignment);
            CattleQrTag tag = new CattleQrTag(); tag.setFarm(farm); tag.setCattle(cattle); tag.setTagCode(ScenarioNames.qrTag(farm, i));
            tag.setStatus(QrTagStatus.ACTIVE); tag.setIssuedBy(owner); tag.setIssuedAt(asOf); em.persist(tag);
        }
        voucher.setCattleAmount(amount); voucher.setAmountPaid(0L);
        ScenarioNames.sequenceAtLeast(em, farm, CodeType.CATTLE, 0, spec.herdSize());
        ScenarioNames.sequenceAtLeast(em, farm, CodeType.QR_TAG, 0, spec.herdSize());
        em.flush();
        return farm;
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
