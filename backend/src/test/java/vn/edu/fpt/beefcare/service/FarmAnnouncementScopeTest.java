package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.repository.*;
import vn.edu.fpt.beefcare.service.dto.AnnouncementDtos.*;

class FarmAnnouncementScopeTest {

    private static final Instant NOW = Instant.parse("2026-11-26T05:00:00Z");
    private final FarmAccessService access = mock(FarmAccessService.class);
    private final FarmClock clock = mock(FarmClock.class);
    private final FarmMembershipRepository memberships = mock(FarmMembershipRepository.class);
    private final FarmAnnouncementRepository announcements = mock(FarmAnnouncementRepository.class);
    private final AnnouncementVersionRepository versions = mock(AnnouncementVersionRepository.class);
    private final AnnouncementRecipientRepository recipients = mock(AnnouncementRecipientRepository.class);
    private final AnnouncementMemberSelectorRepository selectors = mock(AnnouncementMemberSelectorRepository.class);
    private final OutboxService outbox = mock(OutboxService.class);
    private final FarmAnnouncementService service = new FarmAnnouncementService(
        access, clock, mock(EntityManager.class), memberships, announcements, versions, recipients, selectors, outbox
    );
    private final Farm farm = new Farm();
    private final FarmMembership owner = member(30, FarmRole.OWNER);
    private final FarmMembership technician = member(41, FarmRole.TECHNICIAN);
    private final FarmMembership other = member(42, FarmRole.TECHNICIAN);
    private final FarmAnnouncement announcement = new FarmAnnouncement();
    private final List<AnnouncementVersion> history = new ArrayList<>();
    private final List<AnnouncementRecipient> deliveries = new ArrayList<>();
    private final List<AnnouncementMemberSelector> selected = new ArrayList<>();

    @BeforeEach
    void arrange() {
        farm.setId(12L);
        farm.setName("Farm A");
        announcement.setId(71L);
        announcement.setFarm(farm);
        announcement.setAuthor(owner);
        announcement.setDraftTitle("Water update");
        announcement.setDraftBody("Check tank A.");
        announcement.setRecipientRoles("TECHNICIAN");
        announcement.setState("DRAFT");
        ReflectionTestUtils.setField(announcement, "version", 2);
        when(announcements.findByIdAndFarm_Id(71L, 12L)).thenReturn(Optional.of(announcement));
        when(announcements.saveAndFlush(any(FarmAnnouncement.class))).thenAnswer(call -> {
            FarmAnnouncement value = call.getArgument(0);
            value.setId(71L);
            return value;
        });
        when(clock.now()).thenReturn(NOW);
        when(selectors.findByAnnouncement_IdOrderByMembership_Id(71L)).thenAnswer(call -> List.copyOf(selected));
        when(selectors.saveAll(any())).thenAnswer(call -> {
            List<AnnouncementMemberSelector> rows = call.getArgument(0);
            selected.addAll(rows);
            return rows;
        });
        when(versions.findByAnnouncement_IdOrderByVersionNoDesc(71L)).thenAnswer(call -> List.copyOf(history));
        when(versions.saveAndFlush(any(AnnouncementVersion.class))).thenAnswer(call -> {
            AnnouncementVersion version = call.getArgument(0);
            version.setId(80L + version.getVersionNo());
            history.addFirst(version);
            return version;
        });
        when(recipients.save(any(AnnouncementRecipient.class))).thenAnswer(call -> {
            AnnouncementRecipient row = call.getArgument(0);
            row.setId(90L + deliveries.size());
            deliveries.add(row);
            return row;
        });
        when(recipients.findByVersion_Id(anyLong())).thenAnswer(call -> {
            Long id = call.getArgument(0);
            return deliveries.stream().filter(row -> row.getVersion().getId().equals(id)).toList();
        });
        when(recipients.findByMembership_IdOrderByDeliveredTimeDesc(anyLong())).thenAnswer(call -> {
            Long id = call.getArgument(0);
            return deliveries.stream().filter(row -> row.getMembership().getId().equals(id)).toList();
        });
        when(recipients.existsByVersion_Announcement_IdAndMembership_Id(eq(71L), anyLong())).thenAnswer(call -> {
            Long id = call.getArgument(1);
            return deliveries.stream().anyMatch(row -> row.getMembership().getId().equals(id));
        });
    }

    @Test void draftUtcid01_trimsContentWithoutPublishing() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        var draft = draft(List.of("TECHNICIAN"), List.of());
        assertThat(draft.state()).isEqualTo("DRAFT");
        assertThat(draft.draftTitle()).isEqualTo("Water update");
        assertThat(draft.draftBody()).isEqualTo("Check tank A.");
        assertThat(draft.versions()).isEmpty();
        assertThat(draft.recipientCount()).isZero();
        verify(versions, never()).saveAndFlush(any());
        verify(recipients, never()).save(any(AnnouncementRecipient.class));
        verifyNoInteractions(outbox);
    }

    @Test void draftUtcid02_normalizesAndDeduplicatesRoles() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        var draft = draft(List.of("TECHNICIAN", "MANAGER", "TECHNICIAN"), List.of());
        assertThat(draft.state()).isEqualTo("DRAFT");
        assertThat(draft.recipientRoles()).containsExactly("MANAGER", "TECHNICIAN");
    }

    @Test void draftUtcid03_savesNamedFarmMembership() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        when(memberships.findByIdInAndFarm_IdAndStatusIgnoreCase(List.of(41L), 12L, "ACTIVE")).thenReturn(List.of(technician));
        var draft = draft(List.of(), List.of(41L));
        assertThat(draft.state()).isEqualTo("DRAFT");
        assertThat(draft.recipientMemberIds()).containsExactly(41L);
        assertThat(selected).singleElement().satisfies(row -> assertThat(row.getMembership()).isSameAs(technician));
    }

    @Test void draftUtcid04_allowsManagerToSelectTechnicians() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, member(31, FarmRole.MANAGER), FarmRole.MANAGER);
        assertThat(draft(List.of("TECHNICIAN"), List.of()).state()).isEqualTo("DRAFT");
    }

    @Test void draftUtcid05_deniesManagerSelectingManagers() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, member(31, FarmRole.MANAGER), FarmRole.MANAGER);
        rejectDraft(List.of("MANAGER"), List.of(), "MSG-FE07-02");
    }

    @Test void draftUtcid06_deniesEmptyAudience() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        rejectDraft(List.of(), List.of(), "MSG-FE07-02");
    }

    @Test void draftUtcid07_deniesInactiveNamedMember() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        technician.setStatus("INACTIVE");
        when(memberships.findByIdInAndFarm_IdAndStatusIgnoreCase(List.of(41L), 12L, "ACTIVE")).thenReturn(List.of());
        rejectDraft(List.of(), List.of(41L), "MSG-FE07-02");
    }

    @Test void draftUtcid08_deniesMemberFromAnotherFarm() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        when(memberships.findByIdInAndFarm_IdAndStatusIgnoreCase(List.of(51L), 12L, "ACTIVE")).thenReturn(List.of());
        rejectDraft(List.of(), List.of(51L), "MSG-FE07-02");
    }

    @Test void draftUtcid09_deniesCallerWithoutManagementPermission() {
        deny(FarmAction.MANAGE_ANNOUNCEMENTS);
        rejectDraft(List.of("TECHNICIAN"), List.of(), MessageCodes.COM_01);
    }

    @Test void publishUtcid01_publishesNamedTechnicianAndQueuesEvent() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        announcement.setRecipientRoles("");
        selectTechnician();
        when(memberships.lockAnnouncementCandidatesByFarmIdAndRolesOrIds(12L, List.of("__NO_MATCHING_ROLE__"), List.of(30L, 41L)))
            .thenReturn(List.of(owner, technician));

        var result = publish(71, 2);

        assertThat(result.state()).isEqualTo("PUBLISHED");
        assertThat(result.recipientCount()).isEqualTo(1);
        assertThat(result.versions()).singleElement().satisfies(row -> assertThat(row.versionNo()).isEqualTo(1));
        verify(outbox).enqueue(12L, "ANNOUNCEMENT_PUBLISHED", "AnnouncementVersion", 81L,
            Map.of("announcementId", 71L, "versionId", 81L, "recipientCount", 1));
    }

    @Test void publishUtcid02_deliversOnceWhenBothSelectorsMatch() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        selectTechnician();
        when(memberships.lockAnnouncementCandidatesByFarmIdAndRolesOrIds(12L, List.of("TECHNICIAN"), List.of(30L, 41L)))
            .thenReturn(List.of(owner, technician));
        var result = publish(71, 2);
        assertThat(result.state()).isEqualTo("PUBLISHED");
        assertThat(result.recipientCount()).isEqualTo(1);
        assertThat(deliveries).singleElement().satisfies(row -> assertThat(row.getMembership()).isSameAs(technician));
    }

    @Test void publishUtcid03_rejectsStaleVersion() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        rejects(() -> publish(71, 1), MessageCodes.COM_05, HttpStatus.CONFLICT, null, null);
    }

    @Test void publishUtcid04_rejectsAlreadyPublishedNotice() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        announcement.setState("PUBLISHED");
        rejects(() -> publish(71, 2), MessageCodes.COM_05, HttpStatus.CONFLICT, "reason", "draft_already_published");
    }

    @Test void publishUtcid05_deniesNonAuthor() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, member(31, FarmRole.MANAGER), FarmRole.MANAGER);
        rejects(() -> publish(71, 2), MessageCodes.COM_01, HttpStatus.FORBIDDEN, null, null);
    }

    @Test void publishUtcid06_requiresAtLeastOneCurrentRecipient() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        when(memberships.lockAnnouncementCandidatesByFarmIdAndRolesOrIds(12L, List.of("TECHNICIAN"), List.of(30L)))
            .thenReturn(List.of(owner));
        rejects(() -> publish(71, 2), "MSG-FE07-05", HttpStatus.UNPROCESSABLE_ENTITY, "field", "recipientRoles");
        assertThat(announcement.getState()).isEqualTo("DRAFT");
    }

    @Test void publishUtcid07_rejectsMissingFarmAnnouncement() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        rejects(() -> publish(72, 2), MessageCodes.COM_08, HttpStatus.NOT_FOUND, null, null);
    }

    @Test void correctUtcid01_createsTrimmedCorrectionAndKeepsOriginalVersion() {
        correctionAudience(List.of(owner, technician, other));
        var result = correct(71, 2);

        assertThat(result.state()).isEqualTo("PUBLISHED");
        assertThat(result.title()).isEqualTo("New water note");
        assertThat(result.body()).isEqualTo("Use tank B.");
        assertThat(result.versions()).extracting(VersionView::versionNo).containsExactly(2, 1);
        assertThat(result.versions().getFirst().correctionReason()).isEqualTo("Wrong tank");
        assertThat(result.recipientCount()).isEqualTo(2);
        assertCorrectionRecipients(technician, other);
    }

    @Test void correctUtcid02_excludesOriginalRecipientWhoIsNoLongerActive() {
        other.setStatus("INACTIVE");
        correctionAudience(List.of(owner, technician, other));
        var result = correct(71, 2);

        assertThat(result.state()).isEqualTo("PUBLISHED");
        assertThat(result.versions().getFirst().versionNo()).isEqualTo(2);
        assertThat(result.recipientCount()).isEqualTo(1);
        assertCorrectionRecipients(technician);
    }

    @Test void correctUtcid03_rejectsStaleVersion() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        announcement.setState("PUBLISHED");
        rejects(() -> correct(71, 1), MessageCodes.COM_05, HttpStatus.CONFLICT, null, null);
    }

    @Test void correctUtcid04_deniesNonAuthor() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, member(31, FarmRole.MANAGER), FarmRole.MANAGER);
        announcement.setState("PUBLISHED");
        rejects(() -> correct(71, 2), MessageCodes.COM_01, HttpStatus.FORBIDDEN, null, null);
    }

    @Test void correctUtcid05_rejectsCorrectionOfDraft() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        rejects(() -> correct(71, 2), MessageCodes.COM_05, HttpStatus.CONFLICT, null, null);
    }

    @Test void correctUtcid06_rejectsMissingFarmAnnouncement() {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        rejects(() -> correct(72, 2), MessageCodes.COM_08, HttpStatus.NOT_FOUND, null, null);
    }

    @Test void getUtcid01_authorSeesDraftAndNoVersionHistory() {
        grant(FarmAction.VIEW_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        var result = service.get(12L, 71L);
        assertThat(result.state()).isEqualTo("DRAFT");
        assertThat(result.isAuthor()).isTrue();
        assertThat(result.draftTitle()).isEqualTo("Water update");
        assertThat(result.versions()).isEmpty();
    }

    @Test void getUtcid02_authorSeesBothVersionsNewestFirst() {
        grant(FarmAction.VIEW_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        publishedVersions(2);
        var result = service.get(12L, 71L);
        assertThat(result.state()).isEqualTo("PUBLISHED");
        assertThat(result.isAuthor()).isTrue();
        assertThat(result.versions()).extracting(VersionView::versionNo).containsExactly(2, 1);
    }

    @Test void getUtcid03_recipientSeesOnlyDeliveredUnreadVersionOne() {
        grant(FarmAction.VIEW_ANNOUNCEMENTS, technician, FarmRole.TECHNICIAN);
        publishedVersions(2);
        deliver(history.getLast(), technician, null);
        var result = service.get(12L, 71L);
        assertThat(result.versions()).singleElement().satisfies(row -> assertThat(row.versionNo()).isEqualTo(1));
        assertThat(result.title()).isEqualTo("Water update");
        assertThat(result.version()).isEqualTo(1);
        assertThat(result.unread()).isTrue();
        assertThat(result.isReceived()).isTrue();
    }

    @Test void getUtcid04_recipientSeesReadVersionTwo() {
        grant(FarmAction.VIEW_ANNOUNCEMENTS, technician, FarmRole.TECHNICIAN);
        publishedVersions(2);
        deliver(history.getFirst(), technician, NOW);
        var result = service.get(12L, 71L);
        assertThat(result.version()).isEqualTo(2);
        assertThat(result.unread()).isFalse();
        assertThat(result.isReceived()).isTrue();
    }

    @Test void getUtcid05_hidesDraftFromNonAuthor() {
        grant(FarmAction.VIEW_ANNOUNCEMENTS, technician, FarmRole.TECHNICIAN);
        rejects(() -> service.get(12L, 71L), MessageCodes.COM_08, HttpStatus.NOT_FOUND, null, null);
    }

    @Test void getUtcid06_hidesPublishedNoticeFromNonRecipient() {
        grant(FarmAction.VIEW_ANNOUNCEMENTS, technician, FarmRole.TECHNICIAN);
        publishedVersions(2);
        rejects(() -> service.get(12L, 71L), MessageCodes.COM_08, HttpStatus.NOT_FOUND, null, null);
    }

    @Test void getUtcid07_hidesNoticeFromAnotherFarm() {
        grant(FarmAction.VIEW_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        rejects(() -> service.get(12L, 72L), MessageCodes.COM_08, HttpStatus.NOT_FOUND, null, null);
        verify(announcements).findByIdAndFarm_Id(72L, 12L);
    }

    @Test void getUtcid08_deniesCallerWithoutViewPermission() {
        deny(FarmAction.VIEW_ANNOUNCEMENTS);
        rejects(() -> service.get(12L, 71L), MessageCodes.COM_01, HttpStatus.FORBIDDEN, null, null);
        verify(announcements, never()).findByIdAndFarm_Id(anyLong(), anyLong());
    }

    private void correctionAudience(List<FarmMembership> currentMembers) {
        grant(FarmAction.MANAGE_ANNOUNCEMENTS, owner, FarmRole.OWNER);
        publishedVersions(1);
        deliver(history.getFirst(), technician, null);
        deliver(history.getFirst(), other, null);
        when(memberships.lockByIdsAndFarmIdOrderById(12L, List.of(30L, 41L, 42L))).thenReturn(currentMembers);
    }

    private void assertCorrectionRecipients(FarmMembership... targets) {
        assertThat(deliveries.stream().filter(row -> row.getVersion().getVersionNo() == 2))
            .extracting(AnnouncementRecipient::getMembership).containsExactly(targets);
    }

    private void publishedVersions(int count) {
        announcement.setState("PUBLISHED");
        for (int number = 1; number <= count; number++) {
            var version = new AnnouncementVersion();
            version.setId(80L + number);
            version.setAnnouncement(announcement);
            version.setVersionNo(number);
            version.setTitle(number == 1 ? "Water update" : "Updated notice");
            version.setBody("Check tank A.");
            version.setPublishedTime(NOW);
            history.addFirst(version);
        }
    }

    private void deliver(AnnouncementVersion version, FarmMembership member, Instant readAt) {
        var delivery = new AnnouncementRecipient();
        delivery.setId(90L + deliveries.size());
        delivery.setVersion(version);
        delivery.setMembership(member);
        delivery.setDeliveredTime(NOW);
        delivery.setReadTime(readAt);
        deliveries.add(delivery);
    }

    private void selectTechnician() {
        var selector = new AnnouncementMemberSelector();
        selector.setAnnouncement(announcement);
        selector.setMembership(technician);
        selected.add(selector);
    }

    private void grant(FarmAction action, FarmMembership member, FarmRole role) {
        when(access.require(12L, action)).thenReturn(new FarmContext(farm, member.getUser(), role));
        when(memberships.findFirstByFarmIdAndUserIdAndStatusIgnoreCase(12L, member.getUser().getId(), "ACTIVE"))
            .thenReturn(Optional.of(member));
    }

    private void deny(FarmAction action) {
        when(access.require(12L, action)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));
    }

    private FarmMembership member(long id, FarmRole role) {
        var user = new AppUser();
        user.setId(id + 100);
        user.setFullName("Member " + id);
        var membership = new FarmMembership();
        membership.setId(id);
        membership.setFarm(farm);
        membership.setUser(user);
        membership.setRole(role.name());
        membership.setStatus("ACTIVE");
        return membership;
    }

    private AnnouncementView draft(List<String> roles, List<Long> members) {
        return service.createDraft(12L, new DraftRequest(" Water update ", " Check tank A. ", roles, members, null));
    }

    private AnnouncementView publish(long id, int version) {
        return service.publish(12L, id, new PublishRequest(version));
    }

    private AnnouncementView correct(long id, int version) {
        return service.correctPublished(12L, id, new CorrectionRequest(" New water note ", " Use tank B. ", " Wrong tank ", version));
    }

    private void rejectDraft(List<String> roles, List<Long> members, String code) {
        rejects(() -> draft(roles, members), code, HttpStatus.FORBIDDEN, null, null);
        verify(announcements, never()).saveAndFlush(any());
    }

    private static void rejects(Runnable action, String code, HttpStatus status, String parameter, Object value) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.getCode()).isEqualTo(code);
            assertThat(error.getStatus()).isEqualTo(status);
            if (parameter != null) assertThat(error.getParams()).containsEntry(parameter, value);
        });
    }
}
