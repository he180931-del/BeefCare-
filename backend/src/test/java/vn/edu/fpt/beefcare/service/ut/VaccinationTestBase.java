package vn.edu.fpt.beefcare.service.ut;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.HealthObservation;
import vn.edu.fpt.beefcare.domain.RecordRevision;
import vn.edu.fpt.beefcare.domain.ScheduledDose;
import vn.edu.fpt.beefcare.domain.Vaccination;
import vn.edu.fpt.beefcare.domain.VaccinationSchedule;
import vn.edu.fpt.beefcare.domain.Vaccine;
import vn.edu.fpt.beefcare.repository.RecordRevisionRepository;
import vn.edu.fpt.beefcare.service.AuditService;
import vn.edu.fpt.beefcare.service.CareReadService;
import vn.edu.fpt.beefcare.service.CattleStateService;
import vn.edu.fpt.beefcare.service.FarmAccessService;
import vn.edu.fpt.beefcare.service.IdempotencyCommandService;
import vn.edu.fpt.beefcare.service.RecordRevisionService;
import vn.edu.fpt.beefcare.service.VaccinationCommandService;

/**
 * Dữ liệu chung FE-09: vắc-xin Tụ huyết trùng VX (2 ml, tiêm dưới da, ngưng 14 ngày) và 3 bò vỗ béo C1–C3.
 * {@link VaccinationCommandService} và {@link CareReadService} dựng bằng mock; {@link CattleStateService},
 * {@link RecordRevisionService}, {@link vn.edu.fpt.beefcare.service.CattleGuardService} là lớp thật trên dữ liệu bộ nhớ.
 * Route truy vấn dựa trên FakeJpql của bộ test VanDuc3724 (nhánh test/tuanpq-unit-tests).
 */
abstract class VaccinationTestBase extends HerdSupport {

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

    protected VaccinationCommandService vaccination;
    protected CareReadService reads;
    protected UtJpql jpql;

    protected final Map<Long, Vaccine> vaccines = new HashMap<>();
    protected final List<VaccinationSchedule> schedules = new ArrayList<>();
    protected final List<ScheduledDose> doseList = new ArrayList<>();
    protected final List<Vaccination> vaccinations = new ArrayList<>();
    protected final List<RecordRevision> savedRevisions = new ArrayList<>();
    protected final List<HealthObservation> observations = new ArrayList<>();

    protected Vaccine tht;
    protected List<Cattle> herd;

    @BeforeEach
    void vaccinationWorld() {
        stubAccess(access);
        stubIdempotency(idempotency);
        CattleStateService state = new CattleStateService(clock, new ObjectMapper());
        ReflectionTestUtils.setField(state, "em", em);
        vaccination = new VaccinationCommandService(access, guard(), idempotency, audit, clock, new RecordRevisionService(revisionRepository, clock), state);
        ReflectionTestUtils.setField(vaccination, "em", em);
        reads = new CareReadService(access, clock, state);
        ReflectionTestUtils.setField(reads, "em", em);
        when(revisionRepository.save(any(RecordRevision.class))).thenAnswer(inv -> {
            RecordRevision r = inv.getArgument(0);
            r.setId(nextId++);
            savedRevisions.add(r);
            return r;
        });
        stubPersist(em, entity -> {
            if (entity instanceof VaccinationSchedule s) {
                schedules.add(s);
            } else if (entity instanceof ScheduledDose d) {
                doseList.add(d);
            } else if (entity instanceof Vaccination v) {
                vaccinations.add(v);
            }
        });
        routes();
        tht = vaccine(14, true);
        herd = List.of(steer(), steer(), steer());
    }

    private void routes() {
        jpql = new UtJpql(em)
            // CareReadService.vaccinationHistory
            .on("from Vaccination v join fetch v.cattle c", p -> vaccinations.stream()
                .filter(v -> v.getCattle().getFarm().getId().equals(p.get("farm")))
                .filter(v -> !v.getVaccinationDate().isBefore((LocalDate) p.get("from")) && !v.getVaccinationDate().isAfter((LocalDate) p.get("to")))
                .filter(v -> !"VOIDED".equalsIgnoreCase(v.getStatus()))
                .filter(v -> p.get("cattleId") == null || v.getCattle().getId().equals(p.get("cattleId")))
                .filter(v -> p.get("vaccineId") == null || (v.getVaccine() != null && v.getVaccine().getId().equals(p.get("vaccineId"))))
                .filter(v -> p.get("source") == null || ((String) p.get("source")).equalsIgnoreCase(v.getSource()))
                .sorted(Comparator.comparing(Vaccination::getId).reversed()).toList())
            .on("from PenAssignment p join fetch p.pen", p -> placements.stream().filter(a -> a.getFarm().getId().equals(p.get("farm"))).toList())
            .on("select o.vaccination.id, hc from HealthObservation o join o.healthCase hc where o.vaccination.id in :ids", p -> observations.stream()
                .filter(o -> o.getVaccination() != null && ((Collection<?>) p.get("ids")).contains(o.getVaccination().getId()) && o.getHealthCase() != null && "VALID".equalsIgnoreCase(o.getStatus()))
                .map(o -> new Object[] { o.getVaccination().getId(), o.getHealthCase() }).toList())
            .on("from HealthObservation o where o.vaccination.id=:id", p -> observations.stream()
                .filter(o -> o.getVaccination() != null && o.getVaccination().getId().equals(p.get("id"))).toList())
            .on("from RecordRevision r", p -> savedRevisions.stream().filter(r -> ((Collection<?>) p.get("ids")).contains(r.getSourceId())).toList())
            // VaccinationCommandService
            .on("from VaccinationSchedule s join fetch s.vaccine where s.farm.id=:farm order by", p -> schedules.stream()
                .filter(s -> s.getFarm().getId().equals(p.get("farm"))).sorted(Comparator.comparing(VaccinationSchedule::getId).reversed()).toList())
            .on("from VaccinationSchedule s where s.farm.id=:farm order by", p -> schedules.stream()
                .filter(s -> s.getFarm().getId().equals(p.get("farm"))).sorted(Comparator.comparing(VaccinationSchedule::getId).reversed()).toList())
            .on("from ScheduledDose d where d.schedule.id in :ids", p -> doseList.stream()
                .filter(d -> ((Collection<?>) p.get("ids")).contains(d.getSchedule().getId()))
                .sorted(Comparator.comparing(ScheduledDose::getDueDate).thenComparing(d -> d.getCattle().getDisplayCode()).thenComparing(ScheduledDose::getDoseNo))
                .map(d -> new Object[] {
                    d.getSchedule().getId(), d.getId(), d.getCattle().getId(), d.getCattle().getDisplayCode(),
                    d.getDoseNo(), d.getDueDate(), d.getStatus(), d.getVersion()
                }).toList())
            .on("from VaccinationSchedule s where s.id=:id and s.farm.id=:farm", p -> schedules.stream()
                .filter(s -> s.getId().equals(p.get("id")) && s.getFarm().getId().equals(p.get("farm"))).toList())
            .on("count(x) from VaccinationSchedule x", p -> List.of(schedules.stream()
                .filter(s -> !s.getId().equals(p.get("id")) && "ACTIVE".equals(s.getStatus()) && s.getScheduleName().equalsIgnoreCase((String) p.get("name"))).count()))
            .on("count(s) from VaccinationSchedule s", p -> List.of(schedules.stream()
                .filter(s -> "ACTIVE".equals(s.getStatus()) && s.getScheduleName().equalsIgnoreCase((String) p.get("name"))).count()))
            .on("from Vaccine v where v.id=:id", p -> Optional.ofNullable(vaccines.get((Long) p.get("id")))
                .filter(v -> v.getFarm().getId().equals(p.get("farm"))).stream().toList())
            .on("count(distinct d.cattle.id) from ScheduledDose", p -> List.of(dosesOf((Long) p.get("id")).stream().map(d -> d.getCattle().getId()).distinct().count()))
            .on("count(d) from ScheduledDose d where d.schedule.id=:id and d.status=:planned", p -> List.of(dosesOf((Long) p.get("id")).stream()
                .filter(d -> "PLANNED".equals(d.getStatus())).count()))
            .on("count(d) from ScheduledDose d where d.schedule.id=:schedule", p -> List.of(dosesOf((Long) p.get("schedule")).stream()
                .filter(d -> d.getCattle().getId().equals(p.get("cattle")) && d.getDoseNo().equals(p.get("no")) && "PLANNED".equals(d.getStatus())).count()))
            .on("from ScheduledDose d where d.cattle.id=:id", p -> List.of(0L))
            .on("from ScheduledDose d where d.schedule.id=:id and d.status=:planned", p -> dosesOf((Long) p.get("id")).stream()
                .filter(d -> "PLANNED".equals(d.getStatus())).toList())
            .on("from ScheduledDose d where d.schedule.id=:id order by d.dueDate", p -> dosesOf((Long) p.get("id")).stream()
                .sorted(Comparator.comparing(ScheduledDose::getDueDate).thenComparing(d -> d.getCattle().getDisplayCode()).thenComparing(ScheduledDose::getDoseNo)).toList())
            .on("from ScheduledDose d where d.schedule.id=:id order by d.cattle.id", p -> dosesOf((Long) p.get("id")).stream()
                .sorted(Comparator.comparing((ScheduledDose d) -> d.getCattle().getId()).thenComparing(ScheduledDose::getDoseNo).thenComparing(ScheduledDose::getId)).toList())
            .on("from ScheduledDose d where d.id=:id", p -> doseList.stream()
                .filter(d -> d.getId().equals(p.get("id")) && d.getSchedule().getFarm().getId().equals(p.get("farm"))).toList())
            .on("from Cattle c where c.farm.id=:farm and c.herdStatus=:status", p -> cattleById.values().stream()
                .filter(c -> c.getFarm().getId().equals(p.get("farm")) && c.getHerdStatus() == p.get("status")).sorted(Comparator.comparing(Cattle::getId)).toList())
            .on("from PenAssignment p where p.farm.id=:farm", p -> placements.stream().filter(a -> {
                LocalDate day = (LocalDate) p.get("day");
                return day == null || (!a.getFromDate().isAfter(day) && (a.getToDate() == null || !a.getToDate().isBefore(day)));
            }).toList())
            .on("count(c) from Cattle c where c.id=:id", p -> List.of(Optional.ofNullable(cattleById.get((Long) p.get("id")))
                .filter(c -> c.getFarm().getId().equals(p.get("farm"))).stream().count()))
            .on("select c.id, c.displayCode from Cattle c", p -> ((Collection<?>) p.get("ids")).stream()
                .map(id -> cattleById.get((Long) id)).filter(Objects::nonNull).map(c -> new Object[] { c.getId(), c.getDisplayCode() }).toList())
            .on("select p.id, p.code from Pen p", p -> ((Collection<?>) p.get("ids")).stream()
                .map(id -> penA.getId().equals(id) ? penA : null).filter(Objects::nonNull).map(pen -> new Object[] { pen.getId(), pen.getCode() }).toList())
            .on("from HerdEntry e", p -> Optional.ofNullable(entryDates.get((Long) p.get("cattle"))).stream().toList())
            .on("from Vaccination v where v.id=:id", p -> vaccinations.stream()
                .filter(v -> v.getId().equals(p.get("id")) && v.getCattle().getFarm().getId().equals(p.get("farm"))).toList())
            .on("from HealthCase h", p -> List.of(0L))
            .on("max(t.withdrawalEndDate) from Treatment", p -> Collections.singletonList(null))
            .on("max(v.withdrawalEndDate) from Vaccination", p -> Collections.singletonList(vaccinations.stream()
                .filter(v -> v.getCattle().getId().equals(p.get("id")) && "VALID".equals(v.getStatus()) && !"HISTORICAL".equals(v.getSource()))
                .map(Vaccination::getWithdrawalEndDate).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null)))
            .on("from PregnancyEpisode p", p -> List.of())
            .on("from ReproductionEvent e", p -> List.of())
            .on("max(c.birthTime) from CalvingEvent", p -> Collections.singletonList(null))
            .on("max(u.occurredTime) from PregnancyUpdate", p -> Collections.singletonList(null));
    }

    // ------------------------------------------------------------------ fixtures

    /** Vắc-xin "Vắc-xin Tụ huyết trùng" của trại F: 2 ml, tiêm dưới da (SC), ngưng {@code withdrawalDays} ngày. */
    protected Vaccine vaccine(int withdrawalDays, boolean available) {
        Vaccine v = new Vaccine();
        v.setId(nextId++);
        v.setName("Vắc-xin Tụ huyết trùng");
        v.setAvailable(available);
        v.setWithdrawalInfo(Integer.toString(withdrawalDays));
        v.setDose("2 ml");
        v.setRoute("SC");
        v.setFarm(farm);
        vaccines.put(v.getId(), v);
        return v;
    }

    protected List<Long> ids(List<Cattle> cattle) {
        return cattle.stream().map(Cattle::getId).toList();
    }

    /** Lịch ACTIVE của VX bắt đầu hôm nay: mỗi bò {@code doses} mũi PLANNED cách nhau {@code interval} ngày. */
    protected VaccinationSchedule schedule(String name, int doses, int interval, List<Cattle> cattle) {
        VaccinationSchedule s = new VaccinationSchedule();
        s.setId(nextId++);
        s.setFarm(farm);
        s.setScheduleName(name);
        s.setVaccine(tht);
        s.setFirstDueDate(TODAY);
        s.setDoseCount(doses);
        s.setIntervalDays(interval);
        s.setStatus("ACTIVE");
        s.setTargetGroup("INDIVIDUALS");
        schedules.add(s);
        for (Cattle c : cattle) {
            for (int no = 1; no <= doses; no++) {
                ScheduledDose d = new ScheduledDose();
                d.setId(nextId++);
                d.setSchedule(s);
                d.setCattle(c);
                d.setDoseNo(no);
                d.setDueDate(TODAY.plusDays((long) (no - 1) * interval));
                d.setStatus("PLANNED");
                doseList.add(d);
            }
        }
        return s;
    }

    /** Lịch đã dừng: các mũi còn PLANNED chuyển CANCELLED. */
    protected void stopped(VaccinationSchedule s, String reason) {
        s.setStatus("STOPPED");
        s.setStopReason(reason);
        dosesOf(s.getId()).stream().filter(d -> "PLANNED".equals(d.getStatus())).forEach(d -> d.setStatus("CANCELLED"));
    }

    protected List<ScheduledDose> dosesOf(Long scheduleId) {
        return doseList.stream().filter(d -> d.getSchedule().getId().equals(scheduleId)).toList();
    }

    protected ScheduledDose dose(Long scheduleId, Cattle cattle, int doseNo) {
        return dosesOf(scheduleId).stream().filter(d -> d.getCattle().getId().equals(cattle.getId()) && d.getDoseNo() == doseNo).findFirst().orElseThrow();
    }

    /** Bản ghi tiêm tại trại hôm nay 09:50 (VX, 2 ml, SC, ngưng 14 ngày); có {@code scheduled} thì đóng mũi đó (DONE). */
    protected Vaccination give(Cattle cattle, ScheduledDose scheduled) {
        Vaccination v = new Vaccination();
        v.setId(nextId++);
        v.setCattle(cattle);
        v.setVaccine(tht);
        v.setVaccineNameSnapshot(tht.getName());
        v.setSource("ON_FARM");
        v.setVaccinationDate(TODAY);
        v.setAdministeredAt(NOW.minusSeconds(600));
        v.setEntryTime(NOW.minusSeconds(600));
        v.setDose("2 ml");
        v.setRoute("SC");
        v.setVaccinator("Local Manager");
        v.setWithdrawalDays(14);
        v.setWithdrawalEndDate(TODAY.plusDays(14));
        if (scheduled != null) {
            scheduled.setStatus("DONE");
            scheduled.setVaccination(v);
            v.setScheduledDose(scheduled);
        }
        vaccinations.add(v);
        return v;
    }

    /** Bản ghi "Nhập lịch sử" ngày {@code day}: không có ngưng thịt. */
    protected Vaccination historical(Cattle cattle, LocalDate day) {
        Vaccination v = give(cattle, null);
        v.setSource("HISTORICAL");
        v.setVaccinationDate(day);
        v.setAdministeredAt(null);
        v.setWithdrawalDays(null);
        v.setWithdrawalEndDate(null);
        return v;
    }

    protected Vaccination vaccinationById(Long id) {
        return vaccinations.stream().filter(v -> v.getId().equals(id)).findFirst().orElseThrow();
    }

    protected VaccinationSchedule scheduleById(Long id) {
        return schedules.stream().filter(s -> s.getId().equals(id)).findFirst().orElseThrow();
    }

    protected Integer scheduleVersion(Long id) {
        return versionOf(scheduleById(id));
    }

    protected Integer vaccinationVersion(Long id) {
        return versionOf(vaccinationById(id));
    }
}
