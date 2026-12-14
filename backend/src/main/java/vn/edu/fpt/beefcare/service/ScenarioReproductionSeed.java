package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.springframework.stereotype.Service;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.*;

/** Historical synthetic records are imported with their source and actor preserved. */
@Service
class ScenarioReproductionSeed {
    private final EntityManager em;
    private final FarmClock clock;
    private final AuditService audit;
    private final ReproductionReminderService reminders;
    private final EntryReminderService entryReminders;
    private final CodeSequenceService codes;

    ScenarioReproductionSeed(EntityManager em, FarmClock clock, AuditService audit, ReproductionReminderService reminders,
                             EntryReminderService entryReminders, CodeSequenceService codes) {
        this.codes = codes;
        this.em = em;
        this.clock = clock;
        this.audit = audit;
        this.reminders = reminders;
        this.entryReminders = entryReminders;
    }

    void create(Farm farm, AppUser owner, Instant asOf) {
        Cattle sire = animal(farm, 106);
        event(farm, owner, animal(farm, 61), "ESTRUS", "OBSERVED", asOf.minus(6, ChronoUnit.HOURS), null, null, asOf);
        breeding(farm, owner, animal(farm, 62), sire, asOf, 18);
        pregnancy(farm, owner, animal(farm, 63), sire, asOf, 273);
        calvedPregnancy(farm, owner, animal(farm, 64), sire, asOf, 293, 148);
        calvedPregnancy(farm, owner, animal(farm, 65), sire, asOf, 350, 149);
        calvedPregnancy(farm, owner, animal(farm, 66), sire, asOf, 343, 150);
        pregnancy(farm, owner, animal(farm, 67), sire, asOf, 140);
        pregnancy(farm, owner, animal(farm, 68), sire, asOf, 210);
        Cattle recycled = animal(farm, 69);
        ReproductionEvent bred = breeding(farm, owner, recycled, sire, asOf, 60);
        event(farm, owner, recycled, "PREGNANCY_CHECK", "NOT_PREGNANT", asOf.minus(30, ChronoUnit.DAYS), bred, null, asOf);
        // Additional September (M-3) estrus -> breeding -> negative pregnancy check on BC-000072 so all 13 months have reproduction events.
        Cattle autumnCow = animal(farm, 72);
        Instant autumnBredAt = clock.toFarmDate(asOf).minusMonths(3).withDayOfMonth(14).atTime(9, 0).atZone(FarmTimeZones.OFFSET).toInstant();
        ReproductionEvent autumnEstrus = event(farm, owner, autumnCow, "ESTRUS", "OBSERVED", autumnBredAt.minus(12, ChronoUnit.HOURS), null, null, autumnBredAt);
        ReproductionEvent autumnBred = event(farm, owner, autumnCow, "BREEDING", "BRED", autumnBredAt, autumnEstrus, sire, autumnBredAt);
        event(farm, owner, autumnCow, "PREGNANCY_CHECK", "NOT_PREGNANT", autumnBredAt.plus(35, ChronoUnit.DAYS), autumnBred, null, autumnBredAt.plus(35, ChronoUnit.DAYS));
        em.flush();
    }

    private ReproductionEvent breeding(Farm farm, AppUser owner, Cattle dam, Cattle sire, Instant asOf, int days) {
        Instant at = asOf.minus(days, ChronoUnit.DAYS);
        ReproductionEvent estrus = event(farm, owner, dam, "ESTRUS", "OBSERVED", at.minus(12, ChronoUnit.HOURS), null, null, asOf);
        return event(farm, owner, dam, "BREEDING", "BRED", at, estrus, sire, asOf);
    }

    private PregnancyEpisode pregnancy(Farm farm, AppUser owner, Cattle dam, Cattle sire, Instant asOf, int days) {
        ReproductionEvent bred = breeding(farm, owner, dam, sire, asOf, days);
        Instant at = bred.getEventTime();
        ReproductionEvent check = event(farm, owner, dam, "PREGNANCY_CHECK", "PREGNANT", at.plus(35, ChronoUnit.DAYS), bred, null, asOf);
        PregnancyEpisode episode = new PregnancyEpisode();
        episode.setCattle(dam);
        episode.setConfirmingCheck(check);
        episode.setLinkedBreeding(bred);
        episode.setParity(dam.getDeclaredParity() + 1);
        episode.setStatus("OPEN");
        episode.setExpectedBasis("CONFIRMED");
        episode.setExpectedCalvingDate(clock.toFarmDate(at).plusDays(283));
        em.persist(episode);
        em.flush();
        reminders.pregnancyCheckRecorded(dam, check, episode);
        PregnancyUpdate update = new PregnancyUpdate();
        update.setEpisode(episode);
        update.setType("OBSERVATION");
        update.setSource("FARM_NOTEBOOK");
        update.setOccurredTime(at.plus(70, ChronoUnit.DAYS));
        update.setRecordedAt(asOf);
        update.setRecordedBy(owner);
        update.setDetails("Theo dõi thai bình thường");
        em.persist(update);
        em.flush();
        audit.logAt(farm, owner, "PREGNANCY_UPDATE_RECORD", "PregnancyUpdate", update.getId(),
            Map.of("episodeId", episode.getId(), "type", "OBSERVATION"), update.getOccurredTime());
        return episode;
    }

    private void calvedPregnancy(Farm farm, AppUser owner, Cattle dam, Cattle sire, Instant asOf, int days, int calfIndex) {
        PregnancyEpisode episode = pregnancy(farm, owner, dam, sire, asOf, days);
        birth(farm, owner, dam, sire, episode, episode.getLinkedBreeding().getEventTime().plus(283, ChronoUnit.DAYS), asOf, calfIndex);
    }

    private ReproductionEvent event(Farm farm, AppUser owner, Cattle dam, String type, String result,
                                    Instant occurredAt, ReproductionEvent linked, Cattle sire, Instant recordedAt) {
        ReproductionEvent event = new ReproductionEvent();
        event.setCattle(dam);
        event.setType(type);
        event.setResult(result);
        event.setEventTime(occurredAt);
        event.setRecordedAt(recordedAt);
        event.setUpdatedAt(recordedAt);
        event.setRecordedBy(owner);
        event.setSource("FARM_NOTEBOOK");
        event.setLinkedEvent(linked);
        if ("ESTRUS".equals(type)) {
            event.setObserverUser(owner);
        }
        if ("BREEDING".equals(type)) {
            event.setMethod("NATURAL");
            event.setSireSource("INTERNAL");
            event.setSire(sire);
            event.setPerformerUser(owner);
            event.setTentativeExpectedCalvingDate(clock.toFarmDate(occurredAt).plusDays(283));
        }
        if ("PREGNANCY_CHECK".equals(type)) {
            event.setMethod("ULTRASOUND");
            event.setExaminerUser(owner);
        }
        em.persist(event);
        em.flush();
        if ("ESTRUS".equals(type)) {
            reminders.estrusRecorded(dam, event);
        } else if ("BREEDING".equals(type)) {
            reminders.breedingRecorded(dam, event);
        } else if ("PREGNANCY_CHECK".equals(type) && !"PREGNANT".equals(result)) {
            reminders.pregnancyCheckRecorded(dam, event, null);
        }
        audit.logAt(farm, owner, "REPRODUCTION_" + type + "_RECORD", "ReproductionEvent", event.getId(),
            Map.of("cattleId", dam.getId(), "occurredAt", occurredAt.toString()), occurredAt);
        return event;
    }

    private void birth(Farm farm, AppUser owner, Cattle dam, Cattle sire, PregnancyEpisode episode, Instant at, Instant asOf, int index) {
        LocalDate date = clock.toFarmDate(at);
        CalvingEvent birth = new CalvingEvent();
        birth.setDam(dam);
        birth.setEpisode(episode);
        birth.setBirthTime(at);
        birth.setSource("FARM_NOTEBOOK");
        birth.setCourse("NORMAL");
        birth.setDamCondition("GOOD");
        birth.setRetainedPlacenta(false);
        birth.setAttendantUser(owner);
        birth.setRecordedBy(owner);
        birth.setRecordedAt(asOf);
        em.persist(birth);
        em.flush();
        episode.setStatus("CALVED");
        episode.setCloseReason("CALVED");
        episode.setClosedDate(date);
        reminders.calvingRecorded(dam, birth.getId(), at);
        Pen pen = em.createQuery("select p from Pen p where p.farm=:farm and p.code='BE-01'", Pen.class).setParameter("farm", farm).getSingleResult();
        ProductionPurpose purpose = em.createQuery("select p from ProductionPurpose p where p.farm=:farm and p.purposeType=:type", ProductionPurpose.class)
            .setParameter("farm", farm).setParameter("type", PurposeType.UNDECIDED).setMaxResults(1).getSingleResult();
        Sex sex = index == 149 ? Sex.FEMALE : Sex.MALE;
        CalfOutcome outcome = new CalfOutcome();
        outcome.setCalving(birth);
        outcome.setCalfNo(1);
        outcome.setOutcome("LIVE");
        outcome.setSex(sex.name());
        outcome.setBirthWeight(BigDecimal.valueOf(30));
        outcome.setWeightUnit("KG");
        outcome.setWeightBasis("MEASURED");
        outcome.setRegistrationState("REGISTERED");
        outcome.setTagCode(ScenarioNames.earTag(index));
        outcome.setBreed(dam.getBreed());
        outcome.setProposedPen(pen);
        outcome.setProposedPurpose(purpose);
        em.persist(outcome);
        Cattle calf = new Cattle();
        calf.setFarm(farm);
        calf.setCreatedBy(owner);
        calf.setDisplayCode(ScenarioNames.cattle(index));
        calf.setEarTagNumber(outcome.getTagCode());
        calf.setSex(sex);
        calf.setBirthDate(date);
        calf.setBirthDateAccuracy(BirthDateAccuracy.EXACT);
        calf.setLifeStage(LifeStage.UNWEANED_CALF);
        calf.setHerdStatus(HerdStatus.ACTIVE);
        calf.setBreed(dam.getBreed());
        calf.setPurpose(purpose);
        calf.setDam(dam);
        calf.setSire(sire);
        calf.setDeclaredParity(0);
        calf.setCreatedAt(asOf);
        calf.setUpdatedAt(asOf);
        em.persist(calf);
        em.flush();
        outcome.setRegisteredCattle(calf);
        HerdEntryVoucher voucher = new HerdEntryVoucher();
        voucher.setFarm(farm);
        voucher.setCode(ScenarioNames.entryCode(codes, farm, date));
        voucher.setEntryType(EntryType.FARM_BORN);
        voucher.setEntryDate(date);
        voucher.setStatus(EntryVoucherStatus.POSTED);
        voucher.setCattleAmount(0L);
        voucher.setAmountPaid(0L);
        voucher.setCreatedBy(owner);
        voucher.setPostedBy(owner);
        voucher.setCreatedAt(asOf);
        voucher.setUpdatedAt(asOf);
        voucher.setPostedAt(asOf);
        em.persist(voucher);
        em.flush();
        HerdEntry entry = new HerdEntry();
        entry.setFarm(farm);
        entry.setVoucher(voucher);
        entry.setLineNo(1);
        entry.setCattle(calf);
        entry.setCalfOutcome(outcome);
        entry.setSource(EntrySource.FARM_BORN);
        entry.setDraftData(JsonSupport.toJson(new vn.edu.fpt.beefcare.service.dto.EntryLineRequest(null, null, null, null, null, null, null, null, null, null, purpose.getId(), null, null, pen.getId(), null, null, null, null, null, null, outcome.getId())));
        entry.setEntryDate(date);
        entry.setEntryWeightKg(outcome.getBirthWeight());
        entry.setWeightBasis(WeightBasis.MEASURED);
        entry.setInitialPen(pen);
        entry.setStatus(EntryLineStatus.VALID);
        entry.setCreatedAt(asOf);
        entry.setUpdatedAt(asOf);
        em.persist(entry);
        em.flush();
        Growth growth = new Growth();
        growth.setCattle(calf);
        growth.setCheckDate(date);
        growth.setEntryTime(at);
        growth.setObservedAt(at);
        growth.setMeasuredBy(owner);
        growth.setMethod("SCALE");
        growth.setWeightType("MEASURED");
        growth.setWeightKg(outcome.getBirthWeight());
        growth.setStatus("VALID");
        growth.setSource(Growth.SOURCE_HERD_ENTRY);
        growth.setHerdEntry(entry);
        em.persist(growth);
        PenAssignment assignment = new PenAssignment();
        assignment.setFarm(farm);
        assignment.setCattle(calf);
        assignment.setPen(pen);
        assignment.setFromDate(date);
        assignment.setSource(AssignmentSource.HERD_ENTRY);
        assignment.setMovedBy(owner);
        assignment.setRecordedAt(asOf);
        assignment.setReason("Xếp chuồng bê mới sinh");
        em.persist(assignment);
        CattleQrTag tag = new CattleQrTag();
        tag.setFarm(farm);
        tag.setCattle(calf);
        tag.setTagCode(ScenarioNames.qrTag(farm, index));
        tag.setStatus(QrTagStatus.ACTIVE);
        tag.setIssuedBy(owner);
        tag.setIssuedAt(asOf);
        em.persist(tag);
        int calfCount = 1;
        if (index == 148) {
            addPendingTwin(farm, dam, birth, purpose);
            calfCount = 2;
        }
        em.flush();
        audit.log(farm, owner, "CALVING_RECORD", "CalvingEvent", birth.getId(), Map.of("damId", dam.getId(), "calfCount", calfCount));
        audit.log(farm, owner, "ENTRY_POST", "HerdEntryVoucher", voucher.getId(), Map.of("calfId", calf.getId()));
    }

    private void addPendingTwin(Farm farm, Cattle dam, CalvingEvent birth, ProductionPurpose purpose) {
        Pen pendingPen = em.createQuery("select p from Pen p where p.farm=:farm and p.code='BT-01'", Pen.class)
            .setParameter("farm", farm).getSingleResult();
        CalfOutcome pending = new CalfOutcome();
        pending.setCalving(birth);
        pending.setCalfNo(2);
        pending.setOutcome("LIVE");
        pending.setSex(Sex.FEMALE.name());
        pending.setBirthWeight(new BigDecimal("28.0"));
        pending.setWeightUnit("KG");
        pending.setWeightBasis("MEASURED");
        pending.setRegistrationState("PENDING_CONFIRMATION");
        pending.setTagCode(ScenarioNames.earTag(ScenarioNames.ACTIVE_HERD + ScenarioNames.EXIT_HISTORY + 1));
        pending.setBreed(dam.getBreed());
        pending.setProposedPen(pendingPen);
        pending.setProposedPurpose(purpose);
        em.persist(pending);
        em.flush();
        entryReminders.raiseCalfReminder(pending, dam);
    }

    void validate(Farm farm) {
        long linked = em.createQuery("""
            select count(e) from HerdEntry e
            where e.farm=:farm and e.cattle.displayCode in ('BC-000148','BC-000149','BC-000150')
              and e.source=:source and e.voucher.entryType=:type and e.calfOutcome.registeredCattle=e.cattle
              and e.cattle.dam=e.calfOutcome.calving.dam
              and e.cattle.sire=e.calfOutcome.calving.episode.linkedBreeding.sire and e.entryDate=e.cattle.birthDate
            """, Long.class).setParameter("farm", farm).setParameter("source", EntrySource.FARM_BORN)
            .setParameter("type", EntryType.FARM_BORN).getSingleResult();
        if (linked != 3) {
            throw new IllegalStateException("Scenario farm-born source chain is incomplete");
        }
        long validEpisodes = em.createQuery("""
            select count(distinct p.cattle.id) from PregnancyEpisode p
            where p.cattle.farm=:farm and p.cattle.displayCode in
              ('BC-000063','BC-000064','BC-000065','BC-000066','BC-000067','BC-000068')
              and p.confirmingCheck.result='PREGNANT' and p.confirmingCheck.linkedEvent=p.linkedBreeding
              and p.linkedBreeding.type='BREEDING' and p.confirmingCheck.eventTime>p.linkedBreeding.eventTime
              and p.expectedBasis='CONFIRMED'
            """, Long.class)
            .setParameter("farm", farm).getSingleResult();
        if (validEpisodes != 6) {
            throw new IllegalStateException("Scenario pregnancy source chain is incomplete");
        }
        long calvings = em.createQuery("""
            select count(distinct c.dam.id) from CalvingEvent c
            where c.dam.farm=:farm and c.dam.displayCode in ('BC-000064','BC-000065','BC-000066')
              and c.episode.cattle=c.dam and c.episode.status='CALVED' and c.birthTime>c.episode.confirmingCheck.eventTime
            """, Long.class)
            .setParameter("farm", farm).getSingleResult();
        if (calvings != 3) {
            throw new IllegalStateException("Scenario calving source chain is incomplete");
        }
        long negative = em.createQuery("""
            select count(e) from ReproductionEvent e
            where e.cattle.farm=:farm and e.cattle.displayCode='BC-000069'
              and e.type='PREGNANCY_CHECK' and e.result='NOT_PREGNANT'
              and e.linkedEvent.type='BREEDING' and e.eventTime>e.linkedEvent.eventTime
            """, Long.class)
            .setParameter("farm", farm).getSingleResult();
        if (negative < 1) {
            throw new IllegalStateException("Scenario negative check source chain is incomplete");
        }
    }

    private Cattle animal(Farm farm, int index) {
        return em.createQuery("select c from Cattle c where c.farm=:farm and c.displayCode=:code", Cattle.class)
            .setParameter("farm", farm).setParameter("code", ScenarioNames.cattle(index)).getSingleResult();
    }
}
