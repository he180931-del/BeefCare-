package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.EntryType;
import vn.edu.fpt.beefcare.domain.enumeration.EntryVoucherStatus;
import vn.edu.fpt.beefcare.domain.enumeration.ExitType;
import vn.edu.fpt.beefcare.domain.enumeration.ExitVoucherStatus;
import vn.edu.fpt.beefcare.domain.enumeration.PaymentDirection;
import vn.edu.fpt.beefcare.domain.enumeration.PaymentMethod;
import vn.edu.fpt.beefcare.domain.enumeration.PaymentRecordStatus;

/**
 * Payments and collections of the review scenario, so the farm cash flow (FE-15) and the paid / outstanding amounts of
 * vouchers have real sources. The rows follow {@link VoucherPaymentService}: a payment is dated between its voucher and
 * as-of, never exceeds what is outstanding, and the cached amount paid / collected equals the sum of RECORDED rows.
 * Some debts are left open on purpose: a quarter of the latest purchase, half of the last sale and the newest feed
 * receipt. Transfers carry a bank reference; cash has none.
 */
final class ScenarioPaymentSeed {
    private final EntityManager em;

    ScenarioPaymentSeed(EntityManager em) { this.em = em; }

    /** Records the scenario payments once (also for a ledger seeded before payments existed); returns true when it wrote them. */
    boolean ensure(Farm farm, AppUser owner, Instant asOf, FarmClock clock) {
        long existing = em.createQuery("select count(p) from VoucherPayment p where p.farm=:farm", Long.class).setParameter("farm", farm).getSingleResult();
        boolean created = existing == 0;
        if (created) create(farm, owner, asOf, clock);
        validate(farm);
        return created;
    }

    private void create(Farm farm, AppUser owner, Instant asOf, FarmClock clock) {
        LocalDate today = clock.toFarmDate(asOf);
        List<HerdEntryVoucher> purchases = em.createQuery("select v from HerdEntryVoucher v where v.farm=:farm and v.entryType=:purchase and v.status=:posted order by v.entryDate, v.id", HerdEntryVoucher.class)
            .setParameter("farm", farm).setParameter("purchase", EntryType.PURCHASE).setParameter("posted", EntryVoucherStatus.POSTED).getResultList();
        HerdEntryVoucher latest = purchases.isEmpty() ? null : purchases.get(purchases.size() - 1);
        for (HerdEntryVoucher v : purchases) {
            long total = v.getTotalPayable();
            if (total <= 0) continue;
            if (v == latest) {
                // The latest purchase: half on delivery, a quarter two weeks before as-of, a quarter still owed.
                pay(farm, owner, asOf, v, null, null, total / 2, v.getEntryDate(), PaymentMethod.BANK_TRANSFER, "Thanh toán đợt 1 khi nhận bò");
                pay(farm, owner, asOf, v, null, null, total / 4, latest(v.getEntryDate(), today.minusDays(15)), PaymentMethod.BANK_TRANSFER, "Thanh toán đợt 2");
            } else {
                pay(farm, owner, asOf, v, null, null, total, v.getEntryDate(), PaymentMethod.BANK_TRANSFER, "Thanh toán đủ khi nhận bò");
            }
            v.setAmountPaid(sum("entryVoucher", v.getId()));
        }

        List<HerdExitVoucher> exits = em.createQuery("select v from HerdExitVoucher v where v.farm=:farm and v.status=:confirmed order by v.exitDate, v.id", HerdExitVoucher.class)
            .setParameter("farm", farm).setParameter("confirmed", ExitVoucherStatus.CONFIRMED).getResultList();
        HerdExitVoucher lastSale = exits.stream().filter(v -> v.getExitType() == ExitType.SALE).reduce((first, second) -> second).orElse(null);
        for (HerdExitVoucher v : exits) {
            long total = v.getTotalReceivable();
            if (total <= 0) continue;
            boolean sale = v.getExitType() == ExitType.SALE;
            pay(farm, owner, asOf, null, v, null, v == lastSale ? total / 2 : total, earliest(v.getExitDate().plusDays(2), today),
                sale ? PaymentMethod.BANK_TRANSFER : PaymentMethod.CASH, v == lastSale ? "Thu trước 50%, phần còn lại thu khi đối chiếu cân" : sale ? "Thu tiền bán bò" : "Thu tiền mặt bò loại thải");
            v.setAmountCollected(sum("exitVoucher", v.getId()));
        }

        List<FeedReceipt> receipts = em.createQuery("select r from FeedReceipt r where r.farm=:farm and upper(r.status)='POSTED' order by r.receiptDate, r.id", FeedReceipt.class)
            .setParameter("farm", farm).getResultList();
        for (int i = 0; i < receipts.size() - 1; i++) { // the newest receipt stays unpaid
            FeedReceipt r = receipts.get(i);
            if (r.getTotalPayable() == null || r.getTotalPayable() <= 0) continue;
            pay(farm, owner, asOf, null, null, r, r.getTotalPayable(), earliest(r.getReceiptDate().plusDays(7), today), PaymentMethod.BANK_TRANSFER, "Thanh toán tiền thức ăn theo phiếu giao hàng");
            r.setPaymentRevision(r.getPaymentRevision() + 1);
        }
        em.flush();
    }

    void validate(Farm farm) {
        long payments = em.createQuery("select count(p) from VoucherPayment p where p.farm=:farm and p.status=:recorded", Long.class)
            .setParameter("farm", farm).setParameter("recorded", PaymentRecordStatus.RECORDED).getSingleResult();
        if (payments < 20) throw new IllegalStateException("Scenario payments missing: expected at least 20, got " + payments);
        for (HerdEntryVoucher v : em.createQuery("select v from HerdEntryVoucher v where v.farm=:farm", HerdEntryVoucher.class).setParameter("farm", farm).getResultList()) {
            long paid = sum("entryVoucher", v.getId());
            if (paid != v.getAmountPaid() || paid > v.getTotalPayable()) throw new IllegalStateException("Scenario entry payments do not match " + v.getCode());
        }
        for (HerdExitVoucher v : em.createQuery("select v from HerdExitVoucher v where v.farm=:farm", HerdExitVoucher.class).setParameter("farm", farm).getResultList()) {
            long collected = sum("exitVoucher", v.getId());
            if (collected != v.getAmountCollected() || collected > v.getTotalReceivable()) throw new IllegalStateException("Scenario collections do not match " + v.getCode());
        }
        Long misdated = em.createQuery("select count(p) from VoucherPayment p left join p.entryVoucher e left join p.exitVoucher x left join p.feedReceipt r where p.farm=:farm and p.status=:recorded and ((e is not null and p.paymentDate < e.entryDate) or (x is not null and p.paymentDate < x.exitDate) or (r is not null and p.paymentDate < r.receiptDate))", Long.class)
            .setParameter("farm", farm).setParameter("recorded", PaymentRecordStatus.RECORDED).getSingleResult();
        if (misdated != 0) throw new IllegalStateException("Scenario payment dated before its voucher");
    }

    private void pay(Farm farm, AppUser owner, Instant asOf, HerdEntryVoucher entry, HerdExitVoucher exit, FeedReceipt receipt, long amount, LocalDate date, PaymentMethod method, String note) {
        VoucherPayment p = new VoucherPayment();
        p.setFarm(farm);
        p.setEntryVoucher(entry);
        p.setExitVoucher(exit);
        p.setFeedReceipt(receipt);
        p.setDirection(exit != null ? PaymentDirection.COLLECT : PaymentDirection.PAY);
        p.setPaymentDate(date);
        p.setAmount(amount);
        p.setMethod(method);
        Long voucherId = entry != null ? entry.getId() : exit != null ? exit.getId() : receipt.getId();
        // A bank transfer reference as printed on the statement: FT + yyMMdd + a sequence.
        p.setReference(method == PaymentMethod.BANK_TRANSFER ? String.format("FT%02d%02d%02d%06d", date.getYear() % 100, date.getMonthValue(), date.getDayOfMonth(), 400000 + (voucherId % 600000)) : null);
        p.setNote(note);
        p.setStatus(PaymentRecordStatus.RECORDED);
        p.setRecordedBy(owner);
        p.setRecordedAt(asOf);
        em.persist(p);
        em.flush();
    }

    private long sum(String voucherField, Long voucherId) {
        return em.createQuery("select coalesce(sum(p.amount), 0L) from VoucherPayment p where p." + voucherField + ".id=:id and p.status=:recorded", Long.class)
            .setParameter("id", voucherId).setParameter("recorded", PaymentRecordStatus.RECORDED).getSingleResult();
    }

    private static LocalDate earliest(LocalDate a, LocalDate b) { return a.isAfter(b) ? b : a; }

    private static LocalDate latest(LocalDate a, LocalDate b) { return a.isAfter(b) ? a : b; }
}
