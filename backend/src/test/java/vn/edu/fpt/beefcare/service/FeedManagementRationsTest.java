package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.FeedItem;
import vn.edu.fpt.beefcare.domain.FeedRationComponent;
import vn.edu.fpt.beefcare.domain.FeedRationPen;
import vn.edu.fpt.beefcare.domain.FeedRationVersion;
import vn.edu.fpt.beefcare.domain.Pen;
import vn.edu.fpt.beefcare.domain.enumeration.ActiveStatus;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.repository.FeedItemRepository;
import vn.edu.fpt.beefcare.repository.FeedRationComponentRepository;
import vn.edu.fpt.beefcare.repository.FeedRationPenRepository;
import vn.edu.fpt.beefcare.repository.FeedRationVersionRepository;
import vn.edu.fpt.beefcare.repository.PenRepository;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.RationComponentRequest;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.RationView;
import vn.edu.fpt.beefcare.service.dto.FeedManagementDtos.SaveRationRequest;

@ExtendWith(MockitoExtension.class)
class FeedManagementRationsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);
    @Mock FarmAccessService access;
    @Mock FarmClock clock;
    @Mock FeedRationVersionRepository versions;
    @Mock FeedRationComponentRepository components;
    @Mock FeedRationPenRepository pens;
    @Mock PenRepository farmPens;
    @Mock FeedItemRepository feeds;
    @Mock OutboxService outbox;
    @Mock EntityManager entityManager;
    @InjectMocks FeedManagementService service;
    private final Farm farm = new Farm();
    private final Pen pen = new Pen();

    @Test
    void utcid01_returnsEffectiveRationWithCostForOwner() {
        grant(FarmRole.OWNER);
        returns(TODAY.minusDays(2), null, "SCHEDULED");
        rationComponent(BigDecimal.TEN);

        assertThat(service.rations(12L)).singleElement().satisfies(ration -> {
            assertThat(ration.rationCode()).isEqualTo("KP-01");
            assertThat(ration.status()).isEqualTo("EFFECTIVE");
            assertThat(ration.components()).singleElement().satisfies(component -> {
                assertThat(component.dailyKg()).isEqualByComparingTo("8");
                assertThat(component.estimatedDailyCost()).isEqualByComparingTo("80000");
            });
        });
    }

    @Test
    void utcid02_hidesCostForTechnicianButShowsQuantity() {
        grant(FarmRole.TECHNICIAN);
        returns(TODAY.minusDays(2), null, "SCHEDULED");
        rationComponent(BigDecimal.TEN);

        assertThat(service.rations(12L)).singleElement().satisfies(ration -> {
            assertThat(ration.components()).singleElement().satisfies(component -> {
                assertThat(component.dailyKg()).isEqualByComparingTo("8");
                assertThat(component.estimatedDailyCost()).isNull();
            });
        });
    }

    @Test
    void utcid03_schedulesRationStartingTomorrow() {
        grant(FarmRole.OWNER);
        returns(TODAY.plusDays(1), null, "SCHEDULED");
        assertState("SCHEDULED");
    }

    @Test
    void utcid04_rationStartingTodayIsEffective() {
        grant(FarmRole.OWNER);
        returns(TODAY, null, "SCHEDULED");
        assertState("EFFECTIVE");
    }

    @Test
    void utcid05_rationEndingYesterdayHasEnded() {
        grant(FarmRole.OWNER);
        returns(TODAY.minusDays(2), TODAY.minusDays(1), "SCHEDULED");
        assertState("ENDED");
    }

    @Test
    void utcid06_rationEndingTodayStaysEffectiveWithAnOutOfStockComponent() {
        grant(FarmRole.OWNER);
        returns(TODAY.minusDays(2), TODAY, "SCHEDULED");
        rationComponent(BigDecimal.ZERO);

        assertThat(service.rations(12L)).singleElement().satisfies(ration -> {
            assertThat(ration.status()).isEqualTo("EFFECTIVE");
            assertThat(ration.components()).singleElement().satisfies(component -> assertThat(component.outOfStock()).isTrue());
        });
    }

    @Test
    void utcid07_preservesCancelledStatus() {
        grant(FarmRole.OWNER);
        returns(TODAY, null, "CANCELLED");
        assertState("CANCELLED");
    }

    @Test
    void utcid08_returnsEmptyList() {
        grant(FarmRole.OWNER);
        when(versions.findByFarm_IdOrderByEffectiveFromDescVersionNoDesc(12L)).thenReturn(List.of());
        assertThat(service.rations(12L)).isEmpty();
    }

    @Test
    void saveUtcid01_schedulesFirstVersionForTomorrowWithCost() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        storeVersionWithFeed(10);

        var result = service.saveRation(12L, request(null, null));

        assertThat(result.rationCode()).isEqualTo("KP-01");
        assertThat(result.versionNo()).isEqualTo(1);
        assertThat(result.status()).isEqualTo("SCHEDULED");
        assertThat(result.effectiveFrom()).isEqualTo(TODAY.plusDays(1));
        assertThat(result.components()).singleElement().satisfies(row -> {
            assertThat(row.dailyKg()).isEqualByComparingTo("5");
            assertThat(row.estimatedDailyCost()).isEqualByComparingTo("50000");
        });
    }

    @Test
    void saveUtcid02_rejectsEffectiveDateOfToday() {
        manageFeed();
        var request = request(null, null, TODAY, 1, "06:30", List.of(21L), 5, 0);
        assertThatThrownBy(() -> service.saveRation(12L, request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(MessageCodes.FE23_10);
            assertThat(error.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(error.getParams()).containsEntry("date", TODAY.plusDays(1));
        });
        verifyNoInteractions(versions, farmPens);
    }

    @Test
    void saveUtcid03_rejectsSessionCountMismatch() {
        manageFeed();
        rejects(request(null, null, TODAY.plusDays(1), 2, "06:30", List.of(21L), 5, 0),
            MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "field", "sessionTimes");
    }

    @Test
    void saveUtcid04_rejectsInvalidSessionTime() {
        manageFeed();
        rejects(request(null, null, TODAY.plusDays(1), 1, "25:00", List.of(21L), 5, 0),
            MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "field", "sessionTimes");
    }

    @Test
    void saveUtcid05_rejectsDuplicatePens() {
        manageFeed();
        rejects(request(null, null, TODAY.plusDays(1), 1, "06:30", List.of(21L, 21L), 5, 0),
            MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "field", "penIds");
    }

    @Test
    void saveUtcid06_rejectsInactivePen() {
        manageFeed();
        availablePen(ActiveStatus.INACTIVE);
        rejects(request(null, null), MessageCodes.COM_08, HttpStatus.NOT_FOUND, null, null);
    }

    @Test
    void saveUtcid07_rejectsAZeroQuantityComponent() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        rejects(request(null, null, TODAY.plusDays(1), 1, "06:30", List.of(21L), 0, 0),
            MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "field", "components");
    }

    @Test
    void saveUtcid08_rejectsQuantityInUnscheduledSession() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        rejects(request(null, null, TODAY.plusDays(1), 1, "06:30", List.of(21L), 5, 1),
            MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "field", "components");
    }

    @Test
    void saveUtcid09_rejectsStaleBaseVersion() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        var latest = predecessor(2, TODAY.minusDays(1));
        when(versions.findByFarm_IdAndRationCodeOrderByVersionNoDesc(12L, "KP-01")).thenReturn(List.of(latest));

        rejects(request("KP-01", 1), MessageCodes.COM_05, HttpStatus.CONFLICT, "reason", "ration_version");
    }

    @Test
    void saveUtcid10_rejectsOverlappingRationStartingSameDay() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        var existing = predecessor(1, TODAY.plusDays(1));
        existing.setRationCode("KP-02");
        linkExisting(existing);

        rejects(request(null, null), MessageCodes.FE23_11, HttpStatus.CONFLICT, "date", TODAY.plusDays(1));
    }

    @Test
    void saveUtcid11_createsVersionTwoAndEndsPredecessorToday() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        var first = predecessor(1, TODAY.minusDays(1));
        when(versions.findByFarm_IdAndRationCodeOrderByVersionNoDesc(12L, "KP-01")).thenReturn(List.of(first));
        var link = linkExisting(first);
        when(pens.findByRationVersion_Id(70L)).thenReturn(List.of(link));
        storeVersionWithFeed(10);

        var result = service.saveRation(12L, request("KP-01", 1));

        assertThat(result.versionNo()).isEqualTo(2);
        assertThat(result.status()).isEqualTo("SCHEDULED");
        assertThat(result.effectiveFrom()).isEqualTo(TODAY.plusDays(1));
        assertThat(first.getEffectiveTo()).isEqualTo(TODAY);
        verify(versions).save(first);
    }

    @Test
    void saveUtcid12_allowsAnActiveComponentWithNoStock() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        storeVersionWithFeed(0);

        var result = service.saveRation(12L, request(null, null));

        assertThat(result.status()).isEqualTo("SCHEDULED");
        assertThat(result.components()).singleElement().satisfies(row -> assertThat(row.outOfStock()).isTrue());
    }

    @Test
    void rejectsMissingBaseVersionForAnExistingRationCode() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        var latest = predecessor(2, TODAY.minusDays(1));
        when(versions.findByFarm_IdAndRationCodeOrderByVersionNoDesc(12L, "KP-01")).thenReturn(List.of(latest));

        rejects(request("KP-01", null), MessageCodes.COM_05, HttpStatus.CONFLICT, "reason", "ration_version");
    }

    @Test
    void rejectsDuplicateFeedComponentsBeforeSaving() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        var component = new RationComponentRequest(99L, BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO);
        var duplicate = new SaveRationRequest("KP-01", "Base ration", null, null, TODAY.plusDays(1),
            1, List.of("06:30"), List.of(21L), List.of(component, component), null);

        rejects(duplicate, MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "field", "components");
    }

    @Test
    void rejectsInactiveFeedComponentBeforeSaving() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        var inactiveFeed = new FeedItem();
        inactiveFeed.setId(99L);
        inactiveFeed.setAvailable(false);
        when(feeds.lockByIdAndFarm(99L, 12L)).thenReturn(Optional.of(inactiveFeed));

        rejects(request("KP-01", null), MessageCodes.COM_10, HttpStatus.UNPROCESSABLE_ENTITY, "field", "components");
    }

    @Test
    void rejectsReplacingARationOnOnlyOneOfItsPens() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        var existing = predecessor(1, TODAY.minusDays(1));
        var currentPenLink = linkExisting(existing);
        var otherPen = new Pen();
        otherPen.setId(22L);
        var otherPenLink = new FeedRationPen();
        otherPenLink.setPen(otherPen);
        otherPenLink.setRationVersion(existing);
        when(pens.findByRationVersion_Id(70L)).thenReturn(List.of(currentPenLink, otherPenLink));

        rejects(request(null, null), MessageCodes.FE23_11, HttpStatus.CONFLICT, "pen", "A-01");
        assertThat(existing.getEffectiveTo()).isNull();
    }

    @Test
    void rejectsAnAmbiguousSuccessorWithoutChangingItsLinks() {
        manageFeed();
        availablePen(ActiveStatus.ACTIVE);
        var first = predecessor(1, TODAY.plusDays(4));
        var second = predecessor(1, TODAY.plusDays(4));
        ReflectionTestUtils.setField(second, "id", 72L);
        second.setRationCode("KP-02");
        var firstLink = new FeedRationPen();
        firstLink.setPen(pen);
        firstLink.setRationVersion(first);
        var secondLink = new FeedRationPen();
        secondLink.setPen(pen);
        secondLink.setRationVersion(second);
        when(pens.findByPen_Id(21L)).thenReturn(List.of(firstLink, secondLink));

        rejects(request("KP-03", null), MessageCodes.FE23_22, HttpStatus.CONFLICT, "ration_code", "KP-03");
        verify(pens, never()).save(any(FeedRationPen.class));
    }

    private void manageFeed() {
        farm.setId(12L);
        lenient().when(access.require(12L, FarmAction.MANAGE_FEED)).thenReturn(new FarmContext(farm, null, FarmRole.OWNER));
        when(clock.today()).thenReturn(TODAY);
    }

    private void availablePen(ActiveStatus status) {
        pen.setId(21L);
        pen.setCode("A-01");
        pen.setStatus(status);
        when(farmPens.lockAllByFarmIdAndIdIn(12L, List.of(21L))).thenReturn(List.of(pen));
    }

    private void storeVersionWithFeed(int stock) {
        var feed = new FeedItem();
        feed.setId(99L);
        feed.setAvailable(true);
        feed.setOnHandKg(BigDecimal.valueOf(stock));
        feed.setAvgUnitCost(BigDecimal.valueOf(10000));
        when(feeds.lockByIdAndFarm(99L, 12L)).thenReturn(Optional.of(feed));
        when(versions.saveAndFlush(any(FeedRationVersion.class))).thenAnswer(call -> {
            FeedRationVersion saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 71L);
            return saved;
        });
        var stored = new AtomicReference<FeedRationComponent>();
        when(components.save(any(FeedRationComponent.class))).thenAnswer(call -> {
            FeedRationComponent saved = call.getArgument(0);
            stored.set(saved);
            return saved;
        });
        when(components.findByRationVersion_Id(71L)).thenAnswer(call -> List.of(stored.get()));
    }

    private FeedRationVersion predecessor(int version, LocalDate start) {
        var ration = new FeedRationVersion();
        ReflectionTestUtils.setField(ration, "id", 70L);
        ration.setFarm(farm);
        ration.setRationCode("KP-01");
        ration.setVersionNo(version);
        ration.setEffectiveFrom(start);
        ration.setStatus("SCHEDULED");
        return ration;
    }

    private FeedRationPen linkExisting(FeedRationVersion ration) {
        var link = new FeedRationPen();
        link.setPen(pen);
        link.setRationVersion(ration);
        when(pens.findByPen_Id(21L)).thenReturn(List.of(link));
        return link;
    }

    private void rejects(SaveRationRequest request, String code, HttpStatus status, String parameter, Object value) {
        assertThatThrownBy(() -> service.saveRation(12L, request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus()).isEqualTo(status);
            if (parameter != null) assertThat(error.getParams()).containsEntry(parameter, value);
        });
        verify(versions, never()).saveAndFlush(any());
        verifyNoInteractions(outbox);
    }

    private static SaveRationRequest request(String code, Integer version) {
        return request(code, version, TODAY.plusDays(1), 1, "06:30", List.of(21L), 5, 0);
    }

    private static SaveRationRequest request(String code, Integer version, LocalDate effective, int sessions, String time,
        List<Long> penIds, int firstKg, int secondKg) {
        return new SaveRationRequest(code, "Base ration", null, null, effective, sessions, List.of(time), penIds,
            List.of(new RationComponentRequest(99L, BigDecimal.valueOf(firstKg), BigDecimal.valueOf(secondKg), BigDecimal.ZERO)), version);
    }

    private void grant(FarmRole role) {
        when(access.require(12L, FarmAction.VIEW_FEED)).thenReturn(new FarmContext(null, null, role));
    }

    private void returns(LocalDate from, LocalDate to, String status) {
        var ration = new FeedRationVersion();
        ReflectionTestUtils.setField(ration, "id", 30L);
        ration.setRationCode("KP-01");
        ration.setEffectiveFrom(from);
        ration.setEffectiveTo(to);
        ration.setStatus(status);
        ration.setSessionTimes("06:30,16:30");
        ration.setSessionsPerDay(2);
        if (!"CANCELLED".equals(status)) when(clock.today()).thenReturn(TODAY);
        when(versions.findByFarm_IdOrderByEffectiveFromDescVersionNoDesc(12L)).thenReturn(List.of(ration));
    }

    private void rationComponent(BigDecimal stock) {
        var feed = new FeedItem();
        feed.setId(99L);
        feed.setAvgUnitCost(BigDecimal.valueOf(10000));
        feed.setOnHandKg(stock);
        var component = new FeedRationComponent();
        component.setFeedItem(feed);
        component.setSession1(BigDecimal.valueOf(5));
        component.setSession2(BigDecimal.valueOf(3));
        component.setSession3(BigDecimal.ZERO);
        when(components.findByRationVersion_Id(30L)).thenReturn(List.of(component));
    }

    private void assertState(String state) {
        assertThat(service.rations(12L)).extracting(RationView::status).containsExactly(state);
    }
}
