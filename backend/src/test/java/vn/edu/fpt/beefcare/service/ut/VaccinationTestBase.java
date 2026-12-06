package vn.edu.fpt.beefcare.service.ut;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.ScheduledDose;
import vn.edu.fpt.beefcare.domain.Vaccination;
import vn.edu.fpt.beefcare.domain.VaccinationSchedule;
import vn.edu.fpt.beefcare.service.CareReadService;
import vn.edu.fpt.beefcare.service.VaccinationCommandService;
import vn.edu.fpt.beefcare.service.dto.CareDtos;

/** Dữ liệu chung FE-09: vắc-xin Tụ huyết trùng (2 ml, tiêm dưới da, ngưng 14 ngày) và 3 bò vỗ béo. */
abstract class VaccinationTestBase extends CareUnitTestBase {

    @Autowired
    protected VaccinationCommandService vaccination;

    @Autowired
    protected CareReadService reads;

    protected CareDtos.CatalogueItem tht;
    protected List<Cattle> herd;

    @BeforeEach
    void vaccineAndHerd() {
        tht = vaccine(14, true);
        herd = List.of(steer(), steer(), steer());
    }

    protected List<Long> ids(List<Cattle> cattle) {
        return cattle.stream().map(Cattle::getId).toList();
    }

    protected CareDtos.VaccinationScheduleResult schedule(String name, int doses, int interval, List<Cattle> cattle) {
        return vaccination.createSchedule(farm.getId(), key(),
            new CareDtos.CreateVaccinationSchedule(name, tht.id(), TODAY, doses, interval, null, ids(cattle)));
    }

    protected List<ScheduledDose> doses(Long scheduleId) {
        em.flush();
        return em.createQuery("select d from ScheduledDose d where d.schedule.id=:id order by d.cattle.id, d.doseNo", ScheduledDose.class)
            .setParameter("id", scheduleId).getResultList();
    }

    protected ScheduledDose dose(Long scheduleId, Cattle cattle, int doseNo) {
        return doses(scheduleId).stream().filter(d -> d.getCattle().getId().equals(cattle.getId()) && d.getDoseNo() == doseNo).findFirst().orElseThrow();
    }

    protected Integer scheduleVersion(Long id) {
        em.flush();
        return versionOf(VaccinationSchedule.class, id);
    }

    protected Integer vaccinationVersion(Long id) {
        em.flush();
        return versionOf(Vaccination.class, id);
    }

    /** Tiêm tại trại cho một con, liều và đường tiêm lấy theo danh mục. */
    protected CareDtos.VaccinationBatchResult give(Cattle cattle, ScheduledDose scheduled) {
        CareDtos.VaccinationAnimal animal = scheduled == null
            ? new CareDtos.VaccinationAnimal(cattle.getId(), null, null)
            : new CareDtos.VaccinationAnimal(cattle.getId(), scheduled.getId(), scheduled.getVersion());
        return vaccination.record(farm.getId(), key(), new CareDtos.RecordVaccinations(tht.id(), "ON_FARM", null, NOW.minusSeconds(600), null, null, null, null,
            "Local Manager", List.of(animal)));
    }

    protected LocalDate due(int days) {
        return TODAY.plusDays(days);
    }
}
