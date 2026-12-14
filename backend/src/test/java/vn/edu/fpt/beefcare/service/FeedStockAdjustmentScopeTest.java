package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.repository.*;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.AdjustmentView;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.StockAdjustmentLine;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.StockAdjustmentRequest;

class FeedStockAdjustmentScopeTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 26);
    private static final Instant NOW = Instant.parse("2026-11-26T05:00:00Z");
    private static final String PERIODIC = "PERIODIC_COUNT";
    private final FeedItemRepository feeds = mock(FeedItemRepository.class);
    private final FeedStockMovementRepository movements = mock(FeedStockMovementRepository.class);
    private final FeedStockAdjustmentRepository adjustments = mock(FeedStockAdjustmentRepository.class);
    private final FeedStockAdjustmentLineRepository lines = mock(FeedStockAdjustmentLineRepository.class);
    private final FarmAccessService access = mock(FarmAccessService.class);
    private final FarmClock clock = new FarmClock(Clock.fixed(NOW, FarmTimeZones.OFFSET));
    private final FeedStockAdjustmentService service = new FeedStockAdjustmentService(
        access, clock, feeds, movements, adjustments, lines, mock(CodeSequenceService.class), mock(OutboxService.class)
    );
    private final FeedItem feed = new FeedItem();

    @BeforeEach
    void prepareStock() {
        var farm = new Farm();
        farm.setId(12L);
        when(access.require(12L, FarmAction.MANAGE_FEED)).thenReturn(new FarmContext(farm, new AppUser(), FarmRole.OWNER));
        feed.setId(99L);
        feed.setFarm(farm);
        feed.setAvailable(true);
        feed.setOnHandKg(BigDecimal.valueOf(200));
        feed.setAvgUnitCost(BigDecimal.valueOf(10000));
    }

    @Test
    void utcid01_postsVarianceAndReducesCurrentStock() {
        storedFeed();
        var result = service.create(12L, request(DAY, PERIODIC, true, count(190, "Count shortage")));

        assertThat(result.status()).isEqualTo("POSTED");
        assertThat(result.totalValue()).isEqualTo(-100000L);
        assertThat(result.lines()).singleElement().satisfies(line -> {
            assertThat(line.systemKg()).isEqualByComparingTo("200");
            assertThat(line.countedKg()).isEqualByComparingTo("190");
            assertThat(line.differenceKg()).isEqualByComparingTo("-10");
        });
        assertMovement("190");
    }

    @Test
    void utcid02_savesDraftWithoutChangingStockOrRequiringReason() {
        storedFeed();
        var result = service.create(12L, request(DAY, PERIODIC, false, count(190, null)));

        assertThat(result.status()).isEqualTo("DRAFT");
        assertDifference(result, "-10");
        assertThat(feed.getOnHandKg()).isEqualByComparingTo("200");
        verify(movements, never()).save(any());
    }

    @Test
    void utcid03_postsZeroVarianceWithoutReasonOrMovement() {
        storedFeed();
        var result = service.create(12L, request(DAY, PERIODIC, true, count(200, null)));

        assertThat(result.status()).isEqualTo("POSTED");
        assertThat(result.totalValue()).isZero();
        assertDifference(result, "0");
        verify(movements, never()).save(any());
    }

    @Test
    void utcid04_requiresReasonWhenPostingNonzeroVariance() {
        storedFeed();
        assertRejected(request(DAY, PERIODIC, true, count(190, null)), MessageCodes.FE23_08, HttpStatus.BAD_REQUEST, "reason");
    }

    @Test
    void utcid05_rejectsFutureCount() {
        assertRejected(request(DAY.plusDays(1), PERIODIC, true, count(190, "Count shortage")),
            MessageCodes.COM_07, HttpStatus.UNPROCESSABLE_ENTITY, null);
    }

    @Test
    void utcid06_rejectsInvalidAdjustmentType() {
        assertRejected(request(DAY, "UNKNOWN", true, count(190, "Count shortage")), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "adjustmentType");
    }

    @Test
    void utcid07_rejectsDuplicateFeedItems() {
        var line = count(190, "Count shortage");
        assertRejected(request(DAY, PERIODIC, true, line, line), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "lines");
    }

    @Test
    void utcid08_rejectsInactiveFeed() {
        storedFeed();
        feed.setAvailable(false);
        assertRejected(request(DAY, PERIODIC, true, count(190, "Count shortage")),
            MessageCodes.COM_08, HttpStatus.UNPROCESSABLE_ENTITY, "feedItemId");
    }

    @Test
    void utcid09_excludesReceiptThatOccurredAfterCountDay() {
        storedFeed();
        feed.setOnHandKg(BigDecimal.valueOf(210));
        var receipt = new FeedStockMovement();
        receipt.setQuantityKg(BigDecimal.TEN);
        receipt.setMovementType("RECEIPT");
        Instant endOfCount = DAY.plusDays(1).atStartOfDay(FarmTimeZones.OFFSET).toInstant();
        receipt.setOccurredAt(endOfCount.plusSeconds(1));
        when(movements.findByFarm_IdAndFeedItem_IdAndOccurredAtGreaterThanEqual(12L, 99L, endOfCount)).thenReturn(List.of(receipt));

        var result = service.create(12L, request(DAY, PERIODIC, true, count(190, "Count shortage")));

        assertThat(result.status()).isEqualTo("POSTED");
        assertThat(result.lines()).singleElement().satisfies(line -> assertThat(line.systemKg()).isEqualByComparingTo("200"));
        assertDifference(result, "-10");
        assertMovement("200");
    }

    private void storedFeed() {
        when(feeds.findByIdAndFarm_Id(99L, 12L)).thenReturn(Optional.of(feed));
        when(feeds.lockByIdAndFarm(99L, 12L)).thenReturn(Optional.of(feed));
        when(adjustments.saveAndFlush(any(FeedStockAdjustment.class))).thenAnswer(call -> {
            FeedStockAdjustment adjustment = call.getArgument(0);
            ReflectionTestUtils.setField(adjustment, "id", 44L);
            return adjustment;
        });
        var stored = new ArrayList<FeedStockAdjustmentLine>();
        when(lines.save(any(FeedStockAdjustmentLine.class))).thenAnswer(call -> {
            FeedStockAdjustmentLine line = call.getArgument(0);
            if (!stored.contains(line)) stored.add(line);
            return line;
        });
        when(lines.findByAdjustment_IdOrderByIdAsc(44L)).thenAnswer(call -> List.copyOf(stored));
    }

    private void assertMovement(String closingStock) {
        var movement = ArgumentCaptor.forClass(FeedStockMovement.class);
        verify(movements).save(movement.capture());
        assertThat(movement.getValue().getMovementType()).isEqualTo("ADJUSTMENT");
        assertThat(movement.getValue().getQuantityKg()).isEqualByComparingTo("-10");
        assertThat(movement.getValue().getBalanceAfterKg()).isEqualByComparingTo(closingStock);
        assertThat(feed.getOnHandKg()).isEqualByComparingTo(closingStock);
    }

    private void assertRejected(StockAdjustmentRequest request, String code, HttpStatus status, String field) {
        assertThatThrownBy(() -> service.create(12L, request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus()).isEqualTo(status);
            if (field != null) assertThat(error.getParams()).containsEntry("field", field);
        });
        verify(movements, never()).save(any());
        verify(feeds, never()).saveAndFlush(any());
    }

    private static void assertDifference(AdjustmentView result, String expected) {
        assertThat(result.lines()).singleElement().satisfies(line -> assertThat(line.differenceKg()).isEqualByComparingTo(expected));
    }

    private static StockAdjustmentLine count(int countedKg, String reason) {
        return new StockAdjustmentLine(99L, BigDecimal.valueOf(countedKg), reason);
    }

    private static StockAdjustmentRequest request(LocalDate day, String type, boolean post, StockAdjustmentLine... lines) {
        return new StockAdjustmentRequest(day, type, null, List.of(lines), post);
    }
}
