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
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.CalfOutcome;
import vn.edu.fpt.beefcare.domain.CalvingEvent;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.FarmMembership;
import vn.edu.fpt.beefcare.domain.FarmParameterVersion;
import vn.edu.fpt.beefcare.domain.Growth;
import vn.edu.fpt.beefcare.domain.Pen;
import vn.edu.fpt.beefcare.domain.PregnancyEpisode;
import vn.edu.fpt.beefcare.domain.PregnancyUpdate;
import vn.edu.fpt.beefcare.domain.ProductionPurpose;
import vn.edu.fpt.beefcare.domain.RecordRevision;
import vn.edu.fpt.beefcare.domain.ReproductionEvent;
import vn.edu.fpt.beefcare.repository.RecordRevisionRepository;
import vn.edu.fpt.beefcare.service.AuditService;
import vn.edu.fpt.beefcare.service.CattleStateService;
import vn.edu.fpt.beefcare.service.EntryDeclarationReadService;
import vn.edu.fpt.beefcare.service.EntryReminderService;
import vn.edu.fpt.beefcare.service.FarmAccessService;
import vn.edu.fpt.beefcare.service.IdempotencyCommandService;
import vn.edu.fpt.beefcare.service.PendingCalfService;
import vn.edu.fpt.beefcare.service.RecordRevisionService;
import vn.edu.fpt.beefcare.service.ReproductionCommandService;
import vn.edu.fpt.beefcare.service.ReproductionReadService;
import vn.edu.fpt.beefcare.service.ReproductionReminderService;
import vn.edu.fpt.beefcare.service.dto.ReproductionDtos;

/**
 * Dữ liệu chung FE-11 / FE-12: bò cái trưởng thành D1 ({@link #dam}, mục đích sinh sản, nặng 300 kg) chưa có sự kiện
 * sinh sản; trại chưa có phiên bản tham số (thiếu cửa sổ phối, thời gian mang thai); chuồng A-01 nhận bê. Sự kiện, thai
 * kỳ, lần đẻ, bê nằm trong bộ nhớ; {@link ReproductionCommandService} và {@link ReproductionReadService} dựng bằng mock,
 * {@link CattleStateService} và {@link RecordRevisionService} là lớp thật. Route truy vấn dựa trên ReproductionWorld của
 * bộ test VanDuc3724.
 */
abstract class ReproductionTestBase extends HerdSupport {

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
    protected PendingCalfService pendingCalves;

    @Mock
    protected EntryReminderService entryReminders;

    @Mock
    protected ReproductionReminderService reminders;

    @Mock
    protected EntryDeclarationReadService declarations;

    protected ReproductionCommandService repro;
    protected ReproductionReadService reproReads;

    protected final List<ReproductionEvent> events = new ArrayList<>();
    protected final List<PregnancyEpisode> episodes = new ArrayList<>();
    protected final List<PregnancyUpdate> updates = new ArrayList<>();
    protected final List<CalvingEvent> calvings = new ArrayList<>();
    protected final List<CalfOutcome> calves = new ArrayList<>();
    protected final List<RecordRevision> savedRevisions = new ArrayList<>();
    protected final List<FarmMembership> memberships = new ArrayList<>();
    protected final Map<Long, Growth> weights = new HashMap<>();
    protected final Map<Long, ProductionPurpose> purposes = new HashMap<>();
    /** Thời gian mang thai của phiên bản tham số; null = chưa cấu hình. */
    protected Integer gestation;
    /** Giá trị JSON của phiên bản tham số; null = trại chưa có phiên bản tham số. */
    protected String parameters;

    protected Cattle dam;
    protected Pen calfPen;

    @BeforeEach
    void reproductionWorld() {
        stubAccess(access);
        stubIdempotency(idempotency);
        CattleStateService state = new CattleStateService(clock, new ObjectMapper());
        ReflectionTestUtils.setField(state, "em", em);
        repro = new ReproductionCommandService(access, guard(), idempotency, audit, new RecordRevisionService(revisionRepository, clock), clock,
            pendingCalves, entryReminders, state, reminders);
        ReflectionTestUtils.setField(repro, "em", em);
        reproReads = new ReproductionReadService(access, clock, state, declarations);
        ReflectionTestUtils.setField(reproReads, "em", em);
        users.forEach((r, u) -> {
            FarmMembership m = new FarmMembership();
            m.setFarm(farm);
            m.setUser(u);
            m.setRole(r.name());
            m.setStatus("ACTIVE");
            memberships.add(m);
        });
        purposes.put(fattening.getId(), fattening);
        purposes.put(breedingPurpose.getId(), breedingPurpose);
        when(revisionRepository.save(any(RecordRevision.class))).thenAnswer(inv -> {
            RecordRevision r = inv.getArgument(0);
            r.setId(nextId++);
            savedRevisions.add(r);
            return r;
        });
        when(declarations.pendingPregnancy(anyLong(), anyLong())).thenReturn(Optional.empty());
        stubPersist(em, entity -> {
            if (entity instanceof ReproductionEvent e) {
                events.add(e);
            } else if (entity instanceof PregnancyEpisode p) {
                episodes.add(p);
            } else if (entity instanceof PregnancyUpdate u) {
                updates.add(u);
            } else if (entity instanceof CalvingEvent c) {
                calvings.add(c);
            } else if (entity instanceof CalfOutcome o) {
                calves.add(o);
            }
        });
        routes();
        dam = cow();
        calfPen = penA;
    }

    private void routes() {
        new UtJpql(em)
            // ---- CattleStateService
            .on("from HealthCase h join Treatment", p -> List.of(0L))
            .on("isSuspectedContagious", p -> List.of(0L))
            .on("from HealthCase h where h.id=:id", p -> List.of())
            .on("from HealthCase h where h.cattle.id=:id", p -> List.of(0L))
            .on("max(t.withdrawalEndDate) from Treatment", p -> Collections.singletonList(null))
            .on("max(v.withdrawalEndDate) from Vaccination", p -> Collections.singletonList(null))
            .on("from ScheduledDose d", p -> List.of(0L))
            .on("select g.weightKg from Growth g", p -> Optional.ofNullable(weights.get((Long) p.get("id"))).map(Growth::getWeightKg).stream().toList())
            .on("select g from Growth g", p -> Optional.ofNullable(weights.get((Long) p.get("id"))).stream().toList())
            .on("select p from FarmParameterVersion p", p -> parameters == null ? List.of() : List.of(parameterVersion()))
            .on("select p.gestationLengthDays from FarmParameterVersion p", p -> gestation == null ? List.of() : List.of(gestation))
            // ---- cattle, entry, members, catalogue
            .on("from HerdEntry e", p -> List.of(LocalDate.of(2026, 6, 1)))
            .on("select c from Cattle c where c.id=:id and c.farm.id=:farm", p -> Optional.ofNullable(cattleById.get((Long) p.get("id")))
                .filter(c -> c.getFarm().getId().equals(p.get("farm"))).stream().toList())
            .on("count(c) from Cattle c where c.farm.id=:farm", p -> List.of(cattleById.values().stream()
                .filter(c -> ((String) p.get("tag")).equalsIgnoreCase(c.getDisplayCode()) || ((String) p.get("tag")).equalsIgnoreCase(c.getEarTagNumber())).count()))
            .on("count(t) from CattleQrTag t", p -> List.of(0L))
            .on("count(o) from CalfOutcome o", p -> List.of(calves.stream()
                .filter(o -> o.getTagCode() != null && o.getTagCode().equalsIgnoreCase((String) p.get("tag")) && "VALID".equals(o.getStatus()) && !o.getId().equals(p.get("id"))).count()))
            .on("from FarmMembership m", p -> memberships.stream().filter(m -> m.getUser().getId().equals(p.get("user"))).toList())
            .on("from Pen p where p.id=:id", p -> penA.getId().equals(p.get("id")) ? List.of(penA) : List.of())
            .on("from Breed b where b.id=:id", p -> breed.getId().equals(p.get("id")) ? List.of(breed) : List.of())
            .on("from ProductionPurpose p where p.id=:id", p -> Optional.ofNullable(purposes.get((Long) p.get("id"))).stream().toList())
            .on("from ProductionPurpose p where p.farm.id=:farm and p.available=true", p -> purposes.values().stream()
                .filter(x -> Boolean.TRUE.equals(x.getAvailable()) && x.getPurposeType() == p.get("type")).sorted(Comparator.comparing(ProductionPurpose::getId)).toList())
            .on("from PenAssignment p join fetch p.pen", p -> placements)
            // ---- reproduction events
            .on("e.type=:type and upper(e.status)='VALID' and e.eventTime>:from", p -> validEvents((Long) p.get("c"))
                .filter(e -> e.getType().equals(p.get("type")) && e.getEventTime().isAfter((Instant) p.get("from")) && e.getEventTime().isBefore((Instant) p.get("to")))
                .sorted(Comparator.comparing(ReproductionEvent::getEventTime).reversed()).toList())
            .on("e.type=:type and upper(e.status)='VALID' order by", p -> validEvents((Long) p.get("id")).filter(e -> e.getType().equals(p.get("type")))
                .sorted(Comparator.comparing(ReproductionEvent::getEventTime).thenComparing(ReproductionEvent::getId).reversed()).toList())
            .on("from ReproductionEvent e where e.id=:id", p -> events.stream()
                .filter(e -> e.getId().equals(p.get("id")) && e.getCattle().getFarm().getId().equals(p.get("farm"))).toList())
            .on("upper(e.status)='VALID' and e.eventTime>:birth", p -> validEvents((Long) p.get("c"))
                .filter(e -> e.getEventTime().isAfter((Instant) p.get("birth"))).sorted(Comparator.comparing(ReproductionEvent::getEventTime)).toList())
            .on("from ReproductionEvent e where e.cattle.id=:id and upper(e.status)='VALID' order by e.eventTime desc", p -> validEvents((Long) p.get("id"))
                .sorted(Comparator.comparing(ReproductionEvent::getEventTime).thenComparing(ReproductionEvent::getId).reversed()).toList())
            .on("from ReproductionEvent e where e.cattle.id=:id order by", p -> events.stream().filter(e -> e.getCattle().getId().equals(p.get("id")))
                .sorted(Comparator.comparing(ReproductionEvent::getEventTime).thenComparing(ReproductionEvent::getId)).toList())
            .on("from ReproductionEvent x where x.linkedEvent.id=:id", p -> events.stream()
                .filter(x -> x.getLinkedEvent() != null && x.getLinkedEvent().getId().equals(p.get("id")) && "VALID".equals(x.getStatus()))
                .sorted(Comparator.comparing(ReproductionEvent::getEventTime)).toList())
            // ---- pregnancies
            .on("select p.confirmingCheck.eventTime from PregnancyEpisode p", p -> episodesOf((Long) p.get("id")).filter(x -> "OPEN".equals(x.getStatus()))
                .sorted(Comparator.comparing(PregnancyEpisode::getId).reversed()).map(x -> x.getConfirmingCheck().getEventTime()).toList())
            .on("from PregnancyEpisode p where p.cattle.id=:id and upper(p.status)='OPEN'", p -> episodesOf((Long) p.get("id"))
                .filter(x -> "OPEN".equals(x.getStatus())).sorted(Comparator.comparing(PregnancyEpisode::getId).reversed()).toList())
            .on("from PregnancyEpisode p where p.cattle.id=:id order by", p -> episodesOf((Long) p.get("id")).sorted(Comparator.comparing(PregnancyEpisode::getId)).toList())
            .on("from PregnancyEpisode p where p.cattle.id=:c and p.id", p -> episodesOf((Long) p.get("c"))
                .filter(x -> x.getId() > (Long) p.get("id") && !"VOIDED".equals(x.getStatus())).toList())
            .on("from PregnancyEpisode p where p.linkedBreeding.id=:id", p -> episodes.stream()
                .filter(x -> x.getLinkedBreeding() != null && x.getLinkedBreeding().getId().equals(p.get("id")) && !"VOIDED".equals(x.getStatus())).toList())
            .on("from PregnancyEpisode p where p.confirmingCheck.id=:id", p -> episodes.stream()
                .filter(x -> x.getConfirmingCheck() != null && x.getConfirmingCheck().getId().equals(p.get("id")) && !"VOIDED".equals(x.getStatus())).toList())
            .on("from PregnancyEpisode p where p.id=:id", p -> episodes.stream()
                .filter(x -> x.getId().equals(p.get("id")) && x.getCattle().getFarm().getId().equals(p.get("farm"))).toList())
            // ---- pregnancy updates
            .on("max(u.occurredTime) from PregnancyUpdate u", p -> Collections.singletonList(validUpdatesOfCow((Long) p.get("id"))
                .filter(u -> "LOSS".equals(u.getType())).map(PregnancyUpdate::getOccurredTime).max(Comparator.naturalOrder()).orElse(null)))
            .on("count(u) from PregnancyUpdate u where u.episode.cattle.id=:c", p -> List.of(validUpdatesOfCow((Long) p.get("c"))
                .filter(u -> "LOSS".equals(u.getType()) && u.getOccurredTime().isAfter((Instant) p.get("at"))).count()))
            .on("count(u) from PregnancyUpdate u where u.episode.id=:id and u.id<>:loss", p -> List.of(updates.stream()
                .filter(u -> u.getEpisode().getId().equals(p.get("id")) && !u.getId().equals(p.get("loss")) && "VALID".equals(u.getStatus()) && "LOSS".equals(u.getType())).count()))
            .on("from PregnancyUpdate u where u.episode.cattle.id=:id and upper(u.status)='VALID' order by u.occurredTime desc", p -> validUpdatesOfCow((Long) p.get("id"))
                .sorted(Comparator.comparing(PregnancyUpdate::getOccurredTime).thenComparing(PregnancyUpdate::getId).reversed()).toList())
            .on("from PregnancyUpdate u where u.episode.cattle.id=:id order by", p -> updates.stream()
                .filter(u -> u.getEpisode().getCattle().getId().equals(p.get("id"))).sorted(Comparator.comparing(PregnancyUpdate::getOccurredTime)).toList())
            .on("from PregnancyUpdate u where u.episode.id=:e and u.id<>:id", p -> updates.stream()
                .filter(u -> u.getEpisode().getId().equals(p.get("e")) && !u.getId().equals(p.get("id")) && "VALID".equals(u.getStatus())
                    && !u.getOccurredTime().isBefore((Instant) p.get("t"))).toList())
            .on("from PregnancyUpdate u where u.episode.id=:id", p -> updates.stream()
                .filter(u -> u.getEpisode().getId().equals(p.get("id")) && "VALID".equals(u.getStatus())).sorted(Comparator.comparing(PregnancyUpdate::getOccurredTime)).toList())
            .on("from PregnancyUpdate u where u.id=:id", p -> updates.stream()
                .filter(u -> u.getId().equals(p.get("id")) && u.getEpisode().getCattle().getFarm().getId().equals(p.get("farm"))).toList())
            // ---- calvings and calves
            .on("max(c.birthTime) from CalvingEvent c", p -> Collections.singletonList(maxBirth(p.containsKey("id") ? (Long) p.get("id") : (Long) p.get("c"))))
            .on("max(x.birthTime) from CalvingEvent x", p -> Collections.singletonList(maxBirth((Long) p.get("id"))))
            .on("count(c) from CalvingEvent c where c.dam.id=:c", p -> List.of(validCalvings((Long) p.get("c"))
                .filter(c -> c.getBirthTime().isAfter((Instant) p.get("at"))).count()))
            .on("count(c) from CalvingEvent c where c.dam.id=:dam and upper(c.status)='VALID' and c.birthTime>:from", p -> List.of(validCalvings((Long) p.get("dam"))
                .filter(c -> c.getBirthTime().isAfter((Instant) p.get("from")) && c.getBirthTime().isBefore((Instant) p.get("to")) && !c.getId().equals(p.get("id"))).count()))
            .on("count(c) from CalvingEvent c where c.dam.id=:dam", p -> List.of(validCalvings((Long) p.get("dam")).count()))
            .on("from CalvingEvent c where c.dam.id=:id and upper(c.status)='VALID' order by", p -> validCalvings((Long) p.get("id"))
                .sorted(Comparator.comparing(CalvingEvent::getBirthTime).thenComparing(CalvingEvent::getId).reversed()).toList())
            .on("from CalvingEvent c where c.dam.id=:id order by", p -> calvings.stream().filter(c -> c.getDam().getId().equals(p.get("id")))
                .sorted(Comparator.comparing(CalvingEvent::getBirthTime)).toList())
            .on("from CalvingEvent c where c.episode.id=", p -> calvings.stream().filter(c -> c.getEpisode() != null && "VALID".equals(c.getStatus())
                && c.getEpisode().getId().equals(p.containsKey("id") ? p.get("id") : p.get("e"))).toList())
            .on("from CalvingEvent c where c.id=:id", p -> calvings.stream()
                .filter(c -> c.getId().equals(p.get("id")) && c.getDam().getFarm().getId().equals(p.get("farm"))).toList())
            .on("from CalfOutcome o where o.calving.id=:id", p -> calves.stream().filter(o -> o.getCalving().getId().equals(p.get("id")))
                .sorted(Comparator.comparing(CalfOutcome::getCalfNo)).toList())
            .on("from CalfOutcome o where o.id=:id", p -> calves.stream()
                .filter(o -> o.getId().equals(p.get("id")) && o.getCalving().getDam().getFarm().getId().equals(p.get("farm"))).toList());
    }

    private FarmParameterVersion parameterVersion() {
        FarmParameterVersion v = new FarmParameterVersion();
        v.setFarm(farm);
        v.setEffectiveFrom(LocalDate.of(2024, 1, 1));
        v.setParameterValues(parameters);
        v.setGestationLengthDays(gestation);
        return v;
    }

    private Stream<ReproductionEvent> validEvents(Long cattleId) {
        return events.stream().filter(e -> e.getCattle().getId().equals(cattleId) && "VALID".equals(e.getStatus()));
    }

    private Stream<PregnancyEpisode> episodesOf(Long cattleId) {
        return episodes.stream().filter(x -> x.getCattle().getId().equals(cattleId));
    }

    private Stream<PregnancyUpdate> validUpdatesOfCow(Long cattleId) {
        return updates.stream().filter(u -> u.getEpisode().getCattle().getId().equals(cattleId) && "VALID".equals(u.getStatus()));
    }

    private Stream<CalvingEvent> validCalvings(Long damId) {
        return calvings.stream().filter(c -> c.getDam().getId().equals(damId) && "VALID".equals(c.getStatus()));
    }

    private Instant maxBirth(Long damId) {
        return validCalvings(damId).map(CalvingEvent::getBirthTime).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
    }

    // ------------------------------------------------------------------ fixtures

    /** Bò cái trưởng thành mục đích sinh sản, có bản ghi cân VALID 300 kg ngày 2026-10-01. */
    @Override
    protected Cattle cow() {
        Cattle c = super.cow();
        Growth g = new Growth();
        g.setCattle(c);
        g.setWeightKg(new BigDecimal("300"));
        g.setCheckDate(TODAY.minusDays(27));
        g.setStatus("VALID");
        weights.put(c.getId(), g);
        return c;
    }

    private ReproductionEvent event(Cattle c, String type, Instant at) {
        ReproductionEvent e = new ReproductionEvent();
        e.setId(nextId++);
        e.setCattle(c);
        e.setType(type);
        e.setEventTime(at);
        e.setRecordedAt(at);
        e.setRecordedBy(manager());
        e.setSource("DIRECT_OBSERVATION");
        e.setStatus("VALID");
        events.add(e);
        return e;
    }

    /** Động dục ghi nhận lúc {@code at}. */
    protected ReproductionEvent estrus(Cattle c, Instant at) {
        ReproductionEvent e = event(c, "ESTRUS", at);
        e.setDescription("Đứng yên cho nhảy");
        return e;
    }

    /** Phối giống nhân tạo lúc {@code at}: tinh Brahman đỏ, lô BRA-2026-0115; {@code linkedEstrus} có thể null. */
    protected ReproductionEvent bred(Cattle c, Instant at, ReproductionEvent linkedEstrus) {
        ReproductionEvent e = event(c, "BREEDING", at);
        e.setResult("BRED");
        e.setMethod("AI");
        e.setSireSource("EXTERNAL");
        e.setExternalSireName("Brahman đỏ");
        e.setSemenBatch("BRA-2026-0115");
        e.setLinkedEvent(linkedEstrus);
        return e;
    }

    protected ReproductionEvent bred(Cattle c, Instant at) {
        return bred(c, at, null);
    }

    /** Khám thai siêu âm lúc {@code at} kết quả có thai (ước 8 tháng) và thai kỳ OPEN do lần khám này xác nhận. */
    protected ReproductionEvent pregnant(Cattle c, Instant at) {
        ReproductionEvent check = event(c, "PREGNANCY_CHECK", at);
        check.setResult("PREGNANT");
        check.setMethod("ULTRASOUND");
        check.setEstMonthsPregnant(8);
        PregnancyEpisode p = new PregnancyEpisode();
        p.setId(nextId++);
        p.setCattle(c);
        p.setConfirmingCheck(check);
        p.setParity(1);
        p.setStatus("OPEN");
        episodes.add(p);
        return check;
    }

    protected PregnancyEpisode openEpisode(Cattle c) {
        return episodes.stream().filter(p -> p.getCattle().getId().equals(c.getId()) && "OPEN".equals(p.getStatus())).findFirst().orElseThrow();
    }

    /** Thai kỳ kết thúc do sẩy thai lúc {@code at}. */
    protected PregnancyUpdate lost(PregnancyEpisode episode, Instant at) {
        PregnancyUpdate u = new PregnancyUpdate();
        u.setId(nextId++);
        u.setEpisode(episode);
        u.setType("LOSS");
        u.setOccurredTime(at);
        u.setRecordedAt(at);
        u.setSource("DIRECT_OBSERVATION");
        u.setDetails("Sẩy thai");
        u.setStatus("VALID");
        updates.add(u);
        episode.setStatus("LOST");
        episode.setCloseReason("PREGNANCY_LOSS");
        episode.setClosedDate(TODAY);
        return u;
    }

    /** Lần đẻ VALID lúc {@code birth} của thai kỳ OPEN (thai kỳ chuyển CALVED), một bê sống cái chờ đăng ký ở chuồng A-01. */
    protected CalvingEvent calvedAt(Cattle damCow, Instant birth) {
        PregnancyEpisode episode = episodes.stream().filter(p -> p.getCattle().getId().equals(damCow.getId()) && "OPEN".equals(p.getStatus()))
            .findFirst().orElse(null);
        CalvingEvent c = new CalvingEvent();
        c.setId(nextId++);
        c.setDam(damCow);
        c.setEpisode(episode);
        c.setBirthTime(birth);
        c.setSource("DIRECT_OBSERVATION");
        c.setCourse("NORMAL");
        c.setRecordedAt(birth);
        c.setRecordedBy(manager());
        c.setStatus("VALID");
        calvings.add(c);
        if (episode != null) {
            episode.setStatus("CALVED");
            episode.setCloseReason("CALVED");
            episode.setClosedDate(TODAY);
        }
        CalfOutcome o = new CalfOutcome();
        o.setId(nextId++);
        o.setCalving(c);
        o.setCalfNo(1);
        o.setOutcome("LIVE");
        o.setSex("FEMALE");
        o.setBirthWeight(new BigDecimal("26"));
        o.setRegistrationState("PENDING_CONFIRMATION");
        o.setProposedPen(penA);
        o.setProposedPurpose(breedingPurpose);
        o.setBreed(breed);
        o.setStatus("VALID");
        calves.add(o);
        return c;
    }

    protected ReproductionEvent eventById(Long id) {
        return events.stream().filter(e -> e.getId().equals(id)).findFirst().orElseThrow();
    }

    protected PregnancyEpisode episodeById(Long id) {
        return episodes.stream().filter(e -> e.getId().equals(id)).findFirst().orElseThrow();
    }

    protected CalvingEvent calvingById(Long id) {
        return calvings.stream().filter(e -> e.getId().equals(id)).findFirst().orElseThrow();
    }

    protected CalfOutcome calfOf(CalvingEvent calving) {
        return calves.stream().filter(o -> o.getCalving() == calving).findFirst().orElseThrow();
    }

    protected Integer eventVersion(Long id) {
        return versionOf(eventById(id));
    }

    protected Integer calvingVersion(Long id) {
        return versionOf(calvingById(id));
    }

    protected ReproductionDtos.BreedingCommand ai(Cattle cattle, Instant at, Long linkedEstrusId) {
        return new ReproductionDtos.BreedingCommand(cattleVersion(cattle), at, null, "AI", null, null, null, "Brahman đỏ", "BRA-2026-0115", "Trạm tinh TD",
            null, "Local Manager", linkedEstrusId, null, null);
    }

    protected ReproductionDtos.PregnancyCheckCommand check(Cattle cattle, Instant at, String result, Long breedingId, Integer months) {
        return new ReproductionDtos.PregnancyCheckCommand(cattleVersion(cattle), breedingId, at, null, result, "ULTRASOUND", months, null, "Local Manager", null);
    }

    protected ReproductionDtos.CalfCommand liveDraftCalf(String weight) {
        return new ReproductionDtos.CalfCommand("LIVE", "FEMALE", weight == null ? null : new BigDecimal(weight), null, null, calfPen.getId(), null, "DRAFT", null);
    }

    protected ReproductionDtos.CalvingCommand calving(Cattle cattle, Instant birth, List<ReproductionDtos.CalfCommand> calves) {
        return new ReproductionDtos.CalvingCommand(cattle.getId(), cattleVersion(cattle), null, null, null, birth, null, null, "Local Manager", "NORMAL", null, false, calves);
    }

    /** Mã thai kỳ do lần khám {@code check} xác nhận. */
    protected Long episodeOf(ReproductionEvent check) {
        return episodes.stream().filter(p -> p.getConfirmingCheck() == check).findFirst().orElseThrow().getId();
    }
}
