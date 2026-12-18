package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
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
import vn.edu.fpt.beefcare.repository.*;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.FeedingCorrectionRequest;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.FeedingLineRequest;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.FeedingView;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.RecordFeedingRequest;

class FeedRecordFeedingScopeTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 26);
    private final FarmClock clock = new FarmClock(Clock.fixed(Instant.parse("2026-11-26T05:00:00Z"), FarmTimeZones.OFFSET));
    private final FarmAccessService access = mock(FarmAccessService.class);
    private final FeedItemRepository feeds = mock(FeedItemRepository.class);
    private final FeedStockMovementRepository movements = mock(FeedStockMovementRepository.class);
    private final FeedRationPenRepository rationPens = mock(FeedRationPenRepository.class);
    private final FeedRationComponentRepository components = mock(FeedRationComponentRepository.class);
    private final PenRepository pens = mock(PenRepository.class);
    private final PenAssignmentRepository assignments = mock(PenAssignmentRepository.class);
    private final FeedingRecordRepository records = mock(FeedingRecordRepository.class);
    private final FeedingRecordLineRepository lines = mock(FeedingRecordLineRepository.class);
    private final OutboxService outbox = mock(OutboxService.class);
    private final RecordRevisionService revisions = mock(RecordRevisionService.class);
    private final FeedManagementService service = new FeedManagementService(
        access, clock, feeds, null, null, null, null, null, null, null, movements, outbox, null, rationPens, components,
        pens, assignments, records, lines, revisions, null, mock(EntityManager.class)
    );
    private final Farm farm = new Farm();
    private final Pen pen = new Pen();
    private final FeedItem feed = new FeedItem();

    @BeforeEach
    void setUp() {
        farm.setId(12L);
        when(access.require(12L, FarmAction.MANAGE_FEEDING)).thenReturn(new FarmContext(farm, new AppUser(), FarmRole.OWNER));
        pen.setId(21L);
        pen.setCode("A-01");
        pen.setStatus(ActiveStatus.ACTIVE);
        feed.setId(99L);
        feed.setCode("TA-01");
        feed.setName("Hay");
        feed.setAvailable(true);
        feed.setAvgUnitCost(BigDecimal.valueOf(10000));
        feed.setOnHandKg(BigDecimal.valueOf(100));
        when(pens.lockAllByFarmIdAndIdIn(12L, List.of(21L))).thenReturn(List.of(pen));
        when(assignments.countAssignedAt(21L, DAY)).thenReturn(12L);
        when(feeds.lockByIdAndFarm(99L, 12L)).thenReturn(Optional.of(feed));
        when(records.saveAndFlush(any(FeedingRecord.class))).thenAnswer(call -> {
            FeedingRecord record = call.getArgument(0);
            ReflectionTestUtils.setField(record, "id", 71L);
            return record;
        });
        var saved = new AtomicReference<FeedingRecordLine>();
        when(lines.save(any(FeedingRecordLine.class))).thenAnswer(call -> {
            FeedingRecordLine line = call.getArgument(0);
            saved.set(line);
            return line;
        });
        when(lines.findByFeedingRecord_Id(71L)).thenAnswer(call -> List.of(saved.get()));
    }

    @Test
    void utcid01_recordsPlannedAndActualFeedingWithCost() {
        ration();
        var result = service.recordFeeding(12L, request("54"));

        assertThat(result.status()).isEqualTo("VALID");
        assertThat(result.headCount()).isEqualTo(12);
        assertThat(result.time()).isEqualTo(LocalTime.of(6, 30));
        assertThat(result.plannedTotalKg()).isEqualByComparingTo("60");
        assertThat(result.actualTotalKg()).isEqualByComparingTo("54");
        assertThat(result.lines()).singleElement().satisfies(line -> {
            assertThat(line.totalCost()).isEqualTo(540000L);
            assertThat(line.inRation()).isTrue();
        });
    }

    @Test
    void utcid02_acceptsQuantityEqualToStock() {
        ration();
        stock(40);
        var result = service.recordFeeding(12L, request("40"));
        assertThat(result.status()).isEqualTo("VALID");
        assertThat(result.actualTotalKg()).isEqualByComparingTo("40");
        assertThat(feed.getOnHandKg()).isZero();
    }

    @Test
    void utcid03_rejectsFiftyKgWhenOnlyFortyAreAvailable() {
        ration();
        stock(40);
        rejects(request("50"), MessageCodes.FE23_14, HttpStatus.UNPROCESSABLE_ENTITY, "stock", BigDecimal.valueOf(40));
        assertThat(feed.getOnHandKg()).isEqualByComparingTo("40");
    }

    @Test
    void utcid04_rejectsTomorrowsFeeding() {
        rejects(request(DAY.plusDays(1), 1, "54", null), MessageCodes.COM_07, HttpStatus.UNPROCESSABLE_ENTITY, null, null);
        verifyNoInteractions(pens, records);
    }

    @Test
    void utcid05_rejectsDuplicateValidRecordForSession() {
        when(records.findFirstByFarm_IdAndPen_IdAndFeedingDateAndSessionNoAndStatus(12L, 21L, DAY, 1, "VALID"))
            .thenReturn(Optional.of(new FeedingRecord()));
        rejects(request("54"), MessageCodes.FE23_13, HttpStatus.CONFLICT, null, null);
    }

    @Test
    void utcid06_rejectsEmptyPen() {
        when(assignments.countAssignedAt(21L, DAY)).thenReturn(0L);
        rejects(request("54"), MessageCodes.COM_05, HttpStatus.CONFLICT, "reason", "pen_empty");
    }

    @Test
    void utcid07_recordsActualQuantityWithoutEffectiveRation() {
        var result = service.recordFeeding(12L, request("10"));
        assertThat(result.rationVersionId()).isNull();
        assertThat(result.plannedTotalKg()).isZero();
        assertThat(result.actualTotalKg()).isEqualByComparingTo("10");
        assertThat(result.lines()).singleElement().satisfies(line -> assertThat(line.inRation()).isFalse());
    }

    @Test
    void utcid08_acceptsZeroStockWithAnExplanation() {
        ration();
        stock(0);
        var result = service.recordFeeding(12L, request(DAY, 1, "0", "Out of feed"));
        assertThat(result.status()).isEqualTo("VALID");
        assertThat(result.actualTotalKg()).isZero();
        assertThat(result.note()).isEqualTo("Out of feed");
        verifyNoInteractions(movements);
    }

    @Test
    void utcid09_requiresNoteWhenZeroIsRecordedAgainstEmptyStock() {
        ration();
        stock(0);
        rejects(request("0"), MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "field", "note");
    }

    @Test
    void utcid10_rejectsQuantityWithTwoDecimalPlaces() {
        ration();
        rejects(request("0.15"), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "field", "actualKg");
    }

    @Test
    void utcid11_rejectsSessionNotScheduledByRation() {
        ration();
        rejects(request(DAY, 2, "54", null), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "field", "sessionNo");
    }

    @Test
    void utcid12_rejectsConsumptionOfInactiveFeed() {
        ration();
        feed.setAvailable(false);
        rejects(request("54"), MessageCodes.FE23_21, HttpStatus.UNPROCESSABLE_ENTITY, "feed", "Hay");
    }

    @Test
    void correctUtcid01_returnsDifferenceAtOriginalCostAndRecordsRevision() {
        recordedFeeding("VALID");
        var result = correct(correction("Wrong scale reading", 2, 99L, 50));

        assertThat(result.status()).isEqualTo("VALID");
        assertCorrected(result, "50", 500000);
        assertCorrectionMovement("10", "10000");
        verify(revisions).record(any(), eq("FeedingRecord"), eq(71L), eq(RecordRevisionService.CORRECT), eq("Wrong scale reading"), any(), any());
        assertThat(feed.getOnHandKg()).isEqualByComparingTo("30");
    }

    @Test
    void correctUtcid02_costsOnlyAdditionalQuantityAtCurrentPrice() {
        recordedFeeding("VALID");
        var result = correct(correction("Wrong scale reading", 2, 99L, 70));

        assertCorrected(result, "70", 720000);
        assertCorrectionMovement("-10", "12000");
        assertThat(feed.getOnHandKg()).isEqualByComparingTo("10");
    }

    @Test
    void correctUtcid03_keepsCostAndWritesNoMovementWhenQuantityIsUnchanged() {
        recordedFeeding("VALID");
        assertCorrected(correct(correction("Wrong scale reading", 2, 99L, 60)), "60", 600000);
        verifyNoInteractions(movements);
    }

    @Test
    void correctUtcid04_rejectsIncreaseBeyondAvailableStock() {
        recordedFeeding("VALID");
        correctionRejected(correction("Wrong scale reading", 2, 99L, 81), MessageCodes.FE23_14, HttpStatus.UNPROCESSABLE_ENTITY, null);
    }

    @Test
    void correctUtcid05_rejectsReasonShorterThanFiveCharacters() {
        correctionRejected(correction("abcd", 2, 99L, 50), MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "reason");
        verifyNoInteractions(records);
    }

    @Test
    void correctUtcid06_rejectsStaleRecordVersion() {
        recordedFeeding("VALID");
        correctionRejected(correction("Wrong scale reading", 1, 99L, 50), MessageCodes.COM_05, HttpStatus.CONFLICT, null);
    }

    @Test
    void correctUtcid07_rejectsVoidedRecord() {
        recordedFeeding("VOIDED");
        correctionRejected(correction("Wrong scale reading", 2, 99L, 50), MessageCodes.COM_05, HttpStatus.CONFLICT, null);
    }

    @Test
    void correctUtcid08_rejectsReplacingOriginalFeed() {
        recordedFeeding("VALID");
        correctionRejected(correction("Wrong scale reading", 2, 100L, 50), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "lines");
    }

    @Test
    void correctUtcid09_rejectsNegativeActualQuantity() {
        recordedFeeding("VALID");
        correctionRejected(correction("Wrong scale reading", 2, 99L, -1), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "actualKg");
    }

    @Test
    void correctUtcid10_rejectsIncreasingInactiveFeedQuantity() {
        recordedFeeding("VALID");
        feed.setAvailable(false);
        correctionRejected(correction("Wrong scale reading", 2, 99L, 61), MessageCodes.FE23_21, HttpStatus.UNPROCESSABLE_ENTITY, null);
    }

    private void recordedFeeding(String status) {
        stock(20);
        feed.setAvgUnitCost(BigDecimal.valueOf(12000));
        var record = new FeedingRecord();
        ReflectionTestUtils.setField(record, "id", 71L);
        ReflectionTestUtils.setField(record, "version", 2);
        record.setPen(pen);
        record.setStatus(status);
        record.setFeedingDate(DAY);
        record.setSessionNo(1);
        var line = new FeedingRecordLine();
        line.setFeedItem(feed);
        line.setFeedCodeSnapshot("TA-01");
        line.setFeedNameSnapshot("Hay");
        line.setPlannedKg(BigDecimal.valueOf(60));
        line.setActualKg(BigDecimal.valueOf(60));
        line.setCostPerKg(BigDecimal.valueOf(10000));
        line.setTotalCost(600000L);
        when(records.lockByIdAndFarm(71L, 12L)).thenReturn(Optional.of(record));
        doReturn(List.of(line)).when(lines).findByFeedingRecord_Id(71L);
    }

    private void assertCorrectionMovement(String kg, String cost) {
        var captor = ArgumentCaptor.forClass(FeedStockMovement.class);
        verify(movements).save(captor.capture());
        assertThat(captor.getValue().getMovementType()).isEqualTo("FEEDING_CORRECTION");
        assertThat(captor.getValue().getQuantityKg()).isEqualByComparingTo(kg);
        assertThat(captor.getValue().getUnitCost()).isEqualByComparingTo(cost);
    }

    private static void assertCorrected(FeedingView result, String kg, long cost) {
        assertThat(result.actualTotalKg()).isEqualByComparingTo(kg);
        assertThat(result.lines()).singleElement().satisfies(line -> assertThat(line.totalCost()).isEqualTo(cost));
    }

    private void correctionRejected(FeedingCorrectionRequest request, String code, HttpStatus status, String field) {
        assertThatThrownBy(() -> correct(request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus()).isEqualTo(status);
            if (field != null) assertThat(error.getParams()).containsEntry("field", field);
        });
        verifyNoInteractions(movements, revisions, outbox);
        verify(feeds, never()).saveAndFlush(any());
    }

    private FeedingView correct(FeedingCorrectionRequest request) {
        return service.correctFeeding(12L, 71L, request);
    }

    private static FeedingCorrectionRequest correction(String reason, int version, long item, int actual) {
        return new FeedingCorrectionRequest(reason, version, null, List.of(new FeedingLineRequest(item, BigDecimal.valueOf(actual))));
    }

    private void ration() {
        var version = new FeedRationVersion();
        ReflectionTestUtils.setField(version, "id", 82L);
        version.setFarm(farm);
        version.setEffectiveFrom(DAY);
        version.setSessionsPerDay(1);
        version.setSessionTimes("06:30");
        var link = new FeedRationPen();
        link.setRationVersion(version);
        link.setPen(pen);
        when(rationPens.findByPen_Id(21L)).thenReturn(List.of(link));
        var component = new FeedRationComponent();
        component.setFeedItem(feed);
        component.setFeedCodeSnapshot("TA-01");
        component.setFeedNameSnapshot("Hay");
        component.setSession1(BigDecimal.valueOf(5));
        when(components.findByRationVersion_Id(82L)).thenReturn(List.of(component));
    }

    private void stock(int quantity) {
        feed.setOnHandKg(BigDecimal.valueOf(quantity));
    }

    private void rejects(RecordFeedingRequest request, String code, HttpStatus status, String parameter, Object value) {
        assertThatThrownBy(() -> service.recordFeeding(12L, request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus()).isEqualTo(status);
            if (parameter != null) assertThat(error.getParams()).containsEntry(parameter, value);
        });
        verifyNoInteractions(movements, outbox);
    }

    private static RecordFeedingRequest request(String kg) {
        return request(DAY, 1, kg, null);
    }

    private static RecordFeedingRequest request(LocalDate date, int session, String kg, String note) {
        return new RecordFeedingRequest(21L, date, session, null, null, null, note,
            List.of(new FeedingLineRequest(99L, new BigDecimal(kg))));
    }
}
