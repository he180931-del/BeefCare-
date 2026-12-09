package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.domain.*;
import vn.edu.fpt.beefcare.domain.enumeration.FarmRole;
import vn.edu.fpt.beefcare.domain.enumeration.ExitLineStatus;
import vn.edu.fpt.beefcare.domain.enumeration.ProfileFieldGroup;

/** FE-16: a projection of committed source records, never a separate editable event store. */
@Service
public class CattleTimelineService {
    /**
     * One timeline row (A1). {@code canOpen}: the viewer may open the source record (R-16-06; a Technician gets no
     * entry / exit voucher). {@code canCorrect}: the viewer may correct or void it from the timeline, computed with the
     * same permission and herd-status guard as the source command (R-16-07, R-16-08); the source command checks again.
     */
    public record Event(String category,String type,Long sourceId,Instant occurredAt,Instant recordedAt,String recorder,
        String status,boolean corrected,Map<String,Object> values,Map<String,Object> correction,boolean canOpen,boolean canCorrect) {
        Event withAccess(boolean open,boolean correct){return new Event(category,type,sourceId,occurredAt,recordedAt,recorder,status,corrected,values,correction,open,correct);}
    }
    /** Source command permission of each correctable record type (FE-08, FE-09, FE-11, FE-12); health is not corrected here (Q5). */
    private static final Map<String,FarmAction> CORRECT_ACTION=Map.of(
        "GROWTH_ASSESSMENT",FarmAction.MANAGE_GROWTH,"VACCINATION_RECORD",FarmAction.MANAGE_HEALTH,
        "ESTRUS",FarmAction.MANAGE_REPRODUCTION,"BREEDING",FarmAction.MANAGE_REPRODUCTION,"PREGNANCY_CHECK",FarmAction.MANAGE_REPRODUCTION,
        "PREGNANCY_UPDATE",FarmAction.MANAGE_REPRODUCTION,"CALVING_EVENT",FarmAction.MANAGE_REPRODUCTION);
    private static final Set<String> CLOSED=Set.of("VOIDED","VOID","EXCLUDED");
    private final EntityManager em;private final FarmAccessService access;
    public CattleTimelineService(EntityManager em,FarmAccessService access){this.em=em;this.access=access;}
    @Transactional(readOnly=true)
    public List<Event> timeline(Long farmId,Long cattleId,String category,boolean showCorrections){
        FarmContext ctx=access.require(farmId,FarmAction.VIEW_CATTLE);Cattle cattle=em.find(Cattle.class,cattleId);
        if(cattle==null||!farmId.equals(cattle.getFarm().getId()))throw DomainException.notFound(MessageCodes.COM_08);
        ZoneId zone=FarmTimeZones.OFFSET;List<Event> events=new ArrayList<>();
        for(HerdEntry e:rows("select e from HerdEntry e where e.cattle.id=:c",HerdEntry.class,cattleId)){
            Map<String,Object> details=values("source",e.getSource(),"weight",e.getEntryWeightKg(),"basis",e.getWeightBasis());
            if(ctx.role()!=FarmRole.TECHNICIAN){details.put("voucherId",e.getVoucher().getId());details.put("voucherCode",e.getVoucher().getCode());}
            events.add(event("ENTRY_EXIT","HERD_ENTRY",ctx.role()==FarmRole.TECHNICIAN?null:e.getId(),at(e.getEntryDate(),zone),e.getCreatedAt(),e.getVoucher().getCreatedBy().getFullName(),e.getStatus().name(),e.isCorrected(),details));
        }
        for(HerdExit e:rows("select e from HerdExit e where e.cattle.id=:c",HerdExit.class,cattleId)){
            // A draft, pending or removed line is not an event that occurred. The shared CLOSED filter handles voids.
            if(e.getStatus()!=ExitLineStatus.CONFIRMED&&e.getStatus()!=ExitLineStatus.VOIDED)continue;
            HerdExitVoucher voucher=e.getVoucher();
            Map<String,Object> details=values("exitType",voucher.getExitType(),"lossKind",voucher.getLossKind(),"date",voucher.getExitDate(),"reason",e.getStatus()==ExitLineStatus.VOIDED?voucher.getCloseReason():null);
            if(ctx.role()!=FarmRole.TECHNICIAN){details.put("voucherId",e.getVoucher().getId());details.put("voucherCode",e.getVoucher().getCode());}
            events.add(event("ENTRY_EXIT","HERD_EXIT",ctx.role()==FarmRole.TECHNICIAN?null:e.getId(),at(voucher.getExitDate(),zone),voucher.getConfirmedAt(),voucher.getConfirmedBy()==null?null:voucher.getConfirmedBy().getFullName(),e.getStatus().name(),false,details));
        }
        for(PenAssignment p:rows("select p from PenAssignment p where p.cattle.id=:c",PenAssignment.class,cattleId))events.add(event("PEN","PEN_ASSIGNMENT",p.getId(),at(p.getFromDate(),zone),p.getRecordedAt(),p.getMovedBy()==null?null:p.getMovedBy().getFullName(),"VALID",false,values("penId",p.getPen().getId(),"penCode",p.getPen().getCode(),"toDate",p.getToDate(),"reason",p.getReason(),"warningReason",p.getWarningReason())));
        for(CattleQrTag t:rows("select t from CattleQrTag t where t.cattle.id=:c",CattleQrTag.class,cattleId))events.add(event("IDENTIFICATION_QR","QR_ISSUED",t.getId(),t.getIssuedAt(),t.getIssuedAt(),t.getIssuedBy().getFullName(),t.getStatus().name(),false,values("tagCode",t.getTagCode(),"reason",t.getReplacementReason())));
        List<CattleProfileChange> profileChanges=rows("select p from CattleProfileChange p where p.cattle.id=:c",CattleProfileChange.class,cattleId);
        Map<String,String> purposeNames=purposeNames(farmId,profileChanges);
        for(CattleProfileChange p:profileChanges){
            String group = p.getFieldGroup().name();
            String categoryForChange = Set.of("EAR_TAG", "DESCRIPTIVE").contains(group) ? "IDENTIFICATION_QR" : "PURPOSE_STAGE";
            Map<String,Object> details=values("fieldGroup",group,"oldValue",p.getOldValue(),"newValue",p.getNewValue(),"reason",p.getReason());
            // A purpose change stores catalogue ids; SCR-50 #4 shows the old and new purpose names (FE05-INT-06).
            if(p.getFieldGroup()==ProfileFieldGroup.PURPOSE){details.put("oldLabel",purposeNames.get(p.getOldValue()));details.put("newLabel",purposeNames.get(p.getNewValue()));}
            events.add(event(categoryForChange,"PROFILE_CHANGE",p.getId(),at(p.getEffectiveDate(),zone),p.getChangedAt(),p.getChangedBy().getFullName(),"VALID",false,details));
        }
        for(Growth g:rows("select g from Growth g where g.cattle.id=:c",Growth.class,cattleId))events.add(event("GROWTH","GROWTH_ASSESSMENT",g.getId(),g.getObservedAt()==null?at(g.getCheckDate(),zone):g.getObservedAt(),g.getEntryTime(),g.getMeasuredBy()==null?null:g.getMeasuredBy().getFullName(),g.getStatus(),g.isCorrected(),values("weightKg",g.getWeightKg(),"bcs",g.getBcsScore(),"basis",g.getWeightType(),"method",g.getMethod(),"reason",g.getCorrectionReason())));
        for(Vaccination v:rows("select v from Vaccination v where v.cattle.id=:c",Vaccination.class,cattleId)){
            Vaccine vaccine = v.getVaccine();
            events.add(event("VACCINATION","VACCINATION_RECORD",v.getId(),v.getAdministeredAt()==null?at(v.getVaccinationDate(),zone):v.getAdministeredAt(),v.getEntryTime(),v.getVaccinator(),v.getStatus(),Boolean.TRUE.equals(v.getCorrected()),
                values("vaccine",v.getVaccineNameSnapshot()==null&&vaccine!=null?vaccine.getName():v.getVaccineNameSnapshot(),
                    "vaccineId",vaccine==null?null:vaccine.getId(),"batchNo",v.getBatchNo(),"dose",v.getDose(),"source",v.getSource(),
                    "withdrawalDays",v.getWithdrawalDays(),"withdrawalEndDate",v.getWithdrawalEndDate(),"version",v.getVersion(),"route",v.getRoute(),"vaccinator",v.getVaccinator(),
                    "administeredAt",v.getAdministeredAt(),"vaccinationDate",v.getVaccinationDate(),"reason",v.getStatusReason())));
        }
        for(HealthCase h:rows("select h from HealthCase h where h.cattle.id=:c and h.closedDate is not null",HealthCase.class,cattleId)){
            String recorder = em.createQuery("""
                select a.actor.fullName from AuditLog a
                where a.farm.id=:farm and a.targetType='HealthCase' and a.targetId=:id
                and a.action in ('HEALTH_CASE_STATUS', 'HEALTH_CASE_CORRECT')
                order by a.loggedAt desc, a.id desc
                """,String.class).setParameter("farm",farmId).setParameter("id",h.getId()).setMaxResults(1).getResultList().stream().findFirst().orElse(null);
            events.add(event("HEALTH","HEALTH_CASE_CLOSED",h.getId(),at(h.getClosedDate(),zone),h.getClosedAt(),recorder,"VALID",false,
                values("caseCode",h.getCaseCode(),"outcome",h.getOutcome(),"closedDate",h.getClosedDate())));
        }
        for(HealthObservation o:rows("select o from HealthObservation o where o.healthCase.cattle.id=:c",HealthObservation.class,cattleId))events.add(event("HEALTH","HEALTH_OBSERVATION",o.getId(),o.getObservedTime(),o.getEntryTime(),o.getRecorder()==null?null:o.getRecorder().getFullName(),o.getStatus(),Boolean.TRUE.equals(o.getIsCorrected()),values("healthCaseId",o.getHealthCase().getId(),"signs",o.getSignsProgress(),"source",o.getSource(),"reason",o.getStatusReason())));
        List<Treatment> treatments=rows("select t from Treatment t where t.healthCase.cattle.id=:c",Treatment.class,cattleId);
        Map<Long,String> treatmentRecorders=new HashMap<>();
        if(!treatments.isEmpty()){
            // One batch, including actors, for the whole cattle history. Earliest audit wins even when its actor is null.
            for(AuditLog audit:em.createQuery("""
                select a from AuditLog a left join fetch a.actor
                where a.farm.id=:farm and a.targetType='Treatment' and a.action='HEALTH_TREATMENT' and a.targetId in :ids
                order by a.loggedAt asc, a.id asc
                """,AuditLog.class).setParameter("farm",farmId).setParameter("ids",treatments.stream().map(Treatment::getId).toList()).getResultList()){
                if(!treatmentRecorders.containsKey(audit.getTargetId()))treatmentRecorders.put(audit.getTargetId(),audit.getActor()==null?null:audit.getActor().getFullName());
            }
        }
        for(Treatment t:treatments)events.add(event("HEALTH","TREATMENT",t.getId(),t.getTreatmentTime(),t.getEntryTime(),treatmentRecorders.get(t.getId()),t.getStatus(),Boolean.TRUE.equals(t.getIsCorrected()),values("healthCaseId",t.getHealthCase().getId(),"medicine",t.getMedicineNameSnapshot()==null&&t.getMedicine()!=null?t.getMedicine().getName():t.getMedicineNameSnapshot(),"dose",t.getDose(),"route",t.getRoute(),"courseDays",t.getCourseDays(),"withdrawalEndDate",t.getWithdrawalEndDate(),"reason",t.getStatusReason())));
        for(ReproductionEvent r:rows("select r from ReproductionEvent r where r.cattle.id=:c",ReproductionEvent.class,cattleId))events.add(event("REPRODUCTION",r.getType(),r.getId(),r.getEventTime(),r.getRecordedAt(),r.getRecordedBy()==null?null:r.getRecordedBy().getFullName(),r.getStatus(),Boolean.TRUE.equals(r.getCorrected()),
            values("method",r.getMethod(),"result",r.getResult(),"source",r.getSource(),"description",r.getDescription(),"reason",r.getStatusReason(),
                "version",r.getVersion(),"observer",r.getObserver(),"performedBy",r.getPerformedBy(),"examiner",r.getExaminer())));
        for(PregnancyUpdate p:rows("select p from PregnancyUpdate p where p.episode.cattle.id=:c",PregnancyUpdate.class,cattleId))events.add(event("REPRODUCTION","PREGNANCY_UPDATE",p.getId(),p.getOccurredTime(),p.getRecordedAt(),p.getRecordedBy()==null?null:p.getRecordedBy().getFullName(),p.getStatus(),Boolean.TRUE.equals(p.getCorrected()),
            values("type",p.getType(),"details",p.getDetails(),"episodeId",p.getEpisode().getId(),"version",p.getVersion(),"reason",p.getStatusReason())));
        for(CalvingEvent c:rows("select c from CalvingEvent c where c.dam.id=:c",CalvingEvent.class,cattleId))events.add(event("REPRODUCTION","CALVING_EVENT",c.getId(),c.getBirthTime(),c.getRecordedAt(),c.getRecordedBy()==null?null:c.getRecordedBy().getFullName(),c.getStatus(),Boolean.TRUE.equals(c.getCorrected()),
            values("course",c.getCourse(),"damCondition",c.getDamCondition(),"retainedPlacenta",c.getRetainedPlacenta(),
                "version",c.getVersion(),"source",c.getSource(),"attendant",c.getAttendant(),"reason",c.getStatusReason())));
        List<Event> selected=events.stream().filter(e->category==null||category.isBlank()||"ALL".equals(category)||category.equals(e.category()))
            .filter(e->showCorrections||!CLOSED.contains(Objects.toString(e.status(),"VALID"))).toList();
        if(showCorrections){List<Event> withRevisions=new ArrayList<>(selected);
            for(Event e:selected){if(e.sourceId()==null)continue;
                for(RecordRevision revision:em.createQuery("select r from RecordRevision r where r.farm.id=:f and r.sourceId=:id and r.sourceType=:type order by r.changedAt",RecordRevision.class).setParameter("f",farmId).setParameter("id",e.sourceId()).setParameter("type",revisionType(e)).getResultList()){
                    Map<String,Object> original=new LinkedHashMap<>();
                    Object parsed=JsonSupport.fromJson(revision.getBeforeSnapshot(),Object.class);
                    if(parsed instanceof Map<?,?> snapshot)snapshot.forEach((key,value)->original.put(String.valueOf(key),value));
                    withRevisions.add(new Event(e.category(),"REVISION",revision.getId(),originalOccurredAt(e.type(),original,e.occurredAt()),revision.getChangedAt(),revision.getActor()==null?null:revision.getActor().getFullName(),revision.getAction(),true,values("original",original),values("reason",revision.getReason(),"sourceType",e.type(),"sourceId",e.sourceId()),false,false));
                }
            }selected=withRevisions;
        }
        boolean active=cattle.getHerdStatus()==vn.edu.fpt.beefcare.domain.enumeration.HerdStatus.ACTIVE;
        return selected.stream().map(e->e.withAccess(canOpen(e,ctx),canCorrect(e,ctx,active))).sorted(Comparator.comparing(Event::occurredAt,Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(Event::recordedAt,Comparator.nullsLast(Comparator.reverseOrder()))).toList();
    }
    private static boolean canOpen(Event e,FarmContext ctx){
        if("REVISION".equals(e.type()))return false;
        return !(ctx.role()==FarmRole.TECHNICIAN&&"ENTRY_EXIT".equals(e.category()));
    }
    private static boolean canCorrect(Event e,FarmContext ctx,boolean activeCattle){
        FarmAction action=CORRECT_ACTION.get(e.type());
        return action!=null&&activeCattle&&e.sourceId()!=null&&!CLOSED.contains(Objects.toString(e.status(),"VALID"))&&action.allows(ctx.role());
    }
    /** Catalogue names of the purpose ids in the purpose changes, in one query (the farm's own catalogue only). */
    private Map<String,String> purposeNames(Long farmId,List<CattleProfileChange> changes){
        Set<Long> ids=new HashSet<>();
        for(CattleProfileChange p:changes){
            if(p.getFieldGroup()!=ProfileFieldGroup.PURPOSE)continue;
            for(String value:new String[]{p.getOldValue(),p.getNewValue()})if(value!=null&&value.matches("\\d{1,18}"))ids.add(Long.valueOf(value));
        }
        Map<String,String> names=new HashMap<>();
        if(ids.isEmpty())return names;
        for(ProductionPurpose purpose:em.createQuery("select p from ProductionPurpose p where p.farm.id=:farm and p.id in :ids",ProductionPurpose.class).setParameter("farm",farmId).setParameter("ids",ids).getResultList())names.put(purpose.getId().toString(),purpose.getName());
        return names;
    }
    private <T> List<T> rows(String jpql,Class<T> type,Long cattle){return em.createQuery(jpql,type).setParameter("c",cattle).getResultList();}
    /** Snapshot keys come from the source command, not the current projection. Dates start at midnight UTC+7. */
    static Instant originalOccurredAt(String sourceType,Map<String,Object> snapshot,Instant fallback){
        List<Object> candidates=new ArrayList<>();
        switch(sourceType){
            case "VACCINATION_RECORD" -> {candidates.add(snapshot.get("administeredAt"));candidates.add(snapshot.get("vaccinationDate"));}
            case "HEALTH_OBSERVATION" -> candidates.add(snapshot.get("observedAt"));
            case "TREATMENT" -> candidates.add(snapshot.get("administeredAt"));
            case "ESTRUS","BREEDING","PREGNANCY_CHECK" -> candidates.add(snapshot.get("eventTime"));
            case "PREGNANCY_UPDATE" -> candidates.add(snapshot.get("occurredTime"));
            case "CALVING_EVENT" -> candidates.add(snapshot.get("birthTime"));
            case "GROWTH_ASSESSMENT" -> candidates.add(snapshot.get("measuredAt"));
            case "HERD_ENTRY" -> {candidates.add(snapshot.get("entryDate"));if(snapshot.get("voucher") instanceof Map<?,?> voucher)candidates.add(voucher.get("entryDate"));}
            // Current voucher-level exit snapshots have no event time; preserve the source fallback.
            default -> {}
        }
        for(Object value:candidates){
            if(value==null)continue;
            String text=value.toString();
            try{return Instant.parse(text);}catch(java.time.format.DateTimeParseException ignored){
                try{return LocalDate.parse(text).atStartOfDay(FarmTimeZones.OFFSET).toInstant();}catch(java.time.format.DateTimeParseException invalid){/* Try the next available key. */}
            }
        }
        return fallback;
    }
    private String revisionType(Event e) {
        if("REPRODUCTION".equals(e.category())&&!Set.of("PREGNANCY_UPDATE","CALVING_EVENT").contains(e.type()))return "ReproductionEvent";
        return switch(e.type()) {
            case "HERD_ENTRY" -> "HerdEntry";
            case "HERD_EXIT" -> "HerdExit";
            case "VACCINATION_RECORD" -> "Vaccination";
            case "HEALTH_OBSERVATION" -> "HealthObservation";
            case "TREATMENT" -> "Treatment";
            case "PREGNANCY_UPDATE" -> "PregnancyUpdate";
            case "CALVING_EVENT" -> "CalvingEvent";
            default -> e.type();
        };
    }
    private Event event(String category,String type,Long id,Instant occurred,Instant recorded,String recorder,String status,boolean corrected,Map<String,Object> values){return new Event(category,type,id,occurred,recorded,recorder,status,corrected,values,null,false,false);}
    private Instant at(LocalDate date,ZoneId zone){return date==null?null:date.atStartOfDay(zone).toInstant();}
    private Map<String,Object> values(Object... pairs){Map<String,Object> map=new LinkedHashMap<>();for(int i=0;i<pairs.length;i+=2)map.put(pairs[i].toString(),pairs[i+1]);return map;}
}
