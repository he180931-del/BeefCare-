package vn.edu.fpt.beefcare.service.ut;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.HealthCase;
import vn.edu.fpt.beefcare.domain.Treatment;
import vn.edu.fpt.beefcare.service.CareReadService;
import vn.edu.fpt.beefcare.service.HealthCareCommandService;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Dữ liệu chung FE-10: một bò vỗ béo, thuốc Penicillin - Streptomycin (20 ml, tiêm bắp, ngưng 30 ngày). */
abstract class HealthTestBase extends CareUnitTestBase {

    @Autowired
    protected HealthCareCommandService health;

    @Autowired
    protected CareReadService reads;

    protected Cattle sick;
    protected CareDtos.CatalogueItem ps;

    @BeforeEach
    void sickSteerAndMedicine() {
        sick = steer();
        ps = medicine(30, true);
    }

    protected CareDtos.OpenHealthCase openRequest(Cattle cattle, Instant observedAt, String temperature, String signs, String severity) {
        return new CareDtos.OpenHealthCase(cattle.getId(), null, null, observedAt, null, temperature == null ? null : new BigDecimal(temperature), signs,
            "Viêm phổi", false, severity, null);
    }

    protected CareDtos.HealthCaseResult open(Cattle cattle) {
        return health.open(farm.getId(), key(), openRequest(cattle, hoursAgo(5), "40.2", "Sốt, bỏ ăn, chảy nước mũi", "MODERATE"));
    }

    protected Integer caseVersion(Long caseId) {
        em.flush();
        return versionOf(HealthCase.class, caseId);
    }

    protected Integer treatmentVersion(Long id) {
        em.flush();
        return versionOf(Treatment.class, id);
    }

    protected CareDtos.CaseStatus status(Long caseId, String action, String outcome, String progress, String description) {
        return new CareDtos.CaseStatus(caseVersion(caseId), action, description, progress, null, null, outcome, null, null, hoursAgo(1), null);
    }

    protected CareDtos.TreatmentCommand treatment(Long caseId, Instant at, String dose, Integer courseDays, Integer withdrawal, Boolean returnToOpen) {
        return new CareDtos.TreatmentCommand(caseVersion(caseId), ps.id(), at, dose, "INTRAMUSCULAR", courseDays, withdrawal, null, "Local Manager", null, returnToOpen);
    }
}
