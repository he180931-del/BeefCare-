package vn.edu.fpt.beefcare.service.ut;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.AppUser;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.FarmMembership;
import vn.edu.fpt.beefcare.domain.HealthCase;
import vn.edu.fpt.beefcare.domain.HealthObservation;
import vn.edu.fpt.beefcare.domain.HerdExitVoucher;
import vn.edu.fpt.beefcare.domain.Medicine;
import vn.edu.fpt.beefcare.domain.RecordRevision;
import vn.edu.fpt.beefcare.domain.Treatment;
import vn.edu.fpt.beefcare.domain.enumeration.LossKind;
import vn.edu.fpt.beefcare.repository.RecordRevisionRepository;
import vn.edu.fpt.beefcare.service.AuditService;
import vn.edu.fpt.beefcare.service.CareReadService;
import vn.edu.fpt.beefcare.service.CattleStateService;
import vn.edu.fpt.beefcare.service.CodeSequenceService;
import vn.edu.fpt.beefcare.service.FarmAccessService;
import vn.edu.fpt.beefcare.service.HealthCareCommandService;
import vn.edu.fpt.beefcare.service.HealthCaseReopener;
import vn.edu.fpt.beefcare.service.HerdExitVoucherService;
import vn.edu.fpt.beefcare.service.IdempotencyCommandService;
import vn.edu.fpt.beefcare.service.RecordRevisionService;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/**
 * Dữ liệu chung FE-10: bò vỗ béo C1 ({@link #sick}) và thuốc PS "Penicillin - Streptomycin" (20 ml, tiêm bắp, ngưng 30
 * ngày). {@link HealthCareCommandService} và {@link CareReadService} dựng bằng mock; {@link CattleStateService},
 * {@link RecordRevisionService}, {@link HealthCaseReopener} là lớp thật; phiếu xuất mất / chết và bộ đếm mã ca là mock.
 * Route truy vấn dựa trên FakeJpql của bộ test VanDuc3724.
 */
abstract class HealthTestBase extends HerdSupport {

    @Mock
    protected EntityManager em;

    @Mock
    protected FarmAccessService access;

    @Mock
    protected IdempotencyCommandService idempotency;

    @Mock
    protected AuditService audit;

    @Mock
    protected RecordRevisionRepository revisionRepository;

    @Mock
    protected HerdExitVoucherService exitVouchers;

    @Mock
    protected CodeSequenceService codes;

    protected HealthCareCommandService health;
    protected CareReadService reads;

    protected final Map<Long, Medicine> medicines = new HashMap<>();
    protected final List<HealthCase> cases = new ArrayList<>();
    protected final List<HealthObservation> observations = new ArrayList<>();
    protected final List<Treatment> treatments = new ArrayList<>();
    protected final List<RecordRevision> savedRevisions = new ArrayList<>();
    protected final List<FarmMembership> memberships = new ArrayList<>();
    private int codeCounter;

    protected Cattle sick;
    protected Medicine ps;

    @BeforeEach
    void healthWorld() {
        stubAccess(access);
        stubIdempotency(idempotency);
        CattleStateService state = new CattleStateService(clock, new ObjectMapper());
        ReflectionTestUtils.setField(state, "em", em);
        RecordRevisionService revisions = new RecordRevisionService(revisionRepository, clock);
        health = new HealthCareCommandService(access, guard(), idempotency, audit, revisions, clock, state, exitVouchers,
            new HealthCaseReopener(revisions, audit), codes);
        ReflectionTestUtils.setField(health, "em", em);
        reads = new CareReadService(access, clock, state);
        ReflectionTestUtils.setField(reads, "em", em);
        users.forEach((r, u) -> {
            FarmMembership m = new FarmMembership();
            m.setFarm(farm);
            m.setUser(u);
            m.setRole(r.name());
            m.setStatus("ACTIVE");
            memberships.add(m);
        });
        when(codes.nextHealthCaseCode(anyLong())).thenAnswer(inv -> String.format("HC-%04d", ++codeCounter));
        when(exitVouchers.createPendingLossVoucher(any(HealthCase.class), any(AppUser.class), any(LocalDate.class), any(LossKind.class))).thenAnswer(inv -> {
            HerdExitVoucher voucher = new HerdExitVoucher();
            voucher.setId(880L);
            return voucher;
        });
        when(revisionRepository.save(any(RecordRevision.class))).thenAnswer(inv -> {
            RecordRevision r = inv.getArgument(0);
            r.setId(nextId++);
            savedRevisions.add(r);
            return r;
        });
        stubPersist(em, entity -> {
            if (entity instanceof HealthCase h) {
                cases.add(h);
            } else if (entity instanceof HealthObservation o) {
                observations.add(o);
            } else if (entity instanceof Treatment t) {
                treatments.add(t);
            }
        });
        routes();
        sick = steer();
        ps = medicine(30, true);
    }

    private void routes() {
        new UtJpql(em)
            // CareReadService.healthCases
            .on("from HealthCase h join fetch h.cattle c", p -> cases.stream().filter(h -> h.getCattle().getFarm().getId().equals(p.get("farm"))).toList())
            .on("from PenAssignment p join fetch p.pen", p -> placements.stream().filter(a -> a.getFarm().getId().equals(p.get("farm"))).toList())
            .on("from HealthObservation o where o.healthCase.cattle.farm.id=:farm", p -> observations.stream()
                .filter(o -> Boolean.TRUE.equals(o.getOpening()) && o.getHealthCase().getCattle().getFarm().getId().equals(p.get("farm")))
                .map(o -> new Object[] { o.getHealthCase().getId(), o.getObservedTime(), o.getSignsProgress(), o.getId() }).toList())
            .on("from Treatment t where t.healthCase.cattle.farm.id=:farm", p -> treatments.stream().filter(t -> "VALID".equals(t.getStatus()))
                .collect(Collectors.groupingBy(t -> t.getHealthCase().getId(), Collectors.counting())).entrySet().stream()
                .map(e -> new Object[] { e.getKey(), e.getValue() }).toList())
            // HealthCareCommandService
            .on("h.caseCode=:code", p -> List.of(cases.stream().filter(h -> h.getCaseCode().equals(p.get("code"))).count()))
            .on("from HealthCase h where h.id=:id", p -> cases.stream()
                .filter(h -> h.getId().equals(p.get("id")) && h.getCattle().getFarm().getId().equals(p.get("farm"))).toList())
            .on("from HealthObservation o where o.id=:id", p -> observations.stream()
                .filter(o -> o.getId().equals(p.get("id")) && o.getHealthCase().getCattle().getFarm().getId().equals(p.get("farm"))).toList())
            .on("from Treatment t where t.id=:id", p -> treatments.stream()
                .filter(t -> t.getId().equals(p.get("id")) && t.getHealthCase().getCattle().getFarm().getId().equals(p.get("farm"))).toList())
            .on("from Medicine m where m.id=:id", p -> Optional.ofNullable(medicines.get((Long) p.get("id")))
                .filter(m -> m.getFarm().getId().equals(p.get("farm"))).stream().toList())
            .on("from FarmMembership m", p -> memberships.stream().filter(m -> m.getUser().getId().equals(p.get("user"))).toList())
            .on("from Vaccination v where v.id=:id and v.cattle.id=:cattle", p -> List.of())
            .on("from HerdEntry e", p -> Optional.ofNullable(entryDates.get((Long) p.get("cattle"))).stream().toList())
            .onText("(o.observedTime) from HealthObservation o", (jpql, p) -> recordTime(jpql, p, observations.stream()
                .filter(o -> o.getHealthCase().getId().equals(p.get("id")) && "VALID".equals(o.getStatus()) && !o.getId().equals(p.get("ex")))
                .map(HealthObservation::getObservedTime)))
            .onText("(t.treatmentTime) from Treatment t", (jpql, p) -> recordTime(jpql, p, treatments.stream()
                .filter(t -> t.getHealthCase().getId().equals(p.get("id")) && "VALID".equals(t.getStatus()) && !t.getId().equals(p.get("ex")))
                .map(Treatment::getTreatmentTime)))
            .on("isSuspectedContagious=true", p -> List.of(casesOf(p).filter(h -> List.of("OPEN", "CHRONIC").contains(h.getStatus()))
                .filter(h -> Boolean.TRUE.equals(h.getIsSuspectedContagious())).count()))
            .on("count(distinct h.id) from HealthCase h join Treatment", p -> List.of(casesOf(p).filter(h -> "OPEN".equals(h.getStatus()))
                .filter(h -> treatments.stream().anyMatch(t -> t.getHealthCase() == h && "VALID".equals(t.getStatus()))).count()))
            .on("count(h) from HealthCase h where h.cattle.id=:id", p -> List.of(casesOf(p).filter(h -> List.of("OPEN", "CHRONIC").contains(h.getStatus())).count()))
            .on("max(t.withdrawalEndDate) from Treatment", p -> Collections.singletonList(treatments.stream()
                .filter(t -> t.getHealthCase().getCattle().getId().equals(p.get("id")) && "VALID".equals(t.getStatus()))
                .map(Treatment::getWithdrawalEndDate).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null)))
            .on("max(v.withdrawalEndDate) from Vaccination", p -> Collections.singletonList(null))
            .on("from ScheduledDose d where d.cattle.id=:id", p -> List.of(0L))
            .on("from PregnancyEpisode p", p -> List.of())
            .on("from ReproductionEvent e", p -> List.of())
            .on("max(c.birthTime) from CalvingEvent", p -> Collections.singletonList(null))
            .on("max(u.occurredTime) from PregnancyUpdate", p -> Collections.singletonList(null));
    }

    private static List<Instant> recordTime(String jpql, Map<String, Object> p, Stream<Instant> times) {
        Instant t = (Instant) p.get("t");
        Stream<Instant> side = jpql.contains("<=:t") ? times.filter(x -> !x.isAfter(t)) : jpql.contains(">:t") ? times.filter(x -> x.isAfter(t)) : times;
        Optional<Instant> value = jpql.startsWith("select max") ? side.max(Comparator.naturalOrder()) : side.min(Comparator.naturalOrder());
        return Collections.singletonList(value.orElse(null));
    }

    private Stream<HealthCase> casesOf(Map<String, Object> p) {
        return cases.stream().filter(h -> h.getCattle().getId().equals(p.get("id")));
    }

    // ------------------------------------------------------------------ fixtures

    /** Thuốc "Penicillin - Streptomycin" của trại F: 20 ml, tiêm bắp, ngưng {@code withdrawalDays} ngày. */
    protected Medicine medicine(int withdrawalDays, boolean available) {
        Medicine m = new Medicine();
        m.setId(nextId++);
        m.setName("Penicillin - Streptomycin");
        m.setAvailable(available);
        m.setWithdrawalDays(withdrawalDays);
        m.setFarm(farm);
        medicines.put(m.getId(), m);
        return m;
    }

    /** Ca OPEN của {@code cattle} mở lúc 05:00 hôm nay (MODERATE, sốt 40,2 °C) kèm quan sát mở ca. */
    protected HealthCase open(Cattle cattle) {
        HealthCase h = new HealthCase();
        h.setId(nextId++);
        h.setCattle(cattle);
        h.setCaseCode(String.format("HC-%04d", ++codeCounter));
        h.setOpenedDate(TODAY);
        h.setStatus("OPEN");
        h.setSeverity("MODERATE");
        h.setSuspectedDiagnosis("Viêm phổi");
        h.setIsSuspectedContagious(false);
        cases.add(h);
        HealthObservation o = observation(h, hoursAgo(5), "Sốt, bỏ ăn, chảy nước mũi", "UNCHANGED");
        o.setOpening(true);
        o.setTemperatureC(new BigDecimal("40.2"));
        return h;
    }

    protected HealthObservation observation(HealthCase h, Instant at, String text, String progress) {
        HealthObservation o = new HealthObservation();
        o.setId(nextId++);
        o.setHealthCase(h);
        o.setObservedTime(at);
        o.setEntryTime(at);
        o.setSignsProgress(text);
        o.setProgress(progress);
        o.setOpening(false);
        o.setSource("ON_FARM");
        o.setStatus("VALID");
        observations.add(o);
        return o;
    }

    protected HealthObservation openingOf(HealthCase h) {
        return observations.stream().filter(o -> o.getHealthCase() == h && Boolean.TRUE.equals(o.getOpening())).findFirst().orElseThrow();
    }

    /** Theo dõi 09:00 hôm nay "Đỡ sốt" (IMPROVED). */
    protected Long followUp(Long caseId) {
        return observation(caseById(caseId), hoursAgo(1), "Đỡ sốt", "IMPROVED").getId();
    }

    /** Ca chuyển "theo dõi dài hạn" từ hôm nay. */
    protected HealthCase chronic(HealthCase h) {
        h.setStatus("CHRONIC");
        h.setChronicSince(TODAY);
        return h;
    }

    /** Ca đã đóng hôm nay 09:00 với kết quả {@code outcome}. */
    protected HealthCase closed(HealthCase h, String outcome) {
        h.setStatus("CLOSED");
        h.setOutcome(outcome);
        h.setClosedDate(TODAY);
        h.setClosedAt(hoursAgo(1));
        h.setClosedBy(manager());
        return h;
    }

    /** Điều trị bằng PS lúc 10:00 hôm nay: 20 ml, tiêm bắp, {@code courseDays} ngày, ngưng {@code withdrawalDays} ngày. */
    protected Treatment treated(HealthCase h, int courseDays, int withdrawalDays) {
        Treatment t = new Treatment();
        t.setId(nextId++);
        t.setHealthCase(h);
        t.setMedicine(ps);
        t.setMedicineNameSnapshot(ps.getName());
        t.setTreatmentDetail(ps.getName());
        t.setTreatmentTime(NOW);
        t.setDose("20 ml");
        t.setRoute("INTRAMUSCULAR");
        t.setCourseDays(courseDays);
        t.setWithdrawalDays(withdrawalDays);
        t.setWithdrawalPeriod(Integer.toString(withdrawalDays));
        t.setWithdrawalEndDate(TODAY.plusDays(courseDays - 1L + withdrawalDays));
        t.setStatus("VALID");
        treatments.add(t);
        return t;
    }

    protected HealthCase caseById(Long id) {
        return cases.stream().filter(h -> h.getId().equals(id)).findFirst().orElseThrow();
    }

    protected Treatment treatmentById(Long id) {
        return treatments.stream().filter(t -> t.getId().equals(id)).findFirst().orElseThrow();
    }

    protected HealthObservation observationById(Long id) {
        return observations.stream().filter(o -> o.getId().equals(id)).findFirst().orElseThrow();
    }

    protected Integer caseVersion(Long id) {
        return versionOf(caseById(id));
    }

    protected Integer treatmentVersion(Long id) {
        return versionOf(treatmentById(id));
    }

    protected Integer observationVersion(Long id) {
        return versionOf(observationById(id));
    }

    protected CareDtos.OpenHealthCase openRequest(Cattle cattle, Instant observedAt, String temperature, String signs, String severity) {
        return new CareDtos.OpenHealthCase(cattle.getId(), null, null, observedAt, null, temperature == null ? null : new BigDecimal(temperature), signs,
            "Viêm phổi", false, severity, null);
    }

    protected CareDtos.CaseStatus status(Long caseId, String action, String outcome, String progress, String description) {
        return new CareDtos.CaseStatus(caseVersion(caseId), action, description, progress, null, null, outcome, null, null, hoursAgo(1), null);
    }

    protected CareDtos.TreatmentCommand treatment(Long caseId, Instant at, String dose, Integer courseDays, Integer withdrawal, Boolean returnToOpen) {
        return new CareDtos.TreatmentCommand(caseVersion(caseId), ps.getId(), at, dose, "INTRAMUSCULAR", courseDays, withdrawal, null, "Local Manager", null, returnToOpen);
    }
}
