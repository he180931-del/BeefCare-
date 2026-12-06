package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import vn.edu.fpt.beefcare.service.MessageCodes;

/** Sheet "ReproReadSvc.profile" – UC-FE11-01 View Reproduction Status and History. */
class ReproductionProfileUnitTest extends ReproductionTestBase {

    /**
     * Test Case ID: UTCID01 (Normal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus at 06:00 today.
     * Input
     *     cattleId = D1
     * Output
     *     Profile.status = IN_ESTRUS
     *     Profile.timeline = 1 item
     *     Profile.canManage = true
     */
    @Test
    void profileUTCID01_estrusShowsInStatusAndTimeline() {
        estrus(dam, hoursAgo(4));
        var profile = reproReads.profile(farm.getId(), dam.getId(), null, null, null);
        assertThat(profile.applicable()).as("profile UTCID01 is failed").isTrue();
        assertThat(profile.status()).as("profile UTCID01 is failed").isEqualTo("IN_ESTRUS");
        assertThat(profile.timeline()).as("profile UTCID01 is failed").hasSize(1);
        assertThat(profile.canManage()).as("profile UTCID01 is failed").isTrue();
    }

    /**
     * Test Case ID: UTCID02 (Normal)
     * Precondition
     *     Caller is Manager.
     *     D1 has a PREGNANT check at 06:00 today.
     * Input
     *     cattleId = D1
     * Output
     *     Profile.status = PREGNANT
     *     Profile.currentPregnancy = not null
     */
    @Test
    void profileUTCID02_pregnantCowShowsCurrentPregnancy() {
        pregnant(dam, hoursAgo(4));
        var profile = reproReads.profile(farm.getId(), dam.getId(), null, null, null);
        assertThat(profile.status()).as("profile UTCID02 is failed").isEqualTo("PREGNANT");
        assertThat(profile.currentPregnancy()).as("profile UTCID02 is failed").isNotNull();
    }

    /**
     * Test Case ID: UTCID03 (Boundary)
     * Precondition
     *     Caller is Manager.
     * Input
     *     cattleId = D1
     * Output
     *     Profile.timeline = empty
     *     Profile.calvings = empty
     */
    @Test
    void profileUTCID03_cowWithoutEventsHasEmptyTimeline() {
        var profile = reproReads.profile(farm.getId(), dam.getId(), null, null, null);
        assertThat(profile.timeline()).as("profile UTCID03 is failed").isEmpty();
        assertThat(profile.calvings()).as("profile UTCID03 is failed").isEmpty();
    }

    /**
     * Test Case ID: UTCID04 (Boundary)
     * Precondition
     *     Caller is Manager.
     *     Steer C1 is ACTIVE.
     * Input
     *     cattleId = C1
     * Output
     *     Profile.applicable = false
     *     Profile.notApplicableReason = NOT_FEMALE
     */
    @Test
    void profileUTCID04_steerIsNotApplicable() {
        var steer = steer();
        var profile = reproReads.profile(farm.getId(), steer.getId(), null, null, null);
        assertThat(profile.applicable()).as("profile UTCID04 is failed").isFalse();
        assertThat(profile.notApplicableReason()).as("profile UTCID04 is failed").isEqualTo("NOT_FEMALE");
    }

    /**
     * Test Case ID: UTCID05 (Normal)
     * Precondition
     *     Caller is Technician.
     *     D1 has estrus at 06:00 today.
     * Input
     *     cattleId = D1
     * Output
     *     Profile.canManage = false
     *     Profile.timeline = 1 item
     */
    @Test
    void profileUTCID05_technicianViewsWithoutManageRight() {
        estrus(dam, hoursAgo(4));
        actAs(technician);
        var profile = reproReads.profile(farm.getId(), dam.getId(), null, null, null);
        assertThat(profile.canManage()).as("profile UTCID05 is failed").isFalse();
        assertThat(profile.timeline()).as("profile UTCID05 is failed").hasSize(1);
    }

    /**
     * Test Case ID: UTCID06 (Abnormal)
     * Precondition
     *     Caller is Manager.
     *     Cow X belongs to farm G only.
     * Input
     *     cattleId = X
     * Output
     *     exception MSG-COM-08 (404)
     */
    @Test
    void profileUTCID06_cattleOfAnotherFarmIsNotFound() {
        var other = farm();
        var foreign = cattle(other, breed(other), purpose(other, vn.edu.fpt.beefcare.domain.enumeration.PurposeType.BREEDING),
            vn.edu.fpt.beefcare.domain.enumeration.Sex.FEMALE, vn.edu.fpt.beefcare.domain.enumeration.LifeStage.ADULT);
        assertDomain("profile UTCID06", () -> reproReads.profile(farm.getId(), foreign.getId(), null, null, null), MessageCodes.COM_08);
    }

    /**
     * Test Case ID: UTCID07 (Abnormal)
     * Precondition
     *     Caller is not a member of farm F.
     * Input
     *     cattleId = D1
     * Output
     *     exception MSG-COM-01 (403)
     */
    @Test
    void profileUTCID07_nonMemberIsDenied() {
        actAs(user());
        assertDomain("profile UTCID07", () -> reproReads.profile(farm.getId(), dam.getId(), null, null, null), MessageCodes.COM_01);
    }

    /**
     * Test Case ID: UTCID08 (Normal)
     * Precondition
     *     Caller is Manager.
     *     D1 bred by AI at 05:00 today.
     * Input
     *     cattleId = D1
     * Output
     *     Profile.status = BRED
     *     LatestBreeding.method = AI
     */
    @Test
    void profileUTCID08_bredCowShowsLatestBreeding() {
        var b = bred(dam, hoursAgo(5));
        var profile = reproReads.profile(farm.getId(), dam.getId(), null, null, null);
        assertThat(profile.status()).as("profile UTCID08 is failed").isEqualTo("BRED");
        assertThat(profile.latestBreeding().eventId()).as("profile UTCID08 is failed").isEqualTo(b.eventId());
        assertThat(profile.latestBreeding().method()).as("profile UTCID08 is failed").isEqualTo("AI");
    }

    /**
     * Test Case ID: UTCID09 (Normal)
     * Precondition
     *     Caller is Manager.
     *     D1 has estrus yesterday 04:00 and AI at 05:00 today.
     * Input
     *     cattleId = D1
     *     type =  breeding 
     * Output
     *     Profile.timeline = 1 item
     *     TimelineRow.kind = BREEDING
     */
    @Test
    void profileUTCID09_timelineIsFilteredByType() {
        estrus(dam, hoursAgo(30));
        bred(dam, hoursAgo(5));
        var profile = reproReads.profile(farm.getId(), dam.getId(), " breeding ", null, null);
        assertThat(profile.timeline()).as("profile UTCID09 is failed").singleElement().satisfies(r -> assertThat(r.kind()).as("profile UTCID09 is failed").isEqualTo("BREEDING"));
    }
}
