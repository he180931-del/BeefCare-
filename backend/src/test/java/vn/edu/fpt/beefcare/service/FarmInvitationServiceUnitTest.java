package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.FarmInvitation;
import vn.edu.fpt.beefcare.domain.FarmMembership;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.repository.AppUserRepository;
import vn.edu.fpt.beefcare.repository.FarmInvitationRepository;
import vn.edu.fpt.beefcare.repository.FarmMembershipChangeRepository;
import vn.edu.fpt.beefcare.repository.FarmMembershipRepository;
import vn.edu.fpt.beefcare.repository.FarmRepository;
import vn.edu.fpt.beefcare.service.dto.MembershipDtos.AcceptedInvitation;
import vn.edu.fpt.beefcare.service.dto.MembershipDtos.InvitationPage;
import vn.edu.fpt.beefcare.service.dto.MembershipDtos.InvitationView;
import vn.edu.fpt.beefcare.service.dto.MembershipDtos.InviteRequest;
import vn.edu.fpt.beefcare.service.email.ActionLinkSigner;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE03-01 {@link FarmMembershipService#invite}, UC-FE03-02
 * {@link FarmMembershipService#listInvitations} and {@link FarmMembershipService#resend}, UC-FE03-03
 * {@link FarmMembershipService#accept} and JOB-02 {@link FarmMembershipService#expirePendingInvitations}. The link signer
 * is the real HMAC implementation with a test key. Every method is one UTCID column of the DucNV Report 5.1 workbook.
 */
@ExtendWith(MockitoExtension.class)
class FarmInvitationServiceUnitTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");
    private static final long FARM_ID = 401L;
    private static final long INVITATION_ID = 902L;

    @Mock FarmAccessService access;
    @Mock FarmRepository farms;
    @Mock FarmInvitationRepository invitations;
    @Mock FarmMembershipRepository memberships;
    @Mock AppUserRepository users;
    @Mock AuditService audit;
    @Mock MailService mail;
    @Mock FarmMembershipChangeRepository changes;

    private final ActionLinkSigner signer = new ActionLinkSigner("unit-test-signing-key-with-32-characters!");
    private FarmMembershipService service;
    private Farm farm;
    private AppUser owner;
    private FarmContext ownerContext;

    @BeforeEach
    void setUp() {
        service = new FarmMembershipService(access, farms, invitations, memberships, users, audit, mail,
            new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)), signer, changes);
        farm = new Farm();
        farm.setId(FARM_ID);
        farm.setName("Trai Ba Vi");
        farm.setServiceStatus("ACTIVE");
        farm.setTimeZone("Asia/Ho_Chi_Minh");
        owner = user(11L, "owner@beefcare.test");
        ownerContext = new FarmContext(farm, owner, FarmRole.OWNER);
    }

    private static AppUser user(long id, String email) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setEmail(email);
        user.setFullName("User " + id);
        user.setAccountStatus("ACTIVE");
        return user;
    }

    private static FarmMembership membership(long id, AppUser user, String role, String status) {
        FarmMembership membership = new FarmMembership();
        membership.setId(id);
        membership.setUser(user);
        membership.setRole(role);
        membership.setStatus(status);
        return membership;
    }

    private FarmInvitation invitation(String status, Instant expiresAt, int version) {
        FarmInvitation invitation = new FarmInvitation();
        invitation.setId(INVITATION_ID);
        invitation.setFarm(farm);
        invitation.setInvitedBy(owner);
        invitation.setInvitedEmail("a@x.vn");
        invitation.setProposedRole("MANAGER");
        invitation.setStatus(status);
        invitation.setCreatedAt(NOW.minus(Duration.ofDays(10)));
        invitation.setLastSentAt(NOW.minus(Duration.ofDays(4)));
        invitation.setValidityDays(7);
        invitation.setExpiresAt(expiresAt);
        invitation.setVersion(version);
        invitation.setTokenNonce("nonce-1");
        invitation.setTokenHash(signer.hash(signer.bearer("FARM_INVITATION", INVITATION_ID, "nonce-1")));
        return invitation;
    }

    private void signedInOwner() {
        when(access.require(FARM_ID, FarmAction.VIEW_FARM_INFORMATION)).thenReturn(ownerContext);
    }

    private void signedInManager() {
        when(access.require(FARM_ID, FarmAction.VIEW_FARM_INFORMATION)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));
    }

    private static DomainException domainError(Throwable error) {
        assertThat(error).isInstanceOf(DomainException.class);
        return (DomainException) error;
    }

    private static void assertError(Throwable error, String code, HttpStatus status) {
        DomainException domain = domainError(error);
        assertThat(domain.getCode()).isEqualTo(code);
        assertThat(domain.getStatus()).isEqualTo(status);
    }

    // ================================================================== invite() — UC-FE03-01

    private void invitable() {
        signedInOwner();
        when(farms.lockById(FARM_ID)).thenReturn(Optional.of(farm));
        lenient().when(users.findOneByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        lenient().when(invitations.findFirstByFarmIdAndInvitedEmailIgnoreCaseAndStatusIgnoreCase(eq(FARM_ID), anyString(), eq("PENDING"))).thenReturn(Optional.empty());
        lenient().when(invitations.saveAndFlush(any(FarmInvitation.class))).thenAnswer(call -> {
            FarmInvitation saved = call.getArgument(0);
            saved.setId(INVITATION_ID);
            saved.setVersion(0);
            return saved;
        });
    }

    private void assertNoInvitationWritten() {
        verify(invitations, never()).saveAndFlush(any());
        verifyNoInteractions(audit, mail);
    }

    @Test
    void invite_UTCID01_aValidInvitationIsPendingForFourteenDaysWithOneEmailAndNoMembership() {
        invitable();
        ArgumentCaptor<FarmInvitation> saved = ArgumentCaptor.forClass(FarmInvitation.class);

        InvitationView view = service.invite(FARM_ID, new InviteRequest("  A@X.vn ", "MANAGER", 14));

        verify(invitations, times(2)).saveAndFlush(saved.capture());
        FarmInvitation invitation = saved.getValue();
        assertThat(invitation.getInvitedEmail()).isEqualTo("a@x.vn");
        assertThat(invitation.getStatus()).isEqualTo("PENDING");
        assertThat(invitation.getProposedRole()).isEqualTo("MANAGER");
        assertThat(invitation.getProposedPermissions()).isNull();
        assertThat(invitation.getInvitedBy()).isSameAs(owner);
        assertThat(signer.matchesHash(signer.bearer("FARM_INVITATION", INVITATION_ID, invitation.getTokenNonce()), invitation.getTokenHash())).isTrue();
        verify(audit).log(ownerContext, "MEMBER_INVITE", "FarmInvitation", INVITATION_ID, Map.of("role", "MANAGER", "validityDays", 14));
        verify(mail).queueActionLink("a@x.vn", "FARM_INVITATION", "INVITATION", INVITATION_ID, null, "Trai Ba Vi", "MANAGER");
        verify(memberships, never()).saveAndFlush(any());
        assertThat(view).isEqualTo(new InvitationView(INVITATION_ID, "a@x.vn", "MANAGER", "PENDING", NOW, NOW, NOW.plus(Duration.ofDays(14)), 14, 0, false));
    }

    @Test
    void invite_UTCID02_withoutAValidityTheTechnicianInvitationLastsSevenDays() {
        invitable();

        InvitationView view = service.invite(FARM_ID, new InviteRequest("a@x.vn", "TECHNICIAN", null));

        assertThat(view.role()).isEqualTo("TECHNICIAN");
        assertThat(view.validityDays()).isEqualTo(7);
        assertThat(view.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
    }

    @Test
    void invite_UTCID03_anInviteeWithAnAccountButNoMembershipIsInvitedForThreeDaysWithHasAccount() {
        invitable();
        when(users.findOneByEmailIgnoreCase("a@x.vn")).thenReturn(Optional.of(user(73L, "a@x.vn")));
        when(memberships.findFirstByFarmIdAndUserId(FARM_ID, 73L)).thenReturn(Optional.empty());

        InvitationView view = service.invite(FARM_ID, new InviteRequest("a@x.vn", "MANAGER", 3));

        assertThat(view.hasAccount()).isTrue();
        assertThat(view.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(3)));
    }

    @Test
    void invite_UTCID04_anOverduePendingInvitationIsExpiredAndReplacedBeforeTheExpiryJobRuns() {
        invitable();
        when(access.currentActiveUser()).thenReturn(owner);
        FarmInvitation overdue = invitation("PENDING", NOW, 1);
        when(invitations.findFirstByFarmIdAndInvitedEmailIgnoreCaseAndStatusIgnoreCase(FARM_ID, "a@x.vn", "PENDING")).thenReturn(Optional.of(overdue));

        InvitationView view = service.invite(FARM_ID, new InviteRequest("a@x.vn", "MANAGER", 7));

        assertThat(overdue.getStatus()).isEqualTo("EXPIRED");
        InOrder order = inOrder(invitations, mail, audit);
        order.verify(invitations).flush();
        order.verify(mail).cancelActionLink("INVITATION", INVITATION_ID);
        order.verify(audit).log(farm, owner, "INVITE_EXPIRED", "FarmInvitation", INVITATION_ID, Map.of("status", "EXPIRED"));
        order.verify(invitations, times(2)).saveAndFlush(any());
        assertThat(view.status()).isEqualTo("PENDING");
    }

    @Test
    void invite_UTCID05_aValidityOfFiveDaysGetsMsgCom10() {
        invitable();

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("a@x.vn", "MANAGER", 5))).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "validityDays");
        });
        assertNoInvitationWritten();
    }

    @Test
    void invite_UTCID06_aBlankEmailGetsMsgCom06() {
        invitable();

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("  ", "MANAGER", 7))).satisfies(error -> {
            assertError(error, MessageCodes.COM_06, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "email");
        });
        assertNoInvitationWritten();
    }

    @Test
    void invite_UTCID07_anEmailWithoutAtSignGetsMsgCom10() {
        invitable();

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("abc", "MANAGER", 7))).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "email");
        });
        assertNoInvitationWritten();
    }

    @Test
    void invite_UTCID08_anEmailOfTwoHundredFiftyFourCharactersIsAccepted() {
        invitable();
        String longest = "a".repeat(254 - "@x.vn".length()) + "@x.vn";

        assertThat(service.invite(FARM_ID, new InviteRequest(longest, "MANAGER", 7)).email()).hasSize(254).isEqualTo(longest);
    }

    @Test
    void invite_UTCID09_anEmailOfTwoHundredFiftyFiveCharactersGetsMsgCom10() {
        invitable();
        String tooLong = "a".repeat(255 - "@x.vn".length()) + "@x.vn";

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest(tooLong, "MANAGER", 7))).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "email");
        });
        assertNoInvitationWritten();
    }

    @Test
    void invite_UTCID10_anOwnerRoleCannotBeInvitedAndGetsMsgCom10() {
        invitable();

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("a@x.vn", "OWNER", 7))).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "role");
        });
        assertNoInvitationWritten();
    }

    @Test
    void invite_UTCID11_aPendingInvitationForTheSameEmailInAnyCaseGetsMsgFe0303() {
        invitable();
        FarmInvitation pending = invitation("PENDING", NOW.plus(Duration.ofDays(2)), 1);
        when(invitations.findFirstByFarmIdAndInvitedEmailIgnoreCaseAndStatusIgnoreCase(FARM_ID, "a@x.vn", "PENDING")).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("A@X.vn", "MANAGER", 7))).satisfies(error -> {
            assertError(error, MessageCodes.FE03_03, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("invitationId", INVITATION_ID).containsEntry("email", "a@x.vn");
        });
        assertThat(pending.getStatus()).isEqualTo("PENDING");
        assertNoInvitationWritten();
    }

    @Test
    void invite_UTCID12_anActiveMemberOfTheFarmGetsMsgFe0302() {
        invitable();
        AppUser member = user(73L, "a@x.vn");
        when(users.findOneByEmailIgnoreCase("a@x.vn")).thenReturn(Optional.of(member));
        when(memberships.findFirstByFarmIdAndUserId(FARM_ID, 73L)).thenReturn(Optional.of(membership(53L, member, "MANAGER", "ACTIVE")));

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("a@x.vn", "TECHNICIAN", 7))).satisfies(error -> {
            assertError(error, "MSG-FE03-02", HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("email", "a@x.vn");
        });
        assertNoInvitationWritten();
    }

    @Test
    void invite_UTCID13_anInactiveMemberGetsMsgFe0321WithTheMembershipToReactivate() {
        invitable();
        AppUser member = user(73L, "a@x.vn");
        when(users.findOneByEmailIgnoreCase("a@x.vn")).thenReturn(Optional.of(member));
        when(memberships.findFirstByFarmIdAndUserId(FARM_ID, 73L)).thenReturn(Optional.of(membership(53L, member, "MANAGER", "INACTIVE")));

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("a@x.vn", "MANAGER", 7))).satisfies(error -> {
            assertError(error, MessageCodes.FE03_21, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("membershipId", 53L).containsEntry("email", "a@x.vn");
        });
        assertNoInvitationWritten();
    }

    @Test
    void invite_UTCID14_aFarmThatIsNotActiveGetsMsgFe0304BeforeTheFarmIsLocked() {
        farm.setServiceStatus("EXPIRED");
        signedInOwner();

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("a@x.vn", "MANAGER", 7)))
            .satisfies(error -> assertError(error, MessageCodes.FE03_04, HttpStatus.FORBIDDEN));
        verifyNoInteractions(farms, invitations, audit, mail);
    }

    @Test
    void invite_UTCID15_aManagerCannotInviteAndGetsMsgCom01() {
        signedInManager();

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("a@x.vn", "MANAGER", 7)))
            .satisfies(error -> assertError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        verifyNoInteractions(farms, invitations, audit, mail);
    }

    @Test
    void invite_UTCID16_aFarmThatNoLongerExistsWhenLockedGetsMsgCom08() {
        signedInOwner();
        when(farms.lockById(FARM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("a@x.vn", "MANAGER", 7)))
            .satisfies(error -> assertError(error, MessageCodes.COM_08, HttpStatus.NOT_FOUND));
        verifyNoInteractions(users);
        assertNoInvitationWritten();
    }

    @Test
    void invite_UTCID17_aFarmSuspendedBeforeItIsLockedGetsMsgFe0304() {
        signedInOwner();
        Farm locked = new Farm();
        locked.setId(FARM_ID);
        locked.setName("Trai Ba Vi");
        locked.setServiceStatus("SUSPENDED");
        when(farms.lockById(FARM_ID)).thenReturn(Optional.of(locked));

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest("a@x.vn", "MANAGER", 7)))
            .satisfies(error -> assertError(error, MessageCodes.FE03_04, HttpStatus.FORBIDDEN));
        verifyNoInteractions(users);
        assertNoInvitationWritten();
    }

    @Test
    void invite_UTCID18_aMissingEmailGetsMsgCom06() {
        invitable();

        assertThatThrownBy(() -> service.invite(FARM_ID, new InviteRequest(null, "MANAGER", 7))).satisfies(error -> {
            assertError(error, MessageCodes.COM_06, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", "email");
        });
        assertNoInvitationWritten();
    }

    // ================================================================== listInvitations() — UC-FE03-02

    private FarmInvitationRepository.InvitationCounts counts(long pending, long accepted, long expired, long cancelled) {
        FarmInvitationRepository.InvitationCounts counts = mock(FarmInvitationRepository.InvitationCounts.class);
        when(counts.getPending()).thenReturn(pending);
        when(counts.getAccepted()).thenReturn(accepted);
        when(counts.getExpired()).thenReturn(expired);
        when(counts.getCancelled()).thenReturn(cancelled);
        return counts;
    }

    private void emptyFarm() {
        FarmInvitationRepository.InvitationCounts counts = counts(0, 0, 0, 0);
        when(invitations.countInvitationStatuses(FARM_ID, NOW)).thenReturn(counts);
        when(invitations.searchInvitations(eq(FARM_ID), eq(null), eq(null), eq(NOW), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));
    }

    private void assertListRejected(Runnable call, String field) {
        assertThatThrownBy(call::run).satisfies(error -> {
            assertError(error, MessageCodes.COM_10, HttpStatus.BAD_REQUEST);
            assertThat(domainError(error).getParams()).containsEntry("field", field);
        });
        verifyNoInteractions(invitations, users);
    }

    @Test
    void listInvitations_UTCID01_thePendingTabReturnsEffectiveStatusesWithFarmWideCounts() {
        signedInOwner();
        FarmInvitation pending = invitation("PENDING", NOW.plus(Duration.ofDays(3)), 1);
        when(invitations.searchInvitations(eq(FARM_ID), eq("PENDING"), eq(null), eq(NOW), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(pending), PageRequest.of(0, 20), 1));
        FarmInvitationRepository.InvitationCounts counts = counts(1, 2, 3, 4);
        when(invitations.countInvitationStatuses(FARM_ID, NOW)).thenReturn(counts);
        when(users.findExistingInvitationEmails(List.of("a@x.vn"))).thenReturn(Set.of());

        InvitationPage page = service.listInvitations(FARM_ID, " pending ", 0, 20, "lastSentAt", "desc", null);

        assertThat(page.items()).extracting(InvitationView::id, InvitationView::status).containsExactly(org.assertj.core.groups.Tuple.tuple(INVITATION_ID, "PENDING"));
        assertThat(page.counts()).containsExactly(Map.entry("PENDING", 1L), Map.entry("ACCEPTED", 2L), Map.entry("EXPIRED", 3L), Map.entry("CANCELLED", 4L));
        assertThat(page.total()).isEqualTo(1);
        assertThat(page.asOf()).isEqualTo(NOW);
    }

    @Test
    void listInvitations_UTCID02_pagesAreOrderedByLastSentAtThenByIdDescending() {
        signedInOwner();
        emptyFarm();

        service.listInvitations(FARM_ID, null, 1, 20, "lastSentAt", "asc", null);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(invitations).searchInvitations(eq(FARM_ID), eq(null), eq(null), eq(NOW), pageable.capture());
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(1);
        assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
        assertThat(pageable.getValue().getSort()).containsExactly(Sort.Order.asc("lastSentAt"), Sort.Order.desc("id"));
        verify(users, never()).findExistingInvitationEmails(any());
        verifyNoInteractions(audit, mail);
    }

    @Test
    void listInvitations_UTCID03_aPendingInvitationDueExactlyAtTheReadTimeIsShownExpiredWithoutWriting() {
        signedInOwner();
        FarmInvitation due = invitation("PENDING", NOW, 1);
        when(invitations.searchInvitations(eq(FARM_ID), eq(null), eq(null), eq(NOW), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(due)));
        FarmInvitationRepository.InvitationCounts counts = counts(0, 0, 1, 0);
        when(invitations.countInvitationStatuses(FARM_ID, NOW)).thenReturn(counts);
        when(users.findExistingInvitationEmails(List.of("a@x.vn"))).thenReturn(Set.of());

        InvitationPage page = service.listInvitations(FARM_ID, null, 0, 20, "lastSentAt", "desc", null);

        assertThat(page.items().get(0).status()).isEqualTo("EXPIRED");
        assertThat(due.getStatus()).isEqualTo("PENDING");
        assertThat(due.getVersion()).isEqualTo(1);
        verify(invitations, never()).saveAndFlush(any());
        verifyNoInteractions(audit, mail);
    }

    @Test
    void listInvitations_UTCID04_anInvitationIdIsLookedUpInsideTheSameFarm() {
        signedInOwner();
        FarmInvitationRepository.InvitationCounts counts = counts(1, 0, 0, 0);
        when(invitations.countInvitationStatuses(FARM_ID, NOW)).thenReturn(counts);
        when(invitations.searchInvitations(eq(FARM_ID), eq(null), eq(INVITATION_ID), eq(NOW), any(Pageable.class)))
            .thenReturn(new PageImpl<>(List.of(invitation("PENDING", NOW.plus(Duration.ofDays(1)), 5))));
        when(users.findExistingInvitationEmails(List.of("a@x.vn"))).thenReturn(Set.of());

        InvitationPage page = service.listInvitations(FARM_ID, null, 0, 20, "lastSentAt", "desc", INVITATION_ID);

        assertThat(page.items()).extracting(InvitationView::id, InvitationView::version).containsExactly(org.assertj.core.groups.Tuple.tuple(INVITATION_ID, 5));
    }

    @Test
    void listInvitations_UTCID05_hasAccountReflectsTheAccountsThatExistNowCaseInsensitively() {
        signedInOwner();
        FarmInvitation upper = invitation("PENDING", NOW.plus(Duration.ofDays(1)), 1);
        upper.setInvitedEmail("A@X.vn");
        FarmInvitation other = invitation("ACCEPTED", NOW.plus(Duration.ofDays(1)), 1);
        other.setInvitedEmail("b@x.vn");
        when(invitations.searchInvitations(eq(FARM_ID), eq(null), eq(null), eq(NOW), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(upper, other)));
        FarmInvitationRepository.InvitationCounts counts = counts(1, 1, 0, 0);
        when(invitations.countInvitationStatuses(FARM_ID, NOW)).thenReturn(counts);
        when(users.findExistingInvitationEmails(List.of("a@x.vn", "b@x.vn"))).thenReturn(Set.of("a@x.vn"));

        List<InvitationView> items = service.listInvitations(FARM_ID, null, 0, 20, "lastSentAt", "desc", null).items();

        assertThat(items).extracting(InvitationView::hasAccount).containsExactly(true, false);
        assertThat(items).extracting(InvitationView::status).containsExactly("PENDING", "ACCEPTED");
    }

    @Test
    void listInvitations_UTCID06_aBlankStatusMeansAllTabsAndAPageSizeOfOneIsAccepted() {
        signedInOwner();
        emptyFarm();

        InvitationPage page = service.listInvitations(FARM_ID, "   ", 0, 1, "lastSentAt", "desc", null);

        assertThat(page.size()).isEqualTo(1);
        verify(invitations).searchInvitations(eq(FARM_ID), eq(null), eq(null), eq(NOW), any(Pageable.class));
    }

    @Test
    void listInvitations_UTCID07_aPageSizeOfOneHundredAndAnUpperCaseDirectionAreAccepted() {
        signedInOwner();
        emptyFarm();

        InvitationPage page = service.listInvitations(FARM_ID, null, 0, 100, "lastSentAt", "DESC", null);

        assertThat(page.size()).isEqualTo(100);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(invitations).searchInvitations(eq(FARM_ID), eq(null), eq(null), eq(NOW), pageable.capture());
        assertThat(pageable.getValue().getSort()).containsExactly(Sort.Order.desc("lastSentAt"), Sort.Order.desc("id"));
    }

    @Test
    void listInvitations_UTCID08_aPageSizeOfZeroGetsMsgCom10() {
        signedInOwner();

        assertListRejected(() -> service.listInvitations(FARM_ID, null, 0, 0, "lastSentAt", "desc", null), "size");
    }

    @Test
    void listInvitations_UTCID09_aPageSizeOfOneHundredAndOneGetsMsgCom10() {
        signedInOwner();

        assertListRejected(() -> service.listInvitations(FARM_ID, null, 0, 101, "lastSentAt", "desc", null), "size");
    }

    @Test
    void listInvitations_UTCID10_anUnknownStatusGetsMsgCom10() {
        signedInOwner();

        assertListRejected(() -> service.listInvitations(FARM_ID, "OPEN", 0, 20, "lastSentAt", "desc", null), "status");
    }

    @Test
    void listInvitations_UTCID11_aNegativePageGetsMsgCom10() {
        signedInOwner();

        assertListRejected(() -> service.listInvitations(FARM_ID, null, -1, 20, "lastSentAt", "desc", null), "page");
    }

    @Test
    void listInvitations_UTCID12_aSortOtherThanLastSentAtGetsMsgCom10() {
        signedInOwner();

        assertListRejected(() -> service.listInvitations(FARM_ID, null, 0, 20, "createdAt", "desc", null), "sort");
    }

    @Test
    void listInvitations_UTCID13_aDirectionOtherThanAscOrDescGetsMsgCom10() {
        signedInOwner();

        assertListRejected(() -> service.listInvitations(FARM_ID, null, 0, 20, "lastSentAt", "up", null), "dir");
    }

    @Test
    void listInvitations_UTCID14_anInvitationIdOfZeroGetsMsgCom10() {
        signedInOwner();

        assertListRejected(() -> service.listInvitations(FARM_ID, null, 0, 20, "lastSentAt", "desc", 0L), "invitationId");
    }

    @Test
    void listInvitations_UTCID15_someoneWhoIsNotTheOwnerCannotReadTheInvitations() {
        signedInManager();

        assertThatThrownBy(() -> service.listInvitations(FARM_ID, null, 0, 20, "lastSentAt", "desc", null))
            .satisfies(error -> assertError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        verifyNoInteractions(invitations, users);
    }

    @Test
    void listInvitations_UTCID16_aMissingDirectionGetsMsgCom10() {
        signedInOwner();

        assertListRejected(() -> service.listInvitations(FARM_ID, null, 0, 20, "lastSentAt", null, null), "dir");
    }

    @Test
    void listInvitations_UTCID17_aPageAboveTheLimitGetsMsgCom10() {
        signedInOwner();

        assertListRejected(() -> service.listInvitations(FARM_ID, null, Integer.MAX_VALUE / 100 + 1, 20, "lastSentAt", "desc", null), "page");
    }

    // ================================================================== resend() — UC-FE03-02

    private FarmInvitation lockedInvitation(String status, Instant expiresAt, int version) {
        FarmInvitation invitation = invitation(status, expiresAt, version);
        when(invitations.lockByIdAndFarmId(INVITATION_ID, FARM_ID)).thenReturn(Optional.of(invitation));
        return invitation;
    }

    private void assertNotResent(FarmInvitation invitation, String hashBefore) {
        assertThat(invitation.getLastSentAt()).isEqualTo(NOW.minus(Duration.ofDays(4)));
        assertThat(invitation.getTokenHash()).isEqualTo(hashBefore);
        verify(invitations, never()).flush();
        verifyNoInteractions(audit, mail);
    }

    @Test
    void resend_UTCID01_resendKeepsTheEmailAndRoleRestartsTheValidityAndInvalidatesTheOldLink() {
        signedInOwner();
        FarmInvitation invitation = lockedInvitation("PENDING", NOW.plus(Duration.ofDays(3)), 2);
        Instant oldExpiry = invitation.getExpiresAt();
        String oldLink = signer.bearer("FARM_INVITATION", INVITATION_ID, "nonce-1");
        when(users.existsByEmailIgnoreCase("a@x.vn")).thenReturn(false);

        InvitationView view = service.resend(FARM_ID, INVITATION_ID, 2);

        assertThat(view).isEqualTo(new InvitationView(INVITATION_ID, "a@x.vn", "MANAGER", "PENDING", NOW.minus(Duration.ofDays(10)), NOW,
            NOW.plus(Duration.ofDays(7)), 7, 2, false));
        assertThat(signer.matchesHash(oldLink, invitation.getTokenHash())).isFalse();
        assertThat(signer.matchesHash(signer.bearer("FARM_INVITATION", INVITATION_ID, invitation.getTokenNonce()), invitation.getTokenHash())).isTrue();
        InOrder order = inOrder(mail, invitations);
        order.verify(mail).cancelActionLink("INVITATION", INVITATION_ID);
        order.verify(mail).queueActionLink("a@x.vn", "FARM_INVITATION", "INVITATION", INVITATION_ID, null, "Trai Ba Vi", "MANAGER");
        order.verify(invitations).flush();
        verify(audit).log(ownerContext, "INVITE_RESEND", "FarmInvitation", INVITATION_ID, Map.of(
            "role", "MANAGER", "validityDays", 7,
            "before", Map.of("lastSentAt", NOW.minus(Duration.ofDays(4)).toString(), "expiresAt", oldExpiry.toString()),
            "after", Map.of("lastSentAt", NOW.toString(), "expiresAt", NOW.plus(Duration.ofDays(7)).toString())));
    }

    @Test
    void resend_UTCID02_anInvitationOneSecondBeforeItsExpiryCanStillBeResent() {
        signedInOwner();
        FarmInvitation invitation = lockedInvitation("PENDING", NOW.plusSeconds(1), 2);
        when(users.existsByEmailIgnoreCase("a@x.vn")).thenReturn(true);

        InvitationView view = service.resend(FARM_ID, INVITATION_ID, 2);

        assertThat(invitation.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
        assertThat(view.hasAccount()).isTrue();
    }

    @Test
    void resend_UTCID03_aPendingInvitationDueExactlyNowGetsMsgFe0308ExpiredAndKeepsItsLink() {
        signedInOwner();
        FarmInvitation invitation = lockedInvitation("PENDING", NOW, 2);
        String hashBefore = invitation.getTokenHash();

        assertThatThrownBy(() -> service.resend(FARM_ID, INVITATION_ID, 2)).satisfies(error -> {
            assertError(error, MessageCodes.FE03_08, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("status", "EXPIRED");
        });
        assertThat(invitation.getStatus()).isEqualTo("PENDING");
        assertNotResent(invitation, hashBefore);
    }

    @Test
    void resend_UTCID04_anExpiredInvitationGetsMsgFe0308Expired() {
        signedInOwner();
        FarmInvitation invitation = lockedInvitation("EXPIRED", NOW.minus(Duration.ofDays(1)), 3);

        assertThatThrownBy(() -> service.resend(FARM_ID, INVITATION_ID, 3)).satisfies(error -> {
            assertError(error, MessageCodes.FE03_08, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("status", "EXPIRED");
        });
        assertNotResent(invitation, invitation.getTokenHash());
    }

    @Test
    void resend_UTCID05_aCancelledInvitationGetsMsgFe0308EvenWithAnOutdatedVersion() {
        signedInOwner();
        FarmInvitation invitation = lockedInvitation("CANCELLED", NOW.plus(Duration.ofDays(3)), 4);

        assertThatThrownBy(() -> service.resend(FARM_ID, INVITATION_ID, 1)).satisfies(error -> {
            assertError(error, MessageCodes.FE03_08, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("status", "CANCELLED");
        });
        assertThat(invitation.getVersion()).isEqualTo(4);
        assertNotResent(invitation, invitation.getTokenHash());
    }

    @Test
    void resend_UTCID06_anAcceptedInvitationGetsMsgFe0308() {
        signedInOwner();
        FarmInvitation invitation = lockedInvitation("ACCEPTED", NOW.plus(Duration.ofDays(3)), 4);

        assertThatThrownBy(() -> service.resend(FARM_ID, INVITATION_ID, 4)).satisfies(error -> {
            assertError(error, MessageCodes.FE03_08, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("status", "ACCEPTED");
        });
        assertNotResent(invitation, invitation.getTokenHash());
    }

    @Test
    void resend_UTCID07_anOutdatedVersionOfAPendingInvitationGetsMsgCom05() {
        signedInOwner();
        FarmInvitation invitation = lockedInvitation("PENDING", NOW.plus(Duration.ofDays(3)), 3);

        assertThatThrownBy(() -> service.resend(FARM_ID, INVITATION_ID, 2)).satisfies(error -> {
            assertError(error, MessageCodes.COM_05, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("expected", 2).containsEntry("actual", 3);
        });
        assertNotResent(invitation, invitation.getTokenHash());
    }

    @Test
    void resend_UTCID08_aMissingVersionGetsMsgCom05() {
        signedInOwner();
        FarmInvitation invitation = lockedInvitation("PENDING", NOW.plus(Duration.ofDays(3)), 3);

        assertThatThrownBy(() -> service.resend(FARM_ID, INVITATION_ID, null)).satisfies(error -> {
            assertError(error, MessageCodes.COM_05, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("reason", "expected_version_required");
        });
        assertNotResent(invitation, invitation.getTokenHash());
    }

    @Test
    void resend_UTCID09_anInvitationOfAnotherFarmGetsMsgCom08() {
        signedInOwner();
        when(invitations.lockByIdAndFarmId(INVITATION_ID, FARM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resend(FARM_ID, INVITATION_ID, 2))
            .satisfies(error -> assertError(error, MessageCodes.COM_08, HttpStatus.NOT_FOUND));
        verifyNoInteractions(audit, mail);
    }

    @Test
    void resend_UTCID10_resendOnAFarmThatIsNotActiveGetsMsgFe0304() {
        farm.setServiceStatus("SUSPENDED");
        signedInOwner();

        assertThatThrownBy(() -> service.resend(FARM_ID, INVITATION_ID, 2))
            .satisfies(error -> assertError(error, MessageCodes.FE03_04, HttpStatus.FORBIDDEN));
        verifyNoInteractions(invitations, audit, mail);
    }

    @Test
    void resend_UTCID11_someoneWhoIsNotTheOwnerCannotResendAndGetsMsgCom01() {
        signedInManager();

        assertThatThrownBy(() -> service.resend(FARM_ID, INVITATION_ID, 2))
            .satisfies(error -> assertError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        verifyNoInteractions(invitations, audit, mail);
    }

    // ================================================================== accept() — UC-FE03-03

    private AppUser invitee;
    private String token;

    private FarmInvitation openLink(String status, Instant expiresAt) {
        invitee = user(73L, "a@x.vn");
        FarmInvitation invitation = invitation(status, expiresAt, 1);
        token = signer.bearer("FARM_INVITATION", INVITATION_ID, "nonce-1");
        when(invitations.lockByTokenHash(signer.hash(token))).thenReturn(Optional.of(invitation));
        when(access.currentActiveUser()).thenReturn(invitee);
        return invitation;
    }

    private void membershipIsCreatedAs(long id) {
        when(memberships.findFirstByFarmIdAndUserId(FARM_ID, 73L)).thenReturn(Optional.empty());
        when(memberships.saveAndFlush(any(FarmMembership.class))).thenAnswer(call -> {
            FarmMembership created = call.getArgument(0);
            created.setId(id);
            return created;
        });
    }

    private void assertNotAccepted(FarmInvitation invitation, String status) {
        if (invitation != null) assertThat(invitation.getStatus()).isEqualTo(status);
        verify(memberships, never()).saveAndFlush(any());
        verifyNoInteractions(audit, mail);
    }

    private void assertLinkInvalid(Throwable error, String status) {
        assertError(error, MessageCodes.FE03_08, HttpStatus.BAD_REQUEST);
        assertThat(domainError(error).getParams()).containsEntry("status", status);
    }

    @Test
    void accept_UTCID01_acceptingCreatesOneActiveMembershipWithTheProposedRoleAndNotifiesTheOwner() {
        FarmInvitation invitation = openLink("PENDING", NOW.plus(Duration.ofDays(3)));
        when(farms.lockById(FARM_ID)).thenReturn(Optional.of(farm));
        membershipIsCreatedAs(88L);
        FarmMembership ownerRow = membership(1L, owner, "OWNER", "ACTIVE");
        when(memberships.findFirstByFarmIdAndRoleIgnoreCaseAndStatusIgnoreCase(FARM_ID, "OWNER", "ACTIVE")).thenReturn(Optional.of(ownerRow));

        AcceptedInvitation accepted = service.accept(token);

        ArgumentCaptor<FarmMembership> created = ArgumentCaptor.forClass(FarmMembership.class);
        verify(memberships).saveAndFlush(created.capture());
        assertThat(created.getValue().getRole()).isEqualTo("MANAGER");
        assertThat(created.getValue().getStatus()).isEqualTo("ACTIVE");
        assertThat(created.getValue().getUser()).isSameAs(invitee);
        assertThat(created.getValue().getEffectiveDate()).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(created.getValue().getJoinedAt()).isEqualTo(NOW);
        assertThat(invitation.getStatus()).isEqualTo("ACCEPTED");
        assertThat(invitation.getAcceptedAt()).isEqualTo(NOW);
        verify(mail).cancelActionLink("INVITATION", INVITATION_ID);
        verify(audit).log(farm, invitee, "MEMBER_ACCEPT", "FarmMembership", 88L, Map.of("role", "MANAGER"));
        verify(mail).queueMemberJoined(owner, created.getValue());
        assertThat(accepted).isEqualTo(new AcceptedInvitation(88L, FARM_ID, "Trai Ba Vi", "MANAGER", "ACTIVE"));
    }

    @Test
    void accept_UTCID02_acceptingAgainReturnsTheExistingActiveMembershipWithoutASecondOne() {
        openLink("ACCEPTED", NOW.plus(Duration.ofDays(3)));
        when(farms.lockById(FARM_ID)).thenReturn(Optional.of(farm));
        FarmMembership existing = membership(88L, invitee, "MANAGER", "ACTIVE");
        existing.setFarm(farm);
        when(memberships.findFirstByFarmIdAndUserId(FARM_ID, 73L)).thenReturn(Optional.of(existing));

        AcceptedInvitation accepted = service.accept(token);

        assertThat(accepted).isEqualTo(new AcceptedInvitation(88L, FARM_ID, "Trai Ba Vi", "MANAGER", "ACTIVE"));
        assertNotAccepted(null, null);
    }

    @Test
    void accept_UTCID03_withoutAnActiveOwnerTheMembershipIsCreatedWithoutAMemberJoinedEmail() {
        openLink("PENDING", NOW.plus(Duration.ofDays(3)));
        when(farms.lockById(FARM_ID)).thenReturn(Optional.of(farm));
        membershipIsCreatedAs(88L);
        when(memberships.findFirstByFarmIdAndRoleIgnoreCaseAndStatusIgnoreCase(FARM_ID, "OWNER", "ACTIVE")).thenReturn(Optional.empty());

        assertThat(service.accept(token).membershipId()).isEqualTo(88L);
        verify(mail, never()).queueMemberJoined(any(), any());
    }

    @Test
    void accept_UTCID04_anAcceptedLinkWhoseMembershipIsInactiveGetsMsgFe0308Accepted() {
        openLink("ACCEPTED", NOW.plus(Duration.ofDays(3)));
        when(farms.lockById(FARM_ID)).thenReturn(Optional.of(farm));
        when(memberships.findFirstByFarmIdAndUserId(FARM_ID, 73L)).thenReturn(Optional.of(membership(88L, invitee, "MANAGER", "INACTIVE")));

        assertThatThrownBy(() -> service.accept(token)).satisfies(error -> assertLinkInvalid(error, "ACCEPTED"));
        assertNotAccepted(null, null);
    }

    @Test
    void accept_UTCID05_acceptingWhileTheFarmIsSuspendedGetsMsgFe0304AndTheInvitationStaysPending() {
        FarmInvitation invitation = openLink("PENDING", NOW.plus(Duration.ofDays(3)));
        farm.setServiceStatus("SUSPENDED");
        when(farms.lockById(FARM_ID)).thenReturn(Optional.of(farm));

        assertThatThrownBy(() -> service.accept(token)).satisfies(error -> assertError(error, MessageCodes.FE03_04, HttpStatus.FORBIDDEN));
        assertNotAccepted(invitation, "PENDING");
    }

    @Test
    void accept_UTCID06_anInvitationOverdueByOneMinuteGetsMsgFe0308Expired() {
        FarmInvitation invitation = openLink("PENDING", NOW.minus(Duration.ofMinutes(1)));

        assertThatThrownBy(() -> service.accept(token)).satisfies(error -> {
            assertLinkInvalid(error, "EXPIRED");
            assertThat(domainError(error).getParams()).containsEntry("expiresAt", NOW.minus(Duration.ofMinutes(1)).toString());
        });
        verifyNoInteractions(farms);
        assertNotAccepted(invitation, "PENDING");
    }

    @Test
    void accept_UTCID07_anInvitationDueExactlyNowGetsMsgFe0308Expired() {
        FarmInvitation invitation = openLink("PENDING", NOW);

        assertThatThrownBy(() -> service.accept(token)).satisfies(error -> assertLinkInvalid(error, "EXPIRED"));
        verifyNoInteractions(farms);
        assertNotAccepted(invitation, "PENDING");
    }

    @Test
    void accept_UTCID08_anotherSignedInEmailGetsMsgFe0309WithoutTheFarmOrRole() {
        openLink("PENDING", NOW.plus(Duration.ofDays(3)));
        invitee.setEmail("b@x.vn");

        assertThatThrownBy(() -> service.accept(token)).satisfies(error -> {
            assertError(error, MessageCodes.FE03_09, HttpStatus.FORBIDDEN);
            assertThat(domainError(error).getParams()).isEmpty();
        });
        verifyNoInteractions(farms);
        assertNotAccepted(null, null);
    }

    @Test
    void accept_UTCID09_aBlankLinkGetsMsgFe0308Invalid() {
        assertThatThrownBy(() -> service.accept("  ")).satisfies(error -> {
            assertLinkInvalid(error, "INVALID");
            assertThat(domainError(error).getParams()).containsOnlyKeys("status");
        });
        verifyNoInteractions(invitations, farms);
        assertNotAccepted(null, null);
    }

    @Test
    void accept_UTCID10_aMissingLinkGetsMsgFe0308Invalid() {
        assertThatThrownBy(() -> service.accept(null)).satisfies(error -> assertLinkInvalid(error, "INVALID"));
        verifyNoInteractions(invitations, farms);
    }

    @Test
    void accept_UTCID11_anUnknownLinkGetsMsgFe0308Invalid() {
        when(invitations.lockByTokenHash(signer.hash("unknown"))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.accept("unknown")).satisfies(error -> assertLinkInvalid(error, "INVALID"));
        verifyNoInteractions(farms);
        assertNotAccepted(null, null);
    }

    @Test
    void accept_UTCID12_aLinkWhoseNonceNoLongerMatchesTheStoredHashGetsMsgFe0308Invalid() {
        FarmInvitation invitation = openLink("PENDING", NOW.plus(Duration.ofDays(3)));
        invitation.setTokenNonce("nonce-2");

        assertThatThrownBy(() -> service.accept(token)).satisfies(error -> assertLinkInvalid(error, "INVALID"));
        verifyNoInteractions(farms);
        assertNotAccepted(invitation, "PENDING");
    }

    @Test
    void accept_UTCID13_aCancelledLinkGetsMsgFe0308Cancelled() {
        FarmInvitation invitation = openLink("CANCELLED", NOW.plus(Duration.ofDays(3)));

        assertThatThrownBy(() -> service.accept(token)).satisfies(error -> {
            assertLinkInvalid(error, "CANCELLED");
            assertThat(domainError(error).getParams()).containsKey("expiresAt");
        });
        assertNotAccepted(invitation, "CANCELLED");
    }

    @Test
    void accept_UTCID14_anInviteeWhoAlreadyHasAMembershipOfTheFarmGetsMsgCom05() {
        FarmInvitation invitation = openLink("PENDING", NOW.plus(Duration.ofDays(3)));
        when(farms.lockById(FARM_ID)).thenReturn(Optional.of(farm));
        when(memberships.findFirstByFarmIdAndUserId(FARM_ID, 73L)).thenReturn(Optional.of(membership(88L, invitee, "TECHNICIAN", "INACTIVE")));

        assertThatThrownBy(() -> service.accept(token)).satisfies(error -> assertError(error, MessageCodes.COM_05, HttpStatus.CONFLICT));
        assertNotAccepted(invitation, "PENDING");
    }

    @Test
    void accept_UTCID15_aFarmThatNoLongerExistsGetsMsgCom08() {
        FarmInvitation invitation = openLink("PENDING", NOW.plus(Duration.ofDays(3)));
        when(farms.lockById(FARM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.accept(token)).satisfies(error -> assertError(error, MessageCodes.COM_08, HttpStatus.NOT_FOUND));
        assertNotAccepted(invitation, "PENDING");
    }

    // ================================================================== expirePendingInvitations() — JOB-02

    @Test
    void expirePendingInvitations_UTCID01_everyOverduePendingInvitationIsExpiredAndAuditedForItsOwnFarm() {
        Farm otherFarm = new Farm();
        otherFarm.setId(402L);
        FarmInvitation first = invitation("PENDING", NOW.minus(Duration.ofMinutes(10)), 1);
        FarmInvitation second = invitation("PENDING", NOW.minus(Duration.ofDays(2)), 3);
        second.setId(903L);
        second.setFarm(otherFarm);
        String firstHash = first.getTokenHash();
        when(invitations.lockPendingExpiredBefore(NOW)).thenReturn(List.of(first, second));
        Logger logger = (Logger) LoggerFactory.getLogger(FarmMembershipService.class);
        ListAppender<ILoggingEvent> captured = new ListAppender<>();
        captured.start();
        logger.addAppender(captured);

        try {
            service.expirePendingInvitations();
        } finally {
            logger.detachAppender(captured);
        }

        assertThat(captured.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage()).isEqualTo("Expired 2 farm invitations");
        });
        assertThat(first.getStatus()).isEqualTo("EXPIRED");
        assertThat(second.getStatus()).isEqualTo("EXPIRED");
        assertThat(first.getTokenHash()).isEqualTo(firstHash);
        verify(audit).log(farm, null, "INVITE_EXPIRED", "FarmInvitation", INVITATION_ID, Map.of("status", "EXPIRED"));
        verify(audit).log(otherFarm, null, "INVITE_EXPIRED", "FarmInvitation", 903L, Map.of("status", "EXPIRED"));
        verifyNoInteractions(mail, access);
    }

    @Test
    void expirePendingInvitations_UTCID02_withoutAnOverdueInvitationNothingIsWritten() {
        when(invitations.lockPendingExpiredBefore(NOW)).thenReturn(List.of());

        service.expirePendingInvitations();

        verifyNoInteractions(audit, mail);
    }

    @Test
    void expirePendingInvitations_UTCID03_aLockTimeoutStopsTheRunSoTheNextRunRetries() {
        when(invitations.lockPendingExpiredBefore(NOW)).thenThrow(new CannotAcquireLockException("lock timeout"));

        assertThatThrownBy(() -> service.expirePendingInvitations()).isInstanceOf(CannotAcquireLockException.class);
        verifyNoInteractions(audit, mail);
    }
}
