package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.ActiveStatus;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.enumeration.PaymentMethod;
import vn.edu.fpt.beefcare.domain.enumeration.PaymentRecordStatus;
import vn.edu.fpt.beefcare.repository.*;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.CreateReceiptRequest;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.ReceiptLineRequest;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.ReceiptView;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.VoidReceiptRequest;

class FeedManagementCreateReceiptTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);
    private static final long AMOUNT = 1200000L;
    private final FarmAccessService access = mock(FarmAccessService.class);
    private final FarmClock clock = new FarmClock(Clock.fixed(Instant.parse("2026-11-26T05:00:00Z"), FarmTimeZones.OFFSET));
    private final FeedItemRepository feeds = mock(FeedItemRepository.class);
    private final TradingPartnerRepository partners = mock(TradingPartnerRepository.class);
    private final FeedReceiptRepository receipts = mock(FeedReceiptRepository.class);
    private final FeedReceiptLineRepository lines = mock(FeedReceiptLineRepository.class);
    private final VoucherPaymentRepository payments = mock(VoucherPaymentRepository.class);
    private final VoucherPaymentService paymentWriter = mock(VoucherPaymentService.class);
    private final FeedStockMovementRepository movements = mock(FeedStockMovementRepository.class);
    private final CodeSequenceService codes = mock(CodeSequenceService.class);
    private final FeedItem feed = new FeedItem();
    private final TradingPartner supplier = new TradingPartner();
    private final Farm farm = new Farm();
    private final FarmContext owner = new FarmContext(farm, new AppUser(), FarmRole.OWNER);
    private final FeedManagementService service = new FeedManagementService(
        access, clock, feeds, partners, receipts, lines, payments, paymentWriter, mock(AuditService.class), null,
        movements, mock(OutboxService.class), null, null, null, null, null, null, null, mock(RecordRevisionService.class), codes, null
    );

    @BeforeEach
    void prepareFarm() {
        farm.setId(12L);
        when(access.require(12L, FarmAction.MANAGE_FEED)).thenReturn(owner);
        supplier.setId(88L);
        supplier.setSupplier(true);
        supplier.setStatus(ActiveStatus.ACTIVE);
        when(partners.findByIdAndFarmId(88L, 12L)).thenReturn(Optional.of(supplier));
        feed.setId(99L);
        feed.setFarm(farm);
        feed.setAvailable(true);
        feed.setOnHandKg(BigDecimal.valueOf(100));
        feed.setAvgUnitCost(BigDecimal.valueOf(10000));
        feed.setStockUnit("kg");
        when(feeds.findByIdAndFarm_Id(99L, 12L)).thenReturn(Optional.of(feed));
        when(feeds.lockByIdAndFarm(99L, 12L)).thenReturn(Optional.of(feed));
        when(codes.nextFeedReceiptCode(12L)).thenReturn("PNK-2026-000077");
        when(receipts.saveAndFlush(any(FeedReceipt.class))).thenAnswer(call -> {
            FeedReceipt receipt = call.getArgument(0);
            ReflectionTestUtils.setField(receipt, "id", 77L);
            return receipt;
        });
        var stored = new AtomicReference<FeedReceiptLine>();
        when(lines.save(any(FeedReceiptLine.class))).thenAnswer(call -> {
            FeedReceiptLine line = call.getArgument(0);
            stored.set(line);
            return line;
        });
        when(lines.findByReceipt_IdOrderByIdAsc(77L)).thenAnswer(call -> List.of(stored.get()));
    }

    @Test
    void utcid01_savesDraftAndInitialPaymentMetadataWithoutPosting() {
        var result = submit(request(TODAY, 88L, null, 100, "kg", 0, 100000, false));

        assertDraft(result);
        assertThat(result.initialPaymentAmount()).isEqualTo(100000L);
        assertThat(result.totalPayable()).isEqualTo(AMOUNT);
    }

    @Test
    void utcid02_postsStockWithWeightedAverageAndReceiptMovement() {
        var result = submit(kg(TODAY, null, true));

        assertThat(result.status()).isEqualTo("POSTED");
        assertThat(result.totalPayable()).isEqualTo(AMOUNT);
        assertThat(feed.getOnHandKg()).isEqualByComparingTo("200");
        assertThat(feed.getAvgUnitCost()).isEqualByComparingTo("11000");
        var movement = ArgumentCaptor.forClass(FeedStockMovement.class);
        verify(movements).save(movement.capture());
        assertThat(movement.getValue().getMovementType()).isEqualTo("RECEIPT");
        assertThat(movement.getValue().getQuantityKg()).isEqualByComparingTo("100");
        assertThat(movement.getValue().getBalanceAfterKg()).isEqualByComparingTo("200");
    }

    @Test
    void utcid03_convertsTenBagsAndPricesByPurchaseUnitInTheDraft() {
        feed.setPurchaseUnit("bag");
        feed.setKgPerPurchaseUnit(BigDecimal.valueOf(25));
        var result = submit(request(TODAY, 88L, null, 10, "bag", 0, 0, false));

        assertDraft(result);
        assertThat(result.lines()).singleElement().satisfies(line -> {
            assertThat(line.kgReceived()).isEqualByComparingTo("250");
            assertThat(line.lineAmount()).isEqualTo(120000L);
        });
    }

    @Test
    void utcid04_rejectsExpiryOnReceiptDay() {
        assertRejected(kg(TODAY, TODAY, true), MessageCodes.FE23_03, HttpStatus.UNPROCESSABLE_ENTITY, "expiryDate");
    }

    @Test
    void utcid05_acceptsExpiryOneDayAfterReceipt() {
        var result = submit(kg(TODAY, TODAY.plusDays(1), false));

        assertDraft(result);
        assertThat(result.lines()).singleElement().satisfies(line -> assertThat(line.expiryDate()).isEqualTo(TODAY.plusDays(1)));
    }

    @Test
    void utcid06_rejectsFutureReceipt() {
        assertRejected(kg(TODAY.plusDays(1), null, true), MessageCodes.COM_07, HttpStatus.UNPROCESSABLE_ENTITY, null);
    }

    @Test
    void utcid07_rejectsPaymentOneDongAboveTotal() {
        var request = request(TODAY, 88L, null, 100, "kg", 0, AMOUNT + 1, true);

        assertThatThrownBy(() -> submit(request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(MessageCodes.FE06_13);
            assertThat(error.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(error.getParams()).containsEntry("amount", AMOUNT);
        });
        verifyNoInteractions(movements, paymentWriter);
    }

    @Test
    void utcid08_postsPaymentEqualToTotalIncludingTransportFee() {
        var result = submit(request(TODAY, 88L, null, 100, "kg", 50000, 1250000, true));

        assertThat(result.status()).isEqualTo("POSTED");
        assertThat(result.totalPayable()).isEqualTo(1250000L);
        verify(paymentWriter).recordInitialFeedReceiptPayment(eq(owner), any(FeedReceipt.class), eq(1250000L), eq(TODAY), eq(PaymentMethod.CASH));
    }

    @Test
    void utcid09_rejectsInactiveSupplier() {
        supplier.setStatus(ActiveStatus.INACTIVE);
        assertRejected(kg(TODAY, null, true), MessageCodes.COM_08, HttpStatus.UNPROCESSABLE_ENTITY, "supplierId");
    }

    @Test
    void utcid10_rejectsInactiveFeed() {
        feed.setAvailable(false);
        assertRejected(kg(TODAY, null, true), MessageCodes.COM_08, HttpStatus.UNPROCESSABLE_ENTITY, "feedItemId");
    }

    @Test
    void utcid11_rejectsZeroPurchaseQuantity() {
        assertRejected(request(TODAY, 88L, null, 0, "kg", 0, 0, true), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "quantityPurchase");
    }

    @Test
    void utcid12_rejectsSupplierAbsentFromFarm() {
        assertRejected(request(TODAY, 999L, null, 100, "kg", 0, 0, true), MessageCodes.COM_08, HttpStatus.NOT_FOUND, null);
    }

    @Test
    void voidUtcid01_reversesStockAtCurrentCostAndPreservesPayments() {
        voidableReceipt("POSTED", "150", receiptLine(feed, 100));
        assertVoidedReceipt();

        assertThat(feed.getOnHandKg()).isEqualByComparingTo("50");
        var stored = ArgumentCaptor.forClass(FeedStockMovement.class);
        verify(movements).save(stored.capture());
        assertThat(stored.getValue().getMovementType()).isEqualTo("RECEIPT_VOID");
        assertThat(stored.getValue().getQuantityKg()).isEqualByComparingTo("-100");
        assertThat(stored.getValue().getUnitCost()).isEqualByComparingTo("11000");
    }

    @Test
    void voidUtcid02_allowsExactStockAndResetsAverageCost() {
        voidableReceipt("POSTED", "100", receiptLine(feed, 100));
        assertVoidedReceipt();

        assertThat(feed.getOnHandKg()).isZero();
        assertThat(feed.getAvgUnitCost()).isZero();
    }

    @Test
    void voidUtcid03_rejectsStockBelowRequiredAmountByOneGram() {
        voidableReceipt("POSTED", "99.999", receiptLine(feed, 100));
        assertVoidRejected(77L, 2, MessageCodes.FE23_05, HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(feed.getOnHandKg()).isEqualByComparingTo("99.999");
    }

    @Test
    void voidUtcid04_checksCombinedQuantityFromMultipleLots() {
        voidableReceipt("POSTED", "9", receiptLine(feed, 5), receiptLine(feed, 5));
        assertVoidRejected(77L, 2, MessageCodes.FE23_05, HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(feed.getOnHandKg()).isEqualByComparingTo("9");
    }

    @Test
    void voidUtcid05_rejectsStaleVersion() {
        voidableReceipt("POSTED", "150");
        assertVoidRejected(77L, 1, MessageCodes.COM_05, HttpStatus.CONFLICT);
    }

    @Test
    void voidUtcid06_rejectsDraftReceipt() {
        voidableReceipt("DRAFT", "100");
        assertVoidRejected(77L, 2, MessageCodes.COM_05, HttpStatus.CONFLICT);
    }

    @Test
    void voidUtcid07_rejectsAlreadyVoidedReceipt() {
        voidableReceipt("VOIDED", "100");
        assertVoidRejected(77L, 2, MessageCodes.COM_05, HttpStatus.CONFLICT);
    }

    @Test
    void voidUtcid08_hidesReceiptFromAnotherFarm() {
        assertVoidRejected(78L, 2, MessageCodes.COM_08, HttpStatus.NOT_FOUND);
        verify(receipts).lockByIdAndFarm(78L, 12L);
    }

    @Test
    void voidUtcid09_doesNotMutateAnyFeedWhenAnotherFeedHasInsufficientStock() {
        var second = new FeedItem();
        second.setId(100L);
        second.setCode("TA-02");
        second.setOnHandKg(BigDecimal.valueOf(5));
        when(feeds.lockByIdAndFarm(100L, 12L)).thenReturn(Optional.of(second));
        voidableReceipt("POSTED", "10", receiptLine(feed, 5), receiptLine(second, 6));

        assertVoidRejected(77L, 2, MessageCodes.FE23_05, HttpStatus.UNPROCESSABLE_ENTITY);

        assertThat(feed.getOnHandKg()).isEqualByComparingTo("10");
        assertThat(second.getOnHandKg()).isEqualByComparingTo("5");
    }

    private void voidableReceipt(String status, String stock, FeedReceiptLine... receiptLines) {
        var receipt = new FeedReceipt();
        ReflectionTestUtils.setField(receipt, "id", 77L);
        ReflectionTestUtils.setField(receipt, "version", 2);
        receipt.setFarm(farm);
        receipt.setSupplier(supplier);
        receipt.setCode("PNK-2026-000077");
        receipt.setStatus(status);
        receipt.setTotalPayable(AMOUNT);
        feed.setCode("TA-01");
        feed.setOnHandKg(new BigDecimal(stock));
        feed.setAvgUnitCost(BigDecimal.valueOf(11000));
        when(receipts.lockByIdAndFarm(77L, 12L)).thenReturn(Optional.of(receipt));
        doReturn(List.of(receiptLines)).when(lines).findByReceipt_IdOrderByIdAsc(77L);
        when(payments.sumByFeedReceipt(77L, PaymentRecordStatus.RECORDED)).thenReturn(200000L);
    }

    private static FeedReceiptLine receiptLine(FeedItem item, int received) {
        var receiptLine = new FeedReceiptLine();
        receiptLine.setFeedItem(item);
        receiptLine.setFeedCodeSnapshot(item.getId() == 99L ? "TA-01" : "TA-02");
        receiptLine.setKgReceived(BigDecimal.valueOf(received));
        receiptLine.setLineAmount(received * 12000L);
        return receiptLine;
    }

    private void assertVoidedReceipt() {
        var result = service.voidReceipt(12L, 77L, new VoidReceiptRequest("Duplicate receipt", 2));
        assertThat(result.status()).isEqualTo("VOIDED");
        assertThat(result.voidReason()).isEqualTo("Duplicate receipt");
        assertThat(result.amountPaid()).isEqualTo(200000L);
        verify(payments).sumByFeedReceipt(77L, PaymentRecordStatus.RECORDED);
        verifyNoMoreInteractions(payments);
        verifyNoInteractions(paymentWriter);
    }

    private void assertVoidRejected(long receiptId, int version, String code, HttpStatus status) {
        assertThatThrownBy(() -> service.voidReceipt(12L, receiptId, new VoidReceiptRequest("Duplicate receipt", version)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(code);
                assertThat(error.getStatus()).isEqualTo(status);
            });
        verifyNoInteractions(movements, paymentWriter);
        verify(feeds, never()).saveAndFlush(any(FeedItem.class));
    }

    private void assertDraft(ReceiptView result) {
        assertThat(result.status()).isEqualTo("DRAFT");
        assertThat(feed.getOnHandKg()).isEqualByComparingTo("100");
        assertThat(feed.getAvgUnitCost()).isEqualByComparingTo("10000");
        verifyNoInteractions(movements, paymentWriter);
    }

    private void assertRejected(CreateReceiptRequest request, String code, HttpStatus status, String field) {
        assertThatThrownBy(() -> submit(request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus()).isEqualTo(status);
            if (field != null) assertThat(error.getParams()).containsEntry("field", field);
        });
        verifyNoInteractions(movements, paymentWriter);
    }

    private ReceiptView submit(CreateReceiptRequest request) {
        return service.createReceipt(12L, request, request.postNow());
    }

    private static CreateReceiptRequest kg(LocalDate date, LocalDate expiry, boolean post) {
        return request(date, 88L, expiry, 100, "kg", 0, 0, post);
    }

    private static CreateReceiptRequest request(LocalDate date, long supplier, LocalDate expiry, long quantity, String unit,
        long transport, long payment, boolean post) {
        return new CreateReceiptRequest(date, supplier, null, null, null, null, transport, payment,
            payment == 0 ? null : PaymentMethod.CASH, payment == 0 ? null : TODAY, null,
            List.of(new ReceiptLineRequest(99L, "LOT-01", expiry, BigDecimal.valueOf(quantity), unit, 12000L)), post);
    }
}
