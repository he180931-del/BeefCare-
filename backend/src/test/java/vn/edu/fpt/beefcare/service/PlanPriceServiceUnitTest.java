package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.PlanPriceLock;
import vn.edu.fpt.beefcare.domain.PlanVersion;
import vn.edu.fpt.beefcare.domain.enumeration.PlatformRole;
import vn.edu.fpt.beefcare.repository.PlanVersionRepository;
import vn.edu.fpt.beefcare.service.PlanPriceService.PriceStatus;
import vn.edu.fpt.beefcare.service.PlanPriceService.PublishPriceRequest;
import vn.edu.fpt.beefcare.service.PlanPriceService.PublishedPrice;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE19-04 {@link PlanPriceService#publish}. The publication
 * lock row and the repository are mocks; the farm clock is fixed. Every method is one UTCID column of the DucNV Report 5.1
 * workbook.
 */
@ExtendWith(MockitoExtension.class)
class PlanPriceServiceUnitTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");

    @Mock PlatformAccessService access;
    @Mock PlanVersionRepository plans;
    @Mock AuditService audit;
    @Mock EntityManager em;

    private PlanPriceService service;
    private AppUser pm;

    @BeforeEach
    void setUp() {
        service = new PlanPriceService(access, plans, audit, new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)), em);
        pm = new AppUser();
        pm.setId(5L);
        pm.setFullName("Platform Manager");
    }

    private void signedInAsPm() {
        when(access.requireRole(PlatformRole.PM)).thenReturn(new PlatformContext(pm, null, PlatformRole.PM));
    }

    /** PM signed in, the publication lock row exists, no other version at the chosen instant; the saved version gets id 7. */
    private void publishable() {
        signedInAsPm();
        when(em.find(PlanPriceLock.class, 1, LockModeType.PESSIMISTIC_WRITE)).thenReturn(new PlanPriceLock());
        lenient().when(plans.findFirstByWithdrawnAtIsNullAndEffectiveAt(any())).thenReturn(Optional.empty());
        lenient().when(plans.saveAndFlush(any(PlanVersion.class))).thenAnswer(call -> {
            PlanVersion saved = call.getArgument(0);
            saved.setId(7L);
            return saved;
        });
    }

    /** After the save, the version with id 7 is the effective price at NOW. */
    private void savedVersionIsEffective() {
        when(plans.findFirstByWithdrawnAtIsNullAndEffectiveAtLessThanEqualOrderByEffectiveAtDescIdDesc(NOW)).thenAnswer(call -> {
            PlanVersion current = new PlanVersion();
            current.setId(7L);
            return Optional.of(current);
        });
    }

    private static PublishPriceRequest request(Boolean applyNow, Instant at, String terms) {
        return prices(BigDecimal.valueOf(1_200_000), BigDecimal.valueOf(2_200_000), BigDecimal.valueOf(3_000_000), applyNow, at, terms);
    }

    private static PublishPriceRequest prices(BigDecimal oneYear, BigDecimal twoYears, BigDecimal threeYears, Boolean applyNow, Instant at, String terms) {
        return new PublishPriceRequest(oneYear, twoYears, threeYears, applyNow, at, terms);
    }

    private void assertRefused(PublishPriceRequest request, String code, HttpStatus status, String field) {
        assertThatThrownBy(() -> service.publish(request)).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus()).isEqualTo(status);
            assertThat(error.getParams()).containsEntry("field", field);
        });
        verify(plans, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void publish_UTCID01_applyNowPublishesAnEffectiveVersionAtTheServerTimeWithTrimmedTermsAndAnAudit() {
        publishable();
        savedVersionIsEffective();
        ArgumentCaptor<PlanVersion> saved = ArgumentCaptor.forClass(PlanVersion.class);

        PublishedPrice price = service.publish(request(true, Instant.parse("2020-01-01T00:00:00Z"), "  Gia moi  "));

        verify(plans).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEffectiveAt()).isEqualTo(NOW);
        assertThat(saved.getValue().getPublishedAt()).isEqualTo(NOW);
        assertThat(saved.getValue().getPublishedBy()).isSameAs(pm);
        assertThat(price.id()).isEqualTo(7L);
        assertThat(price.status()).isEqualTo(PriceStatus.EFFECTIVE);
        assertThat(price.terms()).isEqualTo("Gia moi");
        assertThat(price.publishedById()).isEqualTo(5L);
        assertThat(price.publishedBy()).isEqualTo("Platform Manager");
        verify(audit).logAndFlush(null, pm, "PLAN_PRICE_PUBLISH", "PlanVersion", 7L, Map.of(
            "price1y", BigDecimal.valueOf(1_200_000), "price2y", BigDecimal.valueOf(2_200_000), "price3y", BigDecimal.valueOf(3_000_000),
            "effectiveAt", NOW, "terms", "Gia moi"), NOW);
        InOrder order = inOrder(em, plans);
        order.verify(em).find(PlanPriceLock.class, 1, LockModeType.PESSIMISTIC_WRITE);
        order.verify(plans).saveAndFlush(any());
    }

    @Test
    void publish_UTCID02_aFutureTimeWithoutTermsIsPublishedAsAScheduledVersion() {
        publishable();
        Instant future = NOW.plus(Duration.ofDays(30));

        PublishedPrice price = service.publish(request(false, future, "   "));

        assertThat(price.effectiveAt()).isEqualTo(future);
        assertThat(price.status()).isEqualTo(PriceStatus.SCHEDULED);
        assertThat(price.terms()).isNull();
        verify(audit).logAndFlush(null, pm, "PLAN_PRICE_PUBLISH", "PlanVersion", 7L, Map.of(
            "price1y", BigDecimal.valueOf(1_200_000), "price2y", BigDecimal.valueOf(2_200_000), "price3y", BigDecimal.valueOf(3_000_000),
            "effectiveAt", future, "terms", ""), NOW);
    }

    @Test
    void publish_UTCID03_aScheduledTimeEqualToNowIsAcceptedAndBecomesTheEffectivePrice() {
        publishable();
        savedVersionIsEffective();

        PublishedPrice price = service.publish(request(false, NOW, null));

        assertThat(price.effectiveAt()).isEqualTo(NOW);
        assertThat(price.status()).isEqualTo(PriceStatus.EFFECTIVE);
    }

    @Test
    void publish_UTCID04_theLowestAndHighestWholePricesTrailingZerosAndFiveHundredCharacterTermsAreAccepted() {
        publishable();
        String terms = "T".repeat(500);

        PublishedPrice price = service.publish(prices(new BigDecimal("1000"), new BigDecimal("1000000000"), new BigDecimal("1500.00"), true, null, terms));

        assertThat(price.price1y()).isEqualByComparingTo("1000");
        assertThat(price.price2y()).isEqualByComparingTo("1000000000");
        assertThat(price.price3y()).isEqualByComparingTo("1500");
        assertThat(price.terms()).isEqualTo(terms);
    }

    @Test
    void publish_UTCID05_aOneYearPriceBelowOneThousandVndGetsMsgFe1913() {
        signedInAsPm();

        assertRefused(prices(BigDecimal.valueOf(999), BigDecimal.valueOf(2_200_000), BigDecimal.valueOf(3_000_000), true, null, null),
            "MSG-FE19-13", HttpStatus.BAD_REQUEST, "price1y");
        verifyNoInteractions(em);
    }

    @Test
    void publish_UTCID06_aTwoYearPriceAboveOneBillionVndGetsMsgFe1913() {
        signedInAsPm();

        assertRefused(prices(BigDecimal.valueOf(1_200_000), BigDecimal.valueOf(1_000_000_001L), BigDecimal.valueOf(3_000_000), true, null, null),
            "MSG-FE19-13", HttpStatus.BAD_REQUEST, "price2y");
    }

    @Test
    void publish_UTCID07_aThreeYearPriceWithAFractionOfAVndGetsMsgFe1913() {
        signedInAsPm();

        assertRefused(prices(BigDecimal.valueOf(1_200_000), BigDecimal.valueOf(2_200_000), new BigDecimal("1500.5"), true, null, null),
            "MSG-FE19-13", HttpStatus.BAD_REQUEST, "price3y");
    }

    @Test
    void publish_UTCID08_aMissingTwoYearPriceGetsMsgCom06() {
        signedInAsPm();

        assertRefused(prices(BigDecimal.valueOf(1_200_000), null, BigDecimal.valueOf(3_000_000), true, null, null),
            MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "price2y");
    }

    @Test
    void publish_UTCID09_aMissingRequestBodyGetsMsgCom06() {
        signedInAsPm();

        assertRefused(null, MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "body");
        verifyNoInteractions(plans, em);
    }

    @Test
    void publish_UTCID10_aMissingApplyNowChoiceGetsMsgCom06() {
        signedInAsPm();

        assertRefused(request(null, null, null), MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "applyNow");
        verifyNoInteractions(em);
    }

    @Test
    void publish_UTCID11_termsOfFiveHundredAndOneCharactersGetMsgCom10() {
        signedInAsPm();

        assertRefused(request(true, null, "T".repeat(501)), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "terms");
        verifyNoInteractions(plans, em);
    }

    @Test
    void publish_UTCID12_aScheduledPublicationWithoutATimeGetsMsgCom06AfterTheLockIsTaken() {
        signedInAsPm();
        when(em.find(PlanPriceLock.class, 1, LockModeType.PESSIMISTIC_WRITE)).thenReturn(new PlanPriceLock());

        assertRefused(request(false, null, null), MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "effectiveAt");
    }

    @Test
    void publish_UTCID13_aScheduledTimeOneSecondInThePastGetsMsgFe1914() {
        publishable();

        assertRefused(request(false, NOW.minusSeconds(1), null), "MSG-FE19-14", HttpStatus.BAD_REQUEST, "effectiveAt");
    }

    @Test
    void publish_UTCID14_anotherVersionAtTheSameInstantGetsMsgFe1915WithThatVersion() {
        publishable();
        Instant newYear = Instant.parse("2026-12-31T17:00:00Z");
        PlanVersion scheduled = new PlanVersion();
        scheduled.setId(3L);
        when(plans.findFirstByWithdrawnAtIsNullAndEffectiveAt(newYear)).thenReturn(Optional.of(scheduled));

        assertThatThrownBy(() -> service.publish(request(false, newYear, null))).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo("MSG-FE19-15");
            assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(error.getParams()).containsEntry("version", 3L).containsEntry("time", newYear);
        });
        verify(plans, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void publish_UTCID15_onlyAnActivePlatformManagerCanPublishAPrice() {
        when(access.requireRole(PlatformRole.PM)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));

        assertThatThrownBy(() -> service.publish(request(true, null, null))).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(MessageCodes.COM_01);
            assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        });
        verifyNoInteractions(plans, audit, em);
    }

    @Test
    void publish_UTCID16_withoutThePublicationLockRowNothingIsPublished() {
        signedInAsPm();
        when(em.find(PlanPriceLock.class, 1, LockModeType.PESSIMISTIC_WRITE)).thenReturn(null);

        assertThatThrownBy(() -> service.publish(request(true, null, null)))
            .isInstanceOf(IllegalStateException.class).hasMessage("Plan price lock is not initialized");
        verify(plans, never()).saveAndFlush(any());
        verifyNoInteractions(audit);
    }

    @Test
    void publish_UTCID17_aMissingOneYearPriceGetsMsgCom06BeforeTheLockIsTaken() {
        signedInAsPm();

        assertRefused(prices(null, BigDecimal.valueOf(2_200_000), BigDecimal.valueOf(3_000_000), true, null, null),
            MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "price1y");
        verifyNoInteractions(em);
    }
}
