package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Root;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.AppUserStatusChange;
import vn.edu.fpt.beefcare.domain.PlatformStaffAccess;
import vn.edu.fpt.beefcare.domain.User;
import vn.edu.fpt.beefcare.domain.enumeration.PlatformRole;
import vn.edu.fpt.beefcare.repository.AppUserRepository;
import vn.edu.fpt.beefcare.repository.AppUserStatusChangeRepository;
import vn.edu.fpt.beefcare.repository.FarmMembershipRepository;
import vn.edu.fpt.beefcare.repository.PlatformStaffAccessRepository;
import vn.edu.fpt.beefcare.repository.UserRepository;
import vn.edu.fpt.beefcare.service.PlatformAccountAdministrationService.AccountDetail;
import vn.edu.fpt.beefcare.service.PlatformAccountAdministrationService.AccountListItem;
import vn.edu.fpt.beefcare.service.PlatformAccountAdministrationService.AccountPage;
import vn.edu.fpt.beefcare.service.PlatformAccountAdministrationService.ChangeRequest;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE03-05 {@link PlatformAccountAdministrationService#search}
 * and {@link PlatformAccountAdministrationService#suspend}. (UC-FE03-06 / changePlatformAccess removed per D96.)
 * The acting System Administrator has id 90. Every method is one UTCID column of the DucNV Report 5.1 workbook.
 */
@ExtendWith(MockitoExtension.class)
class PlatformAccountServiceUnitTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");

    @Mock PlatformAccessService platformAccess;
    @Mock AppUserRepository accounts;
    @Mock UserRepository users;
    @Mock PlatformStaffAccessRepository staffAccess;
    @Mock FarmMembershipRepository farmMemberships;
    @Mock AuditService audit;
    @Mock AppUserStatusChangeRepository statusChanges;
    @Mock SupportTicketCommandService supportTickets;
    @Mock SessionRegistry sessions;

    private PlatformAccountAdministrationService service;
    private AppUser actor;
    private AppUser target;

    @BeforeEach
    void setUp() {
        service = new PlatformAccountAdministrationService(platformAccess, accounts, users, staffAccess, farmMemberships, audit,
            statusChanges, supportTickets, new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)), sessions);
        actor = account(90L, "sa@beefcare.test", "ACTIVE", 2L);
    }

    private void signedInAsSa() {
        when(platformAccess.requireRole(PlatformRole.SA)).thenReturn(new PlatformContext(actor, null, PlatformRole.SA));
    }

    private void signedInAsPm() {
        when(platformAccess.requireRole(PlatformRole.SA)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));
    }

    private static AppUser account(long id, String email, String status, long version) {
        AppUser account = new AppUser();
        account.setId(id);
        account.setEmail(email);
        account.setFullName("User " + id);
        account.setAccountStatus(status);
        account.setVersion(version);
        account.setPasswordLoginEnabled(true);
        return account;
    }

    private static PlatformStaffAccess access(AppUser user, String role, String status, long version) {
        PlatformStaffAccess access = new PlatformStaffAccess();
        access.setUser(user);
        access.setRole(role);
        access.setStatus(status);
        access.setVersion(version);
        return access;
    }

    private static User identity(String login, String email) {
        User identity = new User();
        identity.setLogin(login);
        identity.setEmail(email);
        identity.setActivated(true);
        return identity;
    }

    private static DomainException domainError(Throwable error) {
        assertThat(error).isInstanceOf(DomainException.class);
        return (DomainException) error;
    }

    private static void assertError(Throwable error, String code, HttpStatus status) {
        assertThat(domainError(error).getCode()).isEqualTo(code);
        assertThat(domainError(error).getStatus()).isEqualTo(status);
    }

    // ================================================================== search() — UC-FE03-05

    @SuppressWarnings("unchecked")
    private void accountsFound(List<AppUser> rows, int page, int size, long total) {
        when(accounts.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(rows, PageRequest.of(page, size), total));
    }

    /** Runs the captured filter on deep-stub criteria objects; a count query has the result type Long. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private CriteriaBuilder appliedFilter(Root<AppUser> root, CriteriaQuery<?> criteria, boolean countQuery) {
        ArgumentCaptor<Specification<AppUser>> spec = ArgumentCaptor.forClass(Specification.class);
        verify(accounts).findAll(spec.capture(), any(Pageable.class));
        if (countQuery) when(criteria.getResultType()).thenReturn((Class) Long.class);
        CriteriaBuilder cb = mock(CriteriaBuilder.class, RETURNS_DEEP_STUBS);
        spec.getValue().toPredicate(root, criteria, cb);
        return cb;
    }

    private void assertSearchRejected(Runnable call, String field) {
        assertThatThrownBy(call::run).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", field);
        });
        verifyNoInteractions(accounts, users, farmMemberships);
    }

    @Test
    void search_UTCID01_rowsShowStoredAccessVerificationAndActiveFarmRolesInOwnerManagerTechnicianOrder() {
        signedInAsSa();
        AppUser google = account(1L, "Google@X.vn", "ACTIVE", 1L);
        google.setGoogleSubject("google-sub");
        google.setPlatformStaffAccess(access(google, "CS", "REVOKED", 3L));
        AppUser linked = account(2L, "linked@x.vn", "SUSPENDED", 1L);
        AppUser pending = account(3L, "pending@x.vn", "ACTIVE", 1L);
        accountsFound(List.of(google, linked, pending), 0, 20, 3);
        when(farmMemberships.countActiveByUserAndRole(List.of(1L, 2L, 3L))).thenReturn(List.of(
            new Object[] { 2L, "TECHNICIAN", 1L }, new Object[] { 2L, "OWNER", 2L }, new Object[] { 1L, "MANAGER", 1L }));
        when(users.findActivatedEmails(List.of("google@x.vn", "linked@x.vn", "pending@x.vn"))).thenReturn(Set.of("linked@x.vn"));

        AccountPage page = service.search(null, null, null, 0, 20, "name", "asc");

        assertThat(page.items()).containsExactly(
            new AccountListItem(1L, "User 1", "Google@X.vn", "ACTIVE", "CS", "REVOKED", true, 1, List.of("MANAGER")),
            new AccountListItem(2L, "User 2", "linked@x.vn", "SUSPENDED", null, null, true, 3, List.of("OWNER", "TECHNICIAN")),
            new AccountListItem(3L, "User 3", "pending@x.vn", "ACTIVE", null, null, false, 0, List.of())
        );
        assertThat(page.total()).isEqualTo(3);
    }

    @Test
    void search_UTCID02_thePageAndSizeAreSentToTheRepositoryAndTheOrderIsDescending() {
        signedInAsSa();
        AppUser one = account(1L, "a@x.vn", "ACTIVE", 1L);
        accountsFound(List.of(one), 1, 2, 5);
        when(users.findActivatedEmails(List.of("a@x.vn"))).thenReturn(Set.of());

        AccountPage page = service.search(null, null, null, 1, 2, "name", "desc");

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(accounts).findAll(any(Specification.class), pageable.capture());
        assertThat(pageable.getValue()).isEqualTo(PageRequest.of(1, 2));
        assertThat(page.total()).isEqualTo(5);
        assertThat(page.page()).isEqualTo(1);
        assertThat(page.items()).hasSize(1);
        @SuppressWarnings("unchecked") Root<AppUser> root = mock(Root.class, RETURNS_DEEP_STUBS);
        CriteriaQuery<?> criteria = mock(CriteriaQuery.class, RETURNS_DEEP_STUBS);
        CriteriaBuilder cb = appliedFilter(root, criteria, false);
        verify(cb, times(3)).desc(any());
        verify(cb, never()).asc(any());
    }

    @Test
    void search_UTCID03_aOneHundredCharacterSearchAPageSizeOfOneAndAnUpperCaseDirectionAreAccepted() {
        signedInAsSa();
        accountsFound(List.of(), 0, 1, 0);

        AccountPage page = service.search("  " + "q".repeat(100) + "  ", "ACTIVE", "NONE", 0, 1, "name", "DESC");

        assertThat(page.size()).isEqualTo(1);
        assertThat(page.items()).isEmpty();
    }

    @Test
    void search_UTCID04_theSearchStatusAndRoleBecomeEscapedCaseInsensitiveFiltersOrderedByVietnameseName() {
        signedInAsSa();
        accountsFound(List.of(), 0, 20, 0);

        service.search("  Ng_%\\ ", "SUSPENDED", "SA", 0, 20, "name", "asc");

        @SuppressWarnings("unchecked") Root<AppUser> root = mock(Root.class, RETURNS_DEEP_STUBS);
        CriteriaQuery<?> criteria = mock(CriteriaQuery.class, RETURNS_DEEP_STUBS);
        CriteriaBuilder cb = appliedFilter(root, criteria, false);
        verify(cb, times(2)).like(any(), eq("%ng\\_\\%\\\\%"), eq('\\'));
        verify(cb).equal(any(), eq("SUSPENDED"));
        verify(cb).equal(any(), eq("SA"));
        verify(cb).equal(any(), eq("ACTIVE"));
        verify(cb).exists(any());
        verify(cb, never()).not(any());
        verify(root).fetch("platformStaffAccess", JoinType.LEFT);
        verify(criteria).orderBy(anyList());
        verify(cb, times(3)).asc(any());
    }

    @Test
    void search_UTCID05_theNoneRoleKeepsAccountsWithoutActiveAccessAndTheCountQueryIsNotOrdered() {
        signedInAsSa();
        accountsFound(List.of(), 0, 20, 0);

        service.search(null, null, "NONE", 0, 20, "name", "asc");

        @SuppressWarnings("unchecked") Root<AppUser> root = mock(Root.class, RETURNS_DEEP_STUBS);
        CriteriaQuery<?> criteria = mock(CriteriaQuery.class, RETURNS_DEEP_STUBS);
        CriteriaBuilder cb = appliedFilter(root, criteria, true);
        verify(cb).not(any());
        verify(cb, never()).like(any(), anyString(), eq('\\'));
        verify(root, never()).fetch(anyString(), any(JoinType.class));
        verify(criteria, never()).orderBy(anyList());
    }

    @Test
    void search_UTCID06_anEmptyPageQueriesNeitherMembershipsNorIdentities() {
        signedInAsSa();
        accountsFound(List.of(), 0, 20, 0);

        assertThat(service.search("khong-co", null, null, 0, 20, "name", "asc").items()).isEmpty();
        verifyNoInteractions(users, farmMemberships);
    }

    @Test
    void search_UTCID07_aSearchOfOneHundredAndOneCharactersGetsMsgCom10() {
        signedInAsSa();

        assertSearchRejected(() -> service.search("q".repeat(101), null, null, 0, 20, "name", "asc"), "q");
    }

    @Test
    void search_UTCID08_anUnknownAccountStatusGetsMsgCom10() {
        signedInAsSa();

        assertSearchRejected(() -> service.search(null, "DELETED", null, 0, 20, "name", "asc"), "status");
    }

    @Test
    void search_UTCID09_aFarmRoleAsPlatformRoleFilterGetsMsgCom10() {
        signedInAsSa();

        assertSearchRejected(() -> service.search(null, null, "OWNER", 0, 20, "name", "asc"), "platformRole");
    }

    @Test
    void search_UTCID10_aNegativePageGetsMsgCom10() {
        signedInAsSa();

        assertSearchRejected(() -> service.search(null, null, null, -1, 20, "name", "asc"), "page");
    }

    @Test
    void search_UTCID11_aPageSizeOfZeroGetsMsgCom10() {
        signedInAsSa();

        assertSearchRejected(() -> service.search(null, null, null, 0, 0, "name", "asc"), "size");
    }

    @Test
    void search_UTCID12_aPageSizeOfOneHundredAndOneGetsMsgCom10() {
        signedInAsSa();

        assertSearchRejected(() -> service.search(null, null, null, 0, 101, "name", "asc"), "size");
    }

    @Test
    void search_UTCID13_aSortOtherThanNameGetsMsgCom10() {
        signedInAsSa();

        assertSearchRejected(() -> service.search(null, null, null, 0, 20, "email", "asc"), "sort");
    }

    @Test
    void search_UTCID14_aDirectionOtherThanAscOrDescGetsMsgCom10() {
        signedInAsSa();

        assertSearchRejected(() -> service.search(null, null, null, 0, 20, "name", "down"), "dir");
    }

    @Test
    void search_UTCID15_onlyAnActiveSystemAdministratorCanSearchAccounts() {
        signedInAsPm();

        assertThatThrownBy(() -> service.search(null, null, null, 0, 20, "name", "asc"))
            .satisfies(error -> assertError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        verifyNoInteractions(accounts, users, farmMemberships);
    }

    @Test
    void search_UTCID16_aPageAboveTheLimitGetsMsgCom10() {
        signedInAsSa();

        assertSearchRejected(() -> service.search(null, null, null, Integer.MAX_VALUE / 100 + 1, 20, "name", "asc"), "page");
    }

    @Test
    void search_UTCID17_aMissingDirectionGetsMsgCom10() {
        signedInAsSa();

        assertSearchRejected(() -> service.search(null, null, null, 0, 20, "name", null), "dir");
    }

    // ================================================================== suspend() — UC-FE03-05

    private void suspendable(long id, String status, long version) {
        signedInAsSa();
        target = account(id, "manager@x.vn", status, version);
        when(accounts.findByIdForUpdate(id)).thenReturn(Optional.of(target));
    }

    private void suspensionAllowed(PlatformStaffAccess targetAccess) {
        when(staffAccess.isActiveAdministrator(90L)).thenReturn(true);
        when(staffAccess.findOneByUserIdForUpdate(target.getId())).thenReturn(Optional.ofNullable(targetAccess));
        when(accounts.saveAndFlush(target)).thenReturn(target);
    }

    private void assertNotSuspended(String status) {
        if (target != null) assertThat(target.getAccountStatus()).isEqualTo(status);
        verify(accounts, never()).saveAndFlush(any());
        verifyNoInteractions(statusChanges, audit, supportTickets, sessions);
    }

    private void assertSuspendRejected(long id, ChangeRequest request, String code, HttpStatus status) {
        assertThatThrownBy(() -> service.suspend(id, request)).satisfies(error -> assertError(error, code, status));
    }

    @Test
    void suspend_UTCID01_suspendingAnActiveAccountStoresHistoryAuditEndsSessionsAndRequeuesTickets() {
        suspendable(12L, "ACTIVE", 4L);
        suspensionAllowed(access(null, "PM", "ACTIVE", 1L));
        when(users.findOneByEmailIgnoreCaseAndActivatedTrue("manager@x.vn")).thenReturn(Optional.of(identity("manager", "manager@x.vn")));
        SessionInformation byLogin = new SessionInformation("manager", "s-1", new Date());
        SessionInformation byEmail = new SessionInformation("manager@x.vn", "s-2", new Date());
        when(sessions.getAllSessions("manager", false)).thenReturn(List.of(byLogin));
        when(sessions.getAllSessions("manager@x.vn", false)).thenReturn(List.of(byEmail));

        AccountDetail detail = service.suspend(12L, new ChangeRequest("  Nghi ngo lo mat khau  ", 4L));

        assertThat(target.getAccountStatus()).isEqualTo("SUSPENDED");
        ArgumentCaptor<AppUserStatusChange> history = ArgumentCaptor.forClass(AppUserStatusChange.class);
        verify(statusChanges).save(history.capture());
        assertThat(history.getValue().getAction()).isEqualTo("SUSPEND");
        assertThat(history.getValue().getStatusBefore()).isEqualTo("ACTIVE");
        assertThat(history.getValue().getReason()).isEqualTo("Nghi ngo lo mat khau");
        assertThat(history.getValue().getChangedBy()).isSameAs(actor);
        verify(audit).log(isNull(), eq(actor), eq("ACCOUNT_SUSPEND"), eq("AppUser"), eq(12L), eq(Map.of("statusBefore", "ACTIVE", "statusAfter", "SUSPENDED")));
        assertThat(byLogin.isExpired()).isTrue();
        assertThat(byEmail.isExpired()).isTrue();
        verify(supportTickets).requeueTicketsOf(target, "ACCOUNT_SUSPENDED");
        verify(staffAccess, never()).saveAndFlush(any());
        verify(staffAccess, never()).countOtherActiveAdministrators(anyLong());
        assertThat(detail.accountStatus()).isEqualTo("SUSPENDED");
        assertThat(detail.actions()).containsExactly("RESTORE");
    }

    @Test
    void suspend_UTCID02_aFiveCharacterReasonIsAcceptedForAnAccountWithoutPlatformAccess() {
        suspendable(12L, "ACTIVE", 4L);
        suspensionAllowed(null);

        AccountDetail detail = service.suspend(12L, new ChangeRequest("a b c d e", 4L));

        assertThat(detail.accountStatus()).isEqualTo("SUSPENDED");
        verify(staffAccess, never()).countOtherActiveAdministrators(anyLong());
        verifyNoInteractions(sessions);
    }

    @Test
    void suspend_UTCID03_aTargetWithAHigherIdIsLockedAfterTheActingAdministrator() {
        suspendable(120L, "ACTIVE", 4L);
        suspensionAllowed(null);

        service.suspend(120L, new ChangeRequest("Nghi ngo lo mat khau", 4L));

        InOrder order = inOrder(accounts);
        order.verify(accounts).lockRow(90L);
        order.verify(accounts).findByIdForUpdate(120L);
        assertThat(target.getAccountStatus()).isEqualTo("SUSPENDED");
    }

    @Test
    void suspend_UTCID04_aSystemAdministratorCanBeSuspendedWhileAnotherActiveOneRemains() {
        suspendable(12L, "ACTIVE", 4L);
        suspensionAllowed(access(null, "SA", "ACTIVE", 1L));
        when(staffAccess.countOtherActiveAdministrators(12L)).thenReturn(1L);

        assertThat(service.suspend(12L, new ChangeRequest("Nghi ngo lo mat khau", 4L)).accountStatus()).isEqualTo("SUSPENDED");
    }

    @Test
    void suspend_UTCID05_theLastActiveSystemAdministratorCannotBeSuspendedAndGetsMsgFe0317() {
        suspendable(12L, "ACTIVE", 4L);
        when(staffAccess.isActiveAdministrator(90L)).thenReturn(true);
        when(staffAccess.findOneByUserIdForUpdate(12L)).thenReturn(Optional.of(access(null, "SA", "ACTIVE", 1L)));
        when(staffAccess.countOtherActiveAdministrators(12L)).thenReturn(0L);

        assertSuspendRejected(12L, new ChangeRequest("Nghi ngo lo mat khau", 4L), MessageCodes.FE03_17, HttpStatus.CONFLICT);
        assertNotSuspended("ACTIVE");
    }

    @Test
    void suspend_UTCID06_aSystemAdministratorCannotSuspendTheirOwnAccount() {
        signedInAsSa();
        when(accounts.findByIdForUpdate(90L)).thenReturn(Optional.of(actor));

        assertSuspendRejected(90L, new ChangeRequest("Tu tam ngung", 2L), MessageCodes.FE03_17, HttpStatus.CONFLICT);
        assertThat(actor.getAccountStatus()).isEqualTo("ACTIVE");
        verify(accounts, never()).lockRow(anyLong());
        assertNotSuspended(null);
    }

    @Test
    void suspend_UTCID07_aBlankReasonGetsMsgCom06() {
        suspendable(12L, "ACTIVE", 4L);

        assertThatThrownBy(() -> service.suspend(12L, new ChangeRequest("   ", 4L))).satisfies(error -> {
            assertError(error, MessageCodes.COM_06, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "reason");
        });
        assertNotSuspended("ACTIVE");
    }

    @Test
    void suspend_UTCID08_aReasonWithOnlyFourVisibleCharactersGetsMsgCom10() {
        suspendable(12L, "ACTIVE", 4L);

        assertSuspendRejected(12L, new ChangeRequest("a b c d", 4L), MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
        assertNotSuspended("ACTIVE");
    }

    @Test
    void suspend_UTCID09_aReasonOfFiveHundredAndOneCharactersGetsMsgCom10() {
        suspendable(12L, "ACTIVE", 4L);

        assertSuspendRejected(12L, new ChangeRequest("R".repeat(501), 4L), MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
        assertNotSuspended("ACTIVE");
    }

    @Test
    void suspend_UTCID10_anAccountThatIsAlreadySuspendedGetsMsgFe0320EvenWithAnOutdatedVersion() {
        suspendable(12L, "SUSPENDED", 4L);

        assertThatThrownBy(() -> service.suspend(12L, new ChangeRequest("Tam ngung lai", 1L))).satisfies(error -> {
            assertError(error, MessageCodes.FE03_20, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("value", "status").containsEntry("target", "manager@x.vn");
        });
        assertNotSuspended("SUSPENDED");
    }

    @Test
    void suspend_UTCID11_aMissingVersionGetsMsgCom05() {
        suspendable(12L, "ACTIVE", 4L);

        assertSuspendRejected(12L, new ChangeRequest("Nghi ngo lo mat khau", null), MessageCodes.COM_05, HttpStatus.CONFLICT);
        assertNotSuspended("ACTIVE");
    }

    @Test
    void suspend_UTCID12_anOutdatedVersionGetsMsgCom05() {
        suspendable(12L, "ACTIVE", 4L);

        assertSuspendRejected(12L, new ChangeRequest("Nghi ngo lo mat khau", 3L), MessageCodes.COM_05, HttpStatus.CONFLICT);
        assertNotSuspended("ACTIVE");
    }

    @Test
    void suspend_UTCID13_anUnknownAccountGetsMsgCom08() {
        signedInAsSa();
        when(accounts.findByIdForUpdate(77L)).thenReturn(Optional.empty());

        assertSuspendRejected(77L, new ChangeRequest("Nghi ngo lo mat khau", 4L), MessageCodes.COM_08, HttpStatus.NOT_FOUND);
        assertNotSuspended(null);
    }

    @Test
    void suspend_UTCID14_anActingAdministratorWhoLostAccessMeanwhileGetsMsgCom01() {
        suspendable(12L, "ACTIVE", 4L);
        when(staffAccess.isActiveAdministrator(90L)).thenReturn(false);

        assertSuspendRejected(12L, new ChangeRequest("Nghi ngo lo mat khau", 4L), MessageCodes.COM_01, HttpStatus.FORBIDDEN);
        assertNotSuspended("ACTIVE");
    }

    @Test
    void suspend_UTCID15_aPlatformManagerCannotSuspendAnAccount() {
        signedInAsPm();

        assertSuspendRejected(12L, new ChangeRequest("Nghi ngo lo mat khau", 4L), MessageCodes.COM_01, HttpStatus.FORBIDDEN);
        verifyNoInteractions(accounts, staffAccess);
        assertNotSuspended(null);
    }

    @Test
    void suspend_UTCID16_aMissingReasonGetsMsgCom06() {
        suspendable(12L, "ACTIVE", 4L);

        assertThatThrownBy(() -> service.suspend(12L, new ChangeRequest(null, 4L))).satisfies(error -> {
            assertError(error, MessageCodes.COM_06, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "reason");
        });
        assertNotSuspended("ACTIVE");
    }

    @Test
    void suspend_UTCID17_noBreakSpacesAreNotVisibleCharactersOfTheReason() {
        suspendable(12L, "ACTIVE", 4L);

        assertThatThrownBy(() -> service.suspend(12L, new ChangeRequest("a b c d", 4L))).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "reason");
        });
        assertNotSuspended("ACTIVE");
    }

    @Test
    void suspend_UTCID18_aSystemAdministratorWhoseAccessWasRevokedIsSuspendedWithoutTheLastAdministratorCheck() {
        suspendable(12L, "ACTIVE", 4L);
        suspensionAllowed(access(null, "SA", "REVOKED", 2L));

        AccountDetail detail = service.suspend(12L, new ChangeRequest("Tai khoan bi lo", 4L));

        assertThat(detail.accountStatus()).isEqualTo("SUSPENDED");
        assertThat(target.getAccountStatus()).isEqualTo("SUSPENDED");
        verify(staffAccess, never()).countOtherActiveAdministrators(anyLong());
        verify(audit).log(isNull(), eq(actor), eq("ACCOUNT_SUSPEND"), eq("AppUser"), eq(12L), eq(Map.of("statusBefore", "ACTIVE", "statusAfter", "SUSPENDED")));
    }

    @Test
    void suspend_UTCID19_aMissingRequestBodyGetsMsgCom06ForTheReason() {
        suspendable(12L, "ACTIVE", 4L);

        assertThatThrownBy(() -> service.suspend(12L, null)).satisfies(error -> {
            assertError(error, MessageCodes.COM_06, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "reason");
        });
        assertNotSuspended("ACTIVE");
    }
}
