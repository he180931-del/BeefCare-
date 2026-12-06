package vn.edu.fpt.beefcare.service.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import vn.edu.fpt.beefcare.domain.BankTransferEvidence;
import vn.edu.fpt.beefcare.domain.Payment;
import vn.edu.fpt.beefcare.domain.enumeration.PlatformRole;
import vn.edu.fpt.beefcare.service.DomainException;
import vn.edu.fpt.beefcare.service.FarmClock;
import vn.edu.fpt.beefcare.service.MessageCodes;
import vn.edu.fpt.beefcare.service.PlatformAccessService;
import vn.edu.fpt.beefcare.service.PlatformContext;
import vn.edu.fpt.beefcare.service.payment.PlatformPaymentQueryService.EvidenceRow;
import vn.edu.fpt.beefcare.service.payment.PlatformSubscriptionQueryService.Page;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE19-03
 * {@link PlatformPaymentQueryService#evidence(String, LocalDate, LocalDate, int, int)}, the SCR-62 bank evidence list of
 * the Platform Manager. The JPQL queries are mocked; review status and match result are derived by the real service code.
 * Every method is one UTCID column of the DucNV Report 5.1 workbook.
 */
@ExtendWith(MockitoExtension.class)
class PlatformPaymentQueryServiceUnitTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");
    private static final Instant REQUESTED = Instant.parse("2026-11-25T01:00:00Z");
    private static final Instant EXPIRES = REQUESTED.plus(Duration.ofHours(24));
    private static final String LOCKED = "(e.lockedForReturn=true or upper(e.reviewStatus)='LOCKED_FOR_RETURN')";
    private static final String INCOMING = "(e.transferDirection is null or upper(e.transferDirection)='IN')";
    private static final String ORDER = " order by e.bankPaidAt desc, e.id desc";

    @Mock EntityManager em;
    @Mock PlatformAccessService access;

    private PlatformPaymentQueryService service;
    private TypedQuery<Long> count;
    private TypedQuery<BankTransferEvidence> rows;
    private TypedQuery<Payment> references;
    private long nextId = 1;

    @BeforeEach
    void setUp() {
        service = new PlatformPaymentQueryService(em, access, new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)), new ObjectMapper(),
            "0123456789", "mock", "LOCAL-MOCK");
    }

    private void signedInAsPm() {
        when(access.requireRole(PlatformRole.PM)).thenReturn(new PlatformContext(null, null, PlatformRole.PM));
    }

    @SuppressWarnings("unchecked")
    private void found(long total, List<BankTransferEvidence> page, List<Payment> referenced) {
        count = mock(TypedQuery.class);
        rows = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(count);
        when(count.getSingleResult()).thenReturn(total);
        when(em.createQuery(anyString(), eq(BankTransferEvidence.class))).thenReturn(rows);
        when(rows.setFirstResult(anyInt())).thenReturn(rows);
        when(rows.setMaxResults(anyInt())).thenReturn(rows);
        when(rows.getResultList()).thenReturn(page);
        references = mock(TypedQuery.class);
        lenient().when(em.createQuery(anyString(), eq(Payment.class))).thenReturn(references);
        lenient().when(references.setParameter(eq("codes"), any())).thenReturn(references);
        lenient().when(references.getResultList()).thenReturn(referenced);
    }

    private BankTransferEvidence evidence(String code, String account, Instant bankPaidAt, long amount) {
        BankTransferEvidence evidence = new BankTransferEvidence();
        evidence.setId(nextId++);
        evidence.setProviderTxnId(98_765_432L);
        evidence.setProvider("SEPAY");
        evidence.setEnvironment("MOCK");
        evidence.setAccountNamespace("LOCAL-MOCK");
        evidence.setReceivingAccount(account);
        evidence.setAmount(BigDecimal.valueOf(amount));
        evidence.setTransferDirection("IN");
        evidence.setBankPaidAt(bankPaidAt);
        evidence.setReviewStatus("NEEDS_REVIEW");
        evidence.setQuoteRef(code);
        evidence.setVersion(1L);
        return evidence;
    }

    private BankTransferEvidence incoming(String code) {
        return evidence(code, "0123456789", REQUESTED.plus(Duration.ofHours(2)), 1_200_000);
    }

    private BankTransferEvidence stored(String reviewStatus, String direction) {
        BankTransferEvidence evidence = incoming(null);
        evidence.setReviewStatus(reviewStatus);
        evidence.setTransferDirection(direction);
        return evidence;
    }

    private Payment request(String code) {
        Payment payment = new Payment();
        payment.setId(nextId++);
        payment.setQuoteRef(code);
        payment.setState("PENDING");
        payment.setRequestedAt(REQUESTED);
        payment.setExpiresAt(EXPIRES);
        payment.setAmountVnd(BigDecimal.valueOf(1_200_000));
        payment.setReceivingAccount("0123456789");
        payment.setReceivingEnvironment("MOCK");
        payment.setReceivingAccountNamespace("LOCAL-MOCK");
        return payment;
    }

    private Payment paidBy(String code, String source) {
        Payment paid = request(code);
        paid.setState("PAID");
        paid.setConfirmationSource(source);
        return paid;
    }

    private BankTransferEvidence allocatedTo(Payment payment) {
        BankTransferEvidence evidence = incoming(payment.getQuoteRef());
        evidence.setPayment(payment);
        return evidence;
    }

    private List<EvidenceRow> listAll() {
        return service.evidence(null, null, null, 0, 20).items();
    }

    private String countJpql() {
        ArgumentCaptor<String> jpql = ArgumentCaptor.forClass(String.class);
        verify(em).createQuery(jpql.capture(), eq(Long.class));
        return jpql.getValue();
    }

    private String rowsJpql() {
        ArgumentCaptor<String> jpql = ArgumentCaptor.forClass(String.class);
        verify(em).createQuery(jpql.capture(), eq(BankTransferEvidence.class));
        return jpql.getValue();
    }

    private void assertRejected(Runnable call, String code, String field) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(error.getParams()).containsEntry("field", field);
        });
        verifyNoInteractions(em);
    }

    @Test
    void evidence_UTCID01_theDefaultListShowsEveryEvidenceNewestFirstWithAMaskedIdAndReadsReferencedRequestsInOneQuery() {
        signedInAsPm();
        Payment open = request("BCABC123");
        found(2, List.of(incoming("bcabc123"), incoming("BCABC123")), List.of(open));

        Page<EvidenceRow> page = service.evidence(null, null, null, 0, 20);

        assertThat(page.total()).isEqualTo(2);
        assertThat(page.page()).isZero();
        assertThat(page.size()).isEqualTo(20);
        assertThat(page.items()).extracting(EvidenceRow::matchResult).containsExactly("EXACT_CODE", "EXACT_CODE");
        assertThat(page.items()).extracting(EvidenceRow::reviewStatus).containsExactly("TO_REVIEW", "TO_REVIEW");
        assertThat(page.items()).extracting(EvidenceRow::receivingAccountMatches).containsExactly(true, true);
        assertThat(page.items().get(0).maskedTransactionId()).isEqualTo("****5432");
        assertThat(page.items().get(0).paymentId()).isNull();
        assertThat(countJpql()).isEqualTo("select count(e) from BankTransferEvidence e");
        assertThat(rowsJpql()).isEqualTo("select e from BankTransferEvidence e left join fetch e.payment" + ORDER);
        verify(references).setParameter("codes", List.of("BCABC123"));
        verify(rows).setFirstResult(0);
        verify(rows).setMaxResults(20);
        verify(em, never()).persist(any());
        verify(em, never()).merge(any());
        verify(em, never()).flush();
    }

    @Test
    void evidence_UTCID02_acceptedEvidenceOfOneBankDayIsFilteredInUtcPlus7AndTheSecondPageIsOffset() {
        signedInAsPm();
        found(23, List.of(), List.of());

        Page<EvidenceRow> page = service.evidence(" accepted ", LocalDate.of(2026, 11, 15), LocalDate.of(2026, 11, 15), 1, 20);

        assertThat(countJpql()).isEqualTo("select count(e) from BankTransferEvidence e where not " + LOCKED
            + " and (upper(e.reviewStatus) in ('MATCHED','ACCEPTED') or e.payment is not null) and e.bankPaidAt>=:from and e.bankPaidAt<:to");
        verify(count).setParameter("from", Instant.parse("2026-11-14T17:00:00Z"));
        verify(count).setParameter("to", Instant.parse("2026-11-15T17:00:00Z"));
        verify(rows).setParameter("from", Instant.parse("2026-11-14T17:00:00Z"));
        verify(rows).setParameter("to", Instant.parse("2026-11-15T17:00:00Z"));
        verify(rows).setFirstResult(20);
        verify(rows).setMaxResults(20);
        assertThat(page.total()).isEqualTo(23);
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.items()).isEmpty();
        verifyNoInteractions(references);
    }

    @Test
    void evidence_UTCID03_theToReviewFilterKeepsUnlockedIncomingUnresolvedEvidenceFromTheStartDate() {
        signedInAsPm();
        found(0, List.of(), List.of());

        service.evidence("to_review", LocalDate.of(2026, 11, 1), null, 0, 20);

        assertThat(countJpql()).isEqualTo("select count(e) from BankTransferEvidence e where not " + LOCKED + " and " + INCOMING
            + " and upper(e.reviewStatus) in ('UNMATCHED','NEEDS_REVIEW') and e.bankPaidAt>=:from");
        verify(count).setParameter("from", Instant.parse("2026-10-31T17:00:00Z"));
        verify(count, never()).setParameter(eq("to"), any());
    }

    @Test
    void evidence_UTCID04_theHoldFilterIncludesTheHeldAliasUntilTheEndDate() {
        signedInAsPm();
        found(0, List.of(), List.of());

        service.evidence("HOLD", null, LocalDate.of(2026, 11, 30), 0, 20);

        assertThat(countJpql()).isEqualTo("select count(e) from BankTransferEvidence e where not " + LOCKED
            + " and upper(e.reviewStatus) in ('HOLD','HELD') and e.bankPaidAt<:to");
        verify(count).setParameter("to", Instant.parse("2026-11-30T17:00:00Z"));
        verify(count, never()).setParameter(eq("from"), any());
    }

    @Test
    void evidence_UTCID05_theRejectedFilterKeepsUnlockedRejectedEvidence() {
        signedInAsPm();
        found(0, List.of(), List.of());

        service.evidence("REJECTED", null, null, 0, 20);

        assertThat(countJpql()).isEqualTo("select count(e) from BankTransferEvidence e where not " + LOCKED + " and upper(e.reviewStatus)='REJECTED'");
    }

    @Test
    void evidence_UTCID06_theLockedFilterKeepsEvidenceLockedForReturnByFlagOrByStatus() {
        signedInAsPm();
        found(0, List.of(), List.of());

        service.evidence("LOCKED", null, null, 0, 20);

        assertThat(countJpql()).isEqualTo("select count(e) from BankTransferEvidence e where " + LOCKED);
        assertThat(rowsJpql()).isEqualTo("select e from BankTransferEvidence e left join fetch e.payment where " + LOCKED + ORDER);
    }

    @Test
    void evidence_UTCID07_storedStatesAreShownAsTheDeclaredReviewStatusesAndUnknownOnesAsProcessing() {
        signedInAsPm();
        BankTransferEvidence lockedByFlag = incoming(null);
        lockedByFlag.setLockedForReturn(true);
        found(10, List.of(stored("UNMATCHED", null), stored("NEEDS_REVIEW", "OUT"), stored("HELD", "IN"), stored("MATCHED", "IN"),
            stored("REJECTED", "IN"), stored("RECEIVED", "IN"), stored("WEIRD", "IN"), stored("LOCKED_FOR_RETURN", "IN"), lockedByFlag,
            allocatedTo(request("BCALLOC"))), List.of());

        assertThat(listAll()).extracting(EvidenceRow::reviewStatus).containsExactly(
            "TO_REVIEW", "NO_ACTION", "HOLD", "ACCEPTED", "REJECTED", "PROCESSING", "PROCESSING", "LOCKED", "LOCKED", "ACCEPTED");
    }

    @Test
    void evidence_UTCID08_theBankTimeAmountAndRequestStateDecideTheMatchResultAtEachBoundary() {
        signedInAsPm();
        Payment open = request("BCOPEN");
        Payment cancelled = request("BCCANCEL");
        cancelled.setState("CANCELLED");
        cancelled.setCancelledAt(REQUESTED.plus(Duration.ofHours(1)));
        Payment paidElsewhere = paidBy("BCPAID", "SEPAY");
        found(7, List.of(
            evidence("BCOPEN", "0123456789", EXPIRES, 1_200_000),
            evidence("BCOPEN", "0123456789", REQUESTED.minusSeconds(1), 1_200_000),
            evidence("BCOPEN", "0123456789", REQUESTED.plusSeconds(60), 1_199_999),
            evidence("BCOPEN", "0123456789", EXPIRES.minusSeconds(1), 1_200_000),
            evidence("BCCANCEL", "0123456789", REQUESTED.plus(Duration.ofHours(1)), 1_200_000),
            evidence("BCCANCEL", "0123456789", REQUESTED.plus(Duration.ofMinutes(59)), 1_200_000),
            incoming("BCPAID")), List.of(open, cancelled, paidElsewhere));

        assertThat(listAll()).extracting(EvidenceRow::matchResult).containsExactly(
            "REQUEST_EXPIRED", "OUTSIDE_WINDOW", "AMOUNT_MISMATCH", "EXACT_CODE", "REQUEST_CANCELLED", "EXACT_CODE", "ALREADY_ALLOCATED");
    }

    @Test
    void evidence_UTCID09_accountsMatchIgnoringSeparatorsAndEvidenceWithoutARequestIsCheckedAgainstTheConfiguredAccount() {
        signedInAsPm();
        Payment open = request("BCABC123");
        open.setReceivingAccount("0123 456 789");
        found(4, List.of(
            evidence("BCABC123", "0123-456.789", REQUESTED.plusSeconds(60), 1_200_000),
            evidence("BCABC123", "999888777", REQUESTED.plusSeconds(60), 1_200_000),
            incoming(" "),
            incoming("BCUNKNOWN")), List.of(open));

        List<EvidenceRow> items = listAll();

        assertThat(items).extracting(EvidenceRow::receivingAccountMatches).containsExactly(true, false, true, true);
        assertThat(items).extracting(EvidenceRow::matchResult).containsExactly("EXACT_CODE", "ACCOUNT_MISMATCH", "CODE_MISMATCH", "NO_REQUEST");
    }

    @Test
    void evidence_UTCID10_allocatedPaidEvidenceShowsItsConfirmationSourceAndAnOutgoingTransferIsOutgoing() {
        signedInAsPm();
        Payment auto = paidBy("BCSEPAY", "SEPAY");
        Payment manual = paidBy("BCPM", "PM");
        Payment legacy = paidBy("BCLEGACY", null);
        found(4, List.of(allocatedTo(auto), allocatedTo(manual), allocatedTo(legacy), stored("NEEDS_REVIEW", "OUT")), List.of());

        List<EvidenceRow> items = listAll();

        assertThat(items).extracting(EvidenceRow::matchResult).containsExactly("PAID_AUTO", "PAID_PM", "PAID", "OUTGOING");
        assertThat(items).extracting(EvidenceRow::paymentCode).containsExactly("BCSEPAY", "BCPM", "BCLEGACY", null);
        assertThat(items).extracting(EvidenceRow::paymentId).containsExactly(auto.getId(), manual.getId(), legacy.getId(), null);
    }

    @Test
    void evidence_UTCID11_anUnknownStatusGetsMsgCom10() {
        signedInAsPm();

        assertRejected(() -> service.evidence("OPEN", null, null, 0, 20), MessageCodes.COM_10, "status");
    }

    @Test
    void evidence_UTCID12_aStartDateAfterTheEndDateGetsMsgCom11() {
        signedInAsPm();

        assertRejected(() -> service.evidence(null, LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 1), 0, 20), MessageCodes.COM_11, "bankTo");
    }

    @Test
    void evidence_UTCID13_aPageSizeOfOneHundredAndOneGetsMsgCom10() {
        signedInAsPm();

        assertRejected(() -> service.evidence(null, null, null, 0, 101), MessageCodes.COM_10, "size");
    }

    @Test
    void evidence_UTCID14_aNegativePageGetsMsgCom10() {
        signedInAsPm();

        assertRejected(() -> service.evidence(null, null, null, -1, 20), MessageCodes.COM_10, "page");
    }

    @Test
    void evidence_UTCID15_onlyAnActivePlatformManagerCanReadTheEvidence() {
        when(access.requireRole(PlatformRole.PM)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));

        assertThatThrownBy(() -> service.evidence(null, null, null, 0, 20)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(MessageCodes.COM_01);
            assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        });
        verifyNoInteractions(em);
    }

    @Test
    void evidence_UTCID16_aPageSizeOfZeroGetsMsgCom10() {
        signedInAsPm();

        assertRejected(() -> service.evidence(null, null, null, 0, 0), MessageCodes.COM_10, "size");
    }

    @Test
    void evidence_UTCID17_aPageWhoseOffsetWouldOverflowGetsMsgCom10() {
        signedInAsPm();

        assertRejected(() -> service.evidence(null, null, null, Integer.MAX_VALUE / 20 + 1, 20), MessageCodes.COM_10, "page");
    }

    @Test
    void evidence_UTCID18_aBlankStatusMeansAllAndAPageSizeOfOneHundredIsAccepted() {
        signedInAsPm();
        found(0, List.of(), List.of());

        Page<EvidenceRow> page = service.evidence("   ", null, null, 0, 100);

        assertThat(countJpql()).isEqualTo("select count(e) from BankTransferEvidence e");
        verify(rows).setMaxResults(100);
        assertThat(page.size()).isEqualTo(100);
        assertThat(page.items()).isEmpty();
    }
}
