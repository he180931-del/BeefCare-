package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "ReproReadSvc.profile" – UC-FE11-01 View Reproduction Status and History. */
class ReproductionProfileUnitTest extends ReproductionTestBase {

    @Test
    void utcid01_estrusShowsInStatusAndTimeline() {
        estrus(dam, hoursAgo(4));
        var profile = reproReads.profile(farm.getId(), dam.getId(), null, null, null);
        assertThat(profile.applicable()).isTrue();
        assertThat(profile.status()).isEqualTo("IN_ESTRUS");
        assertThat(profile.timeline()).hasSize(1);
        assertThat(profile.canManage()).isTrue();
    }

    @Test
    void utcid02_pregnantCowShowsCurrentPregnancy() {
        pregnant(dam, hoursAgo(4));
        var profile = reproReads.profile(farm.getId(), dam.getId(), null, null, null);
        assertThat(profile.status()).isEqualTo("PREGNANT");
        assertThat(profile.currentPregnancy()).isNotNull();
    }

    @Test
    void utcid03_cowWithoutEventsHasEmptyTimeline() {
        var profile = reproReads.profile(farm.getId(), dam.getId(), null, null, null);
        assertThat(profile.timeline()).isEmpty();
        assertThat(profile.calvings()).isEmpty();
    }

    @Test
    void utcid04_steerIsNotApplicable() {
        var steer = steer();
        var profile = reproReads.profile(farm.getId(), steer.getId(), null, null, null);
        assertThat(profile.applicable()).isFalse();
        assertThat(profile.notApplicableReason()).isEqualTo("NOT_FEMALE");
    }

    @Test
    void utcid05_technicianViewsWithoutManageRight() {
        estrus(dam, hoursAgo(4));
        actAs(technician);
        var profile = reproReads.profile(farm.getId(), dam.getId(), null, null, null);
        assertThat(profile.canManage()).isFalse();
        assertThat(profile.timeline()).hasSize(1);
    }

    @Test
    void utcid06_cattleOfAnotherFarmIsNotFound() {
        var other = farm();
        var foreign = cattle(other, breed(other), purpose(other, vn.edu.fpt.beefcare.domain.enumeration.PurposeType.BREEDING),
            vn.edu.fpt.beefcare.domain.enumeration.Sex.FEMALE, vn.edu.fpt.beefcare.domain.enumeration.LifeStage.ADULT);
        assertDomain(() -> reproReads.profile(farm.getId(), foreign.getId(), null, null, null), MessageCodes.COM_08);
    }

    @Test
    void utcid07_nonMemberIsDenied() {
        actAs(user());
        assertDomain(() -> reproReads.profile(farm.getId(), dam.getId(), null, null, null), MessageCodes.COM_01);
    }

    @Test
    void utcid08_bredCowShowsLatestBreeding() {
        var b = bred(dam, hoursAgo(5));
        var profile = reproReads.profile(farm.getId(), dam.getId(), null, null, null);
        assertThat(profile.status()).isEqualTo("BRED");
        assertThat(profile.latestBreeding().eventId()).isEqualTo(b.eventId());
        assertThat(profile.latestBreeding().method()).isEqualTo("AI");
    }

    @Test
    void utcid09_timelineIsFilteredByType() {
        estrus(dam, hoursAgo(30));
        bred(dam, hoursAgo(5));
        var profile = reproReads.profile(farm.getId(), dam.getId(), " breeding ", null, null);
        assertThat(profile.timeline()).singleElement().satisfies(r -> assertThat(r.kind()).isEqualTo("BREEDING"));
    }
}
