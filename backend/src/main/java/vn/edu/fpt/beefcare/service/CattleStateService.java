package vn.edu.fpt.beefcare.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.FarmParameterVersion;

/** Shared read-only derivation of care, withdrawal, and reproductive indicators (GBR-45/46/54/55). */
@Service
public class CattleStateService {

    @PersistenceContext
    private EntityManager em;

    private final FarmClock clock;
    private final ObjectMapper json;

    public CattleStateService(FarmClock clock, ObjectMapper json) {
        this.clock = clock;
        this.json = json;
    }

    /** API intended for cattle/profile/timeline and report projections; never persists derived status. */
    @Transactional(readOnly = true)
    public Map<String, Object> state(Cattle cattle) {
        Map<String, Object> result = new LinkedHashMap<>();
        Long cattleId = cattle.getId();
        Long farmId = cattle.getFarm().getId();
        Long validCases = em.createQuery("select count(h) from HealthCase h where h.cattle.id=:id and upper(h.status) in ('OPEN','CHRONIC')", Long.class)
            .setParameter("id", cattleId).getSingleResult();
        Long treatedCases = em.createQuery("select count(distinct h.id) from HealthCase h join Treatment t on t.healthCase.id=h.id where h.cattle.id=:id and upper(h.status)='OPEN' and (t.status is null or upper(t.status)='VALID')", Long.class)
            .setParameter("id", cattleId).getSingleResult();
        result.put("healthState", treatedCases > 0 ? "UNDER_TREATMENT" : validCases > 0 ? "MONITORING" : "HEALTHY");
        ZoneId farmZone = clock.zone();
        LocalDate today = clock.now().atZone(farmZone).toLocalDate();
        LocalDate withdrawal = em.createQuery("select max(t.withdrawalEndDate) from Treatment t where t.healthCase.cattle.id=:id and (t.status is null or upper(t.status)='VALID')", LocalDate.class)
            .setParameter("id", cattleId).getSingleResult();
        LocalDate vaccinationWithdrawal = em.createQuery("select max(v.withdrawalEndDate) from Vaccination v where v.cattle.id=:id and (v.source is null or upper(v.source)<>'HISTORICAL') and upper(v.status)='VALID'", LocalDate.class)
            .setParameter("id", cattleId).getSingleResult();
        if (vaccinationWithdrawal != null && (withdrawal == null || vaccinationWithdrawal.isAfter(withdrawal))) withdrawal = vaccinationWithdrawal;
        result.put("withdrawalEndDate", withdrawal != null && withdrawal.isBefore(today) ? null : withdrawal);
        Long contagious = em.createQuery("select count(h) from HealthCase h where h.cattle.id=:id and upper(h.status) in ('OPEN','CHRONIC') and h.isSuspectedContagious=true", Long.class)
            .setParameter("id", cattleId).getSingleResult();
        result.put("suspectedContagious", contagious > 0);
        result.put("vaccinationOverdue", overdueDoses(cattleId, today));

        List<?> pregnancy = em.createQuery("select p from PregnancyEpisode p where p.cattle.id=:id and upper(p.status)='OPEN' order by p.id desc", vn.edu.fpt.beefcare.domain.PregnancyEpisode.class)
            .setParameter("id", cattleId).setMaxResults(1).getResultList();
        LocalDate expectedCalvingDate = pregnancy.isEmpty() ? null : ((vn.edu.fpt.beefcare.domain.PregnancyEpisode) pregnancy.get(0)).getExpectedCalvingDate();
        String expectedBasis = pregnancy.isEmpty() ? null : ((vn.edu.fpt.beefcare.domain.PregnancyEpisode) pregnancy.get(0)).getExpectedBasis();
        if (pregnancy.isEmpty()) {
            List<vn.edu.fpt.beefcare.domain.ReproductionEvent> latest = em.createQuery(
                "select e from ReproductionEvent e where e.cattle.id=:id and upper(e.status)='VALID' order by e.eventTime desc,e.id desc",
                vn.edu.fpt.beefcare.domain.ReproductionEvent.class
            ).setParameter("id", cattleId).setMaxResults(1).getResultList();
            Instant lastCalvingAt = em.createQuery("select max(c.birthTime) from CalvingEvent c where c.dam.id=:id and upper(c.status)='VALID'",Instant.class)
                .setParameter("id",cattleId).getSingleResult();
            Instant lastLossAt = em.createQuery("select max(u.occurredTime) from PregnancyUpdate u where u.episode.cattle.id=:id and upper(u.status)='VALID' and upper(u.type)='LOSS'",Instant.class)
                .setParameter("id",cattleId).getSingleResult();
            if (!latest.isEmpty()) {
                var event = latest.get(0);
                var expectedSource = "BREEDING".equalsIgnoreCase(event.getType()) ? event
                    : "PREGNANCY_CHECK".equalsIgnoreCase(event.getType()) && "INCONCLUSIVE".equalsIgnoreCase(event.getResult())
                        && event.getLinkedEvent() != null && "BREEDING".equalsIgnoreCase(event.getLinkedEvent().getType())
                        ? event.getLinkedEvent() : null;
                boolean superseded = (lastCalvingAt != null && !event.getEventTime().isAfter(lastCalvingAt))
                    || (lastLossAt != null && !event.getEventTime().isAfter(lastLossAt));
                if (expectedSource != null && !superseded) {
                    expectedCalvingDate = expectedSource.getTentativeExpectedCalvingDate();
                    expectedBasis = expectedCalvingDate == null ? null : "TENTATIVE";
                }
            }
        }
        String reproductiveStatus = reproductiveStatus(cattle, pregnancy.isEmpty() ? null : (vn.edu.fpt.beefcare.domain.PregnancyEpisode) pregnancy.get(0), today);
        result.put("reproductiveStatus", reproductiveStatus);
        result.put("expectedCalvingDate", expectedCalvingDate);
        result.put("expectedBasis", expectedBasis);

        List<String> failures = new ArrayList<>();
        boolean applicable = reproductiveStatus != null && !"NOT_APPLICABLE".equals(reproductiveStatus);
        if (applicable && List.of("AWAITING_BREEDING", "IN_ESTRUS", "POST_CALVING").contains(reproductiveStatus)) {
            for (BreedingCriterion c : breedingCriteria(cattle, today)) if (!c.met()) failures.add(c.name());
            result.put("breedingEligible", failures.isEmpty());
        } else {
            result.put("breedingEligible", null);
        }
        result.put("failedBreedingConditions", failures);
        return result;
    }

    /**
     * Batch version of {@link #state(Cattle)} for list projections: computes the exact same derived fields
     * using a fixed number of set-based queries instead of per-cattle queries.
     */
    @Transactional(readOnly = true)
    public Map<Long, Map<String, Object>> states(Long farmId, Collection<Cattle> cattle) {
        if (cattle == null || cattle.isEmpty()) {
            return Map.of();
        }
        Set<Long> ids = cattle.stream().map(Cattle::getId).collect(Collectors.toSet());
        ZoneId farmZone = clock.zone();
        Instant now = clock.now();
        LocalDate today = now.atZone(farmZone).toLocalDate();

        Map<Long, Long> validCasesByCattle = new HashMap<>();
        Map<Long, Long> openCasesByCattle = new HashMap<>();
        Map<Long, Long> contagiousByCattle = new HashMap<>();
        for (Object[] row : em
            .createQuery(
                "select h.cattle.id, count(h), " +
                "sum(case when upper(h.status)='OPEN' then 1L else 0L end), " +
                "sum(case when h.isSuspectedContagious=true then 1L else 0L end) " +
                "from HealthCase h where h.cattle.id in :ids and upper(h.status) in ('OPEN','CHRONIC') group by h.cattle.id",
                Object[].class
            )
            .setParameter("ids", ids)
            .getResultList()) {
            Long id = (Long) row[0];
            validCasesByCattle.put(id, ((Number) row[1]).longValue());
            openCasesByCattle.put(id, row[2] == null ? 0L : ((Number) row[2]).longValue());
            contagiousByCattle.put(id, row[3] == null ? 0L : ((Number) row[3]).longValue());
        }

        Map<Long, Long> treatedCasesByCattle = new HashMap<>();
        for (Object[] row : em
            .createQuery(
                "select h.cattle.id, count(distinct h.id) from HealthCase h join Treatment t on t.healthCase.id=h.id " +
                "where h.cattle.id in :ids and upper(h.status)='OPEN' and (t.status is null or upper(t.status)='VALID') group by h.cattle.id",
                Object[].class
            )
            .setParameter("ids", ids)
            .getResultList()) {
            treatedCasesByCattle.put((Long) row[0], ((Number) row[1]).longValue());
        }

        Map<Long, LocalDate> withdrawalByCattle = new HashMap<>();
        for (Object[] row : em
            .createQuery(
                "select t.healthCase.cattle.id, max(t.withdrawalEndDate) from Treatment t " +
                "where t.healthCase.cattle.id in :ids and (t.status is null or upper(t.status)='VALID') group by t.healthCase.cattle.id",
                Object[].class
            )
            .setParameter("ids", ids)
            .getResultList()) {
            if (row[1] != null) {
                withdrawalByCattle.put((Long) row[0], (LocalDate) row[1]);
            }
        }
        for (Object[] row : em
            .createQuery(
                "select v.cattle.id, max(v.withdrawalEndDate) from Vaccination v " +
                "where v.cattle.id in :ids and (v.source is null or upper(v.source)<>'HISTORICAL') and upper(v.status)='VALID' group by v.cattle.id",
                Object[].class
            )
            .setParameter("ids", ids)
            .getResultList()) {
            if (row[1] != null) {
                withdrawalByCattle.merge((Long) row[0], (LocalDate) row[1], (a, b) -> a.isAfter(b) ? a : b);
            }
        }

        Map<Long, Integer> overdueDosesByCattle = new HashMap<>();
        for (Object[] row : em
            .createQuery(
                "select d.cattle.id, count(d) from ScheduledDose d where d.cattle.id in :ids and upper(d.status)='PLANNED' " +
                "and upper(d.schedule.status)='ACTIVE' and d.dueDate<:today group by d.cattle.id",
                Object[].class
            )
            .setParameter("ids", ids)
            .setParameter("today", today)
            .getResultList()) {
            overdueDosesByCattle.put((Long) row[0], ((Number) row[1]).intValue());
        }

        Map<Long, Object[]> openPregnancyByCattle = new HashMap<>();
        for (Object[] row : em
            .createQuery(
                "select p.cattle.id, p.expectedCalvingDate, p.expectedBasis from PregnancyEpisode p " +
                "where p.cattle.id in :ids and upper(p.status)='OPEN' order by p.cattle.id, p.id desc",
                Object[].class
            )
            .setParameter("ids", ids)
            .getResultList()) {
            openPregnancyByCattle.putIfAbsent((Long) row[0], row);
        }

        Set<Long> nonPregnantIds = ids.stream().filter(id -> !openPregnancyByCattle.containsKey(id)).collect(Collectors.toSet());
        Map<Long, Object[]> latestEventByCattle = new HashMap<>();
        Map<Long, Instant> lastCalvingByCattle = new HashMap<>();
        Map<Long, Instant> lastLossByCattle = new HashMap<>();
        if (!nonPregnantIds.isEmpty()) {
            for (Object[] row : em
                .createQuery(
                    "select e.cattle.id, e.type, e.result, e.eventTime, e.tentativeExpectedCalvingDate, le.type, le.tentativeExpectedCalvingDate " +
                    "from ReproductionEvent e left join e.linkedEvent le where e.cattle.id in :ids and upper(e.status)='VALID' " +
                    "order by e.cattle.id, e.eventTime desc, e.id desc",
                    Object[].class
                )
                .setParameter("ids", nonPregnantIds)
                .getResultList()) {
                latestEventByCattle.putIfAbsent((Long) row[0], row);
            }
            for (Object[] row : em
                .createQuery(
                    "select c.dam.id, max(c.birthTime) from CalvingEvent c where c.dam.id in :ids and upper(c.status)='VALID' group by c.dam.id",
                    Object[].class
                )
                .setParameter("ids", nonPregnantIds)
                .getResultList()) {
                if (row[1] != null) {
                    lastCalvingByCattle.put((Long) row[0], (Instant) row[1]);
                }
            }
            for (Object[] row : em
                .createQuery(
                    "select u.episode.cattle.id, max(u.occurredTime) from PregnancyUpdate u " +
                    "where u.episode.cattle.id in :ids and upper(u.status)='VALID' and upper(u.type)='LOSS' group by u.episode.cattle.id",
                    Object[].class
                )
                .setParameter("ids", nonPregnantIds)
                .getResultList()) {
                if (row[1] != null) {
                    lastLossByCattle.put((Long) row[0], (Instant) row[1]);
                }
            }
        }

        Map<String, Object> params = effectiveParameters(farmId, today);
        Integer minAge = integer(params, "MIN_BREEDING_AGE_MONTHS", "minimumBreedingAgeMonths", "minimum_breeding_age_months", "breedingMinimumAgeMonths");
        BigDecimal minWeight = decimal(params, "MIN_BREEDING_WEIGHT_KG", "minimumBreedingWeightKg", "minimum_breeding_weight_kg", "breedingMinimumWeightKg");
        Integer postpartumParam = integer(params, "POST_CALVING_DAYS", "postpartumIntervalDays", "postpartum_interval_days");
        int postpartumDays = postpartumParam == null ? 45 : postpartumParam;

        Map<Long, String> reproStatusByCattle = new HashMap<>(cattle.size());
        Set<Long> eligibilityCheckIds = new java.util.HashSet<>();
        Instant estrusCutoff = now.minusSeconds(86400);
        Instant postpartumCutoff = today.minusDays(postpartumDays).atStartOfDay(farmZone).toInstant();

        for (Cattle animal : cattle) {
            Long id = animal.getId();
            String status = batchReproductiveStatus(
                animal,
                openPregnancyByCattle.containsKey(id),
                latestEventByCattle.get(id),
                lastCalvingByCattle.get(id),
                lastLossByCattle.get(id),
                estrusCutoff,
                postpartumCutoff
            );
            reproStatusByCattle.put(id, status);
            if ("AWAITING_BREEDING".equals(status) || "IN_ESTRUS".equals(status) || "POST_CALVING".equals(status)) {
                eligibilityCheckIds.add(id);
            }
        }

        Map<Long, BigDecimal> latestValidWeightByCattle = new HashMap<>();
        if (!eligibilityCheckIds.isEmpty()) {
            for (Object[] row : em
                .createQuery(
                    "select g.cattle.id, g.weightKg from Growth g where g.cattle.id in :ids and upper(g.status)='VALID' " +
                    "and g.weightKg is not null order by g.cattle.id, g.checkDate desc, g.id desc",
                    Object[].class
                )
                .setParameter("ids", eligibilityCheckIds)
                .getResultList()) {
                latestValidWeightByCattle.putIfAbsent((Long) row[0], (BigDecimal) row[1]);
            }
        }

        Map<Long, Map<String, Object>> results = new HashMap<>(cattle.size());
        for (Cattle animal : cattle) {
            Long id = animal.getId();
            Map<String, Object> row = new LinkedHashMap<>();
            long validCases = validCasesByCattle.getOrDefault(id, 0L);
            long treatedCases = treatedCasesByCattle.getOrDefault(id, 0L);
            row.put("healthState", treatedCases > 0 ? "UNDER_TREATMENT" : validCases > 0 ? "MONITORING" : "HEALTHY");
            LocalDate withdrawal = withdrawalByCattle.get(id);
            row.put("withdrawalEndDate", withdrawal != null && withdrawal.isBefore(today) ? null : withdrawal);
            row.put("suspectedContagious", contagiousByCattle.getOrDefault(id, 0L) > 0L);
            row.put("vaccinationOverdue", overdueDosesByCattle.getOrDefault(id, 0));

            Object[] openPreg = openPregnancyByCattle.get(id);
            LocalDate expectedCalvingDate = openPreg == null ? null : (LocalDate) openPreg[1];
            String expectedBasis = openPreg == null ? null : (String) openPreg[2];
            if (openPreg == null) {
                Object[] latestEvent = latestEventByCattle.get(id);
                if (latestEvent != null) {
                    String eventType = (String) latestEvent[1];
                    String eventResult = (String) latestEvent[2];
                    Instant eventTime = (Instant) latestEvent[3];
                    LocalDate tentative = null;
                    if ("BREEDING".equalsIgnoreCase(eventType)) {
                        tentative = (LocalDate) latestEvent[4];
                    } else if ("PREGNANCY_CHECK".equalsIgnoreCase(eventType)
                        && "INCONCLUSIVE".equalsIgnoreCase(eventResult)
                        && "BREEDING".equalsIgnoreCase((String) latestEvent[5])) {
                        tentative = (LocalDate) latestEvent[6];
                    }
                    Instant lastCalvingAt = lastCalvingByCattle.get(id);
                    Instant lastLossAt = lastLossByCattle.get(id);
                    boolean superseded = (lastCalvingAt != null && !eventTime.isAfter(lastCalvingAt))
                        || (lastLossAt != null && !eventTime.isAfter(lastLossAt));
                    if (tentative != null && !superseded) {
                        expectedCalvingDate = tentative;
                        expectedBasis = "TENTATIVE";
                    }
                }
            }
            String reproductiveStatus = reproStatusByCattle.get(id);
            row.put("reproductiveStatus", reproductiveStatus);
            row.put("expectedCalvingDate", expectedCalvingDate);
            row.put("expectedBasis", expectedBasis);

            List<String> failures = new ArrayList<>();
            if (eligibilityCheckIds.contains(id)) {
                boolean ageMet = minAge == null || (animal.getBirthDate() != null && !animal.getBirthDate().plusMonths(minAge).isAfter(today));
                if (!ageMet) failures.add("MINIMUM_AGE");
                BigDecimal weight = latestValidWeightByCattle.get(id);
                boolean weightMet = weight != null && (minWeight == null || weight.compareTo(minWeight) >= 0);
                if (!weightMet) failures.add("MINIMUM_WEIGHT");
                if (openCasesByCattle.getOrDefault(id, 0L) > 0L) failures.add("OPEN_HEALTH_CASE");
                Instant lastCalving = lastCalvingByCattle.get(id);
                if (lastCalving != null) {
                    long days = java.time.temporal.ChronoUnit.DAYS.between(clock.toFarmDate(lastCalving), today);
                    if (days < postpartumDays) failures.add("POSTPARTUM_INTERVAL");
                }
                row.put("breedingEligible", failures.isEmpty());
            } else {
                row.put("breedingEligible", null);
            }
            row.put("failedBreedingConditions", failures);
            results.put(id, row);
        }
        return results;
    }

    private String batchReproductiveStatus(
        Cattle cattle,
        boolean hasOpenPregnancy,
        Object[] latestEvent,
        Instant calvingAt,
        Instant lastLossAt,
        Instant estrusCutoff,
        Instant postpartumCutoff
    ) {
        if (hasOpenPregnancy) return "PREGNANT";
        if (cattle.getSex() == null || !"FEMALE".equalsIgnoreCase(cattle.getSex().name())) return "NOT_APPLICABLE";
        if (cattle.getLifeStage() == null || !("YOUNG_STOCK".equals(cattle.getLifeStage().name()) || "ADULT".equals(cattle.getLifeStage().name()))) return "NOT_APPLICABLE";
        if (cattle.getPurpose() == null || cattle.getPurpose().getPurposeType() == null || !("BREEDING".equals(cattle.getPurpose().getPurposeType().name()) || "UNDECIDED".equals(cattle.getPurpose().getPurposeType().name()))) return "NOT_APPLICABLE";
        Instant eventAt = latestEvent == null ? null : (Instant) latestEvent[3];
        Instant last = latest(eventAt, calvingAt, lastLossAt);
        if (last == null) return "AWAITING_BREEDING";
        if (lastLossAt != null && last.equals(lastLossAt)) return "AWAITING_BREEDING";
        if (calvingAt != null && last.equals(calvingAt)) {
            return !calvingAt.isBefore(postpartumCutoff) ? "POST_CALVING" : "AWAITING_BREEDING";
        }
        if (latestEvent != null && last.equals(eventAt)) {
            String type = latestEvent[1] == null ? "" : ((String) latestEvent[1]).toUpperCase();
            if ("ESTRUS".equals(type) && eventAt.isAfter(estrusCutoff)) return "IN_ESTRUS";
            if ("BREEDING".equals(type)) return "BRED";
            if ("PREGNANCY_CHECK".equals(type) && "INCONCLUSIVE".equalsIgnoreCase((String) latestEvent[2])) return "BRED";
        }
        return "AWAITING_BREEDING";
    }

    /**
     * SCR-19 #21: số mũi tiêm quá hạn của một con bò – mũi còn chờ tiêm (PLANNED) của lịch đang chạy (ACTIVE)
     * và đã qua ngày dự kiến. Mũi đã tiêm hoặc đã hủy không tính; không còn trạng thái hoãn (D46).
     */
    private int overdueDoses(Long cattleId, LocalDate today) {
        Long count = em
            .createQuery(
                "select count(d) from ScheduledDose d where d.cattle.id=:id and upper(d.status)='PLANNED' " +
                "and upper(d.schedule.status)='ACTIVE' and d.dueDate<:today",
                Long.class
            )
            .setParameter("id", cattleId)
            .setParameter("today", today)
            .getSingleResult();
        return count.intValue();
    }

    /** Value of the MINIMUM_WEIGHT criterion when the cattle has no VALID weighing yet. */
    public static final String NO_WEIGHING = "Chưa có lần cân";

    /** One GBR-55 criterion: {@code required} is null when the farm parameter is not configured. */
    public record BreedingCriterion(String name, String required, String value, boolean met) {}

    /** GBR-55 breeding eligibility criteria (recommendation only): minimum age, minimum weight (latest VALID weight), no OPEN case. */
    @Transactional(readOnly = true)
    public List<BreedingCriterion> breedingCriteria(Cattle cattle, LocalDate today) {
        Long cattleId = cattle.getId();
        Map<String, Object> params = effectiveParameters(cattle.getFarm().getId(), today);
        Integer minAge = integer(params, "MIN_BREEDING_AGE_MONTHS", "minimumBreedingAgeMonths", "minimum_breeding_age_months", "breedingMinimumAgeMonths");
        BigDecimal minWeight = decimal(params, "MIN_BREEDING_WEIGHT_KG", "minimumBreedingWeightKg", "minimum_breeding_weight_kg", "breedingMinimumWeightKg");
        List<BreedingCriterion> criteria = new ArrayList<>();
        Long ageMonths = cattle.getBirthDate() == null ? null : java.time.temporal.ChronoUnit.MONTHS.between(cattle.getBirthDate(), today);
        boolean ageMet = minAge == null || (cattle.getBirthDate() != null && !cattle.getBirthDate().plusMonths(minAge).isAfter(today));
        criteria.add(new BreedingCriterion("MINIMUM_AGE", minAge == null ? null : String.valueOf(minAge), ageMonths == null ? null : String.valueOf(ageMonths), ageMet));
        BigDecimal weight = em.createQuery("select g.weightKg from Growth g where g.cattle.id=:id and upper(g.status)='VALID' and g.weightKg is not null order by g.checkDate desc, g.id desc", BigDecimal.class)
            .setParameter("id", cattleId).setMaxResults(1).getResultStream().findFirst().orElse(null);
        // Chỉ bản ghi cân VALID (GBR-39) tính là lần cân. D92: "Cân lúc nhập" là một bản ghi cân VALID nên cũng tính
        // (thay chốt 15/11/2026 "cân lúc nhập đàn không tính").
        // Chưa có lần cân → tiêu chí không đạt với giá trị "Chưa có lần cân".
        boolean weightMet = weight != null && (minWeight == null || weight.compareTo(minWeight) >= 0);
        criteria.add(new BreedingCriterion("MINIMUM_WEIGHT", minWeight == null ? null : minWeight.stripTrailingZeros().toPlainString(),
            weight == null ? NO_WEIGHING : weight.stripTrailingZeros().toPlainString(), weightMet));
        Long openCases = em.createQuery("select count(h) from HealthCase h where h.cattle.id=:id and upper(h.status)='OPEN'", Long.class).setParameter("id", cattleId).getSingleResult();
        criteria.add(new BreedingCriterion("OPEN_HEALTH_CASE", "0", String.valueOf(openCases), openCases == 0)); // met = no OPEN case
        // D67: bò đã từng đẻ – cảnh báo khi chưa đủ số ngày hồi phục sau đẻ (tham số "Sau sinh", mặc định 45 ngày).
        Instant lastCalving = em.createQuery("select max(c.birthTime) from CalvingEvent c where c.dam.id=:id and upper(c.status)='VALID'", Instant.class)
            .setParameter("id", cattleId).getSingleResult();
        if (lastCalving != null) {
            int minDays = effectiveInt(cattle.getFarm().getId(), today, 45, "POST_CALVING_DAYS", "postpartumIntervalDays", "postpartum_interval_days");
            long days = java.time.temporal.ChronoUnit.DAYS.between(clock.toFarmDate(lastCalving), today);
            criteria.add(new BreedingCriterion("POSTPARTUM_INTERVAL", String.valueOf(minDays), String.valueOf(days), days >= minDays));
        }
        return criteria;
    }

    /** The farm parameter values effective on {@code date} (empty when the farm has no parameter version). */
    @Transactional(readOnly = true)
    public Map<String, Object> parameters(Long farmId, LocalDate date) {
        return effectiveParameters(farmId, date);
    }

    private String reproductiveStatus(Cattle cattle, vn.edu.fpt.beefcare.domain.PregnancyEpisode open, LocalDate today) {
        if (open != null) return "PREGNANT";
        if (cattle.getSex() == null || !"FEMALE".equalsIgnoreCase(cattle.getSex().name())) return "NOT_APPLICABLE";
        if (cattle.getLifeStage() == null || !("YOUNG_STOCK".equals(cattle.getLifeStage().name()) || "ADULT".equals(cattle.getLifeStage().name()))) return "NOT_APPLICABLE";
        if (cattle.getPurpose() == null || cattle.getPurpose().getPurposeType() == null || !("BREEDING".equals(cattle.getPurpose().getPurposeType().name()) || "UNDECIDED".equals(cattle.getPurpose().getPurposeType().name()))) return "NOT_APPLICABLE";
        List<?> events = em.createQuery("select e from ReproductionEvent e where e.cattle.id=:id and upper(e.status)='VALID' order by e.eventTime desc, e.id desc", vn.edu.fpt.beefcare.domain.ReproductionEvent.class)
            .setParameter("id", cattle.getId()).setMaxResults(1).getResultList();
        var event = events.isEmpty() ? null : (vn.edu.fpt.beefcare.domain.ReproductionEvent) events.get(0);
        var calving = em.createQuery("select c from CalvingEvent c where c.dam.id=:id and upper(c.status)='VALID' order by c.birthTime desc,c.id desc",vn.edu.fpt.beefcare.domain.CalvingEvent.class)
            .setParameter("id",cattle.getId()).setMaxResults(1).getResultStream().findFirst().orElse(null);
        Instant lastLossAt = em.createQuery("select max(u.occurredTime) from PregnancyUpdate u where u.episode.cattle.id=:id and upper(u.status)='VALID' and upper(u.type)='LOSS'",Instant.class)
            .setParameter("id",cattle.getId()).getSingleResult();
        Instant eventAt=event==null?null:event.getEventTime();
        Instant calvingAt=calving==null?null:calving.getBirthTime();
        Instant last=latest(eventAt,calvingAt,lastLossAt);
        if(last==null)return "AWAITING_BREEDING";
        if(lastLossAt!=null&&last.equals(lastLossAt))return "AWAITING_BREEDING";
        if(calvingAt!=null&&last.equals(calvingAt)){
            int days=effectiveInt(cattle.getFarm().getId(),today,45,"POST_CALVING_DAYS","postpartumIntervalDays","postpartum_interval_days");
            return !calvingAt.isBefore(today.minusDays(days).atStartOfDay(clock.zone()).toInstant())?"POST_CALVING":"AWAITING_BREEDING";
        }
        if(event!=null&&last.equals(eventAt)){
            String type=event.getType()==null?"":event.getType().toUpperCase();
            if ("ESTRUS".equals(type) && eventAt.isAfter(clock.now().minusSeconds(86400))) return "IN_ESTRUS";
            if("BREEDING".equals(type))return "BRED";
            if("PREGNANCY_CHECK".equals(type)&&"INCONCLUSIVE".equalsIgnoreCase(event.getResult()))return "BRED";
        }
        return "AWAITING_BREEDING";
    }

    private Instant latest(Instant... values) {
        Instant result=null;
        for(Instant value:values)if(value!=null&&(result==null||value.isAfter(result)))result=value;
        return result;
    }

    private Map<String, Object> effectiveParameters(Long farmId, LocalDate date) {
        List<FarmParameterVersion> versions = em.createQuery("select p from FarmParameterVersion p where p.farm.id=:farm and p.effectiveFrom<=:date order by p.effectiveFrom desc,p.versionNo desc", FarmParameterVersion.class)
            .setParameter("farm", farmId).setParameter("date", date).setMaxResults(1).getResultList();
        if (versions.isEmpty()) return Map.of();
        try { return json.readValue(versions.get(0).getParameterValues(), new TypeReference<>() {}); }
        catch (Exception ignored) { return Map.of(); }
    }

    private int effectiveInt(Long farmId, LocalDate date, int fallback, String... keys) {
        Integer value = integer(effectiveParameters(farmId, date), keys);
        return value == null ? fallback : value;
    }
    private Integer integer(Map<String, Object> values, String... keys) {
        for (String key : keys) { Object value=values.get(key); if (value instanceof Number n) return n.intValue(); }
        return null;
    }
    private BigDecimal decimal(Map<String, Object> values, String... keys) {
        for (String key : keys) { Object value=values.get(key); if (value instanceof Number n) return new BigDecimal(n.toString()); }
        return null;
    }
}
