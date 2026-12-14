package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.*;

/**
 * Controlled entry point for the deployable demo seed.  The full scenario
 * stages are intentionally added behind this ledger so a failed or repeated
 * one-shot run cannot silently duplicate rows.
 */
@Service
public class ScenarioSeedService {
    public static final String SCENARIO_KEY = "BEEFCARE_REVIEW_DEMO";
    public static final int VERSION = 1;
    static final String DEMO_FARM = "Trang trại bò Ba Vì";
    private static final ZoneId DEMO_ZONE = FarmTimeZones.OFFSET;

    private final EntityManager em;
    private final FarmClock clock;
    private final StarterCatalogueService starters;
    private final ScenarioReproductionSeed reproduction;
    private final ScenarioExitHistorySeed exitHistory;
    private static final String COMPLETED_MESSAGE =
        "Population, growth, vaccination, health, reproduction, confirmed exit history, FE-23 feed history and voucher payments.";
    private final ScenarioFeedSeed feed;
    private final ScenarioPaymentSeed payments;
    private final ScenarioAccountSeed accounts;
    private final ScenarioExtraFarmsSeed extraFarms;
    private final ScenarioActivityHistorySeed activityHistory;
    private final AuditService audit;
    private final String asOfOverride;
    private final String ownerEmail;
    private final String accountPassword;
    private final CodeSequenceService codes;
    private final ScenarioSubscriptionSeed subscriptions;

    public ScenarioSeedService(EntityManager em, FarmClock clock, StarterCatalogueService starters, ScenarioReproductionSeed reproduction,
                               ScenarioExitHistorySeed exitHistory, PasswordEncoder encoder, CodeSequenceService codes, ScenarioSubscriptionSeed subscriptions,
                               AuditService audit,
                               @Value("${beefcare.demo-seed.as-of:}") String asOfOverride,
                               @Value("${beefcare.demo-seed.owner-email:" + ScenarioAccountSeed.OWNER_EMAIL + "}") String ownerEmail,
                               @Value("${beefcare.demo-seed.account-password:}") String accountPassword) {
        this.em = em;
        this.clock = clock;
        this.starters = starters;
        this.reproduction = reproduction;
        this.exitHistory = exitHistory;
        this.codes = codes;
        this.subscriptions = subscriptions;
        this.audit = audit;
        this.feed = new ScenarioFeedSeed(em, codes);
        this.payments = new ScenarioPaymentSeed(em);
        this.accounts = new ScenarioAccountSeed(em, encoder);
        this.extraFarms = new ScenarioExtraFarmsSeed(em, starters, clock, codes);
        this.activityHistory = new ScenarioActivityHistorySeed(em, clock, audit);
        this.asOfOverride = asOfOverride;
        this.ownerEmail = ownerEmail;
        this.accountPassword = accountPassword == null ? "" : accountPassword;
    }

    public Instant asOf() {
        if (asOfOverride == null || asOfOverride.isBlank()) return clock.now();
        String value = asOfOverride.trim();
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDate.parse(value).atStartOfDay(DEMO_ZONE).toInstant();
            } catch (DateTimeParseException invalid) {
                throw new IllegalStateException("DEMO_SEED_AS_OF must be an ISO instant or date", invalid);
            }
        }
    }

    @Transactional
    public SeedResult run(String command, boolean reset, boolean demoEnvironment) {
        String normalized = command == null || command.isBlank() ? "APPLY" : command.trim().toUpperCase(Locale.ROOT);
        if (!List.of("APPLY", "VALIDATE", "RESET").contains(normalized)) {
            throw new IllegalArgumentException("DEMO_SEED_COMMAND must be APPLY, VALIDATE or RESET");
        }
        if ("APPLY".equals(normalized) && !demoEnvironment) throw new IllegalStateException("Demo seed apply requires DEMO_SEED_ENVIRONMENT=demo");
        if ((reset || "RESET".equals(normalized)) && !demoEnvironment) {
            throw new IllegalStateException("Demo seed reset requires DEMO_SEED_ENVIRONMENT=demo");
        }
        Instant now = clock.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Instant asOf = asOfOverride == null || asOfOverride.isBlank() ? now : asOf();
        if (asOf.getNano() % 1000 != 0) throw new IllegalStateException("Demo seed as-of supports at most microsecond precision");
        if (asOf.isAfter(now)) throw new IllegalStateException("Demo seed as-of cannot be in the future");
        ScenarioSeedRun previous = em.createQuery(
                "select r from ScenarioSeedRun r where r.scenarioKey=:key and r.versionNo=:version",
                ScenarioSeedRun.class)
            .setParameter("key", SCENARIO_KEY)
            .setParameter("version", VERSION)
            .getResultStream()
            .findFirst()
            .orElse(null);

        if ("RESET".equals(normalized) || reset) throw new IllegalStateException("Demo seed reset is not implemented. No rows were removed.");
        if (previous != null && "FOUNDATION".equals(previous.getStatus())) {
            throw new IllegalStateException("Legacy FOUNDATION cannot be upgraded automatically: posted purchase entries require reconciliation; no rows changed");
        }
        // Named accounts (Owner, Managers, Technicians, CS, PM, SA) with the shared password given at run time.
        if ("APPLY".equals(normalized) && !accountPassword.isEmpty()) {
            Instant accountsAt = previous == null ? asOf : previous.getAsOf();
            accounts.ensureAccounts(accountPassword, accountsAt);
            // The named Owner is also Manager of one other farm and Technician of another.
            extraFarms.ensure(ScenarioAccountSeed.OWNER_EMAIL, accountsAt);
        }
        if ("APPLY".equals(normalized) && previous != null && ("REPRODUCTION".equals(previous.getStatus()) || "EXIT_HISTORY".equals(previous.getStatus()) || "FEED_HISTORY".equals(previous.getStatus()))) {
            if (asOfOverride != null && !asOfOverride.isBlank() && !asOf.equals(previous.getAsOf())) throw new IllegalStateException("Scenario as-of differs; reset is unsupported");
            Farm existing = em.find(Farm.class, Long.valueOf(previous.getFarmIds()));
            if (existing == null) throw new IllegalStateException("Scenario farm missing");
            accounts.ensureMemberships(existing, previous.getAsOf(), clock);
            if (!accountPassword.isEmpty()) subscriptions.ensure(previous.getAsOf(), ScenarioAccountSeed.PM_EMAIL);
            validatePopulation(existing);
            reproduction.validate(existing);
            if ("REPRODUCTION".equals(previous.getStatus())) {
                exitHistory.create(existing, owner(), previous.getAsOf());
                feed.create(existing, owner(), previous.getAsOf(), clock);
                payments.ensure(existing, owner(), previous.getAsOf(), clock);
                previous.setStatus("FEED_HISTORY");
                previous.setMessage(COMPLETED_MESSAGE);
                previous.setCompletedAt(clock.now());
                em.flush();
                return new SeedResult("APPLIED", previous.getAsOf(), previous.getId(), previous.getMessage());
            }
            exitHistory.validate(existing);
            if ("EXIT_HISTORY".equals(previous.getStatus())) {
                feed.create(existing, owner(), previous.getAsOf(), clock);
                payments.ensure(existing, owner(), previous.getAsOf(), clock);
                previous.setStatus("FEED_HISTORY");
                previous.setMessage(COMPLETED_MESSAGE);
                previous.setCompletedAt(clock.now());
                em.flush();
                return new SeedResult("APPLIED", previous.getAsOf(), previous.getId(), previous.getMessage());
            }
            feed.validate(existing, previous.getAsOf(), clock);
            // A FEED_HISTORY ledger seeded before payments existed gets them once; afterwards APPLY is a no-op.
            if (payments.ensure(existing, owner(), previous.getAsOf(), clock)) {
                previous.setMessage(COMPLETED_MESSAGE);
                previous.setCompletedAt(clock.now());
                em.flush();
                return new SeedResult("APPLIED", previous.getAsOf(), previous.getId(), previous.getMessage());
            }
            return new SeedResult("NOOP", previous.getAsOf(), previous.getId(), "Scenario validated.");
        }
        if ("VALIDATE".equals(normalized)) {
            if (previous == null || !("REPRODUCTION".equals(previous.getStatus()) || "EXIT_HISTORY".equals(previous.getStatus()) || "FEED_HISTORY".equals(previous.getStatus()))) throw new IllegalStateException("Completed scenario ledger missing");
            if (asOfOverride != null && !asOfOverride.isBlank() && !asOf.equals(previous.getAsOf())) throw new IllegalStateException("Scenario as-of differs; reset is unsupported");
            Farm existingFarm = em.find(Farm.class, Long.valueOf(previous.getFarmIds()));
            if (existingFarm == null) throw new IllegalStateException("Scenario farm missing");
            validatePopulation(existingFarm);
            reproduction.validate(existingFarm);
            if ("REPRODUCTION".equals(previous.getStatus())) {
                exitHistory.create(existingFarm, owner(), previous.getAsOf());
                feed.create(existingFarm, owner(), previous.getAsOf(), clock);
                payments.ensure(existingFarm, owner(), previous.getAsOf(), clock);
                previous.setStatus("FEED_HISTORY");
                previous.setMessage(COMPLETED_MESSAGE);
                previous.setCompletedAt(clock.now());
                em.flush();
            } else {
                exitHistory.validate(existingFarm);
                if ("EXIT_HISTORY".equals(previous.getStatus())) {
                    feed.create(existingFarm, owner(), previous.getAsOf(), clock);
                    payments.ensure(existingFarm, owner(), previous.getAsOf(), clock);
                    previous.setStatus("FEED_HISTORY");
                    previous.setMessage(COMPLETED_MESSAGE);
                    previous.setCompletedAt(clock.now());
                } else {
                    feed.validate(existingFarm, previous.getAsOf(), clock);
                    if (payments.ensure(existingFarm, owner(), previous.getAsOf(), clock)) previous.setMessage(COMPLETED_MESSAGE);
                }
            }
            return new SeedResult("VALIDATED", previous.getAsOf(), previous.getId(), "Demo population validation passed.");
        }
        ScenarioSeedRun run = previous == null ? new ScenarioSeedRun() : previous;
        run.setScenarioKey(SCENARIO_KEY);
        run.setVersionNo(VERSION);
        run.setAsOf(asOf);
        run.setStartedAt(now);
        run.setStatus("RUNNING");
        AppUser owner = owner();
        if (previous != null) throw new IllegalStateException("Incomplete scenario ledger requires investigation");
        Farm farm = ensureFarm(owner, asOf);
        accounts.ensureMemberships(farm, asOf, clock);
        ensurePens(farm, owner, asOf);
        ensurePenCriteria(farm, owner, asOf);
        ensurePopulation(farm, owner, asOf);
        reproduction.create(farm, owner, asOf);
        ensureGrowth(farm, owner, asOf);
        ensureVaccinations(farm, owner, asOf);
        ensureHealth(farm, owner, asOf);
        ensureScenarioEdgeCases(farm, owner, asOf);
        exitHistory.create(farm, owner, asOf);
        feed.create(farm, owner, asOf, clock);
        payments.ensure(farm, owner, asOf, clock);
        if (!accountPassword.isEmpty()) subscriptions.ensure(asOf, ScenarioAccountSeed.PM_EMAIL);
        activityHistory.ensure(farm, owner, asOf);
        // Cattle and QR codes are fixed by the scenario; the application's next ones follow them (BC-000163, QR-<farm>-000151).
        ScenarioNames.sequenceAtLeast(em, farm, vn.edu.fpt.beefcare.domain.enumeration.CodeType.CATTLE, 0, ScenarioNames.ACTIVE_HERD + ScenarioNames.EXIT_HISTORY);
        ScenarioNames.sequenceAtLeast(em, farm, vn.edu.fpt.beefcare.domain.enumeration.CodeType.QR_TAG, 0, ScenarioNames.ACTIVE_HERD);
        run.setFarmIds(String.valueOf(farm.getId()));
        run.setMessage(COMPLETED_MESSAGE);
        em.persist(run);
        em.flush();
        validatePopulation(farm);
        reproduction.validate(farm);
        exitHistory.validate(farm);
        run.setStatus("FEED_HISTORY");
        run.setCompletedAt(clock.now());
        return new SeedResult("APPLIED", asOf, run.getId(), run.getMessage());
    }

    private AppUser owner() {
        return em.createQuery("select a from AppUser a where lower(a.email)=:email", AppUser.class)
            .setParameter("email", ownerEmail.trim().toLowerCase(Locale.ROOT)).getResultStream().findFirst()
            .orElseThrow(() -> new IllegalStateException("Demo seed owner account does not exist: " + ownerEmail
                + " (set DEMO_SEED_ACCOUNT_PASSWORD to create the scenario accounts, or DEMO_SEED_OWNER_EMAIL to an existing account)"));
    }

    private Farm ensureFarm(AppUser owner, Instant asOf) {
        Farm farm = em.createQuery("select f from Farm f where f.name=:name", Farm.class)
            .setParameter("name", DEMO_FARM).getResultStream().findFirst().orElse(null);
        if (farm != null) throw new IllegalStateException("Farm name exists without a scenario ledger; refusing to adopt it");
        if (farm == null) {
            farm = new Farm();
            farm.setName(DEMO_FARM);
            farm.setLocation("Ba Vì, Hà Nội");
            farm.setContact(owner.getPhone() == null ? owner.getEmail() : owner.getPhone());
            farm.setContactPerson(owner.getFullName());
            farm.setContactPhone(owner.getPhone());
            farm.setProvince("Hà Nội");
            farm.setCommune("Ba Vì");
            farm.setServiceStatus("ACTIVE");
            farm.setTimeZone(FarmTimeZones.DEFAULT);
            farm.setExpectedHerdSize("150");
            farm.setOperatingNotes("Trại vỗ béo và nuôi bò cái sinh sản, 5 chuồng. Cho ăn 2 cữ: 6 giờ 30 và 15 giờ 30.");
            em.persist(farm);
            em.flush();
            starters.create(farm, owner, java.util.Set.of("LAISIND", "ZEBU-D", "BRAHMAN-D"));
            LocalDate historyStart = clock.toFarmDate(asOf).minusDays(400);
            em.createQuery("select p from FarmParameterVersion p where p.farm=:farm", FarmParameterVersion.class)
                .setParameter("farm", farm).getResultList().forEach(p -> p.setEffectiveFrom(historyStart));
        }
        Farm finalFarm = farm;
        boolean member = em.createQuery("select count(m) from FarmMembership m where m.farm.id=:farm and m.user.id=:user", Long.class)
            .setParameter("farm", farm.getId()).setParameter("user", owner.getId()).getSingleResult() > 0;
        if (!member) {
            FarmMembership membership = new FarmMembership();
            membership.setFarm(farm); membership.setUser(owner); membership.setRole("OWNER"); membership.setStatus("ACTIVE");
            membership.setEffectiveDate(clock.toFarmDate(asOf)); membership.setJoinedAt(asOf);
            em.persist(membership);
        }
        return finalFarm;
    }

    private void ensurePens(Farm farm, AppUser owner, Instant asOf) {
        int[] capacities = {40, 40, 45, 20, 20};
        for (int i = 0; i < ScenarioNames.PENS.size(); i++) {
            String code = ScenarioNames.PENS.get(i);
            if (em.createQuery("select count(p) from Pen p where p.farm.id=:farm and p.code=:code", Long.class)
                .setParameter("farm", farm.getId()).setParameter("code", code).getSingleResult() > 0) continue;
            Pen pen = new Pen(); pen.setFarm(farm); pen.setCode(code); pen.setName(ScenarioNames.penName(code));
            pen.setCapacity(capacities[i]); pen.setStatus(ActiveStatus.ACTIVE); pen.setStatusEffectiveDate(clock.toFarmDate(asOf).minusDays(400));
            pen.setDescription(ScenarioNames.penName(code)); pen.setCreatedBy(owner); pen.setCreatedAt(asOf); pen.setUpdatedAt(asOf); em.persist(pen);
        }
        em.flush();
    }

    private void ensurePenCriteria(Farm farm, AppUser owner, Instant asOf) {
        LocalDate effectiveFrom = clock.toFarmDate(asOf).minusDays(400);
        seedPenCriteria(farm, owner, ScenarioNames.PEN_FATTENING_A, effectiveFrom, asOf,
            java.util.Set.of(PurposeType.FATTENING), java.util.Set.of(LifeStage.YOUNG_STOCK, LifeStage.ADULT),
            null, 6, new BigDecimal("180.00"));
        seedPenCriteria(farm, owner, ScenarioNames.PEN_BREEDING, effectiveFrom, asOf,
            java.util.Set.of(PurposeType.BREEDING), java.util.Set.of(LifeStage.ADULT),
            Sex.FEMALE, 14, new BigDecimal("260.00"));
        em.flush();
    }

    private void seedPenCriteria(Farm farm, AppUser owner, String penCode, LocalDate effectiveFrom, Instant at,
                                 java.util.Set<PurposeType> purposes, java.util.Set<LifeStage> stages,
                                 Sex sex, Integer minAgeMonths, BigDecimal minWeightKg) {
        Pen pen = em.createQuery("select p from Pen p where p.farm.id=:farm and p.code=:code", Pen.class)
            .setParameter("farm", farm.getId()).setParameter("code", penCode).getResultStream().findFirst().orElse(null);
        if (pen == null) return;
        long existing = em.createQuery("select count(v) from PenCriteriaVersion v where v.pen.id=:pen", Long.class)
            .setParameter("pen", pen.getId()).getSingleResult();
        if (existing > 0) return;
        PenCriteriaVersion criteria = new PenCriteriaVersion();
        criteria.setFarm(farm); criteria.setPen(pen); criteria.setVersionNo(1);
        criteria.setPurposeTypes(purposes); criteria.setLifeStages(stages); criteria.setSex(sex);
        criteria.setMinAgeMonths(minAgeMonths); criteria.setMinWeightKg(minWeightKg);
        criteria.setEffectiveFrom(effectiveFrom); criteria.setChangedBy(owner); criteria.setCreatedAt(at);
        em.persist(criteria);
    }

    private void ensureScenarioEdgeCases(Farm farm, AppUser owner, Instant asOf) {
        LocalDate today = clock.toFarmDate(asOf);
        // One historical cattle profile edit on BC-000001 so the profile change log has real data.
        Cattle sampleCow = em.createQuery("select c from Cattle c where c.farm.id=:farm and c.displayCode='BC-000001'", Cattle.class)
            .setParameter("farm", farm.getId()).getResultStream().findFirst().orElse(null);
        if (sampleCow != null) {
            long changes = em.createQuery("select count(h) from CattleProfileChange h where h.cattle.id=:cattle", Long.class)
                .setParameter("cattle", sampleCow.getId()).getSingleResult();
            if (changes == 0) {
                String oldTag = sampleCow.getEarTagNumber();
                String newTag = "BV-TAI-001";
                LocalDate effectiveDate = today.minusDays(15);
                Instant changedAt = effectiveDate.atStartOfDay(DEMO_ZONE).toInstant();
                sampleCow.setEarTagNumber(newTag);
                sampleCow.setNotes("Bổ sung thẻ tai phụ nhựa vàng sau đợt kiểm kê đàn định kỳ.");
                CattleProfileChange tagChange = new CattleProfileChange();
                tagChange.setFarm(farm); tagChange.setCattle(sampleCow); tagChange.setFieldGroup(ProfileFieldGroup.EAR_TAG);
                tagChange.setOldValue(oldTag); tagChange.setNewValue(newTag);
                tagChange.setEffectiveDate(effectiveDate);
                tagChange.setReason("Gắn thêm thẻ tai phụ nhận diện từ xa tại chuồng vỗ béo");
                tagChange.setChangedBy(owner); tagChange.setChangedAt(changedAt);
                em.persist(tagChange);
            }
        }
        // Two sample invitations on the demo farm: one PENDING (7 days) and one EXPIRED (for status tabs).
        seedInvitation(farm, owner, "phamvanminh.ktv@gmail.com", "TECHNICIAN", "PENDING", 7,
            asOf, asOf.plus(java.time.Duration.ofDays(7)), "beefcare-demo-inv-pending-01");
        seedInvitation(farm, owner, "nguyenquangdung.ql@gmail.com", "MANAGER", "EXPIRED", 3,
            asOf.minus(java.time.Duration.ofDays(10)), asOf.minus(java.time.Duration.ofDays(7)), "beefcare-demo-inv-expired-02");
        em.flush();
    }

    private void seedInvitation(Farm farm, AppUser inviter, String email, String role, String status, int validityDays,
                                Instant sentAt, Instant expiresAt, String tokenSeed) {
        long existing = em.createQuery("select count(i) from FarmInvitation i where i.farm.id=:farm and lower(i.invitedEmail)=:email", Long.class)
            .setParameter("farm", farm.getId()).setParameter("email", email.toLowerCase(Locale.ROOT)).getSingleResult();
        if (existing > 0) return;
        FarmInvitation invitation = new FarmInvitation();
        invitation.setFarm(farm); invitation.setInvitedBy(inviter); invitation.setInvitedEmail(email);
        invitation.setProposedRole(role); invitation.setStatus(status); invitation.setValidityDays(validityDays);
        invitation.setCreatedAt(sentAt); invitation.setLastSentAt(sentAt); invitation.setExpiresAt(expiresAt);
        invitation.setTokenHash(sha256Hex(farm.getId() + ":" + tokenSeed));
        invitation.setTokenNonce(tokenSeed);
        em.persist(invitation);
    }

    private static String sha256Hex(String input) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(input.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void ensurePopulation(Farm farm, AppUser owner, Instant asOf) {
        long existing = em.createQuery("select count(c) from Cattle c where c.farm.id=:farm and " + ScenarioNames.activeHerd("c"), Long.class)
            .setParameter("farm", farm.getId()).getSingleResult();
        if (existing != 0) throw new IllegalStateException("Unexpected pre-existing scenario cattle");
        java.util.Map<String, Pen> pens = new java.util.HashMap<>();
        em.createQuery("select p from Pen p where p.farm.id=:farm and p.code in :codes", Pen.class)
            .setParameter("farm", farm.getId()).setParameter("codes", ScenarioNames.PENS).getResultList().forEach(p -> pens.put(p.getCode(), p));
        List<Breed> breeds = em.createQuery("select b from Breed b where b.farm.id=:farm and b.available=true order by b.id", Breed.class)
            .setParameter("farm", farm.getId()).getResultList();
        ProductionPurpose fattening = purpose(farm, PurposeType.FATTENING);
        ProductionPurpose breeding = purpose(farm, PurposeType.BREEDING);
        ProductionPurpose sire = purpose(farm, PurposeType.SIRE);
        ProductionPurpose undecided = purpose(farm, PurposeType.UNDECIDED);
        LocalDate today = clock.toFarmDate(asOf);
        // A posted PURCHASE voucher needs a seller (PostgreSQL ck_entry_purchase_seller; H2 does not run that check).
        TradingPartner seller = livestockSeller(farm, owner, asOf);
        // Codes come from the farm's sequences in chronological order:
        // - Batch 0 (400 days ago): breeding females & sires (BC-000061..000115)
        // - Batches 1..9 (M-11..M-3, 1 per month, 6 fattening heads each): BC-000001..000054
        // - Batch 10 (70 days ago, M-2): young stock & calves (BC-000116..000147)
        // - Batch 11 (32 days ago, M-1, latest purchase): last 6 fattening heads (BC-000055..000060)
        // Plus 3 FARM_BORN entries in M-0 (from ScenarioReproductionSeed) => all 12 months have linked entry vouchers.
        HerdEntryVoucher breedingVoucher = createPurchaseVoucher(farm, owner, seller, today.minusDays(400), asOf,
            "0412", "29C-418.62", "Bò cái sinh sản và bò đực giống, nhập đợt nền");
        List<HerdEntryVoucher> monthlyFatteningVouchers = new ArrayList<>();
        for (int m = 0; m < 9; m++) {
            int monthsAgo = 11 - m; // M-11 .. M-3 (Jan .. Sep)
            LocalDate batchDate = today.minusMonths(monthsAgo).withDayOfMonth(6);
            monthlyFatteningVouchers.add(createPurchaseVoucher(farm, owner, seller, batchDate, asOf,
                String.format("%02d%02d", batchDate.getMonthValue(), 10 + m),
                String.format("29C-%03d.%02d", 420 + m * 7, 15 + m * 4),
                "Lô bò vỗ béo nhập tháng " + batchDate.getMonthValue() + "/" + batchDate.getYear()));
        }
        HerdEntryVoucher youngCalfVoucher = createPurchaseVoucher(farm, owner, seller, today.minusDays(70), asOf,
            "1187", "29H-073.15", "Lô bò tơ và bê bổ sung đàn tháng " + today.minusDays(70).getMonthValue());
        HerdEntryVoucher latestFatteningVoucher = createPurchaseVoucher(farm, owner, seller, today.minusDays(32), asOf,
            "1245", "29H-119.48", "Lô bò vỗ béo nhập bổ sung cuối năm");

        java.util.Map<Long, Long> voucherAmounts = new java.util.HashMap<>();
        java.util.Map<Long, Integer> voucherLineNos = new java.util.HashMap<>();
        List<HerdEntryVoucher> allVouchers = new ArrayList<>();
        allVouchers.add(breedingVoucher);
        allVouchers.addAll(monthlyFatteningVouchers);
        allVouchers.add(youngCalfVoucher);
        allVouchers.add(latestFatteningVoucher);

        for (int i = (int) existing + 1; i <= 147; i++) {
            boolean fat = i <= 60, female = i > 60 && i <= 105, bull = i > 105 && i <= 115, young = i > 115 && i <= 130;
            PurposeType type = fat ? PurposeType.FATTENING : female ? PurposeType.BREEDING : bull ? PurposeType.SIRE : young ? PurposeType.UNDECIDED : PurposeType.UNDECIDED;
            ProductionPurpose purpose = type == PurposeType.FATTENING ? fattening : type == PurposeType.BREEDING ? breeding : type == PurposeType.SIRE ? sire : undecided;
            LifeStage stage = fat || female || bull ? LifeStage.ADULT : young ? LifeStage.YOUNG_STOCK : (i % 2 == 0 ? LifeStage.WEANED_CALF : LifeStage.UNWEANED_CALF);
            Sex sex = female ? Sex.FEMALE : Sex.MALE;
            int ageMonths = stage == LifeStage.ADULT ? 30 + (i % 36) : stage == LifeStage.YOUNG_STOCK ? 13 + (i % 10) : stage == LifeStage.WEANED_CALF ? 6 + (i % 5) : 3 + (i % 3);
            Pen pen = pens.get(female ? ScenarioNames.PEN_BREEDING : stage == LifeStage.UNWEANED_CALF || stage == LifeStage.WEANED_CALF ? ScenarioNames.PEN_CALVES
                : stage == LifeStage.YOUNG_STOCK ? ScenarioNames.PEN_YOUNG : (i % 2 == 0 ? ScenarioNames.PEN_FATTENING_A : ScenarioNames.PEN_FATTENING_B));
            String displayCode = ScenarioNames.cattle(i);
            if (em.createQuery("select count(c) from Cattle c where c.farm.id=:farm and c.displayCode=:code", Long.class)
                .setParameter("farm", farm.getId()).setParameter("code", displayCode).getSingleResult() > 0) continue;
            HerdEntryVoucher selectedVoucher = (female || bull)
                ? breedingVoucher
                : fat
                    ? (i <= 54 ? monthlyFatteningVouchers.get((i - 1) / 6) : latestFatteningVoucher)
                    : youngCalfVoucher;
            Instant voucherAt = selectedVoucher.getEntryDate().atTime(9, 0).atZone(DEMO_ZONE).toInstant();
            Cattle cattle = new Cattle(); cattle.setFarm(farm); cattle.setCreatedBy(owner); cattle.setDisplayCode(displayCode);
            cattle.setEarTagNumber(ScenarioNames.earTag(i)); cattle.setSex(sex);
            cattle.setBirthDate(today.minusMonths(ageMonths)); cattle.setBirthDateAccuracy(BirthDateAccuracy.ESTIMATED); cattle.setLifeStage(stage);
            cattle.setHerdStatus(HerdStatus.ACTIVE); cattle.setBreed(breeds.get(i % breeds.size())); cattle.setPurpose(purpose); cattle.setDeclaredParity(female ? i % 4 : 0);
            cattle.setCreatedAt(voucherAt); cattle.setUpdatedAt(voucherAt); em.persist(cattle); em.flush();
            int lineNo = voucherLineNos.merge(selectedVoucher.getId(), 1, Integer::sum);
            HerdEntry entry = new HerdEntry(); entry.setFarm(farm); entry.setVoucher(selectedVoucher); entry.setLineNo(lineNo); entry.setCattle(cattle); entry.setSource(EntrySource.EXTERNAL);
            entry.setEntryDate(selectedVoucher.getEntryDate()); entry.setEntryWeightKg(BigDecimal.valueOf(stage == LifeStage.UNWEANED_CALF ? 55 + i % 25 : stage == LifeStage.WEANED_CALF ? 100 + i % 35 : stage == LifeStage.YOUNG_STOCK ? 180 + i % 45 : 300 + i % 70));
            entry.setWeightBasis(WeightBasis.ESTIMATED); entry.setUnitPrice(20_000_000L); entry.setLineAmount(20_000_000L); entry.setInitialPen(pen); entry.setStatus(EntryLineStatus.VALID);
            entry.setCreatedAt(voucherAt); entry.setUpdatedAt(voucherAt); em.persist(entry); em.flush();
            Growth initial = new Growth(); initial.setCattle(cattle); initial.setCheckDate(entry.getEntryDate());
            initial.setEntryTime(entry.getEntryDate().atStartOfDay(DEMO_ZONE).toInstant()); initial.setObservedAt(initial.getEntryTime());
            initial.setMeasuredBy(owner); initial.setMethod("OTHER"); initial.setWeightType("ESTIMATED"); initial.setWeightKg(entry.getEntryWeightKg());
            initial.setStatus("VALID"); initial.setSource(Growth.SOURCE_HERD_ENTRY); initial.setHerdEntry(entry); em.persist(initial);
            PenAssignment assignment = new PenAssignment(); assignment.setFarm(farm); assignment.setCattle(cattle); assignment.setPen(pen); assignment.setFromDate(selectedVoucher.getEntryDate());
            assignment.setSource(AssignmentSource.HERD_ENTRY); assignment.setMovedBy(owner); assignment.setRecordedAt(voucherAt); assignment.setReason("Xếp chuồng khi nhập trại"); em.persist(assignment);
            CattleQrTag tag = new CattleQrTag(); tag.setFarm(farm); tag.setCattle(cattle); tag.setTagCode(ScenarioNames.qrTag(farm, i)); tag.setStatus(QrTagStatus.ACTIVE); tag.setIssuedBy(owner); tag.setIssuedAt(voucherAt); em.persist(tag);
            voucherAmounts.merge(selectedVoucher.getId(), entry.getLineAmount(), Long::sum);
        }
        for (HerdEntryVoucher v : allVouchers) {
            v.setCattleAmount(voucherAmounts.getOrDefault(v.getId(), 0L));
            v.setAmountPaid(0L);
            Instant postedAt = v.getEntryDate().atTime(9, 30).atZone(DEMO_ZONE).toInstant();
            audit.logAt(farm, owner, "ENTRY_POST", "HerdEntryVoucher", v.getId(),
                java.util.Map.of("code", v.getCode(), "entryDate", v.getEntryDate().toString(), "amount", v.getCattleAmount()), postedAt);
        }
        em.flush();
    }

    private HerdEntryVoucher createPurchaseVoucher(Farm farm, AppUser owner, TradingPartner seller, LocalDate entryDate, Instant asOf,
                                                   String certSuffix, String plate, String note) {
        Instant postedAt = entryDate.atTime(9, 0).atZone(DEMO_ZONE).toInstant();
        HerdEntryVoucher v = new HerdEntryVoucher();
        v.setFarm(farm); v.setEntryType(EntryType.PURCHASE); v.setSeller(seller);
        v.setEntryDate(entryDate); v.setCode(ScenarioNames.entryCode(codes, farm, entryDate));
        v.setPricingBasis(PricingBasis.PER_HEAD); v.setStatus(EntryVoucherStatus.POSTED);
        v.setCreatedBy(owner); v.setPostedBy(owner); v.setCreatedAt(postedAt); v.setUpdatedAt(postedAt); v.setPostedAt(postedAt);
        v.setQuarantineCertNo("KD-HN-" + entryDate.getYear() + "-" + certSuffix); v.setVehiclePlate(plate);
        v.setNote(note); em.persist(v); em.flush();
        return v;
    }

    private TradingPartner livestockSeller(Farm farm, AppUser owner, Instant at) {
        TradingPartner seller = new TradingPartner(); seller.setFarm(farm); seller.setName(ScenarioNames.LIVESTOCK_SELLER); seller.setSeller(true);
        seller.setContactPhone("0243 3864 215"); seller.setAddress("Ba Vì, Hà Nội");
        seller.setStatus(ActiveStatus.ACTIVE); seller.setCreatedBy(owner); seller.setCreatedAt(at); seller.setUpdatedAt(at); em.persist(seller); em.flush();
        return seller;
    }

    private ProductionPurpose purpose(Farm farm, PurposeType type) {
        return em.createQuery("select p from ProductionPurpose p where p.farm.id=:farm and p.purposeType=:type", ProductionPurpose.class)
            .setParameter("farm", farm.getId()).setParameter("type", type).setMaxResults(1).getSingleResult();
    }

    private void ensureGrowth(Farm farm, AppUser owner, Instant asOf) {
        LocalDate today = clock.toFarmDate(asOf);
        List<Cattle> cattle = em.createQuery("select c from Cattle c where c.farm.id=:farm and " + ScenarioNames.activeHerd("c") + " order by c.displayCode", Cattle.class)
            .setParameter("farm", farm.getId()).getResultList();
        java.util.Map<Long, HerdEntry> entriesByCattle = new java.util.HashMap<>();
        em.createQuery("select e from HerdEntry e where e.farm.id=:farm", HerdEntry.class)
            .setParameter("farm", farm.getId()).getResultList()
            .forEach(e -> entriesByCattle.put(e.getCattle().getId(), e));
        java.util.Map<Long, java.util.Set<LocalDate>> existingDatesByCattle = new java.util.HashMap<>();
        em.createQuery("select g.cattle.id, g.checkDate from Growth g where g.cattle.farm.id=:farm and g.status in ('VALID','CORRECTED')", Object[].class)
            .setParameter("farm", farm.getId()).getResultList()
            .forEach(row -> existingDatesByCattle.computeIfAbsent((Long) row[0], k -> new java.util.HashSet<>()).add((LocalDate) row[1]));
        for (Cattle animal : cattle) {
            java.util.Set<LocalDate> existingDates = existingDatesByCattle.getOrDefault(animal.getId(), java.util.Set.of());
            if (existingDates.size() != 1) throw new IllegalStateException("Unexpected growth history before assessments");
            int index = Integer.parseInt(animal.getDisplayCode().substring(3));
            HerdEntry source = entriesByCattle.get(animal.getId());
            if (source == null) throw new IllegalStateException("Missing herd entry for " + animal.getDisplayCode());
            BigDecimal base = source.getEntryWeightKg();
            // Monthly growth curve covering every month over the past 12 months:
            // - Long-tenure cattle (entered >= 300 days ago, breeding stock & sires): 1 checkpoint in every month
            //   from M-12 through M-2 plus 60, 20 and 2 days before as-of so every calendar month has data.
            // - Monthly fattening batches & recent cattle: 1 checkpoint per month from entryDate through M-2
            //   plus 60, 40, 20, 2 days before as-of when after entryDate.
            // RPT-07 needs a weight within 7 days of period end (2d), and the 30-day dashboard gain needs two weights
            // in the period at least 14 days apart (20d & 2d).
            long tenureDays = java.time.temporal.ChronoUnit.DAYS.between(source.getEntryDate(), today);
            java.util.LinkedHashSet<LocalDate> dateSet = new java.util.LinkedHashSet<>();
            if (source.getSource() == EntrySource.FARM_BORN) {
                long ageDays = Math.max(1L, tenureDays);
                for (int m = 0; m < 3; m++) dateSet.add(source.getEntryDate().plusDays(ageDays * (m + 1) / 4));
            } else {
                // Every non-calf animal gets 1 weighing per month from its exact entryDate through M-2,
                // plus recent checkpoints (60d, 40d, 20d, 2d) when after entryDate.
                for (int monthsAgo = 12; monthsAgo >= 2; monthsAgo--) {
                    LocalDate mDate = today.minusMonths(monthsAgo).withDayOfMonth(Math.min(15, today.minusMonths(monthsAgo).lengthOfMonth()));
                    if (mDate.isAfter(source.getEntryDate()) && mDate.isBefore(today.minusDays(60))) dateSet.add(mDate);
                }
                for (long d : new long[] {60L, 40L, 20L, 2L}) {
                    LocalDate dt = today.minusDays(d);
                    if (dt.isAfter(source.getEntryDate())) dateSet.add(dt);
                }
            }
            List<LocalDate> dates = new ArrayList<>(dateSet);
            for (int measurement = 0; measurement < dates.size(); measurement++) {
                LocalDate date = dates.get(measurement);
                if (date.isBefore(source.getEntryDate()) || date.isBefore(animal.getBirthDate())) continue;
                if (existingDates.contains(date)) continue;
                Growth growth = new Growth();
                growth.setCattle(animal); growth.setCheckDate(date); growth.setEntryTime(date.atStartOfDay(FarmTimeZones.OFFSET).toInstant());
                growth.setObservedAt(growth.getEntryTime()); growth.setMeasuredBy(owner); growth.setMethod("SCALE"); growth.setWeightType("MEASURED");
                long elapsedDays = java.time.temporal.ChronoUnit.DAYS.between(source.getEntryDate(), date);
                BigDecimal gain = source.getSource() == EntrySource.FARM_BORN
                    ? BigDecimal.valueOf(elapsedDays).multiply(new BigDecimal("0.45"))
                    : tenureDays >= 300L
                        ? BigDecimal.valueOf(elapsedDays).multiply(new BigDecimal("0.18")).setScale(2, java.math.RoundingMode.HALF_UP)
                        : BigDecimal.valueOf(elapsedDays).multiply(
                            animal.getLifeStage() == LifeStage.UNWEANED_CALF ? new BigDecimal("0.35")
                                : animal.getLifeStage() == LifeStage.WEANED_CALF ? new BigDecimal("0.45")
                                : new BigDecimal("0.60")
                        ).setScale(2, java.math.RoundingMode.HALF_UP);
                growth.setWeightKg(base.add(gain));
                growth.setBcsScore(BigDecimal.valueOf(2.5 + ((index + measurement) % 4) * 0.5)); growth.setStatus("VALID");
                growth.setNote(measurement == dates.size() - 1 ? "Cân định kỳ cuối tháng" : "Cân định kỳ theo tháng"); em.persist(growth);
            }
        }
        em.flush();
    }

    private void ensureVaccinations(Farm farm, AppUser owner, Instant asOf) {
        long schedules = em.createQuery("select count(s) from VaccinationSchedule s where s.farm.id=:farm", Long.class)
            .setParameter("farm", farm.getId()).getSingleResult();
        if (schedules >= 4) return;
        List<Vaccine> vaccines = em.createQuery("select v from Vaccine v where v.farm.id=:farm and v.available=true order by v.id", Vaccine.class)
            .setParameter("farm", farm.getId()).getResultList();
        List<Cattle> cattle = em.createQuery("select c from Cattle c where c.farm.id=:farm and " + ScenarioNames.activeHerd("c") + " order by c.id", Cattle.class)
            .setParameter("farm", farm.getId()).getResultList();
        LocalDate today = clock.toFarmDate(asOf);
        String[] rounds = {"đợt 1", "đợt 2", "đợt 3", "đợt 4"};
        for (int scheduleNo = (int) schedules; scheduleNo < 4; scheduleNo++) {
            VaccinationSchedule schedule = new VaccinationSchedule(); schedule.setFarm(farm); schedule.setVaccine(vaccines.get(scheduleNo % vaccines.size()));
            schedule.setScheduleName("Tiêm " + schedule.getVaccine().getName() + " " + rounds[scheduleNo] + " năm " + today.getYear()); schedule.setTargetGroup("INDIVIDUALS");
            schedule.setFirstDueDate(scheduleNo == 0 ? today.minusDays(30) : scheduleNo == 1 ? today.minusDays(3) : scheduleNo == 2 ? today : today.plusDays(7)); schedule.setDoseCount(1); schedule.setIntervalDays(365); schedule.setStatus("ACTIVE");
            List<Long> targetIds = new ArrayList<>();
            for (int index = scheduleNo; index < cattle.size(); index += 4) targetIds.add(cattle.get(index).getId());
            schedule.setTargetCriteria(JsonSupport.toJson(new vn.edu.fpt.beefcare.service.dto.CareDtos.ScheduleTarget(List.of(), List.of(), List.of(), targetIds, List.of()))); em.persist(schedule);
            for (int index = scheduleNo; index < cattle.size(); index += 4) {
                Cattle animal = cattle.get(index);
                LocalDate due = schedule.getFirstDueDate();
                if (due.isBefore(animal.getBirthDate())) due = animal.getBirthDate();
                // The two past-due schedules are mostly given; one dose in eight stays overdue, so "Needs attention today"
                // shows a handful of overdue doses (about ten) instead of one row for a third of the herd.
                String status = scheduleNo <= 1 && (index / 4) % 8 != 0 ? "DONE" : "PLANNED";
                ScheduledDose dose = new ScheduledDose(); dose.setSchedule(schedule); dose.setCattle(animal); dose.setDoseNo(1); dose.setDueDate(due); dose.setStatus(status); em.persist(dose);
                if ("DONE".equals(status)) {
                    Vaccination vaccination = new Vaccination(); vaccination.setCattle(animal); vaccination.setVaccine(schedule.getVaccine()); vaccination.setVaccinationDate(due);
                    vaccination.setAdministeredAt(due.atStartOfDay(FarmTimeZones.OFFSET).toInstant()); vaccination.setEntryTime(vaccination.getAdministeredAt()); vaccination.setSource("ON_FARM");
                    vaccination.setVaccinator(owner.getFullName()); vaccination.setDose("2 ml/con"); vaccination.setRoute("INTRAMUSCULAR"); vaccination.setBatchNo(String.format("LO%02d%02d-%d", due.getMonthValue(), due.getYear() % 100, scheduleNo + 1)); vaccination.setStatus("VALID");
                    vaccination.setWithdrawalDays(0); vaccination.setWithdrawalEndDate(null); vaccination.setVaccineNameSnapshot(schedule.getVaccine().getName());
                    em.persist(vaccination); dose.setVaccination(vaccination); vaccination.setScheduledDose(dose);
                }
            }
        }
        // Completed historical vaccination rounds for every month M-11 .. M-2 (Jan .. Oct) so combined with
        // the Nov/Dec active schedules all 12 months have linked vaccination records on cattle already in the herd.
        List<HerdEntry> activeEntries = em.createQuery(
            "select e from HerdEntry e join fetch e.cattle c where e.farm.id=:farm and " + ScenarioNames.activeHerd("c") + " order by c.displayCode", HerdEntry.class)
            .setParameter("farm", farm.getId()).getResultList();
        java.util.Set<String> existingNames = new java.util.HashSet<>(
            em.createQuery("select s.scheduleName from VaccinationSchedule s where s.farm.id=:farm", String.class)
                .setParameter("farm", farm.getId()).getResultList());
        for (int monthsAgo = 11; monthsAgo >= 2; monthsAgo--) {
            LocalDate histDate = today.minusMonths(monthsAgo).withDayOfMonth(14);
            int roundIdx = 11 - monthsAgo;
            Vaccine vaccine = vaccines.get(roundIdx % vaccines.size());
            String histName = "Tiêm " + vaccine.getName() + " định kỳ tháng " + histDate.getMonthValue() + "/" + histDate.getYear();
            if (existingNames.contains(histName)) continue;
            List<Cattle> eligible = activeEntries.stream()
                .filter(e -> !e.getEntryDate().isAfter(histDate))
                .map(HerdEntry::getCattle).toList();
            if (eligible.isEmpty()) continue;
            int start = (roundIdx * 9) % eligible.size();
            List<Cattle> cohort = new ArrayList<>();
            for (int k = 0; k < Math.min(12, eligible.size()); k++) cohort.add(eligible.get((start + k) % eligible.size()));
            VaccinationSchedule hist = new VaccinationSchedule();
            hist.setFarm(farm); hist.setVaccine(vaccine); hist.setScheduleName(histName);
            hist.setTargetGroup("INDIVIDUALS"); hist.setFirstDueDate(histDate); hist.setDoseCount(1); hist.setIntervalDays(180); hist.setStatus("COMPLETED");
            List<Long> ids = cohort.stream().map(Cattle::getId).toList();
            hist.setTargetCriteria(JsonSupport.toJson(new vn.edu.fpt.beefcare.service.dto.CareDtos.ScheduleTarget(List.of(), List.of(), List.of(), ids, List.of())));
            em.persist(hist);
            for (Cattle animal : cohort) {
                LocalDate due = histDate.isBefore(animal.getBirthDate()) ? animal.getBirthDate() : histDate;
                ScheduledDose dose = new ScheduledDose(); dose.setSchedule(hist); dose.setCattle(animal); dose.setDoseNo(1); dose.setDueDate(due); dose.setStatus("DONE");
                em.persist(dose);
                Vaccination vaccination = new Vaccination(); vaccination.setCattle(animal); vaccination.setVaccine(vaccine); vaccination.setVaccinationDate(due);
                vaccination.setAdministeredAt(due.atStartOfDay(FarmTimeZones.OFFSET).toInstant()); vaccination.setEntryTime(vaccination.getAdministeredAt()); vaccination.setSource("ON_FARM");
                vaccination.setVaccinator(owner.getFullName()); vaccination.setDose("2 ml/con"); vaccination.setRoute("INTRAMUSCULAR");
                vaccination.setBatchNo(String.format("LO%02d%02d-M%02d", due.getMonthValue(), due.getYear() % 100, histDate.getMonthValue())); vaccination.setStatus("VALID");
                vaccination.setWithdrawalDays(0); vaccination.setWithdrawalEndDate(null); vaccination.setVaccineNameSnapshot(vaccine.getName());
                em.persist(vaccination); dose.setVaccination(vaccination); vaccination.setScheduledDose(dose);
            }
        }
        em.flush();
    }

    private void ensureHealth(Farm farm, AppUser owner, Instant asOf) {
        LocalDate today = clock.toFarmDate(asOf);
        Medicine medicine = new Medicine(); medicine.setFarm(farm); medicine.setCode("TH-10");
        medicine.setName("Oxytetracyclin 20% LA"); medicine.setWithdrawalInfo("14"); medicine.setWithdrawalDays(14); medicine.setAvailable(true); em.persist(medicine);
        List<Cattle> animals = em.createQuery("select c from Cattle c where c.farm.id=:farm and " + ScenarioNames.activeHerd("c") + " order by c.displayCode", Cattle.class)
            .setParameter("farm", farm.getId()).setMaxResults(12).getResultList();
        int[] recoveredDaysAgo = {55, 48, 40, 32};
        for (int i = 0; i < animals.size(); i++) {
            LocalDate opened = today.minusDays(i < 4 ? recoveredDaysAgo[i] : i < 8 ? 25 : 3);
            HealthCase hc = new HealthCase(); hc.setCattle(animals.get(i)); hc.setCaseCode(ScenarioNames.healthCaseCode(codes, farm));
            hc.setOpenedDate(opened); hc.setSeverity("MILD"); hc.setSuspectedDiagnosis("Rối loạn tiêu hóa"); hc.setIsSuspectedContagious(false);
            hc.setStatus(i < 4 ? "CLOSED" : i < 8 ? "CHRONIC" : "OPEN");
            if (i < 4) { hc.setOutcome("RECOVERED"); hc.setClosedDate(opened.plusDays(10)); hc.setClosedAt(opened.plusDays(10).atStartOfDay(DEMO_ZONE).toInstant()); hc.setClosedBy(owner); }
            if (i >= 4 && i < 8) hc.setChronicSince(opened.plusDays(10));
            em.persist(hc);
            HealthObservation observation = new HealthObservation(); observation.setHealthCase(hc); observation.setObservedTime(opened.atStartOfDay(DEMO_ZONE).toInstant());
            observation.setEntryTime(observation.getObservedTime()); observation.setSignsProgress("Giảm ăn, theo dõi tiêu hóa"); observation.setProgress("UNCHANGED");
            observation.setOpening(true); observation.setSource("ON_FARM"); observation.setObserver(owner); observation.setRecorder(owner); em.persist(observation);
            if (i < 4 || i >= 8) {
                Treatment t = new Treatment(); t.setHealthCase(hc); t.setMedicine(medicine); t.setMedicineNameSnapshot(medicine.getName());
                LocalDate treatmentDate = opened.plusDays(1); t.setTreatmentTime(treatmentDate.atStartOfDay(DEMO_ZONE).toInstant()); t.setEntryTime(t.getTreatmentTime());
                t.setTreatmentDetail("Điều trị theo hướng dẫn thú y"); t.setDose("Theo chỉ dẫn"); t.setRoute("ORAL"); t.setCourseDays(3); t.setWithdrawalDays(14);
                t.setWithdrawalPeriod("14"); t.setWithdrawalEndDate(treatmentDate.plusDays(16)); t.setResult("GIVEN"); t.setStatus("VALID"); t.setPerformer(owner.getFullName()); em.persist(t);
            }
            HealthObservation follow = new HealthObservation(); follow.setHealthCase(hc); follow.setObservedTime(opened.plusDays(i >= 8 ? 2 : 10).atStartOfDay(DEMO_ZONE).toInstant());
            follow.setEntryTime(follow.getObservedTime()); follow.setSignsProgress(i < 4 ? "Ăn uống trở lại bình thường" : "Tiếp tục theo dõi"); follow.setProgress(i < 4 ? "IMPROVED" : "UNCHANGED");
            follow.setOpening(false); follow.setSource("ON_FARM"); follow.setObserver(owner); follow.setRecorder(owner); em.persist(follow);
        }
        // Ten historical recovered health cases (1 per month from M-11 through M-2) on long-tenure cattle
        // so annual health reports have continuous month-by-month coverage over the past 12 months.
        List<Cattle> longTenure = em.createQuery(
            "select c from Cattle c join HerdEntry e on e.cattle.id=c.id where c.farm.id=:farm and " + ScenarioNames.activeHerd("c")
                + " and e.entryDate <= :cutoff order by c.displayCode", Cattle.class)
            .setParameter("farm", farm.getId()).setParameter("cutoff", today.minusMonths(12)).getResultList();
        String[] diagnoses = {
            "Cảm lạnh giao mùa", "Rối loạn tiêu hóa nhẹ", "Viêm khớp chân sau", "Trầy xước móng chân",
            "Viêm giác mạc nhẹ", "Giảm ăn do nắng nóng", "Rối loạn tiêu hóa", "Ho nhẹ khi chuyển mùa",
            "Sưng nhẹ khớp gối", "Giảm ăn sau mưa rét"
        };
        for (int m = 0; m < diagnoses.length && m < longTenure.size(); m++) {
            int monthsAgo = 11 - m; // M-11 .. M-2
            LocalDate opened = today.minusMonths(monthsAgo).withDayOfMonth(11);
            Cattle cow = longTenure.get((m + 9) % longTenure.size()); // BC-000070..000079
            HealthCase hc = new HealthCase(); hc.setCattle(cow); hc.setCaseCode(ScenarioNames.healthCaseCode(codes, farm));
            hc.setOpenedDate(opened); hc.setSeverity("MILD"); hc.setSuspectedDiagnosis(diagnoses[m]); hc.setIsSuspectedContagious(false);
            hc.setStatus("CLOSED"); hc.setOutcome("RECOVERED"); hc.setClosedDate(opened.plusDays(8));
            hc.setClosedAt(opened.plusDays(8).atStartOfDay(DEMO_ZONE).toInstant()); hc.setClosedBy(owner);
            em.persist(hc);
            HealthObservation obs = new HealthObservation(); obs.setHealthCase(hc); obs.setObservedTime(opened.atStartOfDay(DEMO_ZONE).toInstant());
            obs.setEntryTime(obs.getObservedTime()); obs.setSignsProgress(diagnoses[m] + ", tách theo dõi riêng"); obs.setProgress("UNCHANGED");
            obs.setOpening(true); obs.setSource("ON_FARM"); obs.setObserver(owner); obs.setRecorder(owner); em.persist(obs);
            Treatment t = new Treatment(); t.setHealthCase(hc); t.setMedicine(medicine); t.setMedicineNameSnapshot(medicine.getName());
            LocalDate treatmentDate = opened.plusDays(1); t.setTreatmentTime(treatmentDate.atStartOfDay(DEMO_ZONE).toInstant()); t.setEntryTime(t.getTreatmentTime());
            t.setTreatmentDetail("Điều trị hỗ trợ theo phác đồ thú y"); t.setDose("Theo chỉ dẫn"); t.setRoute("ORAL"); t.setCourseDays(3); t.setWithdrawalDays(14);
            t.setWithdrawalPeriod("14"); t.setWithdrawalEndDate(treatmentDate.plusDays(16)); t.setResult("GIVEN"); t.setStatus("VALID"); t.setPerformer(owner.getFullName()); em.persist(t);
            HealthObservation rec = new HealthObservation(); rec.setHealthCase(hc); rec.setObservedTime(opened.plusDays(8).atStartOfDay(DEMO_ZONE).toInstant());
            rec.setEntryTime(rec.getObservedTime()); rec.setSignsProgress("Hồi phục hoàn toàn, ăn uống ổn định"); rec.setProgress("IMPROVED");
            rec.setOpening(false); rec.setSource("ON_FARM"); rec.setObserver(owner); rec.setRecorder(owner); em.persist(rec);
        }
        em.flush();
    }

    private void validatePopulation(Farm farm) {
        // The scenario herd is recognised by its fixed codes, whatever has happened to it in the application since.
        long herd = em.createQuery("select count(c) from Cattle c where c.farm.id=:farm and " + ScenarioNames.activeHerd("c"), Long.class)
            .setParameter("farm", farm.getId()).getSingleResult();
        if (herd != ScenarioNames.ACTIVE_HERD) throw new IllegalStateException("Demo population validation failed: expected 150 herd cattle, got " + herd);
        long growth = em.createQuery("select count(g) from Growth g join g.cattle c where c.farm.id=:farm and " + ScenarioNames.activeHerd("c") + " and g.status in ('VALID','CORRECTED')", Long.class)
            .setParameter("farm", farm.getId()).getSingleResult();
        if (growth < 600) throw new IllegalStateException("Demo population validation failed: expected at least 600 valid growth assessments, got " + growth);
        long invalidDates = em.createQuery("select count(g) from Growth g join HerdEntry e on e.cattle.id=g.cattle.id where e.farm.id=:farm and (g.checkDate < e.entryDate or g.checkDate < g.cattle.birthDate)", Long.class).setParameter("farm", farm.getId()).getSingleResult();
        if (invalidDates != 0) throw new IllegalStateException("Growth before birth or entry");
        long overcrowded = em.createQuery("select count(p) from Pen p where p.farm.id=:farm and (select count(a) from PenAssignment a where a.pen.id=p.id and a.toDate is null) > p.capacity", Long.class).setParameter("farm", farm.getId()).getSingleResult();
        if (overcrowded != 0) throw new IllegalStateException("Scenario pen capacity exceeded");
        long cases = em.createQuery("select count(h) from HealthCase h where h.cattle.farm.id=:farm", Long.class).setParameter("farm", farm.getId()).getSingleResult();
        if (cases < 12) throw new IllegalStateException("Expected at least 12 health cases");
        long schedules = em.createQuery("select count(s) from VaccinationSchedule s where s.farm.id=:farm", Long.class)
            .setParameter("farm", farm.getId()).getSingleResult();
        if (schedules < 4) throw new IllegalStateException("Demo population validation failed: expected four vaccination schedules, got " + schedules);
        long doses = em.createQuery("select count(d) from ScheduledDose d join d.schedule s where s.farm.id=:farm", Long.class)
            .setParameter("farm", farm.getId()).getSingleResult();
        if (doses < 100) throw new IllegalStateException("Demo population validation failed: expected at least 100 scheduled doses, got " + doses);
        long records = em.createQuery("select count(v) from Vaccination v join v.cattle c where c.farm.id=:farm and " + ScenarioNames.activeHerd("c") + " and v.status='VALID'", Long.class)
            .setParameter("farm", farm.getId()).getSingleResult();
        if (records < 20) throw new IllegalStateException("Demo population validation failed: expected at least 20 vaccination records, got " + records);
    }

    public record SeedResult(String status, Instant asOf, Long runId, String message) {}
}
