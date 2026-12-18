package vn.edu.fpt.beefcare.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.enumeration.PlatformRole;
import vn.edu.fpt.beefcare.repository.*;

@ExtendWith(MockitoExtension.class)
class NotificationTargetScopeTest {

    @Mock FarmAccessService farmAccess;
    @Mock PlatformAccessService platformAccess;
    @Mock SupportTicketRepository tickets;
    @Mock PlatformStaffAccessRepository staff;
    @Mock PaymentRepository payments;
    @Mock AnnouncementVersionRepository versions;
    @Mock AnnouncementRecipientRepository recipients;
    @Mock FarmMembershipRepository memberships;
    @InjectMocks NotificationTargetAccessService service;
    private final AppUser actor = user(31L);
    private final Farm farm = new Farm();

    @BeforeEach
    void farmId() {
        farm.setId(12L);
    }

    @Test
    void ticketUtcid01_allowsRequesterWithoutPlatformRole() {
        ticketFor(actor);
        assertThat(service.canOpenSupportTicket(actor, 82L)).isTrue();
        verifyNoInteractions(staff);
    }

    @Test
    void ticketUtcid02_allowsActiveCustomerSupport() {
        ticketFor(user(32L));
        activeStaffRole("CS");
        assertThat(service.canOpenSupportTicket(actor, 82L)).isTrue();
    }

    @Test
    void ticketUtcid03_deniesPlatformManagerWhoIsNotRequester() {
        ticketFor(user(32L));
        activeStaffRole("PM");
        assertThat(service.canOpenSupportTicket(actor, 82L)).isFalse();
    }

    @Test
    void ticketUtcid04_deniesInactiveCustomerSupport() {
        ticketFor(user(32L));
        var inactive = staffRole("CS", "INACTIVE");
        actor.setPlatformStaffAccess(inactive);
        when(staff.findOneByUserIdAndStatusIgnoreCase(31L, "ACTIVE")).thenReturn(Optional.empty());

        assertThat(service.canOpenSupportTicket(actor, 82L)).isFalse();
    }

    @Test
    void ticketUtcid05_deniesMissingTicket() {
        when(tickets.findById(82L)).thenReturn(Optional.empty());
        assertThat(service.canOpenSupportTicket(actor, 82L)).isFalse();
    }

    @Test
    void ticketUtcid06_deniesMissingTicketId() {
        assertThat(service.canOpenSupportTicket(actor, null)).isFalse();
        verifyNoInteractions(tickets, staff);
    }

    @Test
    void ticketUtcid07_deniesMissingActor() {
        assertThat(service.canOpenSupportTicket(null, 82L)).isFalse();
        verifyNoInteractions(tickets, staff);
    }

    @Test
    void utcid01_allowsReconciliationToAuthorizedPm() {
        assertThat(service.canOpen(actor, target("RECONCILIATION"))).isTrue();
        verify(platformAccess).requireRole(PlatformRole.PM);
    }

    @Test
    void utcid02_deniesReconciliationWithoutPmAuthorization() {
        doThrow(DomainException.forbidden(MessageCodes.COM_01)).when(platformAccess).requireRole(PlatformRole.PM);
        assertThat(service.canOpen(actor, target("RECONCILIATION"))).isFalse();
    }

    @Test
    void utcid03_allowsPaymentRequesterWithFarmAccess() {
        paymentFor(actor);
        grant(FarmAction.VIEW_FARM_INFORMATION);
        assertThat(service.canOpen(actor, target("PAYMENT"))).isTrue();
    }

    @Test
    void utcid04_deniesPaymentOfAnotherRequester() {
        paymentFor(user(32L));
        assertThat(service.canOpen(actor, target("PAYMENT"))).isFalse();
        verifyNoInteractions(farmAccess);
    }

    @Test
    void utcid05_deniesMissingPayment() {
        when(payments.findById(82L)).thenReturn(Optional.empty());
        assertThat(service.canOpen(actor, target("PAYMENT"))).isFalse();
    }

    @Test
    void utcid06_deniesRequesterAfterFarmAccessIsRevoked() {
        paymentFor(actor);
        when(farmAccess.require(12L, FarmAction.VIEW_FARM_INFORMATION)).thenThrow(DomainException.forbidden(MessageCodes.COM_01));
        assertThat(service.canOpen(actor, target("PAYMENT"))).isFalse();
    }

    @Test
    void utcid07_allowsTechnicianNamedInDeliverySnapshot() {
        announcementDelivery(true);
        assertThat(service.canOpen(actor, target("ANNOUNCEMENT_VERSION"))).isTrue();
    }

    @Test
    void utcid08_deniesAnnouncementWithoutNamedDelivery() {
        announcementDelivery(false);
        assertThat(service.canOpen(actor, target("ANNOUNCEMENT_VERSION"))).isFalse();
    }

    @Test
    void utcid09_deniesUnknownTargetType() {
        assertThat(service.canOpen(actor, target("UNKNOWN"))).isFalse();
        verifyNoInteractions(farmAccess, platformAccess, payments, versions, tickets);
    }

    private void ticketFor(AppUser requester) {
        var ticket = new SupportTicket();
        ticket.setRequester(requester);
        when(tickets.findById(82L)).thenReturn(Optional.of(ticket));
    }

    private void activeStaffRole(String role) {
        when(staff.findOneByUserIdAndStatusIgnoreCase(31L, "ACTIVE")).thenReturn(Optional.of(staffRole(role, "ACTIVE")));
    }

    private PlatformStaffAccess staffRole(String role, String status) {
        var access = new PlatformStaffAccess();
        access.setRole(role);
        access.setStatus(status);
        access.setUser(actor);
        return access;
    }

    private void grant(FarmAction action) {
        when(farmAccess.require(12L, action)).thenReturn(new FarmContext(farm, actor, FarmRole.TECHNICIAN));
    }

    private void paymentFor(AppUser requester) {
        var payment = mock(Payment.class, RETURNS_DEEP_STUBS);
        when(payment.getRequestedBy()).thenReturn(requester);
        if (requester == actor) when(payment.getSubscription().getFarm()).thenReturn(farm);
        when(payments.findById(82L)).thenReturn(Optional.of(payment));
    }

    private void announcementDelivery(boolean delivered) {
        var announcement = new FarmAnnouncement();
        announcement.setFarm(farm);
        var version = new AnnouncementVersion();
        version.setId(82L);
        version.setAnnouncement(announcement);
        var member = new FarmMembership();
        member.setId(41L);
        member.setRole("TECHNICIAN");
        member.setStatus("ACTIVE");
        when(versions.findById(82L)).thenReturn(Optional.of(version));
        grant(FarmAction.VIEW_ANNOUNCEMENTS);
        when(memberships.findFirstByFarmIdAndUserIdAndStatusIgnoreCase(12L, 31L, "ACTIVE")).thenReturn(Optional.of(member));
        when(recipients.existsByVersion_IdAndMembership_Id(82L, 41L)).thenReturn(delivered);
    }

    private static AppUser user(long id) {
        var user = new AppUser();
        user.setId(id);
        user.setAccountStatus("ACTIVE");
        return user;
    }

    private static Notification target(String type) {
        var target = new Notification();
        target.setTargetType(type);
        target.setTargetId(82L);
        return target;
    }
}
