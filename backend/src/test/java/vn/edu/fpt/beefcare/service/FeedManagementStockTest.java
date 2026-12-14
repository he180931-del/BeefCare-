package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.FeedItem;
import vn.edu.fpt.beefcare.domain.FeedReceipt;
import vn.edu.fpt.beefcare.domain.FeedReceiptLine;
import vn.edu.fpt.beefcare.domain.FeedingRecord;
import vn.edu.fpt.beefcare.domain.FeedingRecordLine;
import vn.edu.fpt.beefcare.repository.FeedItemRepository;
import vn.edu.fpt.beefcare.repository.FeedReceiptLineRepository;
import vn.edu.fpt.beefcare.repository.FeedingRecordLineRepository;
import vn.edu.fpt.beefcare.repository.FeedingRecordRepository;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.StockView;

@ExtendWith(MockitoExtension.class)
class FeedManagementStockTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);
    @Mock FarmAccessService access;
    @Mock FarmClock clock;
    @Mock FeedItemRepository feeds;
    @Mock FeedReceiptLineRepository receipts;
    @Mock FeedingRecordRepository records;
    @Mock FeedingRecordLineRepository consumption;
    @InjectMocks FeedManagementService service;

    @Test
    void utcid01_projectsValueAverageUsageAndDaysOfCover() {
        FeedItem feed = stock("300");
        recentUsage(feed, "VALID", 420);

        assertThat(service.stock(12L)).singleElement().satisfies(row -> {
            assertThat(row.averageDailyUseKg()).isEqualByComparingTo("60");
            assertThat(row.stockValue()).isEqualByComparingTo("3000000");
            assertThat(row.daysOfCover()).isEqualByComparingTo("5.0");
            assertThat(row.status()).isEqualTo("SUFFICIENT");
        });
    }

    @Test
    void utcid02_ignoresVoidedUsage() {
        FeedItem feed = stock("300");
        recentUsage(feed, "VOIDED", 70);

        assertThat(service.stock(12L)).singleElement().satisfies(row -> {
            assertThat(row.averageDailyUseKg()).isZero();
            assertThat(row.daysOfCover()).isNull();
        });
        verifyNoInteractions(consumption);
    }

    @Test
    void utcid03_marksStockAtMinimumAsLow() {
        stock("100");
        assertBalance("100", "LOW");
    }

    @Test
    void utcid04_marksStockJustAboveMinimumAsSufficient() {
        stock("100.001");
        assertBalance("100.001", "SUFFICIENT");
    }

    @Test
    void utcid05_marksZeroStockWithUsageAsOutOfStock() {
        FeedItem feed = stock("0");
        recentUsage(feed, "VALID", 42);

        assertThat(service.stock(12L)).singleElement().satisfies(row -> {
            assertThat(row.averageDailyUseKg()).isEqualByComparingTo("6");
            assertThat(row.daysOfCover()).isEqualByComparingTo("0.0");
            assertThat(row.status()).isEqualTo("OUT_OF_STOCK");
        });
    }

    @Test
    void utcid06_includesPostedLotExpiringInThirtyDays() {
        stock("300");
        lots(lot("L30", "POSTED", 30));
        assertNearestLot("L30", TODAY.plusDays(30));
    }

    @Test
    void utcid07_excludesPostedLotBeyondThirtyDays() {
        stock("300");
        lots(lot("L31", "POSTED", 31));
        assertNearestLot(null, null);
    }

    @Test
    void utcid08_picksTheEarliestEligiblePostedLot() {
        stock("300");
        lots(lot("L00", "POSTED", -1), lot("L01", "DRAFT", 1), lot("L02", "VOIDED", 2),
            lot("L10", "POSTED", 10), lot("L12", "POSTED", 12));
        assertNearestLot("L10", TODAY.plusDays(10));
    }

    @Test
    void utcid09_doesNotReadStockWithoutPermission() {
        when(access.require(12L, FarmAction.VIEW_FEED_STOCK)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));

        assertThatThrownBy(() -> service.stock(12L)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(MessageCodes.COM_01);
            assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        });
        verifyNoInteractions(feeds, receipts, records, consumption);
    }

    private FeedItem stock(String kg) {
        var feed = new FeedItem();
        feed.setId(99L);
        feed.setCode("TA-01");
        feed.setOnHandKg(new BigDecimal(kg));
        feed.setAvgUnitCost(BigDecimal.valueOf(10000));
        feed.setMinimumStockKg(BigDecimal.valueOf(100));
        when(clock.today()).thenReturn(TODAY);
        when(feeds.findByFarm_IdOrderByNameAsc(12L)).thenReturn(List.of(feed));
        return feed;
    }

    private void recentUsage(FeedItem feed, String status, int kg) {
        var record = new FeedingRecord();
        ReflectionTestUtils.setField(record, "id", 1L);
        record.setStatus(status);
        record.setFeedingDate(TODAY);
        when(records.findByFarm_IdAndFeedingDateBetweenOrderByFeedingDateDescSessionNoAsc(12L, TODAY.minusDays(6), TODAY))
            .thenReturn(List.of(record));
        if ("VALID".equals(status)) {
            var line = new FeedingRecordLine();
            line.setFeedItem(feed);
            line.setActualKg(BigDecimal.valueOf(kg));
            when(consumption.findByFeedingRecord_Id(1L)).thenReturn(List.of(line));
        }
    }

    private void lots(FeedReceiptLine... lines) {
        when(receipts.findByFeedItem_IdOrderByExpiryDateAsc(99L)).thenReturn(List.of(lines));
    }

    private static FeedReceiptLine lot(String code, String status, int daysUntilExpiry) {
        var receipt = new FeedReceipt();
        receipt.setStatus(status);
        var line = new FeedReceiptLine();
        line.setReceipt(receipt);
        line.setLotNumber(code);
        line.setExpiryDate(TODAY.plusDays(daysUntilExpiry));
        return line;
    }

    private void assertBalance(String kg, String status) {
        assertThat(service.stock(12L)).singleElement().satisfies(row -> {
            assertThat(row.onHandKg()).isEqualByComparingTo(kg);
            assertThat(row.status()).isEqualTo(status);
        });
    }

    private void assertNearestLot(String code, LocalDate expiry) {
        assertThat(service.stock(12L)).singleElement().satisfies(row -> {
            assertThat(row.nearestLotNumber()).isEqualTo(code);
            assertThat(row.nearestLotExpiryDate()).isEqualTo(expiry);
        });
    }
}
