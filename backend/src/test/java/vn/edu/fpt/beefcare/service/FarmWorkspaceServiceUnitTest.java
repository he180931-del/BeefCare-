package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Breed;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.FarmMembership;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.repository.FarmRepository;
import vn.edu.fpt.beefcare.service.dto.FarmWorkspaceDtos.Details;
import vn.edu.fpt.beefcare.service.dto.FarmWorkspaceDtos.Registration;
import vn.edu.fpt.beefcare.service.dto.FarmWorkspaceDtos.Summary;
import vn.edu.fpt.beefcare.service.dto.FarmWorkspaceDtos.Update;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE02-01..03: {@link FarmWorkspaceService#register},
 * {@link FarmWorkspaceService#list} and {@link FarmWorkspaceService#update}. Every method is one UTCID column of the
 * DucNV Report 5.1 workbook: the name starts with the function and the UTCID (for example {@code register_UTCID01}).
 */
@ExtendWith(MockitoExtension.class)
class FarmWorkspaceServiceUnitTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");
    private static final long FARM_ID = 501L;
    private static jakarta.validation.ValidatorFactory factory;
    private static Validator validator;

    @Mock EntityManager em;
    @Mock FarmAccessService access;
    @Mock FarmRepository farms;
    @Mock StarterCatalogueService starters;
    @Mock AuditService audit;
    @Mock OutboxService outbox;
    @Mock FarmServiceFacts facts;

    private FarmWorkspaceService service;
    private AppUser owner;

    @BeforeAll
    static void startValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @BeforeEach
    void setUp() {
        service = new FarmWorkspaceService(em, access, farms, starters, audit, outbox, facts, new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)));
        owner = new AppUser();
        owner.setId(11L);
        owner.setFullName("Nguyen Van Duc");
        owner.setPhone("0912345678");
        owner.setEmail("owner@beefcare.test");
        owner.setAccountStatus("ACTIVE");
        owner.setOwnerRegistrationCompleted(true);
    }

    private static List<String> violations(Object request) {
        return validator.validate(request).stream().map(ConstraintViolation::getPropertyPath).map(Object::toString).sorted().toList();
    }

    // ================================================================== register() — UC-FE02-01

    private static Registration registration(String name, String province, String commune, String person, String phone, String herd) {
        return new Registration(name, province, commune, "Thon 3", person, phone, "GCN-01", herd, Set.of("BRAHMAN"));
    }

    private static Registration validRegistration() {
        return registration("Trai Ba Vi", "Hà Nội", "Ba Vi", "Le Thi Mai", "0987654321", "50_149");
    }

    private List<Object> persistedWithIds() {
        List<Object> persisted = new ArrayList<>();
        doAnswer(call -> {
            Object entity = call.getArgument(0);
            if (entity instanceof Farm farm) farm.setId(FARM_ID);
            persisted.add(entity);
            return null;
        }).when(em).persist(any());
        return persisted;
    }

    @Test
    void register_UTCID01_validRegistrationCreatesAPendingPaymentFarmWithOwnerMembership() {
        when(access.currentActiveUser()).thenReturn(owner);
        List<Object> persisted = persistedWithIds();

        Details details = service.register(validRegistration());

        assertThat(persisted).hasSize(2);
        Farm farm = (Farm) persisted.get(0);
        FarmMembership membership = (FarmMembership) persisted.get(1);
        assertThat(farm.getServiceStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(membership.getRole()).isEqualTo("OWNER");
        assertThat(membership.getStatus()).isEqualTo("ACTIVE");
        assertThat(membership.getJoinedAt()).isEqualTo(NOW);
        verify(starters).create(farm, owner, Set.of("BRAHMAN"));
        verify(audit).log(farm, owner, "FARM_REGISTER", "Farm", FARM_ID, Map.of("name", "Trai Ba Vi"));
        verify(outbox).enqueue(eq(FARM_ID), eq("FARM_REGISTERED"), eq("Farm"), eq(FARM_ID), any());
        assertThat(details.id()).isEqualTo(FARM_ID);
        assertThat(details.serviceStatus()).isEqualTo("PENDING_PAYMENT");
        assertThat(details.timeZone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(details.currentPeriodUntil()).isNull();
    }

    @Test
    void register_UTCID02_aSecondFarmWithTheSameNameIsAcceptedBecauseNamesAreNotUnique() {
        when(access.currentActiveUser()).thenReturn(owner);
        List<Object> persisted = persistedWithIds();

        Details details = service.register(registration("Trai A", "Hà Nội", "Ba Vi", null, null, null));

        assertThat(persisted).hasSize(2);
        assertThat(details.name()).isEqualTo("Trai A");
        verifyNoInteractions(farms);
    }

    @Test
    void register_UTCID03_blankContactFieldsFallBackToTheOwnerProfileAndTextIsTrimmed() {
        when(access.currentActiveUser()).thenReturn(owner);
        List<Object> persisted = persistedWithIds();

        Details details = service.register(registration("  Trai Ba Vi  ", " Hà Nội ", " Ba Vi ", "  ", "", " "));

        Farm farm = (Farm) persisted.get(0);
        assertThat(farm.getName()).isEqualTo("Trai Ba Vi");
        assertThat(farm.getLocation()).isEqualTo("Hà Nội, Ba Vi");
        assertThat(details.contactPerson()).isEqualTo("Nguyen Van Duc");
        assertThat(details.contactPhone()).isEqualTo("0912345678");
        assertThat(details.expectedHerdSize()).isNull();
    }

    @Test
    void register_UTCID04_anOwnerWithAnUnfinishedProfileGetsMsgFe0202() {
        owner.setOwnerRegistrationCompleted(false);
        when(access.currentActiveUser()).thenReturn(owner);

        assertThatThrownBy(() -> service.register(validRegistration()))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.FE02_02);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
            });
        verify(em, never()).persist(any());
        verifyNoInteractions(starters, audit, outbox);
    }

    @Test
    void register_UTCID05_aProvinceOutsideTheThirtyFourProvincesGetsMsgCom10() {
        when(access.currentActiveUser()).thenReturn(owner);

        assertThatThrownBy(() -> service.register(registration("Trai Ba Vi", "Ha Tay", "Ba Vi", null, null, null)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_10);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                assertThat(error.getParams()).containsEntry("field", "province");
            });
        verify(em, never()).persist(any());
        verifyNoInteractions(starters, audit, outbox);
    }

    @Test
    void register_UTCID06_aSuspendedAccountIsRefusedWithMsgFe0103() {
        when(access.currentActiveUser()).thenThrow(DomainException.forbidden(MessageCodes.FE01_03, "email", "owner@beefcare.test"));

        assertThatThrownBy(() -> service.register(validRegistration()))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.FE01_03);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
            });
        verifyNoInteractions(em, starters, audit, outbox);
    }

    @Test
    void register_UTCID07_aStarterCatalogueFailureStopsBeforeTheAuditAndOutbox() {
        when(access.currentActiveUser()).thenReturn(owner);
        persistedWithIds();
        doThrow(new IllegalStateException("starter catalogue failed")).when(starters).create(any(), any(), any());

        assertThatThrownBy(() -> service.register(validRegistration())).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(audit, outbox);
        verify(em, never()).flush();
    }

    @Test
    void register_UTCID08_aTwoCharacterNameIsAccepted() {
        assertThat(violations(registration("AB", "Hà Nội", "Ba Vi", null, null, null))).isEmpty();
    }

    @Test
    void register_UTCID09_aOneHundredFiftyCharacterNameIsAccepted() {
        assertThat(violations(registration("A".repeat(150), "Hà Nội", "Ba Vi", null, null, null))).isEmpty();
    }

    @Test
    void register_UTCID10_aOneCharacterNameIsRejected() {
        assertThat(violations(registration("A", "Hà Nội", "Ba Vi", null, null, null))).containsExactly("name");
    }

    @Test
    void register_UTCID11_aOneHundredFiftyOneCharacterNameIsRejected() {
        assertThat(violations(registration("A".repeat(151), "Hà Nội", "Ba Vi", null, null, null))).containsExactly("name");
    }

    @Test
    void register_UTCID12_aContactPhoneThatIsNotAVietnameseNumberIsRejected() {
        assertThat(violations(registration("Trai Ba Vi", "Hà Nội", "Ba Vi", null, "12345", null))).containsExactly("contactPhone");
    }

    @Test
    void register_UTCID13_aPlus84ContactPhoneIsAccepted() {
        assertThat(violations(registration("Trai Ba Vi", "Hà Nội", "Ba Vi", null, "+84912345678", null))).isEmpty();
    }

    @Test
    void register_UTCID14_aNameOfOnlySpacesIsRejected() {
        assertThat(violations(registration("   ", "Hà Nội", "Ba Vi", null, null, null))).containsExactly("name");
    }

    @Test
    void register_UTCID15_anExpectedHerdSizeOutsideTheFourBandsIsRejected() {
        assertThat(violations(registration("Trai Ba Vi", "Hà Nội", "Ba Vi", null, null, "ABOUT_100"))).containsExactly("expectedHerdSize");
    }

    // ================================================================== list() — UC-FE02-02

    private static Farm farm(long id, String name, String status) {
        Farm farm = new Farm();
        farm.setId(id);
        farm.setName(name);
        farm.setServiceStatus(status);
        farm.setProvince("Hà Nội");
        farm.setCommune("Ba Vi");
        farm.setTimeZone("Asia/Ho_Chi_Minh");
        farm.setVersion(3);
        return farm;
    }

    private static FarmMembership membership(Farm farm, String role) {
        FarmMembership membership = new FarmMembership();
        membership.setFarm(farm);
        membership.setRole(role);
        membership.setStatus("ACTIVE");
        return membership;
    }

    @SuppressWarnings("unchecked")
    private TypedQuery<FarmMembership> membershipQuery(List<FarmMembership> rows) {
        TypedQuery<FarmMembership> query = mock(TypedQuery.class);
        when(em.createQuery(anyString(), eq(FarmMembership.class))).thenReturn(query);
        when(query.setParameter("user", owner.getId())).thenReturn(query);
        when(query.getResultList()).thenReturn(rows);
        return query;
    }

    @Test
    void list_UTCID01_eachCardShowsRoleStatusLocationActiveCattleAndLatestServiceEnd() {
        Instant until = Instant.parse("2027-02-01T16:59:59Z");
        when(access.currentActiveUser()).thenReturn(owner);
        membershipQuery(List.of(membership(farm(1L, "Trai A", "ACTIVE"), "OWNER")));
        when(facts.activeCattle(List.of(1L))).thenReturn(Map.of(1L, 42L));
        when(facts.latestEnd(List.of(1L))).thenReturn(Map.of(1L, until));

        List<Summary> cards = service.list();

        assertThat(cards).containsExactly(new Summary(1L, "Trai A", "OWNER", "ACTIVE", 3, "Hà Nội", "Ba Vi", 42L, until, "Asia/Ho_Chi_Minh"));
    }

    @Test
    void list_UTCID02_aManagerStillGetsTheCardOfAFarmThatIsNotActive() {
        when(access.currentActiveUser()).thenReturn(owner);
        membershipQuery(List.of(membership(farm(1L, "Trai A", "ACTIVE"), "MANAGER"), membership(farm(2L, "Trai B", "EXPIRED"), "MANAGER")));

        List<Summary> cards = service.list();

        assertThat(cards).extracting(Summary::id, Summary::role, Summary::serviceStatus).containsExactly(
            org.assertj.core.groups.Tuple.tuple(1L, "MANAGER", "ACTIVE"), org.assertj.core.groups.Tuple.tuple(2L, "MANAGER", "EXPIRED"));
    }

    @Test
    void list_UTCID03_aFarmWithoutCattleOrConfirmedPeriodShowsZeroCattleAndNoServiceEnd() {
        when(access.currentActiveUser()).thenReturn(owner);
        membershipQuery(List.of(membership(farm(3L, "Trai C", "PENDING_PAYMENT"), "OWNER")));

        Summary card = service.list().get(0);

        assertThat(card.activeCattleCount()).isZero();
        assertThat(card.serviceUntil()).isNull();
        assertThat(card.serviceStatus()).isEqualTo("PENDING_PAYMENT");
    }

    @Test
    void list_UTCID04_withoutAnActiveMembershipTheListIsEmptyAndNoFactIsRead() {
        when(access.currentActiveUser()).thenReturn(owner);
        TypedQuery<FarmMembership> query = membershipQuery(List.of());
        ArgumentCaptor<String> jpql = ArgumentCaptor.forClass(String.class);

        assertThat(service.list()).isEmpty();

        verify(em).createQuery(jpql.capture(), eq(FarmMembership.class));
        assertThat(jpql.getValue()).contains("m.user.id=:user").contains("upper(m.status)='ACTIVE'");
        verify(query).setParameter("user", 11L);
        verifyNoInteractions(facts);
    }

    @Test
    void list_UTCID05_aSuspendedAccountIsRefusedBeforeAnyFarmIsRead() {
        when(access.currentActiveUser()).thenThrow(DomainException.forbidden(MessageCodes.FE01_03, "email", "owner@beefcare.test"));

        assertThatThrownBy(() -> service.list())
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.FE01_03);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
            });
        verifyNoInteractions(em, facts);
    }

    // ================================================================== update() — UC-FE02-03

    private Farm stored;

    private void ownerContext() {
        stored = farm(FARM_ID, "Trai Cu", "ACTIVE");
        when(access.require(FARM_ID, FarmAction.MANAGE_FARM_INFORMATION)).thenReturn(new FarmContext(stored, owner, FarmRole.OWNER));
        when(farms.lockById(FARM_ID)).thenReturn(Optional.of(stored));
    }

    private static Update update(String province, String zone, Set<Long> breeds, Integer version) {
        return new Update(" Trai Moi ", province, " Tan Linh ", " ", " Le Thi Mai ", "", " GCN-02 ", zone, LocalTime.of(5, 30), "  ", breeds, version);
    }

    private static Breed breed(long id, Farm farm, boolean available) {
        Breed breed = new Breed();
        breed.setId(id);
        breed.setFarm(farm);
        breed.setAvailable(available);
        return breed;
    }

    private void assertNothingSaved() {
        assertThat(stored.getName()).isEqualTo("Trai Cu");
        verifyNoInteractions(audit, outbox);
    }

    @Test
    void update_UTCID01_theOwnerSavesTrimmedInformationAndBlankOptionalFieldsBecomeNotProvided() {
        ownerContext();

        Details details = service.update(FARM_ID, update("Lâm Đồng", null, null, 3));

        assertThat(stored.getName()).isEqualTo("Trai Moi");
        assertThat(stored.getProvince()).isEqualTo("Lâm Đồng");
        assertThat(stored.getCommune()).isEqualTo("Tan Linh");
        assertThat(stored.getDetailedAddress()).isNull();
        assertThat(stored.getContactPerson()).isEqualTo("Le Thi Mai");
        assertThat(stored.getContactPhone()).isNull();
        assertThat(stored.getOperatingNotes()).isNull();
        assertThat(stored.getMorningShiftStart()).isEqualTo(LocalTime.of(5, 30));
        assertThat(details.timeZone()).isEqualTo("Asia/Ho_Chi_Minh");
        verify(audit).log(any(FarmContext.class), eq("FARM_UPDATE"), eq("Farm"), eq(FARM_ID), eq(Map.of("name", "Trai Moi")));
        verify(outbox).enqueue(FARM_ID, "FARM_UPDATED", "Farm", FARM_ID, Map.of("farmId", FARM_ID));
    }

    @Test
    void update_UTCID02_anEquivalentUtcPlus7ZoneIsStoredAsAsiaHoChiMinh() {
        ownerContext();

        Details details = service.update(FARM_ID, update("Lâm Đồng", "Asia/Bangkok", null, 3));

        assertThat(details.timeZone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(stored.getTimeZone()).isEqualTo("Asia/Ho_Chi_Minh");
    }

    @Test
    void update_UTCID03_anAvailableBreedOfTheSameFarmBecomesTheMainBreed() {
        ownerContext();
        Breed own = breed(1L, stored, true);
        when(em.find(Breed.class, 1L)).thenReturn(own);

        Details details = service.update(FARM_ID, update("Lâm Đồng", null, Set.of(1L), 3));

        assertThat(details.mainBreedIds()).containsExactly(1L);
        assertThat(stored.getMainBreeds()).containsExactly(own);
    }

    @Test
    void update_UTCID04_withoutMainBreedIdsTheStoredMainBreedsStayUnchanged() {
        ownerContext();
        Breed own = breed(1L, stored, true);
        stored.setMainBreeds(Set.of(own));

        Details details = service.update(FARM_ID, update("Lâm Đồng", null, null, 3));

        assertThat(details.mainBreedIds()).containsExactly(1L);
        verify(em, never()).find(eq(Breed.class), any());
    }

    @Test
    void update_UTCID05_aManagerIsRefusedWithMsgCom01BeforeTheFarmIsLocked() {
        when(access.require(FARM_ID, FarmAction.MANAGE_FARM_INFORMATION)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));

        assertThatThrownBy(() -> service.update(FARM_ID, update("Lâm Đồng", null, null, 3)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_01);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
            });
        verifyNoInteractions(farms, audit, outbox);
    }

    @Test
    void update_UTCID06_aFarmThatNoLongerExistsGetsMsgCom08() {
        when(access.require(FARM_ID, FarmAction.MANAGE_FARM_INFORMATION)).thenReturn(new FarmContext(farm(FARM_ID, "X", "ACTIVE"), owner, FarmRole.OWNER));
        when(farms.lockById(FARM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(FARM_ID, update("Lâm Đồng", null, null, 3)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_08);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
            });
        verifyNoInteractions(audit, outbox);
    }

    @Test
    void update_UTCID07_anOutdatedVersionGetsMsgCom05AndChangesNothing() {
        ownerContext();

        assertThatThrownBy(() -> service.update(FARM_ID, update("Lâm Đồng", null, null, 2)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_05);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(error.getParams()).containsEntry("expected", 2).containsEntry("actual", 3);
            });
        assertNothingSaved();
    }

    @Test
    void update_UTCID08_aMissingExpectedVersionGetsMsgCom05() {
        ownerContext();

        assertThatThrownBy(() -> service.update(FARM_ID, update("Lâm Đồng", null, null, null)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_05);
                assertThat(error.getParams()).containsEntry("reason", "expected_version_required");
            });
        assertNothingSaved();
    }

    @Test
    void update_UTCID09_aProvinceOutsideTheListGetsMsgCom10() {
        ownerContext();

        assertThatThrownBy(() -> service.update(FARM_ID, update("Ha Tay", null, null, 3)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_10);
                assertThat(error.getParams()).containsEntry("field", "province");
            });
        assertNothingSaved();
    }

    @Test
    void update_UTCID10_aTimeZoneOtherThanUtcPlus7GetsMsgCom10() {
        ownerContext();

        assertThatThrownBy(() -> service.update(FARM_ID, update("Lâm Đồng", "Europe/Paris", null, 3)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_10);
                assertThat(error.getParams()).containsEntry("field", "timeZone");
            });
        assertNothingSaved();
    }

    @Test
    void update_UTCID11_aBreedOfAnotherFarmGetsMsgCom10() {
        ownerContext();
        when(em.find(Breed.class, 2L)).thenReturn(breed(2L, farm(77L, "Trai Khac", "ACTIVE"), true));

        assertThatThrownBy(() -> service.update(FARM_ID, update("Lâm Đồng", null, Set.of(2L), 3)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_10);
                assertThat(error.getParams()).containsEntry("field", "mainBreedIds");
            });
        verifyNoInteractions(audit, outbox);
    }

    @Test
    void update_UTCID12_anUnavailableBreedGetsMsgCom10() {
        ownerContext();
        when(em.find(Breed.class, 3L)).thenReturn(breed(3L, stored, false));

        assertThatThrownBy(() -> service.update(FARM_ID, update("Lâm Đồng", null, Set.of(3L), 3)))
            .isInstanceOfSatisfying(DomainException.class, error -> assertThat(error.getParams()).containsEntry("field", "mainBreedIds"));
        verifyNoInteractions(audit, outbox);
    }

    @Test
    void update_UTCID13_anUnknownBreedIdGetsMsgCom10() {
        ownerContext();
        when(em.find(Breed.class, 9L)).thenReturn(null);

        assertThatThrownBy(() -> service.update(FARM_ID, update("Lâm Đồng", null, Set.of(9L), 3)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_10);
                assertThat(error.getParams()).containsEntry("field", "mainBreedIds");
            });
        verifyNoInteractions(audit, outbox);
    }

    @Test
    void update_UTCID14_operatingNotesOfOneThousandCharactersAreAccepted() {
        var atLimit = new Update("Trai", "Hà Nội", "Ba Vi", null, null, null, null, null, null, "N".repeat(1000), null, 1);

        assertThat(violations(atLimit)).isEmpty();
    }

    @Test
    void update_UTCID15_operatingNotesOfOneThousandOneCharactersAreRejected() {
        var overLimit = new Update("Trai", "Hà Nội", "Ba Vi", null, null, null, null, null, null, "N".repeat(1001), null, 1);

        assertThat(violations(overLimit)).containsExactly("operatingNotes");
    }

    @Test
    void update_UTCID16_aNullMainBreedIdGetsMsgCom10WithoutALookup() {
        ownerContext();
        Set<Long> withNull = new java.util.HashSet<>();
        withNull.add(null);

        assertThatThrownBy(() -> service.update(FARM_ID, update("Lâm Đồng", null, withNull, 3)))
            .isInstanceOfSatisfying(DomainException.class, error -> {
                assertThat(error.getCode()).isEqualTo(MessageCodes.COM_10);
                assertThat(error.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                assertThat(error.getParams()).containsEntry("field", "mainBreedIds");
            });
        verify(em, never()).find(eq(Breed.class), any());
        verifyNoInteractions(audit, outbox);
    }

    @Test
    void update_UTCID17_anEmptyMainBreedListClearsTheStoredMainBreeds() {
        ownerContext();
        stored.setMainBreeds(Set.of(breed(1L, stored, true)));

        Details details = service.update(FARM_ID, update("Lâm Đồng", null, Set.of(), 3));

        assertThat(stored.getMainBreeds()).isEmpty();
        assertThat(details.mainBreedIds()).isEmpty();
        verify(em, never()).find(eq(Breed.class), any());
        verify(audit).log(any(FarmContext.class), eq("FARM_UPDATE"), eq("Farm"), eq(FARM_ID), eq(Map.of("name", "Trai Moi")));
    }
}
