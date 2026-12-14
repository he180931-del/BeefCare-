package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.PurposeType;
import vn.edu.fpt.beefcare.repository.*;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.ConsumptionReport;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.ConsumptionReportRequest;

@ExtendWith(MockitoExtension.class)
class FeedConsumptionScopeTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 1);
    private static final LocalDate TO = FROM.plusDays(9);
    @Mock FarmAccessService access;
    @Mock FarmClock clock;
    @Mock EntityManager em;
    @Mock FeedingRecordRepository records;
    @Mock FeedingRecordLineRepository lines;
    @Mock FeedStockMovementRepository movements;
    @Mock FeedReceiptRepository receipts;
    @Mock FeedReceiptLineRepository receivedLines;
    @InjectMocks FeedManagementService service;

    @Test
    void utcid01_groupsByPenAndCalculatesFromFortyHeadDays() {
        standardFeeding();

        var report = report("PEN");

        assertThat(report.groupBy()).isEqualTo("PEN");
        assertThat(report.total().days()).isEqualByComparingTo("10");
        assertThat(report.total().headDays()).isEqualByComparingTo("40");
        assertThat(report.total().kg()).isEqualByComparingTo("54");
        assertThat(report.total().cost()).isEqualTo(540000L);
        assertThat(report.total().kgPerHeadDay()).isEqualByComparingTo("1.35");
        assertThat(report.rows()).singleElement().satisfies(row -> {
            assertThat(row.group()).isEqualTo("A-01");
            assertThat(row.variancePct()).isEqualByComparingTo("-0.1");
        });
    }

    @Test
    void utcid02_groupsByHerdAndSeparatesAdjustmentLoss() {
        standardFeeding();
        var loss = new FeedStockMovement();
        loss.setSourceType("STOCK_ADJUSTMENT");
        loss.setQuantityKg(BigDecimal.valueOf(-5));
        loss.setUnitCost(BigDecimal.valueOf(10000));
        when(movements.findByFarm_IdAndOccurredAtGreaterThanEqualAndOccurredAtLessThan(12L,
            FROM.atStartOfDay(FarmTimeZones.OFFSET).toInstant(), TO.plusDays(1).atStartOfDay(FarmTimeZones.OFFSET).toInstant()))
            .thenReturn(List.of(loss));

        var report = report("HERD_GROUP");

        assertThat(report.groupBy()).isEqualTo("HERD_GROUP");
        assertThat(report.rows()).singleElement().satisfies(row -> {
            assertThat(row.group()).isEqualTo("FATTENING");
            assertThat(row.kg()).isEqualByComparingTo("54");
        });
        assertThat(report.adjustmentLosses().kg()).isEqualByComparingTo("5");
        assertThat(report.adjustmentLosses().value()).isEqualTo(50000L);
    }

    @Test
    void utcid03_groupsByFeedAndExcludesVoidedConsumption() {
        var pen = pen();
        occupancy(pen);
        when(records.findByFarm_IdAndFeedingDateBetweenOrderByFeedingDateDescSessionNoAsc(12L, FROM, TO))
            .thenReturn(List.of(feeding(1L, pen, "VALID"), feeding(2L, pen, "VOIDED")));
        when(lines.findByFeedingRecord_Id(1L)).thenReturn(List.of(line(60, 54)));
        lenient().when(lines.findByFeedingRecord_Id(2L)).thenReturn(List.of(line(20, 20)));

        var report = report("FEED");

        assertThat(report.groupBy()).isEqualTo("FEED");
        assertThat(report.total().kg()).isEqualByComparingTo("54");
        assertThat(report.rows()).singleElement().satisfies(row -> assertThat(row.group()).isEqualTo("TA-01"));
        assertThat(report.costByFeed()).singleElement().satisfies(row -> assertThat(row.cost()).isEqualTo(540000L));
        verify(lines, never()).findByFeedingRecord_Id(2L);
    }

    @Test
    void utcid04_hasZeroTotalsWhenThereAreNoRecordsOrHeadDays() {
        var report = report("PEN");

        assertThat(report.total().headDays()).isZero();
        assertThat(report.total().kg()).isZero();
        assertThat(report.total().kgPerHeadDay()).isZero();
    }

    @Test
    void utcid05_omitsVarianceRatioWhenPlannedConsumptionIsZero() {
        when(records.findByFarm_IdAndFeedingDateBetweenOrderByFeedingDateDescSessionNoAsc(12L, FROM, TO))
            .thenReturn(List.of(feeding(1L, pen(), "VALID")));
        when(lines.findByFeedingRecord_Id(1L)).thenReturn(List.of(line(0, 10)));

        var report = report("PEN");

        assertThat(report.total().kg()).isEqualByComparingTo("10");
        assertThat(report.rawRows()).singleElement().satisfies(row -> assertThat(row.varianceRatio()).isNull());
    }

    @Test
    void utcid06_includesPostedReceiptsInSameDayPeriodTotals() {
        var receipt = new FeedReceipt();
        ReflectionTestUtils.setField(receipt, "id", 77L);
        receipt.setReceiptDate(FROM);
        receipt.setStatus("POSTED");
        receipt.setTotalPayable(200000L);
        var line = new FeedReceiptLine();
        line.setKgReceived(BigDecimal.valueOf(20));
        when(receipts.findByFarm_IdOrderByReceiptDateDescIdDesc(12L)).thenReturn(List.of(receipt));
        when(receivedLines.findByReceipt_IdOrderByIdAsc(77L)).thenReturn(List.of(line));

        var report = report(FROM, FROM, "PEN");

        assertThat(report.total().days()).isEqualByComparingTo("1");
        assertThat(report.tiles().receiptCount()).isEqualTo(1L);
        assertThat(report.tiles().receivedKg()).isEqualByComparingTo("20");
        assertThat(report.tiles().receivedAmount()).isEqualTo(200000L);
    }

    @Test
    void utcid07_allowsExactlyTwentyFourMonths() {
        var report = report(FROM.minusMonths(24), FROM, "PEN");

        assertThat(report.total().days()).isEqualByComparingTo("731");
        assertThat(report.total().kg()).isZero();
    }

    @Test
    void utcid08_rejectsOneDayBeyondTwentyFourMonths() {
        rejects(FROM.minusMonths(24), FROM.plusDays(1), HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void utcid09_rejectsReversedDates() {
        rejects(FROM.plusDays(10), TO, HttpStatus.BAD_REQUEST);
    }

    private ConsumptionReport report(String group) {
        return report(FROM, TO, group);
    }

    private ConsumptionReport report(LocalDate from, LocalDate to, String group) {
        when(clock.zone()).thenReturn(FarmTimeZones.OFFSET);
        return service.consumptionReport(12L, new ConsumptionReportRequest(from, to, group));
    }

    private void rejects(LocalDate from, LocalDate to, HttpStatus status) {
        assertThatThrownBy(() -> service.consumptionReport(12L, new ConsumptionReportRequest(from, to, "PEN")))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_10);
                assertThat(error.getStatus()).isEqualTo(status);
                assertThat(error.getParams()).containsEntry("field", "period");
            });
        verifyNoInteractions(records, em, movements, receipts);
    }

    private void standardFeeding() {
        var pen = pen();
        occupancy(pen);
        when(records.findByFarm_IdAndFeedingDateBetweenOrderByFeedingDateDescSessionNoAsc(12L, FROM, TO))
            .thenReturn(List.of(feeding(1L, pen, "VALID")));
        when(lines.findByFeedingRecord_Id(1L)).thenReturn(List.of(line(60, 54)));
    }

    @SuppressWarnings("unchecked")
    private void occupancy(Pen pen) {
        var purpose = new ProductionPurpose();
        purpose.setPurposeType(PurposeType.FATTENING);
        var rows = LongStream.rangeClosed(1, 4).mapToObj(id -> {
            var animal = new Cattle();
            animal.setId(id);
            animal.setPurpose(purpose);
            var assignment = new PenAssignment();
            assignment.setCattle(animal);
            assignment.setPen(pen);
            assignment.setFromDate(FROM);
            return assignment;
        }).toList();
        TypedQuery<PenAssignment> query = mock(TypedQuery.class, RETURNS_SELF);
        when(em.createQuery(anyString(), eq(PenAssignment.class))).thenReturn(query);
        when(query.getResultList()).thenReturn(rows);
    }

    private static Pen pen() {
        var pen = new Pen();
        pen.setId(21L);
        pen.setCode("A-01");
        return pen;
    }

    private static FeedingRecord feeding(long id, Pen pen, String status) {
        var record = new FeedingRecord();
        ReflectionTestUtils.setField(record, "id", id);
        var ration = new FeedRationVersion();
        ration.setHerdGroup("FATTENING");
        record.setRationVersion(ration);
        record.setPen(pen);
        record.setFeedingDate(FROM);
        record.setStatus(status);
        record.setHeadCount(4);
        return record;
    }

    private static FeedingRecordLine line(int planned, int actual) {
        var feed = new FeedItem();
        feed.setId(99L);
        feed.setCode("TA-01");
        feed.setName("Hay");
        var line = new FeedingRecordLine();
        line.setFeedItem(feed);
        line.setPlannedKg(BigDecimal.valueOf(planned));
        line.setActualKg(BigDecimal.valueOf(actual));
        line.setTotalCost(actual * 10000L);
        return line;
    }
}
