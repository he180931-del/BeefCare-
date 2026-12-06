package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.ServiceIntegrationTest;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Breed;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.ProductionPurpose;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.enumeration.HerdStatus;
import vn.edu.fpt.beefcare.domain.enumeration.LifeStage;
import vn.edu.fpt.beefcare.domain.enumeration.PurposeType;
import vn.edu.fpt.beefcare.domain.enumeration.Sex;
import vn.edu.fpt.beefcare.service.CareCatalogueCommandService;
import vn.edu.fpt.beefcare.service.DomainException;
import vn.edu.fpt.beefcare.service.dto.CareDtos;
import vn.edu.fpt.beefcare.support.DomainTestSupport;

/**
 * Report 5.1 – unit test của phần TuanPQ (FE-08..FE-12). Mỗi lớp con kiểm một hàm service, mỗi phương thức test mang mã
 * UTCID trong workbook (sheet trùng tên hàm). Dữ liệu dùng chung: một trại ACTIVE, Chủ trại, Quản lý, Kỹ thuật viên,
 * giống, mục đích vỗ béo / sinh sản; giờ trại cố định 2026-10-28 10:00 (UTC+07).
 */
@ServiceIntegrationTest
@Transactional
public abstract class CareUnitTestBase extends DomainTestSupport {

    protected static final ZoneId FARM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    /** 2026-10-28 10:00 giờ trại. */
    protected static final Instant NOW = TODAY.atTime(10, 0).atZone(FARM_ZONE).toInstant();

    @Autowired
    protected CareCatalogueCommandService catalogue;

    protected Farm farm;
    protected AppUser owner;
    protected AppUser manager;
    protected AppUser technician;
    protected Breed breed;
    protected ProductionPurpose fattening;
    protected ProductionPurpose breeding;

    @BeforeEach
    void sharedFarm() {
        farm = farm();
        owner = memberWithRole(farm, FarmRole.OWNER);
        manager = memberWithRole(farm, FarmRole.MANAGER);
        technician = memberWithRole(farm, FarmRole.TECHNICIAN);
        breed = breed(farm);
        fattening = purpose(farm, PurposeType.FATTENING);
        breeding = purpose(farm, PurposeType.BREEDING);
        clock.set(NOW);
        actAs(manager);
    }

    protected static String key() {
        return UUID.randomUUID().toString();
    }

    /** Thời điểm theo giờ trại. */
    protected static Instant at(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute).atZone(FARM_ZONE).toInstant();
    }

    protected Instant hoursAgo(long hours) {
        return NOW.minusSeconds(hours * 3600L);
    }

    protected Cattle steer() {
        return cattle(farm, breed, fattening, Sex.MALE, LifeStage.YOUNG_STOCK);
    }

    protected Cattle cow() {
        return cattle(farm, breed, breeding, Sex.FEMALE, LifeStage.ADULT);
    }

    protected Cattle exited(Cattle cattle) {
        cattle.setHerdStatus(HerdStatus.EXITED);
        cattle.setExitDate(TODAY.minusDays(8));
        return save(cattle);
    }

    protected Integer cattleVersion(Cattle cattle) {
        em.flush();
        return versionOf(Cattle.class, cattle.getId());
    }

    protected void reload() {
        em.flush();
        em.clear();
    }

    protected CareDtos.CatalogueItem vaccine(int withdrawalDays, boolean available) {
        return catalogue.saveVaccine(farm.getId(), null, key(),
            new CareDtos.VaccineCommand(null, "VX" + next(), "Vắc-xin Tụ huyết trùng", "Tụ huyết trùng", "Navetco", "2 ml", "SC", withdrawalDays, 6, available));
    }

    protected CareDtos.CatalogueItem medicine(int withdrawalDays, boolean available) {
        return catalogue.saveMedicine(farm.getId(), null, key(),
            new CareDtos.MedicineCommand(null, "TH" + next(), "Penicillin - Streptomycin", null, "20 ml", "IM", withdrawalDays, available));
    }

    protected static BigDecimal kg(String value) {
        return new BigDecimal(value);
    }

    /** Lỗi nghiệp vụ mang đúng mã thông báo. */
    protected static void assertDomain(ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(DomainException.class, e -> org.assertj.core.api.Assertions.assertThat(e.getCode()).isEqualTo(code));
    }

    /** Như trên, kèm nhãn ca kiểm thử (vd. "correct UTCID04") trong thông báo khi ca thất bại. */
    protected static void assertDomain(String testCase, ThrowingCallable call, String code) {
        assertThatThrownBy(call).as(testCase + " is failed")
            .isInstanceOfSatisfying(DomainException.class, e -> org.assertj.core.api.Assertions.assertThat(e.getCode()).as(testCase + " is failed").isEqualTo(code));
    }
}
