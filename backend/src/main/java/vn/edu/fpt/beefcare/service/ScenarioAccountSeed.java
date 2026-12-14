package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.security.crypto.password.PasswordEncoder;
import vn.edu.fpt.beefcare.domain.*;

/**
 * Named accounts of the review scenario: the demo farm's Owner, two Managers and three Technicians, the Owners of the two
 * extra farms ({@link ScenarioExtraFarmsSeed}), and the CS, PM and SA platform staff. They all sign in with one shared
 * password taken from DEMO_SEED_ACCOUNT_PASSWORD at run time; only its bcrypt hash is stored. An account that already
 * exists is left as it is (its password is never overwritten).
 */
final class ScenarioAccountSeed {
    /** Owner of the demo farm and default of DEMO_SEED_OWNER_EMAIL; also Manager / Technician of the extra farms. */
    static final String OWNER_EMAIL = "nguyenvanhung@gmail.com";
    /** Platform Manager who publishes the plan prices. */
    static final String PM_EMAIL = "dothanhson@gmail.com";
    /** System Administrator who owns platform account moderation. */
    static final String SA_EMAIL = "ngoquanghuy@gmail.com";
    /** Realistic suspended account for testing 403 login block and SA restore flow (UC-FE03-08). */
    static final String SUSPENDED_EMAIL = "dangminhtuan@gmail.com";

    /** {@code farmRole} is the role in the demo farm; {@code ownsFarm} marks the Owners (Owner registration completed). */
    record Person(String email, String fullName, String phone, String farmRole, String platformRole, boolean ownsFarm) {}

    static final List<Person> PEOPLE = List.of(
        new Person(OWNER_EMAIL, "Nguyễn Văn Hùng", "0912468135", "OWNER", null, true),
        new Person("tranthilan@gmail.com", "Trần Thị Lan", "0986231457", "MANAGER", null, false),
        new Person("leminhkhoa@gmail.com", "Lê Minh Khoa", "0977315286", "MANAGER", null, false),
        new Person("hoangvannam@gmail.com", "Hoàng Văn Nam", "0965128394", "TECHNICIAN", null, false),
        new Person("vuthihoa@gmail.com", "Vũ Thị Hoa", "0934582617", "TECHNICIAN", null, false),
        new Person("dangquocbao@gmail.com", "Đặng Quốc Bảo", "0948173265", "TECHNICIAN", null, false),
        new Person("phamthithu@gmail.com", "Phạm Thị Thu", "0915736284", null, null, true),
        new Person("trinhvanlong@gmail.com", "Trịnh Văn Long", "0989427153", null, null, true),
        new Person("buithimai@gmail.com", "Bùi Thị Mai", "0903647281", null, "CS", false),
        new Person("dothanhson@gmail.com", "Đỗ Thanh Sơn", "0917824536", null, "PM", false),
        new Person("ngoquanghuy@gmail.com", "Ngô Quang Huy", "0938261749", null, "SA", false)
    );

    private final EntityManager em;
    private final PasswordEncoder encoder;

    ScenarioAccountSeed(EntityManager em, PasswordEncoder encoder) {
        this.em = em;
        this.encoder = encoder;
    }

    /** Creates the missing accounts and platform staff access. GBR-02: the shared password has 8-128 characters. */
    void ensureAccounts(String password, Instant at) {
        int length = password.codePointCount(0, password.length());
        if (length < 8 || length > 128) throw new IllegalStateException("DEMO_SEED_ACCOUNT_PASSWORD must have 8 to 128 characters");
        String hash = encoder.encode(password);
        for (Person person : PEOPLE) {
            AppUser account = account(person, hash, at);
            if (person.platformRole() != null) staff(account, person.platformRole());
        }
        ensureSuspendedAccount(hash, at);
        em.flush();
    }

    private void ensureSuspendedAccount(String hash, Instant at) {
        AppUser existing = find(SUSPENDED_EMAIL);
        if (existing != null) return;
        Instant createdAt = at.minus(java.time.Duration.ofDays(45));
        Instant suspendedAt = at.minus(java.time.Duration.ofDays(12));
        AppUser account = account(new Person(SUSPENDED_EMAIL, "Đặng Minh Tuấn", "0974152863", null, null, false), hash, createdAt);
        account.setAccountStatus("SUSPENDED");
        em.flush();
        AppUser sa = find(SA_EMAIL);
        if (sa != null) {
            em.persist(new AppUserStatusChange(
                account,
                "SUSPEND",
                "ACTIVE",
                "Tạm khóa tài khoản để kiểm tra cảnh báo đăng nhập bất thường từ thiết bị lạ",
                sa,
                suspendedAt
            ));
        }
    }

    /** Adds the Manager and Technician memberships of the demo farm (the Owner membership is created with the farm). */
    void ensureMemberships(Farm farm, Instant at, FarmClock clock) {
        for (Person person : PEOPLE) {
            if (person.farmRole() == null || "OWNER".equals(person.farmRole())) continue;
            AppUser user = find(person.email());
            if (user == null) continue;
            long existing = em.createQuery("select count(m) from FarmMembership m where m.farm=:farm and m.user=:user", Long.class)
                .setParameter("farm", farm).setParameter("user", user).getSingleResult();
            if (existing > 0) continue;
            FarmMembership membership = new FarmMembership();
            membership.setFarm(farm); membership.setUser(user); membership.setRole(person.farmRole()); membership.setStatus("ACTIVE");
            membership.setEffectiveDate(clock.toFarmDate(at)); membership.setJoinedAt(at);
            em.persist(membership);
        }
        em.flush();
    }

    private AppUser account(Person person, String hash, Instant at) {
        AppUser existing = find(person.email());
        if (existing != null) return existing;
        User identity = em.createQuery("select u from User u where lower(u.login)=:login", User.class)
            .setParameter("login", person.email()).getResultStream().findFirst().orElse(null);
        if (identity == null) {
            identity = new User();
            identity.setLogin(person.email());
            identity.setEmail(person.email());
            int split = person.fullName().lastIndexOf(' ');
            identity.setFirstName(person.fullName().substring(split + 1));
            identity.setLastName(person.fullName().substring(0, split));
            identity.setActivated(true);
            identity.setLangKey("vi");
            identity.setPassword(hash);
            Set<Authority> authorities = new HashSet<>();
            authorities.add(authority("ROLE_USER"));
            if ("SA".equals(person.platformRole())) authorities.add(authority("ROLE_ADMIN"));
            identity.setAuthorities(authorities);
            em.persist(identity);
        }
        AppUser app = new AppUser();
        app.setEmail(person.email());
        app.setFullName(person.fullName());
        app.setPhone(person.phone());
        app.setAccountStatus("ACTIVE");
        app.setPasswordHash(identity.getPassword());
        app.setPasswordLoginEnabled(true);
        app.setPasswordMethodStatus("ACTIVE");
        app.setPasswordLinkedAt(at);
        app.setTermsAccepted(true);
        app.setTermsAcceptedAt(at);
        app.setOwnerRegistrationCompleted(person.ownsFarm());
        app.setOwnerRegistrationCompletedAt(person.ownsFarm() ? at : null);
        app.setCreatedAt(at);
        em.persist(app);
        return app;
    }

    private void staff(AppUser user, String role) {
        long existing = em.createQuery("select count(p) from PlatformStaffAccess p where p.user=:user", Long.class).setParameter("user", user).getSingleResult();
        if (existing > 0) return;
        PlatformStaffAccess access = new PlatformStaffAccess();
        access.setUser(user); access.setRole(role); access.setStatus("ACTIVE");
        em.persist(access);
    }

    private Authority authority(String name) {
        Authority authority = em.find(Authority.class, name);
        if (authority == null) { authority = new Authority(); authority.setName(name); em.persist(authority); }
        return authority;
    }

    private AppUser find(String email) {
        return em.createQuery("select a from AppUser a where lower(a.email)=:email", AppUser.class)
            .setParameter("email", email.toLowerCase(Locale.ROOT)).getResultStream().findFirst().orElse(null);
    }
}
