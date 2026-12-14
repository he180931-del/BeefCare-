package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.FeedItem;
import vn.edu.fpt.beefcare.repository.FeedItemRepository;
import vn.edu.fpt.beefcare.repository.FeedRationComponentRepository;
import vn.edu.fpt.beefcare.repository.FeedStockMovementRepository;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.FeedItemRequest;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.FeedItemView;

@ExtendWith(MockitoExtension.class)
class FeedManagementUpdateFeedItemTest {

    @Mock FarmAccessService access;
    @Mock FeedItemRepository feeds;
    @Mock FeedStockMovementRepository movements;
    @Mock FeedRationComponentRepository rationComponents;
    @Mock OutboxService outbox;
    @InjectMocks FeedManagementService service;

    @Test
    void utcid01_trimsNameAndUpdatesMinimumWithoutChangingUsedCode() {
        existingFeed();
        when(movements.existsByFeedItem_Id(99L)).thenReturn(true);
        var updated = save(request("TA-01", "  Timothy hay  ", "kg", BigDecimal.ONE, true, 2));

        assertThat(updated.code()).isEqualTo("TA-01");
        assertThat(updated.name()).isEqualTo("Timothy hay");
        assertThat(updated.available()).isTrue();
        assertThat(updated.minimumStockKg()).isEqualByComparingTo("20");
    }

    @Test
    void utcid02_changesUnreferencedCode() {
        existingFeed();
        assertThat(save(kgRequest("TA-12", true, 2)).code()).isEqualTo("TA-12");
    }

    @Test
    void utcid03_deactivatesAUsedFeedWithoutChangingItsCode() {
        existingFeed();
        when(movements.existsByFeedItem_Id(99L)).thenReturn(true);
        var updated = save(kgRequest("TA-01", false, 2));

        assertThat(updated.code()).isEqualTo("TA-01");
        assertThat(updated.available()).isFalse();
    }

    @Test
    void utcid04_savesBagConversion() {
        existingFeed();
        var updated = save(request("TA-01", "Timothy hay", "bag", BigDecimal.valueOf(25), true, 2));

        assertThat(updated.purchaseUnit()).isEqualTo("bag");
        assertThat(updated.kgPerPurchaseUnit()).isEqualByComparingTo("25");
    }

    @Test
    void utcid05_rejectsChangingUsedCodeWithSpecifiedMessage() {
        existingFeed();
        when(movements.existsByFeedItem_Id(99L)).thenReturn(true);
        var request = kgRequest("TA-12", true, 2);
        assertThatThrownBy(() -> service.updateFeedItem(12L, 99L, request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo("MSG-FE23-18");
            assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(error.getParams()).containsEntry("feed", "Original hay");
        });
        verify(feeds, never()).saveAndFlush(any(FeedItem.class));
        verifyNoInteractions(outbox);
    }

    @Test
    void utcid06_rejectsDuplicateCodeForThisFarm() {
        existingFeed();
        when(feeds.existsByFarm_IdAndCodeIgnoreCase(12L, "TA-12")).thenReturn(true);
        assertRejected(99L, kgRequest("TA-12", true, 2), MessageCodes.COM_10, HttpStatus.UNPROCESSABLE_ENTITY, "code");
    }

    @Test
    void utcid07_rejectsStaleVersion() {
        existingFeed();
        assertRejected(99L, kgRequest("TA-01", true, 1), MessageCodes.COM_05, HttpStatus.CONFLICT, null);
    }

    @Test
    void utcid08_requiresConversionForBags() {
        existingFeed();
        var request = request("TA-01", "Timothy hay", "bag", null, true, 2);
        assertRejected(99L, request, MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "kgPerPurchaseUnit");
    }

    @Test
    void utcid09_rejectsConversionOtherThanOneForKilograms() {
        existingFeed();
        var request = request("TA-01", "Timothy hay", "kg", BigDecimal.valueOf(2), true, 2);
        assertRejected(99L, request, MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "kgPerPurchaseUnit");
    }

    @Test
    void utcid10_rejectsFeedAbsentFromFarm() {
        assertRejected(100L, kgRequest("TA-01", true, 2), MessageCodes.COM_08, HttpStatus.NOT_FOUND, null);
    }

    private void existingFeed() {
        var feed = new FeedItem();
        feed.setId(99L);
        feed.setCode("TA-01");
        feed.setName("Original hay");
        ReflectionTestUtils.setField(feed, "version", 2);
        when(feeds.lockByIdAndFarm(99L, 12L)).thenReturn(Optional.of(feed));
    }

    private FeedItemView save(FeedItemRequest request) {
        when(feeds.saveAndFlush(any(FeedItem.class))).thenAnswer(invocation -> invocation.getArgument(0));
        return service.updateFeedItem(12L, 99L, request);
    }

    private void assertRejected(long id, FeedItemRequest request, String code, HttpStatus status, String field) {
        assertThatThrownBy(() -> service.updateFeedItem(12L, id, request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus()).isEqualTo(status);
            if (field != null) assertThat(error.getParams()).containsEntry("field", field);
        });
        verify(feeds, never()).saveAndFlush(any(FeedItem.class));
        verifyNoInteractions(outbox);
    }

    private static FeedItemRequest kgRequest(String code, boolean available, int version) {
        return request(code, "Timothy hay", "kg", BigDecimal.ONE, available, version);
    }

    private static FeedItemRequest request(String code, String name, String unit, BigDecimal conversion, boolean available, int version) {
        return new FeedItemRequest(code, name, "DRY_ROUGHAGE", unit, conversion, BigDecimal.valueOf(20), null, available, version);
    }
}
