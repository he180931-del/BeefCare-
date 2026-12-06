package vn.edu.fpt.beefcare.service.ut;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.service.DomainException;
import vn.edu.fpt.beefcare.service.FarmAccessService;
import vn.edu.fpt.beefcare.service.FarmAction;
import vn.edu.fpt.beefcare.service.FarmClock;
import vn.edu.fpt.beefcare.service.FarmContext;
import vn.edu.fpt.beefcare.service.IdempotencyCommandService;
import vn.edu.fpt.beefcare.service.MessageCodes;

/**
 * Report 5.1 – unit test phần TuanPQ (FE-08..FE-12): JUnit 5 + Mockito ({@link MockitoExtension}), không khởi động
 * Spring, không dùng database, không gọi HTTP. Repository / EntityManager là mock; dữ liệu nằm trong bộ nhớ và trả qua
 * {@link UtJpql}. Mỗi lớp con kiểm một hàm service, mỗi phương thức test mang mã UTCID của workbook.
 *
 * <p>Dữ liệu dùng chung: trại F (id 901) ACTIVE có Chủ trại, Quản lý, Kỹ thuật viên; giờ trại cố định
 * 2026-10-28 10:00 (UTC+07) qua {@link FarmClock}. Quyền theo bảng vai trò thật của {@link FarmAction}.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
abstract class UtSupport {

    protected static final ZoneOffset FARM_ZONE = ZoneOffset.ofHours(7);
    /** Ngày trại cố định. */
    protected static final LocalDate TODAY = LocalDate.of(2026, 10, 28);
    /** 2026-10-28 10:00 giờ trại. */
    protected static final Instant NOW = TODAY.atTime(10, 0).toInstant(FARM_ZONE);
    protected static final long FARM_ID = 901L;
    protected static final long OTHER_FARM_ID = 902L;

    protected final Farm farm = farmOf(FARM_ID);
    protected final Farm otherFarm = farmOf(OTHER_FARM_ID);
    protected final Map<FarmRole, AppUser> users = new EnumMap<>(FarmRole.class);
    /** Vai trò của người gọi; {@code null} = không phải thành viên. */
    protected FarmRole role = FarmRole.MANAGER;
    /** Trại người gọi là thành viên. */
    protected long memberOf = FARM_ID;
    protected long nextId = 1000L;

    protected UtSupport() {
        user(FarmRole.OWNER, 30L, "Local Owner");
        user(FarmRole.MANAGER, 31L, "Local Manager");
        user(FarmRole.TECHNICIAN, 32L, "Local Technician");
    }

    protected final FarmClock clock = new FarmClock(Clock.fixed(NOW, ZoneOffset.UTC));

    private static Farm farmOf(long id) {
        Farm f = new Farm();
        f.setId(id);
        f.setName("Trại " + id);
        return f;
    }

    private void user(FarmRole r, long id, String name) {
        AppUser u = new AppUser();
        u.setId(id);
        u.setFullName(name);
        users.put(r, u);
    }

    protected AppUser manager() {
        return users.get(FarmRole.MANAGER);
    }

    /** Kiểm quyền bằng bảng vai trò thật của {@link FarmAction}; sai trại / không phải thành viên → MSG-COM-01. */
    protected void stubAccess(FarmAccessService access) {
        when(access.require(anyLong(), any(FarmAction.class))).thenAnswer(inv -> {
            Long farmId = inv.getArgument(0);
            FarmAction action = inv.getArgument(1);
            if (role == null || farmId != memberOf || !action.allows(role)) {
                throw DomainException.forbidden(MessageCodes.COM_01);
            }
            return new FarmContext(farmId == FARM_ID ? farm : otherFarm, users.get(role), role);
        });
    }

    /** Bộ idempotency chạy thẳng lệnh. */
    @SuppressWarnings("unchecked")
    protected static void stubIdempotency(IdempotencyCommandService idempotency) {
        when(idempotency.execute(anyLong(), any(FarmAction.class), anyString(), anyString(), any(), any(Class.class), any(Supplier.class)))
            .thenAnswer(inv -> inv.<Supplier<?>>getArgument(6).get());
    }

    /** {@code em.persist}: cấp id rồi đưa bản ghi vào kho trong bộ nhớ. */
    protected void stubPersist(EntityManager em, Consumer<Object> store) {
        doAnswer(inv -> {
            Object entity = inv.getArgument(0);
            if (ReflectionTestUtils.getField(entity, "id") == null) {
                ReflectionTestUtils.setField(entity, "id", nextId++);
            }
            store.accept(entity);
            return null;
        }).when(em).persist(any());
    }

    protected <T> T withId(T entity) {
        ReflectionTestUtils.setField(entity, "id", nextId++);
        return entity;
    }

    protected static Integer versionOf(Object entity) {
        for (Class<?> c = entity.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField("version");
                f.setAccessible(true);
                return (Integer) f.get(entity);
            } catch (NoSuchFieldException e) {
                // keep looking in the superclass
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
        throw new IllegalStateException("no version on " + entity.getClass());
    }

    protected void actAs(FarmRole r) {
        role = r;
        memberOf = FARM_ID;
    }

    protected void actAsOutsider() {
        role = null;
    }

    /** Người gọi là Quản lý của trại G (id 902), không thuộc trại F. */
    protected void actAsManagerOfOtherFarm() {
        role = FarmRole.MANAGER;
        memberOf = OTHER_FARM_ID;
    }

    protected static String key() {
        return UUID.randomUUID().toString();
    }

    protected static Instant at(LocalDate day, int hour, int minute) {
        return day.atTime(hour, minute).toInstant(FARM_ZONE);
    }

    protected static Instant hoursAgo(long hours) {
        return NOW.minusSeconds(hours * 3600L);
    }

    /** Lỗi nghiệp vụ mang đúng mã thông báo; nhãn ca (vd. "correct UTCID04") nằm trong thông báo khi ca thất bại. */
    protected static void assertDomain(String testCase, ThrowingCallable call, String code) {
        assertThatThrownBy(call).as(testCase + " is failed")
            .isInstanceOfSatisfying(DomainException.class, e -> org.assertj.core.api.Assertions.assertThat(e.getCode()).as(testCase + " is failed").isEqualTo(code));
    }
}
