package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import vn.edu.fpt.beefcare.domain.*;

/**
 * FE-19 history of the review scenario: two published price versions, paid service periods for every scenario farm,
 * the SePay evidence and receipt of each payment, an unpaid request that expired, a newly registered farm waiting for its
 * first payment, and two bank transfers the Platform Manager still has to reconcile. Rows follow the confirmation of
 * SePayWebhookService (period start = previous end when contiguous, end = start plus whole years, receipt RC-yy-nnnnnn)
 * and SubscriptionLifecycleJob (service ACTIVE while the latest end is ahead, EXPIRED after it). Owners get the in-app
 * notices the jobs send, with the jobs' event keys so they are not sent twice.
 */
@Service
class ScenarioSubscriptionSeed {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /**
     * A paid period: start (day offset from as-of) and whole years. A renewal starts at the previous end and is paid 12 days
     * before it, unless {@code paidDay} is given: then it is paid that day and, when the service had already ended, starts
     * on the payment day (SePayWebhookService.confirm).
     */
    record Period(int startDay, int years, Integer paidDay) {
        Period(int startDay, int years) { this(startDay, years, null); }
    }
    record FarmPlan(String farm, List<Period> periods, boolean expiredRequest) {}

    static final List<FarmPlan> PLANS = List.of(
        // Renewal open: the current year ends about 25 days after as-of.
        new FarmPlan(ScenarioSeedService.DEMO_FARM, List.of(new Period(-705, 1), new Period(-340, 1)), true),
        // Renewal open: two years ending about 55 days after as-of.
        new FarmPlan(ScenarioExtraFarmsSeed.LUONG_SON, List.of(new Period(-675, 2)), false),
        // Renewed late: the first year ended 20 days before as-of and was renewed for two years 18 days before as-of.
        new FarmPlan(ScenarioExtraFarmsSeed.TRANG_BOM, List.of(new Period(-385, 1), new Period(0, 2, -18)), false),
        // Expired 35 days before as-of.
        new FarmPlan(ScenarioExtraFarmsSeed.DUC_TRONG, List.of(new Period(-400, 1)), false),
        // Expired 10 days before as-of.
        new FarmPlan(ScenarioExtraFarmsSeed.MOC_CHAU, List.of(new Period(-1105, 1), new Period(-740, 2)), false)
    );

    private final EntityManager em;
    private final FarmClock clock;
    private final AuditService audit;
    private final String bankCode, accountNumber, accountName, namespace, environment;

    ScenarioSubscriptionSeed(EntityManager em, FarmClock clock, AuditService audit,
                             @Value("${beefcare.sepay.bank-code:}") String bankCode,
                             @Value("${beefcare.sepay.account-number:}") String accountNumber,
                             @Value("${beefcare.sepay.account-name:}") String accountName,
                             @Value("${beefcare.sepay.account-namespace:LOCAL-MOCK}") String namespace,
                             @Value("${beefcare.sepay.environment:MOCK}") String environment) {
        this.em = em; this.clock = clock; this.audit = audit;
        this.bankCode = blank(bankCode, "VCB"); this.accountNumber = blank(accountNumber, "0000000000");
        this.accountName = blank(accountName, "BEEFCARE"); this.namespace = namespace; this.environment = environment.trim().toUpperCase(Locale.ROOT);
    }

    /** Writes the history once (when no price version exists yet), then validates it. */
    void ensure(Instant asOf, String pmEmail) {
        long prices = em.createQuery("select count(p) from PlanVersion p", Long.class).getSingleResult();
        if (prices == 0) create(asOf, account(pmEmail));
        validate();
    }

    private void create(Instant asOf, AppUser pm) {
        LocalDate today = clock.toFarmDate(asOf);
        PlanVersion first = price(pm, today.minusDays(800), "4800000", "9000000", "12900000");
        PlanVersion second = price(pm, today.minusDays(180), "5400000", "10200000", "14580000");
        for (FarmPlan plan : PLANS) {
            Farm farm = farm(plan.farm());
            AppUser owner = owner(farm);
            Subscription subscription = new Subscription(); subscription.setFarm(farm); subscription.setEntitlementStatus("PENDING");
            subscription.setPlanVersion(second); em.persist(subscription); em.flush();
            LocalDate start = null, end = null;
            for (Period period : plan.periods()) {
                boolean renewal = end != null;
                LocalDate paidDay = period.paidDay() == null ? null : today.plusDays(period.paidDay());
                start = !renewal ? today.plusDays(period.startDay()) : paidDay != null && paidDay.isAfter(end) ? paidDay : end;
                // The first period is bought the day before it starts; a renewal is paid 12 days before the current end.
                LocalDate requestDay = paidDay != null ? paidDay : start.minusDays(renewal ? 12 : 1);
                end = start.plusYears(period.years());
                Instant requested = requestDay.atTime(9, 30).atZone(clock.zone()).toInstant();
                Instant paid = requested.plus(Duration.ofMinutes(47));
                PlanVersion price = !requested.isBefore(second.getEffectiveAt()) ? second : first;
                Payment payment = request(subscription, owner, price, period.years(), requested);
                confirm(payment, subscription, farm, at(start), at(end), paid, owner);
            }
            subscription.setLatestEnd(at(end));
            boolean active = end.isAfter(today);
            subscription.setEntitlementStatus(active ? "ACTIVE" : "EXPIRED");
            farm.setServiceStatus(active ? "ACTIVE" : "EXPIRED");
            notices(farm, owner, subscription, today, end);
            if (plan.expiredRequest()) {
                // Renewal started six days before as-of and never paid: the request lapsed after 24 hours.
                Instant requested = today.minusDays(6).atTime(20, 15).atZone(clock.zone()).toInstant();
                Payment lapsed = request(subscription, owner, second, 1, requested);
                lapsed.setState("EXPIRED");
                audit.logAt(farm, null, "PAYMENT_EXPIRED", "Payment", lapsed.getId(), Map.of("quoteRef", lapsed.getQuoteRef()), lapsed.getExpiresAt());
                notify(owner, "Payment", lapsed.getId(), "Yêu cầu thanh toán đã hết hạn",
                    "Yêu cầu thanh toán " + lapsed.getQuoteRef() + " đã hết hạn. Bạn có thể tạo yêu cầu mới.", "PAYMENT_EXPIRED:" + lapsed.getId(), lapsed.getExpiresAt());
            }
        }
        newlyRegistered(second);
        em.flush();
    }

    /** Cam Lộ: registered, waiting for its first payment; a short transfer for its request waits for the PM. */
    private void newlyRegistered(PlanVersion price) {
        Farm farm = farm(ScenarioExtraFarmsSeed.CAM_LO);
        AppUser owner = owner(farm);
        farm.setServiceStatus("PENDING_PAYMENT");
        Subscription subscription = new Subscription(); subscription.setFarm(farm); subscription.setEntitlementStatus("PENDING");
        subscription.setPlanVersion(price); em.persist(subscription); em.flush();
        Instant now = clock.now();
        Payment pending = request(subscription, owner, price, 1, now.minus(Duration.ofHours(2)));
        evidence(null, pending.getQuoteRef(), new BigDecimal("5000000"), now.minus(Duration.ofMinutes(95)), "UNMATCHED",
            "Transfer amount does not match the requested amount", pending.getQuoteRef() + " PHAM THI THU CK GOI BEEFCARE");
        evidence(null, null, price.getPrice1y(), now.minus(Duration.ofDays(3)), "UNMATCHED",
            "No payment reference found", "CK TIEN GOI DICH VU TRAI BO");
    }

    void validate() {
        for (FarmPlan plan : PLANS) {
            Farm farm = farm(plan.farm());
            long paid = em.createQuery("select count(p) from Payment p where p.subscription.farm=:farm and upper(p.state)='PAID' and p.receiptCode is not null", Long.class)
                .setParameter("farm", farm).getSingleResult();
            if (paid < plan.periods().size()) throw new IllegalStateException("Scenario subscription history incomplete for " + plan.farm());
            long unmatchedEvidence = em.createQuery("select count(e) from BankTransferEvidence e where e.payment.subscription.farm=:farm and e.reviewStatus<>'ACCEPTED'", Long.class)
                .setParameter("farm", farm).getSingleResult();
            if (unmatchedEvidence != 0) throw new IllegalStateException("A paid scenario request has unaccepted evidence: " + plan.farm());
        }
        long overlapping = em.createQuery("select count(a) from Payment a, Payment b where a.subscription=b.subscription and a.id<b.id and upper(a.state)='PAID' and upper(b.state)='PAID' and a.purchasedStart<b.purchasedEnd and b.purchasedStart<a.purchasedEnd", Long.class).getSingleResult();
        if (overlapping != 0) throw new IllegalStateException("Scenario service periods overlap");
    }

    private PlanVersion price(AppUser pm, LocalDate effective, String oneYear, String twoYears, String threeYears) {
        PlanVersion p = new PlanVersion().price1y(new BigDecimal(oneYear)).price2y(new BigDecimal(twoYears)).price3y(new BigDecimal(threeYears))
            .terms("Giá đã gồm VAT. Một gói áp dụng cho một trang trại, không giới hạn số con và tài khoản thành viên.").effectiveAt(at(effective));
        Instant published = at(effective.minusDays(14)).plus(Duration.ofHours(10));
        p.setPublishedBy(pm); p.setPublishedAt(published); em.persist(p); em.flush();
        audit.logAt(null, pm, "PLAN_PRICE_PUBLISH", "PlanVersion", p.getId(), Map.of("price1y", p.getPrice1y(), "price2y", p.getPrice2y(),
            "price3y", p.getPrice3y(), "effectiveAt", p.getEffectiveAt(), "terms", p.getTerms()), published);
        return p;
    }

    private Payment request(Subscription subscription, AppUser owner, PlanVersion price, int years, Instant requested) {
        Payment p = new Payment();
        p.setQuoteRef("BC" + sha256(subscription.getFarm().getId() + ":" + requested).substring(0, 12).toUpperCase(Locale.ROOT));
        p.setDurationYears(years);
        p.setAmountVnd(years == 1 ? price.getPrice1y() : years == 2 ? price.getPrice2y() : price.getPrice3y());
        p.setState("PENDING"); p.setRequestedAt(requested); p.setExpiresAt(requested.plus(Duration.ofHours(24)));
        p.setSubscription(subscription); p.setRequestedBy(owner); p.setPriceVersion(price);
        p.setReceivingAccountNamespace(namespace); p.setReceivingEnvironment(environment); p.setReceivingAccount(accountNumber);
        p.setReceivingBankCode(bankCode); p.setReceivingAccountName(accountName);
        em.persist(p); em.flush();
        audit.logAt(subscription.getFarm(), owner, "PAYMENT_REQUEST", "Payment", p.getId(), Map.of("quoteRef", p.getQuoteRef(),
            "amountVnd", p.getAmountVnd(), "termYears", years), requested);
        return p;
    }

    private void confirm(Payment payment, Subscription subscription, Farm farm, Instant start, Instant end, Instant paid, AppUser owner) {
        payment.setState("PAID"); payment.setConfirmedAt(paid.plusSeconds(6)); payment.setConfirmationSource("SEPAY");
        payment.setPurchasedStart(start); payment.setPurchasedEnd(end);
        payment.setReceiptCode(String.format(Locale.ROOT, "RC-%02d-%06d", paid.atZone(clock.zone()).getYear() % 100, payment.getId()));
        BankTransferEvidence evidence = evidence(payment, payment.getQuoteRef(), payment.getAmountVnd(), paid, "ACCEPTED", null,
            payment.getQuoteRef() + " " + owner.getFullName().toUpperCase(Locale.ROOT) + " TT GOI " + payment.getDurationYears() + " NAM");
        audit.logAt(farm, null, "SEPAY_PAYMENT_PAID", "Payment", payment.getId(), Map.of("quoteRef", payment.getQuoteRef(), "amountVnd", payment.getAmountVnd(),
            "termYears", payment.getDurationYears(), "periodStart", start, "periodEnd", end, "receiptCode", payment.getReceiptCode()), payment.getConfirmedAt());
        audit.logAt(farm, null, "SEPAY_EVIDENCE", "BankTransferEvidence", evidence.getId(), Map.of("providerTxnId", evidence.getProviderTxnId(),
            "amount", evidence.getAmount(), "reviewStatus", "ACCEPTED", "quoteRef", payment.getQuoteRef()), payment.getConfirmedAt());
        notify(owner, "SUBSCRIPTION", farm.getId(), "Thanh toán gói dịch vụ đã được xác nhận",
            "Mã biên nhận " + payment.getReceiptCode() + ". Thời hạn mới kết thúc ngày " + end.atZone(clock.zone()).toLocalDate(), "PAYMENT_PAID:" + payment.getId(), payment.getConfirmedAt());
        em.flush();
    }

    private BankTransferEvidence evidence(Payment payment, String quoteRef, BigDecimal amount, Instant paid, String status, String reason, String content) {
        long txn = payment == null ? 81_500_000L + paid.getEpochSecond() % 400_000L : 71_200_000L + payment.getId();
        BankTransferEvidence e = new BankTransferEvidence();
        e.setProvider("SEPAY"); e.setEnvironment(environment); e.setAccountNamespace(namespace); e.setProviderTxnId(txn);
        e.setAmount(amount); e.setBankPaidAt(paid); e.setQuoteRef(quoteRef); e.setTransferDirection("IN"); e.setReceivingAccount(accountNumber);
        e.setTransferContent(content); e.setGateway(gateway(bankCode)); e.setReferenceCode(String.format("FT%s%06d", paid.atZone(clock.zone()).format(DateTimeFormatter.ofPattern("yyMMdd")), txn % 1_000_000));
        e.setProviderCode(null); e.setDescription("BankAPINotify " + content); e.setConflictingReferences(false);
        e.setDeliveryOutcome("STORED"); e.setAuthOutcome("VERIFIED"); e.setFirstReceivedAt(paid.plusSeconds(4)); e.setDeliveryAttempts(1);
        e.setReviewStatus(status); e.setReviewReason(reason); e.setLockedForReturn(false); e.setPayment(payment);
        e.setPayloadHash(sha256(namespace + ":" + txn)); em.persist(e); em.flush();
        if (payment == null) reconciliationNotices(e);
        if (payment == null) audit.logAt(null, null, "SEPAY_EVIDENCE", "BankTransferEvidence", e.getId(), Map.of("providerTxnId", txn, "amount", amount,
            "reviewStatus", status, "quoteRef", quoteRef == null ? "" : quoteRef, "reason", reason == null ? "" : reason), e.getFirstReceivedAt());
        return e;
    }

    /** ReconciliationNoticeService: every active Platform Manager is told about evidence that needs manual reconciliation. */
    private void reconciliationNotices(BankTransferEvidence evidence) {
        String summary = "Giao dịch " + evidence.getProviderTxnId() + " – " + evidence.getAmount() + " VND: " + evidence.getReviewReason();
        for (AppUser pm : em.createQuery("select p.user from PlatformStaffAccess p where upper(p.role)='PM' and upper(p.status)='ACTIVE' order by p.id", AppUser.class).getResultList()) {
            Notification n = new Notification(); n.setRecipient(pm); n.setCategory("reconciliation"); n.setTargetType("BANK_TRANSFER_EVIDENCE");
            n.setTargetId(evidence.getId()); n.setTitle("Chứng từ ngân hàng cần đối soát"); n.setSummary(summary.length() > 500 ? summary.substring(0, 500) : summary);
            n.setEventKey("EVIDENCE_REVIEW:" + evidence.getId()); n.setCreatedTime(evidence.getFirstReceivedAt()); em.persist(n);
        }
    }

    /** The renewal and expiry notices of SubscriptionNoticeJob / SubscriptionLifecycleJob that fell before as-of. */
    private void notices(Farm farm, AppUser owner, Subscription subscription, LocalDate today, LocalDate end) {
        String latest = subscription.getLatestEnd().toString();
        if (!end.isAfter(today)) {
            notify(owner, "Farm", farm.getId(), "Thời hạn dịch vụ đã hết",
                "Gói dịch vụ của trang trại đã hết hạn. Hãy gia hạn để tiếp tục sử dụng đầy đủ chức năng.", "SUBSCRIPTION_EXPIRED:" + farm.getId() + ":" + latest, at(end));
            return;
        }
        if (!end.minusDays(90).isAfter(today)) notify(owner, "SUBSCRIPTION", farm.getId(), "Đã mở gia hạn gói dịch vụ",
            "Trang trại " + farm.getName() + " đã có thể gia hạn. Thời hạn hiện tại kết thúc ngày " + DATE.format(end) + ".",
            "SUBSCRIPTION_NOTICE:RENEWAL_OPEN:" + farm.getId() + ":" + latest, at(end.minusDays(90)).plus(Duration.ofHours(7)));
        if (!end.minusDays(30).isAfter(today)) notify(owner, "SUBSCRIPTION", farm.getId(), "Gói dịch vụ sắp hết hạn",
            "Gói dịch vụ của trang trại " + farm.getName() + " sẽ hết hạn sau 30 ngày, vào ngày " + DATE.format(end) + ".",
            "SUBSCRIPTION_NOTICE:EXPIRING_30:" + farm.getId() + ":" + latest, at(end.minusDays(30)).plus(Duration.ofHours(7)));
    }

    private void notify(AppUser recipient, String targetType, Long targetId, String title, String summary, String eventKey, Instant at) {
        Notification n = new Notification(); n.setRecipient(recipient); n.setCategory("subscription"); n.setTargetType(targetType); n.setTargetId(targetId);
        n.setTitle(title); n.setSummary(summary); n.setEventKey(eventKey); n.setCreatedTime(at);
        if (at.isBefore(clock.now().minus(Duration.ofDays(3)))) n.setReadTime(at.plus(Duration.ofHours(5)));
        em.persist(n);
    }

    private Instant at(LocalDate date) { return date.atStartOfDay(clock.zone()).toInstant(); }

    private Farm farm(String name) {
        return em.createQuery("select f from Farm f where f.name=:name", Farm.class).setParameter("name", name).getResultStream().findFirst()
            .orElseThrow(() -> new IllegalStateException("Scenario farm missing: " + name));
    }

    private AppUser owner(Farm farm) {
        return em.createQuery("select m.user from FarmMembership m where m.farm=:farm and m.role='OWNER' and m.status='ACTIVE'", AppUser.class)
            .setParameter("farm", farm).getSingleResult();
    }

    private AppUser account(String email) {
        return em.createQuery("select a from AppUser a where lower(a.email)=:email", AppUser.class).setParameter("email", email.toLowerCase(Locale.ROOT))
            .getResultStream().findFirst().orElseThrow(() -> new IllegalStateException("Scenario account missing: " + email));
    }

    private static String gateway(String code) {
        return switch (code.toUpperCase(Locale.ROOT)) {
            case "VCB" -> "Vietcombank"; case "TCB" -> "Techcombank"; case "MB", "MBB" -> "MBBank"; case "ACB" -> "ACB";
            case "BIDV" -> "BIDV"; case "VTB", "ICB" -> "VietinBank"; case "TPB" -> "TPBank"; default -> code;
        };
    }

    private static String blank(String value, String fallback) { return value == null || value.isBlank() ? fallback : value.trim(); }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
