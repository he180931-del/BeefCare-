package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.FarmMembership;
import vn.edu.fpt.beefcare.domain.FarmMembershipChange;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.repository.AppUserRepository;
import vn.edu.fpt.beefcare.repository.FarmInvitationRepository;
import vn.edu.fpt.beefcare.repository.FarmMembershipChangeRepository;
import vn.edu.fpt.beefcare.repository.FarmMembershipRepository;
import vn.edu.fpt.beefcare.repository.FarmRepository;
import vn.edu.fpt.beefcare.service.dto.MembershipDtos.MemberChange;
import vn.edu.fpt.beefcare.service.dto.MembershipDtos.MemberCounts;
import vn.edu.fpt.beefcare.service.dto.MembershipDtos.MemberList;
import vn.edu.fpt.beefcare.service.dto.MembershipDtos.MemberView;
import vn.edu.fpt.beefcare.service.email.ActionLinkSigner;

/**
 * Unit tests (Mockito, no Spring context, no database) for UC-FE03-04 {@link FarmMembershipService#listMembers} and
 * {@link FarmMembershipService#changeMember}. The farm clock is fixed at 17:00 UTC, which is already the next day in
 * UTC+7. Every method is one UTCID column of the DucNV Report 5.1 workbook.
 */
@ExtendWith(MockitoExtension.class)
class FarmMemberServiceUnitTest {

    /** 2026-11-26T17:00Z = 2026-11-27 00:00 in UTC+7, the farm's "today". */
    private static final Instant NOW = Instant.parse("2026-11-26T17:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 27);
    private static final long FARM_ID = 401L;

    @Mock FarmAccessService access;
    @Mock FarmRepository farms;
    @Mock FarmInvitationRepository invitations;
    @Mock FarmMembershipRepository memberships;
    @Mock AppUserRepository users;
    @Mock AuditService audit;
    @Mock MailService mail;
    @Mock FarmMembershipChangeRepository changes;

    private FarmMembershipService service;
    private Farm farm;
    private AppUser owner;

    @BeforeEach
    void setUp() {
        service = new FarmMembershipService(access, farms, invitations, memberships, users, audit, mail,
            new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC)), new ActionLinkSigner("unit-test-signing-key-with-32-characters!"), changes);
        farm = new Farm();
        farm.setId(FARM_ID);
        farm.setName("Trai Ba Vi");
        farm.setServiceStatus("ACTIVE");
        farm.setTimeZone("Asia/Ho_Chi_Minh");
        owner = user(11L, "Nguyen Van Duc", "owner@beefcare.test");
    }

    private static AppUser user(long id, String name, String email) {
        AppUser user = new AppUser();
        user.setId(id);
        user.setFullName(name);
        user.setEmail(email);
        return user;
    }

    private FarmMembership membership(long id, AppUser user, String role, String status) {
        FarmMembership membership = new FarmMembership();
        membership.setId(id);
        membership.setFarm(farm);
        membership.setUser(user);
        membership.setRole(role);
        membership.setStatus(status);
        membership.setVersion(2);
        membership.setJoinedAt(Instant.parse("2026-10-01T02:00:00Z").plusSeconds(id));
        membership.setEffectiveDate(LocalDate.of(2026, 11, 1));
        return membership;
    }

    private static DomainException domainError(Throwable error) {
        assertThat(error).isInstanceOf(DomainException.class);
        return (DomainException) error;
    }

    private static void assertError(Throwable error, String code, HttpStatus status) {
        assertThat(domainError(error).getCode()).isEqualTo(code);
        assertThat(domainError(error).getStatus()).isEqualTo(status);
    }

    // ================================================================== listMembers() — UC-FE03-04

    private List<FarmMembership> mixedFarm() {
        List<FarmMembership> rows = new ArrayList<>();
        rows.add(membership(1L, owner, "OWNER", "ACTIVE"));
        rows.add(membership(2L, user(21L, "Tran Thi Binh", "binh@x.vn"), "MANAGER", "ACTIVE"));
        rows.add(membership(3L, user(22L, "Đặng Văn An", "an@x.vn"), "TECHNICIAN", "ACTIVE"));
        rows.add(membership(4L, user(23L, "Le Van Cuong", "cuong@x.vn"), "TECHNICIAN", "INACTIVE"));
        return rows;
    }

    private void caller(FarmRole role) {
        when(access.require(FARM_ID, FarmAction.VIEW_MEMBERS)).thenReturn(new FarmContext(farm, owner, role));
    }

    private static Map<String, List<String>> actionsByName(MemberList list) {
        Map<String, List<String>> actions = new HashMap<>();
        list.items().forEach(row -> actions.put(row.fullName(), row.actions()));
        return actions;
    }

    @Test
    void listMembers_UTCID01_theOwnerSeesEveryMemberByVietnameseNameWithCountsAndRowActions() {
        caller(FarmRole.OWNER);
        when(memberships.findWithUserByFarmId(FARM_ID)).thenReturn(mixedFarm());

        MemberList list = service.listMembers(FARM_ID);

        assertThat(list.farmName()).isEqualTo("Trai Ba Vi");
        assertThat(list.timeZone()).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(list.serviceStatus()).isEqualTo("ACTIVE");
        assertThat(list.items()).extracting(MemberView::fullName).containsExactly("Đặng Văn An", "Le Van Cuong", "Nguyen Van Duc", "Tran Thi Binh");
        assertThat(list.counts()).isEqualTo(new MemberCounts(4, 1, 1, 1L));
        Map<String, List<String>> actions = actionsByName(list);
        assertThat(actions.get("Nguyen Van Duc")).isEmpty();
        assertThat(actions.get("Tran Thi Binh")).containsExactly("CHANGE_ROLE", "DEACTIVATE");
        assertThat(actions.get("Đặng Văn An")).containsExactly("CHANGE_ROLE", "DEACTIVATE");
        assertThat(actions.get("Le Van Cuong")).containsExactly("REACTIVATE");
    }

    @Test
    void listMembers_UTCID02_aManagerSeesOnlyActiveMembersWithoutActionsOrAnInactiveCount() {
        caller(FarmRole.MANAGER);
        when(memberships.findWithUserByFarmId(FARM_ID)).thenReturn(mixedFarm());

        MemberList list = service.listMembers(FARM_ID);

        assertThat(list.items()).extracting(MemberView::status).containsOnly("ACTIVE");
        assertThat(list.items()).hasSize(3).allSatisfy(row -> assertThat(row.actions()).isEmpty());
        assertThat(list.counts()).isEqualTo(new MemberCounts(3, 1, 1, null));
    }

    @Test
    void listMembers_UTCID03_onAFarmThatIsNotActiveTheOwnerCanOnlyDeactivate() {
        farm.setServiceStatus("EXPIRED");
        caller(FarmRole.OWNER);
        when(memberships.findWithUserByFarmId(FARM_ID)).thenReturn(mixedFarm());

        MemberList list = service.listMembers(FARM_ID);

        assertThat(list.serviceStatus()).isEqualTo("EXPIRED");
        Map<String, List<String>> actions = actionsByName(list);
        assertThat(actions.get("Tran Thi Binh")).containsExactly("DEACTIVATE");
        assertThat(actions.get("Le Van Cuong")).isEmpty();
        assertThat(actions.get("Nguyen Van Duc")).isEmpty();
    }

    @Test
    void listMembers_UTCID04_aMemberWithoutANameSortsByEmailAndEqualNamesFallBackToEmailThenId() {
        caller(FarmRole.OWNER);
        List<FarmMembership> rows = new ArrayList<>();
        rows.add(membership(7L, user(31L, "Hoa", "z@x.vn"), "MANAGER", "ACTIVE"));
        rows.add(membership(6L, user(32L, "hoa", "b@x.vn"), "MANAGER", "ACTIVE"));
        rows.add(membership(5L, user(33L, " ", "c@x.vn"), "TECHNICIAN", "ACTIVE"));
        rows.add(membership(9L, user(34L, null, "d@x.vn"), "TECHNICIAN", "ACTIVE"));
        rows.add(membership(8L, user(35L, "Hoa", "Z@x.vn"), "TECHNICIAN", "ACTIVE"));
        when(memberships.findWithUserByFarmId(FARM_ID)).thenReturn(rows);

        assertThat(service.listMembers(FARM_ID).items()).extracting(MemberView::id).containsExactly(5L, 9L, 6L, 7L, 8L);
    }

    @Test
    void listMembers_UTCID05_joinedAtIsTheMembershipCreationInstantNotTheLastEffectiveDate() {
        caller(FarmRole.OWNER);
        FarmMembership manager = membership(2L, user(21L, "Tran Thi Binh", "binh@x.vn"), "MANAGER", "ACTIVE");
        manager.setEffectiveDate(LocalDate.of(2026, 11, 20));
        when(memberships.findWithUserByFarmId(FARM_ID)).thenReturn(List.of(manager));

        MemberView row = service.listMembers(FARM_ID).items().get(0);

        assertThat(row).isEqualTo(new MemberView(2L, 21L, "Tran Thi Binh", "binh@x.vn", "MANAGER", "ACTIVE",
            Instant.parse("2026-10-01T02:00:02Z"), 2, List.of("CHANGE_ROLE", "DEACTIVATE")));
    }

    @Test
    void listMembers_UTCID06_aFarmWithoutMembershipsGivesAnEmptyListAndZeroCounts() {
        caller(FarmRole.OWNER);
        when(memberships.findWithUserByFarmId(FARM_ID)).thenReturn(List.of());

        MemberList list = service.listMembers(FARM_ID);

        assertThat(list.items()).isEmpty();
        assertThat(list.counts()).isEqualTo(new MemberCounts(0, 0, 0, 0L));
    }

    @Test
    void listMembers_UTCID07_aTechnicianIsRefusedBeforeTheMembersAreRead() {
        when(access.require(FARM_ID, FarmAction.VIEW_MEMBERS)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));

        assertThatThrownBy(() -> service.listMembers(FARM_ID)).satisfies(error -> assertError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        verifyNoInteractions(memberships);
    }

    @Test
    void listMembers_UTCID08_aFarmWithOnlyTheOwnerRowGivesOneRowWithoutActions() {
        caller(FarmRole.OWNER);
        when(memberships.findWithUserByFarmId(FARM_ID)).thenReturn(List.of(membership(1L, owner, "OWNER", "ACTIVE")));

        MemberList list = service.listMembers(FARM_ID);

        assertThat(list.items()).singleElement().satisfies(row -> {
            assertThat(row.role()).isEqualTo("OWNER");
            assertThat(row.actions()).isEmpty();
        });
        assertThat(list.counts()).isEqualTo(new MemberCounts(1, 0, 0, 0L));
    }

    // ================================================================== changeMember() — UC-FE03-04

    private FarmMembership target;

    private void ownerChanges(String role, String status) {
        when(access.require(FARM_ID, FarmAction.VIEW_FARM_INFORMATION)).thenReturn(new FarmContext(farm, owner, FarmRole.OWNER));
        target = membership(53L, user(21L, "Tran Thi Binh", "binh@x.vn"), role, status);
        when(memberships.lockByIdAndFarmId(53L, FARM_ID)).thenReturn(Optional.of(target));
    }

    private static MemberChange change(String action, String role, LocalDate date, String reason, Integer version) {
        return new MemberChange(action, role, date, reason, version);
    }

    private void assertNothingWritten(String role, String status) {
        if (target != null) {
            assertThat(target.getRole()).isEqualTo(role);
            assertThat(target.getStatus()).isEqualTo(status);
        }
        verify(changes, never()).save(any());
        verify(memberships, never()).flush();
        verifyNoInteractions(audit);
    }

    private FarmMembershipChange savedHistory() {
        ArgumentCaptor<FarmMembershipChange> history = ArgumentCaptor.forClass(FarmMembershipChange.class);
        verify(changes).save(history.capture());
        return history.getValue();
    }

    private void assertRejected(MemberChange request, String code, HttpStatus status, String field) {
        assertThatThrownBy(() -> service.changeMember(FARM_ID, 53L, request)).satisfies(error -> {
            assertError(error, code, status);
            if (field != null) assertThat(domainError(error).getParams()).containsEntry("field", field);
        });
    }

    @Test
    void changeMember_UTCID01_changingAManagerToTechnicianStoresTheRoleHistoryWithDateReasonAndAudit() {
        ownerChanges("MANAGER", "ACTIVE");

        MemberView view = service.changeMember(FARM_ID, 53L, change(" change_role ", " technician ", TODAY, "  Doi ca lam viec  ", 2));

        assertThat(target.getRole()).isEqualTo("TECHNICIAN");
        assertThat(target.getStatus()).isEqualTo("ACTIVE");
        assertThat(target.getEffectiveDate()).isEqualTo(TODAY);
        assertThat(target.getChangeReason()).isEqualTo("Doi ca lam viec");
        FarmMembershipChange history = savedHistory();
        assertThat(history.getAction()).isEqualTo("CHANGE_ROLE");
        assertThat(history.getRoleBefore()).isEqualTo("MANAGER");
        assertThat(history.getRoleAfter()).isEqualTo("TECHNICIAN");
        assertThat(history.getReason()).isEqualTo("Doi ca lam viec");
        assertThat(history.getChangedBy()).isSameAs(owner);
        assertThat(history.getChangedAt()).isEqualTo(NOW);
        verify(audit).log(any(FarmContext.class), org.mockito.ArgumentMatchers.eq("MEMBER_CHANGE_ROLE"), org.mockito.ArgumentMatchers.eq("FarmMembership"),
            org.mockito.ArgumentMatchers.eq(53L), org.mockito.ArgumentMatchers.eq(Map.of(
                "roleBefore", "MANAGER", "roleAfter", "TECHNICIAN", "statusBefore", "ACTIVE", "statusAfter", "ACTIVE", "effectiveDate", "2026-11-27")));
        verify(memberships).flush();
        assertThat(view.role()).isEqualTo("TECHNICIAN");
        assertThat(view.actions()).containsExactly("CHANGE_ROLE", "DEACTIVATE");
    }

    @Test
    void changeMember_UTCID02_deactivatingWithTodayInUtcPlus7AndAFiveCharacterReasonIsAccepted() {
        ownerChanges("TECHNICIAN", "ACTIVE");

        MemberView view = service.changeMember(FARM_ID, 53L, change("DEACTIVATE", null, TODAY, " a b c d e ", 2));

        assertThat(view.status()).isEqualTo("INACTIVE");
        assertThat(view.role()).isEqualTo("TECHNICIAN");
        assertThat(view.actions()).containsExactly("REACTIVATE");
        assertThat(target.getChangeReason()).isEqualTo("a b c d e");
        assertThat(savedHistory().getStatusAfter()).isEqualTo("INACTIVE");
        verify(audit).log(any(FarmContext.class), org.mockito.ArgumentMatchers.eq("MEMBER_DEACTIVATE"), org.mockito.ArgumentMatchers.eq("FarmMembership"),
            org.mockito.ArgumentMatchers.eq(53L), any());
    }

    @Test
    void changeMember_UTCID03_reactivatingAnInactiveMemberRestoresActiveAndKeepsTheRole() {
        ownerChanges("TECHNICIAN", "INACTIVE");

        MemberView view = service.changeMember(FARM_ID, 53L, change("REACTIVATE", null, TODAY.minusDays(1), "Quay lai lam", 2));

        assertThat(view.status()).isEqualTo("ACTIVE");
        assertThat(view.role()).isEqualTo("TECHNICIAN");
        assertThat(target.getEffectiveDate()).isEqualTo(TODAY.minusDays(1));
        assertThat(savedHistory().getAction()).isEqualTo("REACTIVATE");
        verify(audit).log(any(FarmContext.class), org.mockito.ArgumentMatchers.eq("MEMBER_REACTIVATE"), org.mockito.ArgumentMatchers.eq("FarmMembership"),
            org.mockito.ArgumentMatchers.eq(53L), any());
    }

    @Test
    void changeMember_UTCID04_onAnExpiredFarmTheOwnerCanStillDeactivateAMember() {
        farm.setServiceStatus("EXPIRED");
        ownerChanges("MANAGER", "ACTIVE");

        MemberView view = service.changeMember(FARM_ID, 53L, change("DEACTIVATE", null, TODAY, "Ngung viec", 2));

        assertThat(view.status()).isEqualTo("INACTIVE");
        assertThat(view.actions()).isEmpty();
    }

    @Test
    void changeMember_UTCID05_anEffectiveDateAfterTheFarmTodayGetsMsgCom07() {
        ownerChanges("MANAGER", "ACTIVE");

        assertRejected(change("DEACTIVATE", null, TODAY.plusDays(1), "Ngung viec", 2), MessageCodes.COM_07, HttpStatus.BAD_REQUEST, "effectiveDate");
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID06_aBlankReasonGetsMsgCom06() {
        ownerChanges("MANAGER", "ACTIVE");

        assertRejected(change("DEACTIVATE", null, TODAY, "   ", 2), MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "reason");
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID07_aReasonOfFiveHundredAndOneCharactersGetsMsgCom10() {
        ownerChanges("MANAGER", "ACTIVE");

        assertRejected(change("DEACTIVATE", null, TODAY, "R".repeat(501), 2), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "reason");
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID08_aReasonWithOnlyFourVisibleCharactersGetsMsgCom10() {
        ownerChanges("MANAGER", "ACTIVE");

        assertRejected(change("DEACTIVATE", null, TODAY, "a b c d", 2), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "reason");
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID09_changingToTheOwnerRoleGetsMsgCom10() {
        ownerChanges("MANAGER", "ACTIVE");

        assertRejected(change("CHANGE_ROLE", "OWNER", TODAY, "Doi vai tro", 2), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "role");
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID10_changingTheRoleOfAnInactiveMemberGetsMsgCom10() {
        ownerChanges("MANAGER", "INACTIVE");

        assertRejected(change("CHANGE_ROLE", "TECHNICIAN", TODAY, "Doi vai tro", 2), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "action");
        assertNothingWritten("MANAGER", "INACTIVE");
    }

    @Test
    void changeMember_UTCID11_changingTheRoleOnAnExpiredFarmGetsMsgFe0304() {
        farm.setServiceStatus("EXPIRED");
        ownerChanges("MANAGER", "ACTIVE");

        assertRejected(change("CHANGE_ROLE", "TECHNICIAN", TODAY, "Doi vai tro", 2), MessageCodes.FE03_04, HttpStatus.FORBIDDEN, null);
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID12_anUnchangedRoleGetsMsgFe0320EvenWithAnOutdatedVersion() {
        ownerChanges("MANAGER", "ACTIVE");

        assertThatThrownBy(() -> service.changeMember(FARM_ID, 53L, change("CHANGE_ROLE", "MANAGER", TODAY, "Giu nguyen", 1))).satisfies(error -> {
            assertError(error, MessageCodes.FE03_20, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("value", "role").containsEntry("target", "binh@x.vn");
        });
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID13_anOutdatedVersionGetsMsgCom05() {
        ownerChanges("MANAGER", "ACTIVE");

        assertThatThrownBy(() -> service.changeMember(FARM_ID, 53L, change("CHANGE_ROLE", "TECHNICIAN", TODAY, "Doi vai tro", 1))).satisfies(error -> {
            assertError(error, MessageCodes.COM_05, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("expected", 1).containsEntry("actual", 2);
        });
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID14_theOwnerMembershipCannotBeChangedAndGetsMsgCom01() {
        when(access.require(FARM_ID, FarmAction.VIEW_FARM_INFORMATION)).thenReturn(new FarmContext(farm, owner, FarmRole.OWNER));
        FarmMembership ownerRow = membership(1L, owner, "OWNER", "ACTIVE");
        when(memberships.lockByIdAndFarmId(1L, FARM_ID)).thenReturn(Optional.of(ownerRow));

        assertThatThrownBy(() -> service.changeMember(FARM_ID, 1L, change("DEACTIVATE", null, TODAY, "Ngung viec", 2)))
            .satisfies(error -> assertError(error, MessageCodes.COM_01, HttpStatus.FORBIDDEN));
        assertThat(ownerRow.getStatus()).isEqualTo("ACTIVE");
        assertNothingWritten(null, null);
    }

    @Test
    void changeMember_UTCID15_aMembershipOfAnotherFarmGetsMsgCom08() {
        when(access.require(FARM_ID, FarmAction.VIEW_FARM_INFORMATION)).thenReturn(new FarmContext(farm, owner, FarmRole.OWNER));
        when(memberships.lockByIdAndFarmId(999L, FARM_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.changeMember(FARM_ID, 999L, change("DEACTIVATE", null, TODAY, "Ngung viec", 2)))
            .satisfies(error -> assertError(error, MessageCodes.COM_08, HttpStatus.NOT_FOUND));
        assertNothingWritten(null, null);
    }

    @Test
    void changeMember_UTCID16_anUnknownActionGetsMsgCom10() {
        ownerChanges("MANAGER", "ACTIVE");

        assertRejected(change("PROMOTE", null, TODAY, "Doi vai tro", 2), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "action");
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID17_aRoleChangeWithoutARoleGetsMsgCom06() {
        ownerChanges("MANAGER", "ACTIVE");

        assertRejected(change("CHANGE_ROLE", null, TODAY, "Doi vai tro", 2), MessageCodes.COM_06, HttpStatus.BAD_REQUEST, "role");
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID18_deactivatingAnInactiveMemberGetsMsgFe0320ForTheStatus() {
        ownerChanges("MANAGER", "INACTIVE");

        assertThatThrownBy(() -> service.changeMember(FARM_ID, 53L, change("DEACTIVATE", null, TODAY, "Ngung viec", 2))).satisfies(error -> {
            assertError(error, MessageCodes.FE03_20, HttpStatus.CONFLICT);
            assertThat(domainError(error).getParams()).containsEntry("value", "status").containsEntry("target", "binh@x.vn");
        });
        assertNothingWritten("MANAGER", "INACTIVE");
    }

    @Test
    void changeMember_UTCID19_noBreakSpacesAreNotVisibleCharactersOfTheReason() {
        ownerChanges("MANAGER", "ACTIVE");

        assertRejected(change("DEACTIVATE", null, TODAY, "a\u00A0b\u00A0c\u00A0d", 2), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "reason");
        assertNothingWritten("MANAGER", "ACTIVE");
    }

    @Test
    void changeMember_UTCID20_aRoleOutsideManagerAndTechnicianGetsMsgCom10() {
        ownerChanges("MANAGER", "ACTIVE");

        assertRejected(change("CHANGE_ROLE", "SUPERVISOR", TODAY, "Doi vai tro", 2), MessageCodes.COM_10, HttpStatus.BAD_REQUEST, "role");
        assertNothingWritten("MANAGER", "ACTIVE");
    }
}
