package vn.edu.fpt.beefcare.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.domain.FarmParameterVersion;
import vn.edu.fpt.beefcare.domain.enumeration.LifeStage;

/**
 * Stage ages of the farm parameter version effective on a date ("Tham số trạng thái &amp; nhắc việc" →
 * "Giai đoạn sống": WEANING_AGE_MONTHS / YOUNG_STOCK_AGE_MONTHS / ADULT_AGE_MONTHS). The entry form
 * proposes the life stage from these ages (GBR-25); REM-08 uses the same keys for stage suggestions.
 */
@Service
public class LifeStageAgeService {

    /** Ages, in months, at which a head enters the weaned calf, young stock and adult stage. */
    public record LifeStageAges(int weaningAgeMonths, int youngStockAgeMonths, int adultAgeMonths) {
        /** Starter values (StarterCatalogueService) used when the farm has no effective version yet. */
        public static final LifeStageAges DEFAULT = new LifeStageAges(6, 12, 24);

        /** Life stage for an age in months; null when the age is unknown. */
        public LifeStage propose(Integer ageMonths) {
            if (ageMonths == null) {
                return null;
            }
            if (ageMonths < weaningAgeMonths) {
                return LifeStage.UNWEANED_CALF;
            }
            if (ageMonths < youngStockAgeMonths) {
                return LifeStage.WEANED_CALF;
            }
            return ageMonths < adultAgeMonths ? LifeStage.YOUNG_STOCK : LifeStage.ADULT;
        }
    }

    @PersistenceContext
    private EntityManager em;

    private final ObjectMapper json;

    public LifeStageAgeService(ObjectMapper json) {
        this.json = json;
    }

    /** Ages of the version effective on {@code date}; a missing key keeps its starter value. */
    @Transactional(readOnly = true)
    public LifeStageAges effective(Long farmId, LocalDate date) {
        List<FarmParameterVersion> versions = em
            .createQuery(
                "select p from FarmParameterVersion p where p.farm.id=:farm and p.effectiveFrom<=:date order by p.effectiveFrom desc, p.versionNo desc",
                FarmParameterVersion.class
            )
            .setParameter("farm", farmId)
            .setParameter("date", date)
            .setMaxResults(1)
            .getResultList();
        if (versions.isEmpty()) {
            return LifeStageAges.DEFAULT;
        }
        Map<String, Object> values;
        try {
            values = json.readValue(versions.get(0).getParameterValues(), new TypeReference<>() {});
        } catch (Exception ignored) {
            return LifeStageAges.DEFAULT;
        }
        LifeStageAges d = LifeStageAges.DEFAULT;
        int weaning = months(values, "WEANING_AGE_MONTHS", d.weaningAgeMonths());
        int young = months(values, "YOUNG_STOCK_AGE_MONTHS", d.youngStockAgeMonths());
        int adult = months(values, "ADULT_AGE_MONTHS", d.adultAgeMonths());
        // Saved versions are strictly increasing (FarmParameterCommandService); a partial legacy version mixed
        // with starter values may not be, so it falls back to the starter ages instead of an unreachable stage.
        return weaning < young && young < adult ? new LifeStageAges(weaning, young, adult) : d;
    }

    private static int months(Map<String, Object> values, String key, int fallback) {
        return values != null && values.get(key) instanceof Number n ? n.intValue() : fallback;
    }
}
