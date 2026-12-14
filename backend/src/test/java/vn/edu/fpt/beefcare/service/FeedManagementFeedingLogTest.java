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
import vn.edu.fpt.beefcare.domain.FeedingRecord;
import vn.edu.fpt.beefcare.domain.FeedingRecordLine;
import vn.edu.fpt.beefcare.domain.Pen;
import vn.edu.fpt.beefcare.repository.FeedingRecordLineRepository;
import vn.edu.fpt.beefcare.repository.FeedingRecordRepository;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.FeedingView;

@ExtendWith(MockitoExtension.class)
class FeedManagementFeedingLogTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);
    private static final long FARM_ID = 12L;

    @Mock FarmAccessService access;
    @Mock FeedingRecordRepository records;
    @Mock FeedingRecordLineRepository lines;
    @Mock RecordRevisionService revisions;
    @InjectMocks FeedManagementService feed;

    @Test
    void utcid01_returnsSameDaySessionAndActualQuantity() {
        var record = record(1L, TODAY, "VALID");
        var item = new FeedItem();
        item.setId(99L);
        var line = new FeedingRecordLine();
        line.setFeedItem(item);
        line.setActualKg(BigDecimal.valueOf(54));
        line.setPlannedKg(BigDecimal.valueOf(60));
        when(lines.findByFeedingRecord_Id(1L)).thenReturn(List.of(line));
        returns(TODAY, TODAY, record);

        assertThat(feed.feedingLog(FARM_ID, TODAY, TODAY)).singleElement().satisfies(row -> {
            assertThat(row.feedingDate()).isEqualTo(TODAY);
            assertThat(row.sessionNo()).isEqualTo(1);
            assertThat(row.actualTotalKg()).isEqualByComparingTo("54");
        });
        verify(records).findByFarm_IdAndFeedingDateBetweenOrderByFeedingDateDescSessionNoAsc(FARM_ID, TODAY, TODAY);
    }

    @Test
    void utcid02_preservesRepositoryDateOrder() {
        var yesterday = TODAY.minusDays(1);
        returns(yesterday, TODAY, record(1L, TODAY, "VALID"), record(2L, yesterday, "VALID"));

        assertThat(feed.feedingLog(FARM_ID, yesterday, TODAY)).extracting(FeedingView::feedingDate).containsExactly(TODAY, yesterday);
    }

    @Test
    void utcid03_returnsEmptyLog() {
        returns(TODAY, TODAY);

        assertThat(feed.feedingLog(FARM_ID, TODAY, TODAY)).isEmpty();
    }

    @Test
    void utcid04_keepsVoidedRowsInTheLog() {
        returns(TODAY, TODAY, record(1L, TODAY, "VOIDED"));

        assertThat(feed.feedingLog(FARM_ID, TODAY, TODAY)).extracting(FeedingView::status).containsExactly("VOIDED");
    }

    @Test
    void utcid05_rejectsMissingStartDate() {
        assertInvalidPeriod(null, TODAY);
    }

    @Test
    void utcid06_rejectsMissingEndDate() {
        assertInvalidPeriod(TODAY, null);
    }

    @Test
    void utcid07_rejectsReversedPeriod() {
        assertInvalidPeriod(TODAY.plusDays(1), TODAY);
    }

    private void assertInvalidPeriod(LocalDate from, LocalDate to) {
        assertThatThrownBy(() -> feed.feedingLog(FARM_ID, from, to)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(MessageCodes.COM_10);
            assertThat(error.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(error.getParams()).containsEntry("field", "period");
        });
        verifyNoInteractions(records);
    }

    private void returns(LocalDate from, LocalDate to, FeedingRecord... result) {
        when(records.findByFarm_IdAndFeedingDateBetweenOrderByFeedingDateDescSessionNoAsc(FARM_ID, from, to)).thenReturn(List.of(result));
    }

    private static FeedingRecord record(long id, LocalDate date, String status) {
        var pen = new Pen();
        pen.setId(21L);
        var record = new FeedingRecord();
        ReflectionTestUtils.setField(record, "id", id);
        record.setPen(pen);
        record.setFeedingDate(date);
        record.setSessionNo(1);
        record.setStatus(status);
        return record;
    }
}
