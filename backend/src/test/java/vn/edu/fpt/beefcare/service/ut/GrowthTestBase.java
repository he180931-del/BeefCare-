package vn.edu.fpt.beefcare.service.ut;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mock;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.FarmMembership;
import vn.edu.fpt.beefcare.domain.Growth;
import vn.edu.fpt.beefcare.domain.RecordRevision;
import vn.edu.fpt.beefcare.repository.RecordRevisionRepository;
import vn.edu.fpt.beefcare.service.AuditService;
import vn.edu.fpt.beefcare.service.CattleProfileService;
import vn.edu.fpt.beefcare.service.FarmAccessService;
import vn.edu.fpt.beefcare.service.GrowthAssessmentService;
import vn.edu.fpt.beefcare.service.GrowthOverviewService;
import vn.edu.fpt.beefcare.service.OutboxService;
import vn.edu.fpt.beefcare.service.RecordRevisionService;

/**
 * Dữ liệu chung FE-08: bản ghi cân / BCS trong bộ nhớ. {@link GrowthAssessmentService} và {@link GrowthOverviewService}
 * dựng bằng mock EntityManager; {@link RecordRevisionService} và bộ kiểm bò là lớp thật; outbox và audit là mock.
 * Route truy vấn dựa trên FakeJpql của bộ test VanDuc3724.
 */
abstract class GrowthTestBase extends HerdSupport {

    @Mock
    protected EntityManager em;

    @Mock
    protected FarmAccessService access;

    @Mock
    protected AuditService audit;

    @Mock
    protected OutboxService outbox;

    @Mock
    protected RecordRevisionRepository revisionRepository;

    @Mock
    protected CattleProfileService profiles;

    protected GrowthAssessmentService growth;
    protected GrowthOverviewService overview;
    protected final List<Growth> growths = new ArrayList<>();
    protected final List<RecordRevision> savedRevisions = new ArrayList<>();
    protected final List<FarmMembership> memberships = new ArrayList<>();

    @BeforeEach
    void growthWorld() {
        stubAccess(access);
        growth = new GrowthAssessmentService(em, access, guard(), clock, audit, new RecordRevisionService(revisionRepository, clock), outbox);
        overview = new GrowthOverviewService(em, access, growth, profiles, clock);
        when(profiles.herdGroup(any(Cattle.class))).thenCallRealMethod();
        users.forEach((r, u) -> {
            FarmMembership m = new FarmMembership();
            m.setFarm(farm);
            m.setUser(u);
            m.setRole(r.name());
            m.setStatus("ACTIVE");
            memberships.add(m);
        });
        when(em.find(eq(Cattle.class), anyLong())).thenAnswer(inv -> cattleById.get(inv.<Long>getArgument(1)));
        when(em.find(eq(Growth.class), anyLong(), eq(LockModeType.PESSIMISTIC_WRITE))).thenAnswer(inv ->
            growths.stream().filter(g -> g.getId().equals(inv.getArgument(1))).findFirst().orElse(null));
        when(revisionRepository.save(any(RecordRevision.class))).thenAnswer(inv -> {
            RecordRevision r = inv.getArgument(0);
            r.setId(nextId++);
            savedRevisions.add(r);
            return r;
        });
        stubPersist(em, entity -> {
            if (entity instanceof Growth g) {
                if (g.getVersion() == null) {
                    g.setVersion(0);
                }
                growths.add(g);
            }
        });
        new UtJpql(em)
            .on("from HerdEntry h", p -> java.util.Optional.ofNullable(entryDates.get((Long) p.get("c"))).stream().toList())
            .on("g.id<>:id", p -> growths.stream()
                .filter(g -> g.getCattle().getId().equals(p.get("c")) && !g.getId().equals(p.get("id")))
                .filter(g -> List.of("VALID", "CORRECTED").contains(g.getStatus()) && g.getWeightKg() != null)
                .filter(g -> !g.getCheckDate().isBefore((LocalDate) p.get("start")) && !g.getCheckDate().isAfter((LocalDate) p.get("end")))
                .sorted(Comparator.comparing(Growth::getCheckDate).thenComparing(Growth::getId).reversed()).toList())
            .on("from Growth g where g.cattle.id=:c order by", p -> growths.stream()
                .filter(g -> g.getCattle().getId().equals(p.get("c")))
                .sorted(Comparator.comparing(Growth::getCheckDate).thenComparing(Growth::getEntryTime).thenComparing(Growth::getId)).toList())
            .on("from RecordRevision r", p -> savedRevisions.stream()
                .filter(r -> ((Collection<?>) p.get("ids")).contains(r.getSourceId())).toList())
            .on("from FarmParameterVersion p", p -> List.of())
            .on("from FarmMembership m", p -> memberships.stream()
                .filter(m -> m.getUser().getId().equals(p.get("u")) && "ACTIVE".equals(m.getStatus())).toList())
            // GrowthOverviewService.list
            .on("from Cattle c where c.farm.id=:f and c.herdStatus=:s", p -> cattleById.values().stream()
                .filter(c -> c.getFarm().getId().equals(p.get("f")) && c.getHerdStatus() == p.get("s"))
                .sorted(Comparator.comparing(Cattle::getDisplayCode)).toList())
            .on("from PenAssignment p join fetch p.pen", p -> placements.stream()
                .filter(a -> a.getFarm().getId().equals(p.get("f")) && a.getToDate() == null).toList());
    }

    /** Bản ghi cân bàn VALID ngày {@code day} lúc 08:00 do Quản lý đo. */
    protected Growth weight(Cattle cattle, LocalDate day, String kg) {
        Growth g = new Growth();
        g.setId(nextId++);
        g.setCattle(cattle);
        g.setCheckDate(day);
        g.setObservedAt(at(day, 8, 0));
        g.setEntryTime(at(day, 9, 0));
        g.setMethod("SCALE");
        g.setWeightKg(new BigDecimal(kg));
        g.setWeightType("MEASURED");
        g.setStatus("VALID");
        g.setMeasuredBy(manager());
        g.setVersion(0);
        growths.add(g);
        return g;
    }

    protected Growth growthById(Long id) {
        return growths.stream().filter(g -> g.getId().equals(id)).findFirst().orElseThrow();
    }

    protected static BigDecimal kg(String value) {
        return new BigDecimal(value);
    }
}
