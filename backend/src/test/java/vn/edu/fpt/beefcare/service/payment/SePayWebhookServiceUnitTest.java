package vn.edu.fpt.beefcare.service.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.BankEvidenceJob;
import vn.edu.fpt.beefcare.domain.BankTransferEvidence;
import vn.edu.fpt.beefcare.domain.EvidenceReview;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.FarmMembership;
import vn.edu.fpt.beefcare.domain.Payment;
import vn.edu.fpt.beefcare.domain.SePayWebhookRejection;
import vn.edu.fpt.beefcare.domain.Subscription;
import vn.edu.fpt.beefcare.domain.enumeration.PlatformRole;
import vn.edu.fpt.beefcare.repository.BankEvidenceJobRepository;
import vn.edu.fpt.beefcare.repository.BankTransferEvidenceRepository;
import vn.edu.fpt.beefcare.repository.EvidenceReviewRepository;
import vn.edu.fpt.beefcare.repository.FarmMembershipRepository;
import vn.edu.fpt.beefcare.repository.FarmRepository;
import vn.edu.fpt.beefcare.repository.ManualFinanceRecordRepository;
import vn.edu.fpt.beefcare.repository.PaymentRepository;
import vn.edu.fpt.beefcare.repository.SePayWebhookRejectionRepository;
import vn.edu.fpt.beefcare.repository.SubscriptionRepository;
import vn.edu.fpt.beefcare.service.AuditService;
import vn.edu.fpt.beefcare.service.DomainException;
import vn.edu.fpt.beefcare.service.FarmClock;
import vn.edu.fpt.beefcare.service.MailService;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.NotificationService;
import vn.edu.fpt.beefcare.service.PlatformAccessService;
import vn.edu.fpt.beefcare.service.PlatformContext;
import vn.edu.fpt.beefcare.service.payment.SePayWebhookService.EvidenceDTO;
import vn.edu.fpt.beefcare.service.payment.SePayWebhookService.ReviewCommand;
import vn.edu.fpt.beefcare.service.payment.SePayWebhookService.WebhookResult;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE19-03 {@link SePayWebhookService#review} (PM
 * reconciliation decision), UC-FE19-05 {@link SePayWebhookService#receive} (SePay webhook) and JOB-06
 * {@link SePayWebhookService#processDueEvidence} (automatic matching of stored evidence). Repositories, the signature
 * verifier and the transaction manager are mocks; the transaction template therefore runs its callback directly. The farm
 * clock is fixed per test; business dates are UTC+7. Every test method is one UTCID column of the DucNV Report 5.1 workbook.
 */
@ExtendWith(MockitoExtension.class)
class SePayWebhookServiceUnitTest {

    private static final ZoneOffset VN = ZoneOffset.ofHours(7);
    private static final long FARM_ID = 301L;
    private static final long PAYMENT_ID = 900L;
    private static final long EVIDENCE_ID = 41L;
    private static final String CODE = "BC1A2B3C4D5E6F";

    @Mock SePaySignatureVerifier signatures;
    @Mock SePayTransactionLookupClient lookupClient;
    @Mock PaymentRepository payments;
    @Mock ManualFinanceRecordRepository manualFinanceRecords;
    @Mock SubscriptionRepository subscriptions;
    @Mock FarmRepository farms;
    @Mock FarmMembershipRepository memberships;
    @Mock BankTransferEvidenceRepository evidenceRepository;
    @Mock BankEvidenceJobRepository processingJobs;
    @Mock SePayWebhookRejectionRepository rejectedDeliveries;
    @Mock MailService mail;
    @Mock EvidenceReviewRepository reviews;
    @Mock AuditService audit;
    @Mock NotificationService notifications;
    @Mock ReconciliationNoticeService reconciliationNotices;
    @Mock PlatformAccessService platformAccess;
    @Mock PlatformTransactionManager transactionManager;

    private AppUser pm;
    private AppUser owner;
    private Farm farm;
    private Subscription subscription;
    private Payment payment;
    private BankTransferEvidence evidence;
    private PaymentRepository.RequestFarm requestFarm;

    @BeforeEach
    void setUp() {
        pm = new AppUser();
        pm.setId(5L);
        pm.setFullName("Platform Manager");
        owner = new AppUser();
        owner.setId(11L);
        farm = new Farm();
        farm.setId(FARM_ID);
        farm.setName("Trai Ba Vi");
        farm.setServiceStatus("PENDING_PAYMENT");
        subscription = new Subscription();
        subscription.setId(55L);
        subscription.setFarm(farm);
        requestFarm = requestFarm(PAYMENT_ID, FARM_ID);
    }

    private SePayWebhookService service(Instant now) {
        return service(now, "0123456789");
    }

    private SePayWebhookService service(Instant now, String receivingAccount) {
        return new SePayWebhookService(signatures, lookupClient, new ObjectMapper(), payments, manualFinanceRecords, subscriptions, farms,
            memberships, evidenceRepository, processingJobs, rejectedDeliveries, mail, reviews, audit, notifications, reconciliationNotices,
            platformAccess, new FarmClock(Clock.fixed(now, ZoneOffset.UTC)), "MOCK", "LOCAL-MOCK", receivingAccount, transactionManager);
    }

    private static Instant vn(int year, int month, int day, int hour, int minute) {
        return LocalDateTime.of(year, month, day, hour, minute).toInstant(VN);
    }

    private static PaymentRepository.RequestFarm requestFarm(long id, long farmId) {
        PaymentRepository.RequestFarm row = mock(PaymentRepository.RequestFarm.class);
        lenient().when(row.getId()).thenReturn(id);
        lenient().when(row.getFarmId()).thenReturn(farmId);
        return row;
    }

    /** A 1-year request of 1,200,000 VND open for 24 hours from {@code requested}, to the configured MOCK account. */
    private Payment pendingRequest(Instant requested) {
        Payment request = new Payment();
        request.setId(PAYMENT_ID);
        request.setQuoteRef(CODE);
        request.setState("PENDING");
        request.setDurationYears(1);
        request.setAmountVnd(BigDecimal.valueOf(1_200_000));
        request.setRequestedAt(requested);
        request.setExpiresAt(requested.plus(Duration.ofHours(24)));
        request.setReceivingEnvironment("MOCK");
        request.setReceivingAccountNamespace("LOCAL-MOCK");
        request.setReceivingAccount("0123456789");
        return request;
    }

    /** Incoming SePay transfer of 1,200,000 VND to the configured account, stored with the given review status. */
    private BankTransferEvidence storedTransfer(Instant bankPaidAt, String reviewStatus, String quoteRef) {
        BankTransferEvidence stored = new BankTransferEvidence();
        stored.setId(EVIDENCE_ID);
        stored.setVersion(3L);
        stored.setProvider("SEPAY");
        stored.setEnvironment("MOCK");
        stored.setAccountNamespace("LOCAL-MOCK");
        stored.setProviderTxnId(7_001L);
        stored.setAmount(BigDecimal.valueOf(1_200_000));
        stored.setBankPaidAt(bankPaidAt);
        stored.setTransferDirection("IN");
        stored.setReceivingAccount("0123 456 789");
        stored.setReviewStatus(reviewStatus);
        stored.setQuoteRef(quoteRef);
        return stored;
    }

    /** The farm, its subscription, the request and its active Owner can be locked and read. */
    private void requestOfTheFarmCanBeLocked() {
        lenient().when(farms.lockById(FARM_ID)).thenReturn(Optional.of(farm));
        lenient().when(subscriptions.lockByFarmId(FARM_ID)).thenReturn(Optional.of(subscription));
        lenient().when(payments.lockById(PAYMENT_ID)).thenReturn(Optional.of(payment));
        FarmMembership ownerRow = new FarmMembership();
        ownerRow.setUser(owner);
        lenient().when(memberships.findFirstByFarmIdAndRoleIgnoreCaseAndStatusIgnoreCase(FARM_ID, "OWNER", "ACTIVE")).thenReturn(Optional.of(ownerRow));
    }

    // ================================================================== UC-FE19-03 review()

    @Nested
    class Review {

        private final Instant now = vn(2026, 11, 26, 10, 0);
        private final Instant requested = vn(2026, 11, 25, 9, 0);

        @BeforeEach
        void evidenceUnderReview() {
            lenient().when(platformAccess.requireRole(PlatformRole.PM)).thenReturn(new PlatformContext(pm, null, PlatformRole.PM));
            evidence = storedTransfer(requested.plus(Duration.ofHours(2)), "NEEDS_REVIEW", "BC1A2B3C4D5E6X");
            payment = pendingRequest(requested);
            lenient().when(evidenceRepository.lockById(EVIDENCE_ID)).thenReturn(Optional.of(evidence));
            lenient().when(evidenceRepository.saveAndFlush(any(BankTransferEvidence.class))).thenAnswer(call -> call.getArgument(0));
            lenient().when(reviews.saveAndFlush(any(EvidenceReview.class))).thenAnswer(call -> {
                EvidenceReview review = call.getArgument(0);
                review.setId(77L);
                return review;
            });
        }

        private void acceptable() {
            lenient().when(payments.findRequestFarmById(PAYMENT_ID)).thenReturn(Optional.of(requestFarm));
            requestOfTheFarmCanBeLocked();
        }

        private ReviewCommand accept(Long paymentId) {
            return new ReviewCommand("ACCEPT", paymentId, "Khach ghi sai ma, doi chieu sao ke", 3L);
        }

        private EvidenceReview savedReview() {
            ArgumentCaptor<EvidenceReview> review = ArgumentCaptor.forClass(EvidenceReview.class);
            verify(reviews).saveAndFlush(review.capture());
            return review.getValue();
        }

        private void assertRefused(ReviewCommand command, String code, HttpStatus status, String key, String value) {
            assertThatThrownBy(() -> service(now).review(EVIDENCE_ID, command)).isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(code);
                assertThat(error.getStatus()).isEqualTo(status);
                assertThat(error.getParams()).containsEntry(key, value);
            });
            verify(payments, never()).saveAndFlush(any());
            verify(reviews, never()).saveAndFlush(any());
            verify(evidenceRepository, never()).saveAndFlush(any());
            verifyNoInteractions(audit, notifications, mail);
            assertThat(payment.getState()).isEqualTo("PENDING");
        }

        @Test
        void review_UTCID01_acceptingAChosenRequestMakesItPaidByThePmWithAPeriodReceiptReviewAuditAndOwnerNotice() {
            acceptable();

            EvidenceDTO dto = service(now).review(EVIDENCE_ID, accept(PAYMENT_ID));

            assertThat(dto.reviewStatus()).isEqualTo("ACCEPTED");
            assertThat(dto.paymentId()).isEqualTo(PAYMENT_ID);
            assertThat(payment.getState()).isEqualTo("PAID");
            assertThat(payment.getConfirmationSource()).isEqualTo("PM");
            assertThat(payment.getConfirmedAt()).isEqualTo(now);
            assertThat(payment.getPurchasedStart()).isEqualTo(now);
            assertThat(payment.getPurchasedEnd()).isEqualTo(vn(2027, 11, 26, 10, 0));
            assertThat(payment.getReceiptCode()).isEqualTo("RC-26-000900");
            assertThat(subscription.getLatestEnd()).isEqualTo(vn(2027, 11, 26, 10, 0));
            assertThat(subscription.getEntitlementStatus()).isEqualTo("ACTIVE");
            assertThat(farm.getServiceStatus()).isEqualTo("ACTIVE");
            EvidenceReview review = savedReview();
            assertThat(review.getDecision()).isEqualTo("ACCEPT");
            assertThat(review.getPmUser()).isSameAs(pm);
            assertThat(review.getRelatedPayment()).isSameAs(payment);
            assertThat(review.getReviewedAt()).isEqualTo(now);
            verify(audit).logAt(eq(farm), eq(pm), eq("PM_ACCEPT_PAYMENT_PAID"), eq("Payment"), eq(PAYMENT_ID), any(), eq(now));
            verify(audit).logAt(eq(farm), eq(pm), eq("PM_ACCEPT_EVIDENCE"), eq("BankTransferEvidence"), eq(EVIDENCE_ID), any(), eq(now));
            verify(audit).logAt(farm, pm, "EVIDENCE_REVIEW", "EvidenceReview", 77L, Map.of(
                "decision", "ACCEPT", "evidenceId", EVIDENCE_ID, "paymentId", PAYMENT_ID, "relatedPaymentId", PAYMENT_ID,
                "reason", "Khach ghi sai ma, doi chieu sao ke"), now);
            verify(notifications).notify(owner, "subscription", "SUBSCRIPTION", FARM_ID, "Thanh toán gói dịch vụ đã được xác nhận",
                "Mã biên nhận RC-26-000900. Thời hạn mới kết thúc ngày 2027-11-26", "PAYMENT_PAID:900");
            verify(mail).queuePaymentReceipt(payment, owner);
        }

        @Test
        void review_UTCID02_anExactCodeWithSpacesFundsItsRequestWithoutAChosenRequest() {
            acceptable();
            evidence.setQuoteRef(" " + CODE + " ");
            when(payments.findRequestFarmsByQuoteRef(CODE)).thenReturn(List.of(requestFarm));

            EvidenceDTO dto = service(now).review(EVIDENCE_ID, new ReviewCommand(" accept ", null, "Dung ma thanh toan", 3L));

            assertThat(dto.paymentId()).isEqualTo(PAYMENT_ID);
            assertThat(payment.getState()).isEqualTo("PAID");
            verify(payments, never()).findRequestFarmById(anyLong());
        }

        @Test
        void review_UTCID03_aRenewalAcceptedBeforeTheCurrentEndStartsAtThatEndAndKeepsTheAnniversary() {
            acceptable();
            Instant confirmation = vn(2027, 2, 1, 9, 0);
            payment.setRequestedAt(confirmation.minus(Duration.ofHours(20)));
            payment.setExpiresAt(confirmation.plus(Duration.ofHours(4)));
            evidence.setBankPaidAt(confirmation.minus(Duration.ofHours(10)));
            subscription.setLatestEnd(vn(2027, 3, 15, 0, 0));
            Payment period = new Payment();
            period.setPurchasedStart(vn(2026, 3, 15, 0, 0));
            period.setPurchasedEnd(vn(2027, 3, 15, 0, 0));
            when(payments.findPaidPeriods(55L)).thenReturn(List.of(period));

            service(confirmation).review(EVIDENCE_ID, accept(PAYMENT_ID));

            assertThat(payment.getPurchasedStart()).isEqualTo(vn(2027, 3, 15, 0, 0));
            assertThat(payment.getPurchasedEnd()).isEqualTo(vn(2028, 3, 15, 0, 0));
            assertThat(subscription.getLatestEnd()).isEqualTo(vn(2028, 3, 15, 0, 0));
        }

        @Test
        void review_UTCID04_holdStoresTheTrimmedThousandCharacterReasonOneReviewRowAndAnAuditWithoutTouchingPayments() {
            String reason = "R".repeat(1000);

            EvidenceDTO dto = service(now).review(EVIDENCE_ID, new ReviewCommand("hold", null, "  " + reason + "  ", 3L));

            assertThat(dto.reviewStatus()).isEqualTo("HOLD");
            assertThat(dto.reviewReason()).isEqualTo(reason);
            assertThat(dto.paymentId()).isNull();
            EvidenceReview review = savedReview();
            assertThat(review.getDecision()).isEqualTo("HOLD");
            assertThat(review.getRelatedPayment()).isNull();
            verify(evidenceRepository).saveAndFlush(evidence);
            verify(audit).logAt(isNull(), eq(pm), eq("EVIDENCE_REVIEW"), eq("EvidenceReview"), eq(77L), eq(Map.of(
                "decision", "HOLD", "evidenceId", EVIDENCE_ID, "paymentId", 0L, "relatedPaymentId", 0L, "reason", reason)), eq(now));
            verifyNoInteractions(payments, subscriptions, farms, notifications, mail);
        }

        @Test
        void review_UTCID05_rejectKeepsTheConsideredRequestOnTheReviewRowAndLeavesItPending() {
            when(payments.findById(PAYMENT_ID)).thenReturn(Optional.of(payment));

            EvidenceDTO dto = service(now).review(EVIDENCE_ID, new ReviewCommand("REJECT", PAYMENT_ID, "Khong phai tien goi dich vu", 3L));

            assertThat(dto.reviewStatus()).isEqualTo("REJECTED");
            assertThat(dto.paymentId()).isNull();
            assertThat(savedReview().getRelatedPayment()).isSameAs(payment);
            assertThat(payment.getState()).isEqualTo("PENDING");
            verify(audit).logAt(isNull(), eq(pm), eq("EVIDENCE_REVIEW"), eq("EvidenceReview"), eq(77L), eq(Map.of(
                "decision", "REJECT", "evidenceId", EVIDENCE_ID, "paymentId", 0L, "relatedPaymentId", PAYMENT_ID,
                "reason", "Khong phai tien goi dich vu")), eq(now));
        }

        @Test
        void review_UTCID06_aBlankDecisionGetsMsgCom06() {
            assertRefused(new ReviewCommand(" ", null, "Ly do", 3L), MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "field", "decision");
        }

        @Test
        void review_UTCID07_anUnknownDecisionGetsMsgCom10() {
            assertRefused(new ReviewCommand("APPROVE", null, "Ly do", 3L), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "field", "decision");
        }

        @Test
        void review_UTCID08_aReasonOfOneThousandAndOneCharactersGetsMsgCom10() {
            assertRefused(new ReviewCommand("REJECT", null, "R".repeat(1001), 3L), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "field", "reason");
        }

        @Test
        void review_UTCID09_anOutdatedVersionGetsMsgCom05() {
            assertRefused(new ReviewCommand("HOLD", null, "Ly do", 2L), MessageCodes.COM_05, HttpStatus.CONFLICT, "field", "version");
        }

        @Test
        void review_UTCID10_evidenceLockedForReturnGetsMsgFe1911() {
            evidence.setLockedForReturn(true);

            assertRefused(accept(PAYMENT_ID), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "LOCKED_FOR_RETURN");
        }

        @Test
        void review_UTCID11_evidenceAlreadyAllocatedToARequestGetsMsgFe1911() {
            evidence.setPayment(pendingRequest(requested));

            assertRefused(new ReviewCommand("HOLD", null, "Ly do", 3L), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "EVIDENCE_ALLOCATED");
        }

        @Test
        void review_UTCID12_aMistypedCodeWithoutAChosenRequestGetsMsgFe1911NoCandidate() {
            when(payments.findRequestFarmsByQuoteRef("BC1A2B3C4D5E6X")).thenReturn(List.of());

            assertRefused(accept(null), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "NO_CANDIDATE");
        }

        @Test
        void review_UTCID13_anExactCodeOfAnotherFarmCannotFundTheChosenRequest() {
            acceptable();
            evidence.setQuoteRef("BC9Z9Z9Z9Z9Z9Z");
            PaymentRepository.RequestFarm otherFarm = requestFarm(901L, 777L);
            when(payments.findRequestFarmsByQuoteRef("BC9Z9Z9Z9Z9Z9Z")).thenReturn(List.of(otherFarm));

            assertRefused(accept(PAYMENT_ID), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "OTHER_FARM");
            verify(farms, never()).lockById(anyLong());
        }

        @Test
        void review_UTCID14_aTransferOneDongShortOfTheRequestGetsMsgFe1911AmountMismatch() {
            acceptable();
            evidence.setAmount(BigDecimal.valueOf(1_199_999));

            assertRefused(accept(PAYMENT_ID), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "AMOUNT_MISMATCH");
        }

        @Test
        void review_UTCID15_onlyAnActivePlatformManagerCanReviewEvidence() {
            when(platformAccess.requireRole(PlatformRole.PM)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));

            assertThatThrownBy(() -> service(now).review(EVIDENCE_ID, accept(PAYMENT_ID))).isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_01);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
            });
            verifyNoInteractions(evidenceRepository, payments, reviews, audit);
        }

        @Test
        void review_UTCID16_aMissingVersionGetsMsgCom06BeforeTheEvidenceIsLocked() {
            assertRefused(new ReviewCommand("HOLD", null, "Ly do", null), MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "field", "version");
            verify(evidenceRepository, never()).lockById(anyLong());
        }

        @Test
        void review_UTCID17_unknownEvidenceGetsMsgCom08() {
            when(evidenceRepository.lockById(EVIDENCE_ID)).thenReturn(Optional.empty());

            assertRefused(new ReviewCommand("HOLD", null, "Ly do", 3L), MessageCodes.COM_08, HttpStatus.NOT_FOUND, "field", "evidenceId");
        }

        @Test
        void review_UTCID18_evidenceAlreadyAcceptedWithoutARequestGetsMsgFe1911() {
            evidence.setReviewStatus("ACCEPTED");

            assertRefused(new ReviewCommand("REJECT", null, "Ly do", 3L), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "EVIDENCE_ALLOCATED");
        }

        @Test
        void review_UTCID19_evidenceWhoseStatusIsLockedForReturnGetsMsgFe1911() {
            evidence.setReviewStatus("LOCKED_FOR_RETURN");

            assertRefused(new ReviewCommand("HOLD", null, "Ly do", 3L), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "LOCKED_FOR_RETURN");
        }

        @Test
        void review_UTCID20_anUnknownChosenRequestGetsMsgCom08() {
            when(payments.findRequestFarmById(999L)).thenReturn(Optional.empty());

            assertRefused(accept(999L), MessageCodes.COM_08, HttpStatus.NOT_FOUND, "field", "paymentId");
            verify(farms, never()).lockById(anyLong());
        }

        @Test
        void review_UTCID21_anOutgoingTransferCannotBeAcceptedAndGetsMsgFe1911() {
            acceptable();
            evidence.setTransferDirection("OUT");

            assertRefused(accept(PAYMENT_ID), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "OUTGOING");
            verify(farms, never()).lockById(anyLong());
        }

        @Test
        void review_UTCID22_aRequestThatIsAlreadyPaidGetsMsgFe1911RequestNotPending() {
            acceptable();
            payment.setState("PAID");

            assertThatThrownBy(() -> service(now).review(EVIDENCE_ID, accept(PAYMENT_ID))).isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.FE19_11);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(error.getParams()).containsEntry("reason", "REQUEST_NOT_PENDING");
            });
            assertThat(payment.getState()).isEqualTo("PAID");
            assertThat(payment.getConfirmationSource()).isNull();
            verify(reviews, never()).saveAndFlush(any());
            verifyNoInteractions(audit, notifications, mail);
        }

        @Test
        void review_UTCID23_aRequestThatAlreadyHasEvidenceGetsMsgFe1911RequestAllocated() {
            acceptable();
            when(evidenceRepository.existsByPayment_Id(PAYMENT_ID)).thenReturn(true);

            assertRefused(accept(PAYMENT_ID), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "REQUEST_ALLOCATED");
        }

        @Test
        void review_UTCID24_moneyBankedOneSecondBeforeTheRequestGetsMsgFe1911OutsideWindow() {
            acceptable();
            evidence.setBankPaidAt(requested.minusSeconds(1));

            assertRefused(accept(PAYMENT_ID), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "OUTSIDE_WINDOW");
        }

        @Test
        void review_UTCID25_moneySentToAnotherAccountGetsMsgFe1911AccountMismatch() {
            acceptable();
            payment.setReceivingAccount("999888777");

            assertRefused(accept(PAYMENT_ID), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "ACCOUNT_MISMATCH");
        }

        @Test
        void review_UTCID26_aTransferAlreadyPostedAsManualIncomeGetsMsgFe1911ManualIncome() {
            acceptable();
            when(manualFinanceRecords.existsBySourceReferenceAndTypeIgnoreCaseAndStateIgnoreCase("SEPAY:MOCK:LOCAL-MOCK:7001", "INCOME", "POSTED"))
                .thenReturn(true);

            assertRefused(accept(PAYMENT_ID), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "MANUAL_INCOME");
        }

        @Test
        void review_UTCID27_holdWithAnUnknownConsideredRequestGetsMsgCom08() {
            when(payments.findById(999L)).thenReturn(Optional.empty());

            assertRefused(new ReviewCommand("HOLD", 999L, "Ly do", 3L), MessageCodes.COM_08, HttpStatus.NOT_FOUND, "field", "paymentId");
        }

        @Test
        void review_UTCID28_aBlankReasonGetsMsgCom06() {
            assertRefused(new ReviewCommand("HOLD", null, "   ", 3L), MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "field", "reason");
        }

        @Test
        void review_UTCID29_moneyBankedExactlyWhenTheRequestExpiredGetsMsgFe1911OutsideWindow() {
            acceptable();
            evidence.setBankPaidAt(payment.getExpiresAt());

            assertRefused(accept(PAYMENT_ID), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "OUTSIDE_WINDOW");
        }

        @Test
        void review_UTCID30_moneyReceivedInAnotherPaymentEnvironmentGetsMsgFe1911AccountMismatch() {
            acceptable();
            payment.setReceivingEnvironment("LIVE");

            assertRefused(accept(PAYMENT_ID), MessageCodes.FE19_11, HttpStatus.CONFLICT, "reason", "ACCOUNT_MISMATCH");
        }
    }

    // ================================================================== UC-FE19-05 receive()

    @Nested
    class Receive {

        private final Instant now = vn(2026, 11, 26, 10, 5);

        private byte[] body(long id, String amount, String date, String type, String code, String content, String account) {
            return ("{\"id\":" + id + ",\"gateway\":\"MBBank\",\"transactionDate\":\"" + date + "\",\"accountNumber\":\"" + account + "\","
                + "\"code\":" + (code == null ? "null" : "\"" + code + "\"") + ",\"content\":\"" + content + "\",\"transferType\":\"" + type + "\","
                + "\"transferAmount\":" + amount + ",\"referenceCode\":\"FT123\",\"description\":\"BankAPINotify\"}").getBytes(StandardCharsets.UTF_8);
        }

        private byte[] valid() {
            return body(7_001L, "1200000", "2026-11-26 10:00:00", "in", null, "thanh toan bc1a2b3c4d5e6f", "0123456789");
        }

        private WebhookResult deliver(byte[] body) {
            return service(now).receive("1764126300", "v1=good", body);
        }

        private void signed() {
            when(signatures.verify(eq("1764126300"), eq("v1=good"), any())).thenReturn(true);
        }

        private List<BankTransferEvidence> storeNew() {
            List<BankTransferEvidence> stored = new ArrayList<>();
            when(evidenceRepository.findFirstByProviderAndEnvironmentAndAccountNamespaceAndProviderTxnId("SEPAY", "MOCK", "LOCAL-MOCK", 7_001L))
                .thenReturn(Optional.empty());
            when(evidenceRepository.saveAndFlush(any(BankTransferEvidence.class))).thenAnswer(call -> {
                BankTransferEvidence saved = call.getArgument(0);
                saved.setId(EVIDENCE_ID);
                stored.add(saved);
                return saved;
            });
            return stored;
        }

        private BankTransferEvidence existingTransfer(long amount) {
            BankTransferEvidence existing = new BankTransferEvidence();
            existing.setId(EVIDENCE_ID);
            existing.setPayloadHash("hash-of-the-first-text");
            existing.setAmount(BigDecimal.valueOf(amount));
            existing.setTransferDirection("IN");
            existing.setBankPaidAt(vn(2026, 11, 26, 10, 0));
            existing.setReceivingAccount("0123-456-789");
            existing.setReviewStatus("ACCEPTED");
            return existing;
        }

        private void assertBadRequest(byte[] body, String reason) {
            assertThatThrownBy(() -> deliver(body)).isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                assertThat(error.getReason()).isEqualTo(reason);
            });
            verify(evidenceRepository, never()).saveAndFlush(any());
            verifyNoInteractions(processingJobs, payments, audit);
        }

        private byte[] json(String text) {
            return text.getBytes(StandardCharsets.UTF_8);
        }

        @Test
        void receive_UTCID01_aValidDeliveryIsAcknowledgedAfterStoringReceivedEvidenceAndOnePendingJobWithoutPayingYet() {
            signed();
            List<BankTransferEvidence> stored = storeNew();
            ArgumentCaptor<BankEvidenceJob> job = ArgumentCaptor.forClass(BankEvidenceJob.class);

            WebhookResult result = deliver(valid());

            assertThat(result).isEqualTo(new WebhookResult(true, false, EVIDENCE_ID, "RECEIVED", null));
            BankTransferEvidence saved = stored.get(0);
            assertThat(saved.getProvider()).isEqualTo("SEPAY");
            assertThat(saved.getEnvironment()).isEqualTo("MOCK");
            assertThat(saved.getAccountNamespace()).isEqualTo("LOCAL-MOCK");
            assertThat(saved.getAuthOutcome()).isEqualTo("VERIFIED");
            assertThat(saved.getDeliveryOutcome()).isEqualTo("STORED");
            assertThat(saved.getDeliveryAttempts()).isEqualTo(1);
            assertThat(saved.getFirstReceivedAt()).isEqualTo(now);
            assertThat(saved.getTransferDirection()).isEqualTo("IN");
            assertThat(saved.getAmount()).isEqualByComparingTo("1200000");
            assertThat(saved.getQuoteRef()).isEqualTo(CODE);
            assertThat(saved.isConflictingReferences()).isFalse();
            assertThat(saved.getBankPaidAt()).isEqualTo(vn(2026, 11, 26, 10, 0));
            assertThat(saved.getPayloadHash()).matches("[0-9a-f]{64}");
            verify(processingJobs).saveAndFlush(job.capture());
            assertThat(job.getValue().getStatus()).isEqualTo("PENDING");
            assertThat(job.getValue().getAvailableAt()).isEqualTo(now);
            assertThat(job.getValue().getLeaseUntil()).isNull();
            assertThat(job.getValue().getAttempts()).isZero();
            assertThat(job.getValue().getEvidence()).isSameAs(saved);
            verifyNoInteractions(payments, subscriptions, farms, audit, mail);
        }

        @Test
        void receive_UTCID02_twoDifferentCodesInOneTransferChooseNoRequestAndAnIsoBankTimeIsKept() {
            signed();
            List<BankTransferEvidence> stored = storeNew();

            deliver(body(7_001L, "1200000", "2026-11-26T03:00:00Z", "IN", CODE, "BC9Z9Z9Z9Z9Z9Z chuyen tien", "0123456789"));

            assertThat(stored.get(0).getQuoteRef()).isNull();
            assertThat(stored.get(0).isConflictingReferences()).isTrue();
            assertThat(stored.get(0).getBankPaidAt()).isEqualTo(Instant.parse("2026-11-26T03:00:00Z"));
        }

        @Test
        void receive_UTCID03_anOutgoingTransferIsStoredForTheRecordWithItsOwnJob() {
            signed();
            List<BankTransferEvidence> stored = storeNew();

            WebhookResult result = deliver(body(7_001L, "1200000", "2026-11-26 10:00:00", "out", null, "chuyen tra", "0123456789"));

            assertThat(result.reviewStatus()).isEqualTo("RECEIVED");
            assertThat(stored.get(0).getTransferDirection()).isEqualTo("OUT");
            verify(processingJobs).saveAndFlush(any(BankEvidenceJob.class));
        }

        @Test
        void receive_UTCID04_aRepeatedDeliveryOfTheSameTransferReturnsTheStoredEvidenceAndOnlyCountsTheAttempt() {
            signed();
            BankTransferEvidence existing = existingTransfer(1_200_000);
            when(evidenceRepository.findFirstByProviderAndEnvironmentAndAccountNamespaceAndProviderTxnId("SEPAY", "MOCK", "LOCAL-MOCK", 7_001L))
                .thenReturn(Optional.of(existing));
            when(evidenceRepository.lockById(EVIDENCE_ID)).thenReturn(Optional.of(existing));

            WebhookResult result = deliver(valid());

            assertThat(result).isEqualTo(new WebhookResult(true, true, EVIDENCE_ID, "ACCEPTED", null));
            verify(evidenceRepository).countRepeatedDelivery(EVIDENCE_ID);
            verify(evidenceRepository, never()).saveAndFlush(any());
            verifyNoInteractions(processingJobs);
        }

        @Test
        void receive_UTCID05_aConcurrentFirstDeliveryThatWinsTheUniqueKeyIsAnsweredAsAReplay() {
            signed();
            BankTransferEvidence winner = existingTransfer(1_200_000);
            winner.setReviewStatus("RECEIVED");
            when(evidenceRepository.findFirstByProviderAndEnvironmentAndAccountNamespaceAndProviderTxnId("SEPAY", "MOCK", "LOCAL-MOCK", 7_001L))
                .thenReturn(Optional.empty(), Optional.of(winner));
            when(evidenceRepository.saveAndFlush(any(BankTransferEvidence.class))).thenThrow(new DataIntegrityViolationException("duplicate key"));
            when(evidenceRepository.lockById(EVIDENCE_ID)).thenReturn(Optional.of(winner));

            WebhookResult result = deliver(valid());

            assertThat(result).isEqualTo(new WebhookResult(true, true, EVIDENCE_ID, "RECEIVED", null));
            verify(evidenceRepository).countRepeatedDelivery(EVIDENCE_ID);
            verify(processingJobs, never()).saveAndFlush(any());
        }

        @Test
        void receive_UTCID06_theSameTransactionIdWithAnotherAmountGets409() {
            signed();
            BankTransferEvidence existing = existingTransfer(1_000_000);
            when(evidenceRepository.findFirstByProviderAndEnvironmentAndAccountNamespaceAndProviderTxnId("SEPAY", "MOCK", "LOCAL-MOCK", 7_001L))
                .thenReturn(Optional.of(existing));
            when(evidenceRepository.lockById(EVIDENCE_ID)).thenReturn(Optional.of(existing));

            assertThatThrownBy(() -> deliver(valid())).isInstanceOfSatisfying(ResponseStatusException.class, error -> {
                assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(error.getReason()).isEqualTo("The transaction id was received with a different payload");
            });
            verify(evidenceRepository, never()).countRepeatedDelivery(anyLong());
            verify(evidenceRepository, never()).saveAndFlush(any());
        }

        @Test
        void receive_UTCID07_anInvalidSignatureGets401AndOnlyRestrictedRejectionMetadataIsStored() {
            byte[] body = valid();
            when(signatures.verify("1764126300", "v1=bad", body)).thenReturn(false);
            ArgumentCaptor<SePayWebhookRejection> rejected = ArgumentCaptor.forClass(SePayWebhookRejection.class);

            assertThatThrownBy(() -> service(now).receive("1764126300", "v1=bad", body))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));

            verify(rejectedDeliveries).save(rejected.capture());
            assertThat(rejected.getValue().getReason()).isEqualTo("INVALID_AUTHENTICATION");
            assertThat(rejected.getValue().getBodyBytes()).isEqualTo(body.length);
            assertThat(rejected.getValue().getReceivedAt()).isEqualTo(now);
            verifyNoInteractions(evidenceRepository, processingJobs, payments, audit);
        }

        @Test
        void receive_UTCID08_whenTheRejectionMetadataCannotBeStoredTheCallIsStillUnauthorized() {
            byte[] body = valid();
            when(signatures.verify("1764126300", "v1=bad", body)).thenReturn(false);
            doThrow(new IllegalStateException("database down")).when(rejectedDeliveries).save(any());

            assertThatThrownBy(() -> service(now).receive("1764126300", "v1=bad", body))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
            verifyNoInteractions(evidenceRepository, processingJobs, payments, audit);
        }

        @Test
        void receive_UTCID09_aBodyThatIsNotJsonGets400() {
            signed();

            assertBadRequest(json("{not json"), "Invalid SePay payload");
        }

        @Test
        void receive_UTCID10_aTransactionIdSentAsTextGets400() {
            signed();

            assertBadRequest(json("{\"id\":\"7001\",\"transferAmount\":1200000,\"transactionDate\":\"2026-11-26 10:00:00\",\"transferType\":\"in\"}"),
                "Invalid SePay field types");
        }

        @Test
        void receive_UTCID11_aMissingTransferAmountGets400() {
            signed();

            assertBadRequest(json("{\"id\":7001,\"transactionDate\":\"2026-11-26 10:00:00\",\"transferType\":\"in\"}"), "Invalid SePay field types");
        }

        @Test
        void receive_UTCID12_aPaymentCodeSentAsANumberGets400() {
            signed();

            assertBadRequest(json("{\"id\":7001,\"transferAmount\":1200000,\"transactionDate\":\"2026-11-26 10:00:00\",\"transferType\":\"in\",\"code\":12}"),
                "Invalid SePay field types");
        }

        @Test
        void receive_UTCID13_aZeroAmountGets400() {
            signed();

            assertBadRequest(body(7_001L, "0", "2026-11-26 10:00:00", "in", null, "x", "0123456789"), "Invalid transfer amount");
        }

        @Test
        void receive_UTCID14_anUnknownTransferDirectionGets400() {
            signed();

            assertBadRequest(body(7_001L, "1200000", "2026-11-26 10:00:00", "sideways", null, "x", "0123456789"), "Invalid transfer direction");
        }

        @Test
        void receive_UTCID15_aBankTimeInAnotherFormatGets400() {
            signed();

            assertBadRequest(body(7_001L, "1200000", "26/11/2026", "in", null, "x", "0123456789"), "Invalid transactionDate");
        }

        @Test
        void receive_UTCID16_aRejectedDeliveryWithoutABodyIsStoredWithZeroBytes() {
            when(signatures.verify("1764126300", "v1=bad", null)).thenReturn(false);
            ArgumentCaptor<SePayWebhookRejection> rejected = ArgumentCaptor.forClass(SePayWebhookRejection.class);

            assertThatThrownBy(() -> service(now).receive("1764126300", "v1=bad", null))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));

            verify(rejectedDeliveries).save(rejected.capture());
            assertThat(rejected.getValue().getBodyBytes()).isZero();
            verifyNoInteractions(evidenceRepository, processingJobs, payments, audit);
        }

        @Test
        void receive_UTCID17_aJsonArrayInsteadOfAnObjectGets400() {
            signed();

            assertBadRequest(json("[{\"id\":7001}]"), "Invalid SePay field types");
        }

        @Test
        void receive_UTCID18_aTransactionIdOfZeroGets400() {
            signed();

            assertBadRequest(body(0L, "1200000", "2026-11-26 10:00:00", "in", null, "x", "0123456789"), "Invalid transaction id");
        }

        @Test
        void receive_UTCID19_aBlankTransferDirectionGets400() {
            signed();

            assertBadRequest(body(7_001L, "1200000", "2026-11-26 10:00:00", "  ", null, "x", "0123456789"), "Missing transfer direction");
        }

        @Test
        void receive_UTCID20_aBlankBankTimeGets400() {
            signed();

            assertBadRequest(body(7_001L, "1200000", "  ", "in", null, "x", "0123456789"), "Missing transactionDate");
        }

        @Test
        void receive_UTCID21_anAmountWithThreeDecimalsGets400() {
            signed();

            assertBadRequest(body(7_001L, "1200000.001", "2026-11-26 10:00:00", "in", null, "x", "0123456789"), "Invalid transfer amount precision");
        }

        @Test
        void receive_UTCID22_aUniqueKeyViolationWithoutAStoredTransferIsRaisedAgain() {
            signed();
            when(evidenceRepository.findFirstByProviderAndEnvironmentAndAccountNamespaceAndProviderTxnId("SEPAY", "MOCK", "LOCAL-MOCK", 7_001L))
                .thenReturn(Optional.empty(), Optional.empty());
            DataIntegrityViolationException violation = new DataIntegrityViolationException("other constraint");
            when(evidenceRepository.saveAndFlush(any(BankTransferEvidence.class))).thenThrow(violation);

            assertThatThrownBy(() -> deliver(valid())).isSameAs(violation);
            verify(evidenceRepository, never()).countRepeatedDelivery(anyLong());
            verifyNoInteractions(processingJobs, payments, audit);
        }

        @Test
        void receive_UTCID23_aTransactionIdBeyondTheLongRangeGets400() {
            signed();

            assertBadRequest(json("{\"id\":9223372036854775808,\"transferAmount\":1200000,\"transactionDate\":\"2026-11-26 10:00:00\","
                + "\"transferType\":\"in\"}"), "Invalid SePay field types");
        }

        @Test
        void receive_UTCID24_aBankTimeSentAsANumberGets400() {
            signed();

            assertBadRequest(json("{\"id\":7001,\"transferAmount\":1200000,\"transactionDate\":20261126100000,\"transferType\":\"in\"}"),
                "Invalid SePay field types");
        }

        @Test
        void receive_UTCID25_aTransferDirectionSentAsANumberGets400() {
            signed();

            assertBadRequest(json("{\"id\":7001,\"transferAmount\":1200000,\"transactionDate\":\"2026-11-26 10:00:00\",\"transferType\":1}"),
                "Invalid SePay field types");
        }
    }

    // ================================================================== JOB-06 processDueEvidence()

    @Nested
    class ProcessDueEvidence {

        private static final long JOB_ID = 61L;
        private final Instant now = vn(2026, 11, 26, 10, 5);
        private final Instant requested = vn(2026, 11, 26, 9, 0);
        private BankEvidenceJob job;

        @BeforeEach
        void oneDueJob() {
            evidence = storedTransfer(vn(2026, 11, 26, 10, 0), "RECEIVED", CODE);
            evidence.setReceivingAccount("0123456789");
            payment = pendingRequest(requested);
            job = new BankEvidenceJob();
            job.setEvidence(evidence);
            job.setStatus("PENDING");
            job.setAttempts(1);
            job.setAvailableAt(now.minusSeconds(1));
            job.setLeaseUntil(now.plus(Duration.ofMinutes(2)));
            lenient().when(processingJobs.findDue(now, PageRequest.of(0, 50))).thenReturn(List.of(JOB_ID));
            lenient().when(processingJobs.claim(JOB_ID, now, now.plus(Duration.ofMinutes(2)))).thenReturn(1);
            lenient().when(processingJobs.lockById(JOB_ID)).thenReturn(Optional.of(job));
            lenient().when(evidenceRepository.lockById(EVIDENCE_ID)).thenReturn(Optional.of(evidence));
            lenient().when(evidenceRepository.saveAndFlush(any(BankTransferEvidence.class))).thenAnswer(call -> call.getArgument(0));
            lenient().when(payments.findRequestFarmsByQuoteRef(CODE)).thenReturn(List.of(requestFarm));
            requestOfTheFarmCanBeLocked();
        }

        private void run() {
            service(now).processDueEvidence();
        }

        private void assertLeftUnmatched(String reason) {
            assertThat(evidence.getReviewStatus()).isEqualTo("UNMATCHED");
            assertThat(evidence.getReviewReason()).isEqualTo(reason);
            assertThat(evidence.getPayment()).isNull();
            verify(audit).logAt(null, null, "SEPAY_EVIDENCE", "BankTransferEvidence", EVIDENCE_ID, Map.of(
                "providerTxnId", 7_001L, "amount", BigDecimal.valueOf(1_200_000), "reviewStatus", "UNMATCHED", "quoteRef",
                evidence.getQuoteRef() == null ? "" : evidence.getQuoteRef(), "reason", reason), now);
            assertDone();
            assertThat(payment.getState()).isEqualTo("PENDING");
            verify(payments, never()).saveAndFlush(any());
            verifyNoInteractions(notifications, mail);
        }

        private void assertDone() {
            assertThat(job.getStatus()).isEqualTo("DONE");
            assertThat(job.getCompletedAt()).isEqualTo(now);
            assertThat(job.getLeaseUntil()).isNull();
            assertThat(job.getLastError()).isNull();
        }

        private void assertSentToManualReview() {
            assertThat(evidence.getReviewStatus()).isEqualTo("NEEDS_REVIEW");
            assertThat(evidence.getReviewReason()).isEqualTo("Automatic processing failed; manual reconciliation required");
            verify(reconciliationNotices).evidenceNeedsReview(evidence);
            verify(audit).logAt(null, null, "SEPAY_EVIDENCE", "BankTransferEvidence", EVIDENCE_ID, Map.of(
                "reviewStatus", "NEEDS_REVIEW", "reason", "Automatic processing failed; manual reconciliation required"), now);
            assertThat(job.getStatus()).isEqualTo("FAILED");
            assertThat(job.getCompletedAt()).isEqualTo(now);
            assertThat(job.getLeaseUntil()).isNull();
        }

        @Test
        void processDueEvidence_UTCID01_anExactCodeAndAmountInTheWindowPaysTheRequestAutomaticallyAndFinishesTheJob() {
            run();

            verify(processingJobs).claim(JOB_ID, now, now.plus(Duration.ofMinutes(2)));
            assertThat(payment.getState()).isEqualTo("PAID");
            assertThat(payment.getConfirmationSource()).isEqualTo("SEPAY");
            assertThat(payment.getConfirmedAt()).isEqualTo(now);
            assertThat(payment.getPurchasedStart()).isEqualTo(now);
            assertThat(payment.getPurchasedEnd()).isEqualTo(vn(2027, 11, 26, 10, 5));
            assertThat(payment.getReceiptCode()).isEqualTo("RC-26-000900");
            assertThat(subscription.getEntitlementStatus()).isEqualTo("ACTIVE");
            assertThat(farm.getServiceStatus()).isEqualTo("ACTIVE");
            assertThat(evidence.getReviewStatus()).isEqualTo("ACCEPTED");
            assertThat(evidence.getPayment()).isSameAs(payment);
            assertThat(evidence.getReviewReason()).isEqualTo("Automatically matched by exact payment reference and amount");
            assertDone();
            verify(audit).logAt(eq(farm), isNull(), eq("SEPAY_PAYMENT_PAID"), eq("Payment"), eq(PAYMENT_ID), any(), eq(now));
            verify(audit).logAt(eq(farm), isNull(), eq("SEPAY_EVIDENCE"), eq("BankTransferEvidence"), eq(EVIDENCE_ID), any(), eq(now));
            verify(notifications).notify(eq(owner), eq("subscription"), eq("SUBSCRIPTION"), eq(FARM_ID), anyString(), anyString(), eq("PAYMENT_PAID:900"));
            verify(mail).queuePaymentReceipt(payment, owner);
            verifyNoInteractions(reconciliationNotices);
        }

        @Test
        void processDueEvidence_UTCID02_withoutADueJobNothingIsClaimed() {
            when(processingJobs.findDue(now, PageRequest.of(0, 50))).thenReturn(List.of());

            run();

            verify(processingJobs, never()).claim(anyLong(), any(), any());
            verifyNoInteractions(evidenceRepository, payments, audit);
        }

        @Test
        void processDueEvidence_UTCID03_aJobAlreadyClaimedByAnotherWorkerIsSkipped() {
            when(processingJobs.claim(JOB_ID, now, now.plus(Duration.ofMinutes(2)))).thenReturn(0);

            run();

            verify(processingJobs, never()).lockById(anyLong());
            assertThat(job.getStatus()).isEqualTo("PENDING");
            verifyNoInteractions(evidenceRepository, payments, audit);
        }

        @Test
        void processDueEvidence_UTCID04_evidenceTheManagerAlreadyPutOnHoldIsLeftAsItIsAndTheJobIsDone() {
            evidence.setReviewStatus("HOLD");

            run();

            assertThat(evidence.getReviewStatus()).isEqualTo("HOLD");
            assertDone();
            verify(evidenceRepository, never()).saveAndFlush(any());
            verifyNoInteractions(payments, audit);
        }

        @Test
        void processDueEvidence_UTCID05_anOutgoingTransferIsLeftUnmatchedWithoutAReviewNotice() {
            evidence.setTransferDirection("OUT");

            run();

            assertLeftUnmatched("Not an incoming transfer");
            verifyNoInteractions(reconciliationNotices);
        }

        @Test
        void processDueEvidence_UTCID06_moneySentToAnotherAccountIsLeftUnmatchedAndAnnouncedForReview() {
            evidence.setReceivingAccount("999888777");

            run();

            assertLeftUnmatched("Receiving account does not match the configured account");
            verify(reconciliationNotices).evidenceNeedsReview(evidence);
            verify(payments, never()).findRequestFarmsByQuoteRef(anyString());
        }

        @Test
        void processDueEvidence_UTCID07_aTransferWithoutAPaymentCodeIsLeftUnmatched() {
            evidence.setQuoteRef(null);

            run();

            assertLeftUnmatched("No payment reference found");
            verify(reconciliationNotices).evidenceNeedsReview(evidence);
        }

        @Test
        void processDueEvidence_UTCID08_aCodeWithoutAPaymentRequestIsLeftUnmatched() {
            when(payments.findRequestFarmsByQuoteRef(CODE)).thenReturn(List.of());

            run();

            assertLeftUnmatched("No matching payment request");
            verify(farms, never()).lockById(anyLong());
        }

        @Test
        void processDueEvidence_UTCID09_aTransferOneDongShortIsLeftUnmatched() {
            evidence.setAmount(BigDecimal.valueOf(1_199_999));

            run();

            assertThat(evidence.getReviewStatus()).isEqualTo("UNMATCHED");
            assertThat(evidence.getReviewReason()).isEqualTo("Transfer amount does not match the requested amount");
            assertThat(payment.getState()).isEqualTo("PENDING");
            assertDone();
            verify(reconciliationNotices).evidenceNeedsReview(evidence);
        }

        @Test
        void processDueEvidence_UTCID10_moneyBankedExactlyWhenTheRequestExpiredIsOutsideTheWindow() {
            payment.setRequestedAt(vn(2026, 11, 25, 10, 0));
            payment.setExpiresAt(evidence.getBankPaidAt());

            run();

            assertLeftUnmatched("Bank-paid time is outside the request window");
        }

        @Test
        void processDueEvidence_UTCID11_aTransferAlreadyPostedAsManualIncomeIsLeftUnmatched() {
            when(manualFinanceRecords.existsBySourceReferenceAndTypeIgnoreCaseAndStateIgnoreCase("SEPAY:MOCK:LOCAL-MOCK:7001", "INCOME", "POSTED")).thenReturn(true);

            run();

            assertLeftUnmatched("Bank transaction is already recognized as manual income");
        }

        @Test
        void processDueEvidence_UTCID12_aFirstFailureKeepsTheJobPendingAndRetriesItAfterOneMinute() {
            when(payments.findRequestFarmsByQuoteRef(CODE)).thenThrow(new CannotAcquireLockException("lock timeout"));

            run();

            assertThat(job.getStatus()).isEqualTo("PENDING");
            assertThat(job.getFirstFailureAt()).isEqualTo(now);
            assertThat(job.getLastError()).isEqualTo("CannotAcquireLockException");
            assertThat(job.getLeaseUntil()).isNull();
            assertThat(job.getAvailableAt()).isEqualTo(now.plus(Duration.ofMinutes(1)));
            assertThat(job.getCompletedAt()).isNull();
            assertThat(evidence.getReviewStatus()).isEqualTo("RECEIVED");
            verifyNoInteractions(audit, reconciliationNotices);
        }

        @Test
        void processDueEvidence_UTCID13_aLaterFailureRetriesNoLaterThanTwentyFourHoursAfterTheFirstFailure() {
            job.setAttempts(4);
            job.setFirstFailureAt(now.minus(Duration.ofHours(23)).minus(Duration.ofMinutes(30)));
            when(payments.findRequestFarmsByQuoteRef(CODE)).thenThrow(new CannotAcquireLockException("lock timeout"));

            run();

            assertThat(job.getStatus()).isEqualTo("PENDING");
            assertThat(job.getAvailableAt()).isEqualTo(now.plus(Duration.ofMinutes(30)));
            assertThat(job.getFirstFailureAt()).isEqualTo(now.minus(Duration.ofHours(23)).minus(Duration.ofMinutes(30)));
            verifyNoInteractions(audit, reconciliationNotices);
        }

        @Test
        void processDueEvidence_UTCID14_aFailureTwentyFourHoursAfterTheFirstOneSendsTheEvidenceToManualReview() {
            job.setAttempts(2);
            job.setFirstFailureAt(now.minus(Duration.ofHours(24)));
            when(evidenceRepository.lockById(EVIDENCE_ID)).thenThrow(new CannotAcquireLockException("lock timeout")).thenReturn(Optional.of(evidence));

            run();

            assertSentToManualReview();
            assertThat(job.getLastError()).isEqualTo("CannotAcquireLockException");
            verify(payments, never()).findRequestFarmsByQuoteRef(anyString());
        }

        @Test
        void processDueEvidence_UTCID15_aRetryReachedTwentyFourHoursAfterTheFirstFailureGoesToManualReviewWithoutMatching() {
            job.setAttempts(5);
            job.setFirstFailureAt(now.minus(Duration.ofHours(24)));
            job.setLastError("CannotAcquireLockException");

            run();

            assertSentToManualReview();
            InOrder order = inOrder(processingJobs, evidenceRepository);
            order.verify(processingJobs).claim(JOB_ID, now, now.plus(Duration.ofMinutes(2)));
            order.verify(processingJobs).lockById(JOB_ID);
            order.verify(evidenceRepository).lockById(EVIDENCE_ID);
            verify(payments, never()).findRequestFarmsByQuoteRef(anyString());
            verify(evidenceRepository, never()).saveAndFlush(any());
        }

        @Test
        void processDueEvidence_UTCID16_withoutAConfiguredReceivingAccountTheTransferIsLeftUnmatchedForReview() {
            service(now, "").processDueEvidence();

            assertLeftUnmatched("Receiving account is not configured");
            verify(reconciliationNotices).evidenceNeedsReview(evidence);
            verify(payments, never()).findRequestFarmsByQuoteRef(anyString());
        }

        @Test
        void processDueEvidence_UTCID17_aTransferNamingTwoDifferentCodesIsLeftUnmatchedForReview() {
            evidence.setConflictingReferences(true);

            run();

            assertLeftUnmatched("Conflicting payment references");
            verify(reconciliationNotices).evidenceNeedsReview(evidence);
            verify(payments, never()).findRequestFarmsByQuoteRef(anyString());
        }

        @Test
        void processDueEvidence_UTCID18_aRequestThatAlreadyHasEvidenceIsNotPaidTwice() {
            when(evidenceRepository.existsByPayment_Id(PAYMENT_ID)).thenReturn(true);

            run();

            assertLeftUnmatched("Payment request already has evidence");
            verify(reconciliationNotices).evidenceNeedsReview(evidence);
        }

        @Test
        void processDueEvidence_UTCID19_aRequestForAnotherReceivingEnvironmentIsNotPaid() {
            payment.setReceivingEnvironment("LIVE");

            run();

            assertLeftUnmatched("Transfer was sent to a different receiving account than the request");
        }

        @Test
        void processDueEvidence_UTCID20_aRequestForAnotherAccountNamespaceIsNotPaid() {
            payment.setReceivingAccountNamespace("OTHER-NS");

            run();

            assertLeftUnmatched("Transfer was sent to a different receiving account than the request");
        }

        @Test
        void processDueEvidence_UTCID21_aRequestToAnotherReceivingAccountIsNotPaid() {
            payment.setReceivingAccount("999888777");

            run();

            assertLeftUnmatched("Transfer was sent to a different receiving account than the request");
        }

        @Test
        void processDueEvidence_UTCID22_aSecondFailureRetriesTheJobAfterFiveMinutes() {
            job.setAttempts(2);
            job.setFirstFailureAt(now.minus(Duration.ofHours(1)));
            when(payments.findRequestFarmsByQuoteRef(CODE)).thenThrow(new CannotAcquireLockException("lock timeout"));

            run();

            assertThat(job.getStatus()).isEqualTo("PENDING");
            assertThat(job.getAvailableAt()).isEqualTo(now.plus(Duration.ofMinutes(5)));
            assertThat(job.getFirstFailureAt()).isEqualTo(now.minus(Duration.ofHours(1)));
            assertThat(job.getLastError()).isEqualTo("CannotAcquireLockException");
            verifyNoInteractions(audit, reconciliationNotices);
        }

        @Test
        void processDueEvidence_UTCID23_aThirdFailureRetriesTheJobAfterFifteenMinutes() {
            job.setAttempts(3);
            job.setFirstFailureAt(now.minus(Duration.ofHours(1)));
            when(payments.findRequestFarmsByQuoteRef(CODE)).thenThrow(new CannotAcquireLockException("lock timeout"));

            run();

            assertThat(job.getStatus()).isEqualTo("PENDING");
            assertThat(job.getAvailableAt()).isEqualTo(now.plus(Duration.ofMinutes(15)));
            assertThat(job.getLeaseUntil()).isNull();
            verifyNoInteractions(audit, reconciliationNotices);
        }

        @Test
        void processDueEvidence_UTCID24_aJobAnotherWorkerAlreadyFinishedIsLeftAsItIs() {
            job.setStatus("DONE");

            run();

            assertThat(job.getStatus()).isEqualTo("DONE");
            assertThat(job.getCompletedAt()).isNull();
            verify(evidenceRepository, never()).lockById(anyLong());
            verifyNoInteractions(payments, audit, reconciliationNotices);
        }

        @Test
        void processDueEvidence_UTCID25_evidenceAlreadyAllocatedToARequestIsLeftAsItIsAndTheJobIsDone() {
            Payment allocated = pendingRequest(requested);
            allocated.setId(901L);
            allocated.setState("PAID");
            evidence.setPayment(allocated);

            run();

            assertThat(evidence.getPayment()).isSameAs(allocated);
            assertThat(evidence.getReviewStatus()).isEqualTo("RECEIVED");
            assertDone();
            verify(evidenceRepository, never()).saveAndFlush(any());
            verifyNoInteractions(payments, audit);
        }

        @Test
        void processDueEvidence_UTCID26_evidenceLockedForReturnIsLeftAsItIsAndTheJobIsDone() {
            evidence.setLockedForReturn(true);

            run();

            assertThat(evidence.isLockedForReturn()).isTrue();
            assertThat(evidence.getReviewStatus()).isEqualTo("RECEIVED");
            assertDone();
            verify(evidenceRepository, never()).saveAndFlush(any());
            verifyNoInteractions(payments, audit);
        }

        @Test
        void processDueEvidence_UTCID27_aFailureAtTheDeadlineKeepsADecisionTheManagerMadeMeanwhile() {
            job.setAttempts(2);
            job.setFirstFailureAt(now.minus(Duration.ofHours(24)));
            BankTransferEvidence held = storedTransfer(evidence.getBankPaidAt(), "HOLD", CODE);
            when(evidenceRepository.lockById(EVIDENCE_ID)).thenThrow(new CannotAcquireLockException("lock timeout")).thenReturn(Optional.of(held));

            run();

            assertThat(held.getReviewStatus()).isEqualTo("HOLD");
            assertDone();
            verifyNoInteractions(audit, reconciliationNotices);
        }

        @Test
        void processDueEvidence_UTCID28_anExhaustedOutgoingTransferGoesToManualReviewWithoutAReviewNotice() {
            job.setAttempts(5);
            job.setFirstFailureAt(now.minus(Duration.ofHours(24)));
            evidence.setTransferDirection("OUT");

            run();

            assertThat(evidence.getReviewStatus()).isEqualTo("NEEDS_REVIEW");
            assertThat(evidence.getReviewReason()).isEqualTo("Automatic processing failed; manual reconciliation required");
            verify(audit).logAt(null, null, "SEPAY_EVIDENCE", "BankTransferEvidence", EVIDENCE_ID, Map.of(
                "reviewStatus", "NEEDS_REVIEW", "reason", "Automatic processing failed; manual reconciliation required"), now);
            assertThat(job.getStatus()).isEqualTo("FAILED");
            assertThat(job.getCompletedAt()).isEqualTo(now);
            verifyNoInteractions(reconciliationNotices);
        }

        @Test
        void processDueEvidence_UTCID29_aRequestWhoseFarmCannotBeLockedIsRetriedAfterOneMinute() {
            when(farms.lockById(FARM_ID)).thenReturn(Optional.empty());

            run();

            assertThat(job.getStatus()).isEqualTo("PENDING");
            assertThat(job.getLastError()).isEqualTo("IllegalStateException");
            assertThat(job.getFirstFailureAt()).isEqualTo(now);
            assertThat(job.getAvailableAt()).isEqualTo(now.plus(Duration.ofMinutes(1)));
            assertThat(evidence.getReviewStatus()).isEqualTo("RECEIVED");
            verify(payments, never()).lockById(anyLong());
            verifyNoInteractions(audit, reconciliationNotices);
        }

        @Test
        void processDueEvidence_UTCID30_aFailureOfAJobFinishedMeanwhileByAnotherWorkerChangesNothing() {
            BankEvidenceJob finished = new BankEvidenceJob();
            finished.setEvidence(evidence);
            finished.setStatus("DONE");
            when(processingJobs.lockById(JOB_ID)).thenReturn(Optional.of(job)).thenReturn(Optional.of(finished));
            when(payments.findRequestFarmsByQuoteRef(CODE)).thenThrow(new CannotAcquireLockException("lock timeout"));

            run();

            assertThat(finished.getStatus()).isEqualTo("DONE");
            assertThat(finished.getLastError()).isNull();
            assertThat(finished.getFirstFailureAt()).isNull();
            assertThat(job.getFirstFailureAt()).isNull();
            assertThat(job.getStatus()).isEqualTo("PENDING");
            verifyNoInteractions(audit, reconciliationNotices);
        }
    }
}
