package vn.edu.fpt.beefcare.service.ut;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.Mock;
import vn.edu.fpt.beefcare.domain.Breed;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.HerdExit;
import vn.edu.fpt.beefcare.domain.HerdExitVoucher;
import vn.edu.fpt.beefcare.domain.Pen;
import vn.edu.fpt.beefcare.domain.PenAssignment;
import vn.edu.fpt.beefcare.domain.ProductionPurpose;
import vn.edu.fpt.beefcare.domain.enumeration.ExitLineStatus;
import vn.edu.fpt.beefcare.domain.enumeration.ExitType;
import vn.edu.fpt.beefcare.domain.enumeration.HerdStatus;
import vn.edu.fpt.beefcare.domain.enumeration.LifeStage;
import vn.edu.fpt.beefcare.domain.enumeration.PurposeType;
import vn.edu.fpt.beefcare.domain.enumeration.Sex;
import vn.edu.fpt.beefcare.repository.CattleRepository;
import vn.edu.fpt.beefcare.repository.HerdExitRepository;
import vn.edu.fpt.beefcare.service.CattleGuardService;

/**
 * Đàn trong bộ nhớ dùng chung: bò, chuồng, ngày nhập đàn, phiếu xuất chờ duyệt. Khóa bò qua {@link CattleRepository}
 * mock; {@link CattleGuardService} là lớp thật (MSG-COM-08 / 13 / 17).
 */
abstract class HerdSupport extends UtSupport {

    @Mock
    protected CattleRepository cattleRepository;

    @Mock
    protected HerdExitRepository exitRepository;

    protected final Map<Long, Cattle> cattleById = new LinkedHashMap<>();
    protected final Map<Long, LocalDate> entryDates = new HashMap<>();
    protected final List<PenAssignment> placements = new ArrayList<>();
    protected final Map<Long, ExitType> pendingExit = new HashMap<>();
    protected final Breed breed = new Breed();
    protected final ProductionPurpose fattening = purpose(1L, PurposeType.FATTENING);
    protected final ProductionPurpose breedingPurpose = purpose(2L, PurposeType.BREEDING);
    protected final Pen penA = pen(11L, "A-01");

    @BeforeEach
    void herdStubs() {
        breed.setId(5L);
        breed.setName("Lai Brahman");
        breed.setAvailable(true);
        fattening.setFarm(farm);
        breedingPurpose.setFarm(farm);
        when(cattleRepository.lockByIdAndFarmId(anyLong(), anyLong())).thenAnswer(inv -> Optional.ofNullable(cattleById.get(inv.<Long>getArgument(1)))
            .filter(c -> c.getFarm().getId().equals(inv.getArgument(0))));
        when(cattleRepository.findByIdAndFarmId(anyLong(), anyLong())).thenAnswer(inv -> Optional.ofNullable(cattleById.get(inv.<Long>getArgument(0)))
            .filter(c -> c.getFarm().getId().equals(inv.getArgument(1))));
        when(exitRepository.findFirstByCattleIdAndStatus(anyLong(), eq(ExitLineStatus.PENDING))).thenAnswer(inv -> {
            ExitType type = pendingExit.get(inv.<Long>getArgument(0));
            if (type == null) {
                return Optional.empty();
            }
            HerdExitVoucher voucher = new HerdExitVoucher();
            voucher.setExitType(type);
            voucher.setExitDate(TODAY);
            HerdExit line = new HerdExit();
            line.setVoucher(voucher);
            return Optional.of(line);
        });
    }

    protected CattleGuardService guard() {
        return new CattleGuardService(exitRepository, cattleRepository, clock);
    }

    private static ProductionPurpose purpose(long id, PurposeType type) {
        ProductionPurpose p = new ProductionPurpose();
        p.setId(id);
        p.setPurposeType(type);
        p.setName(type.name());
        p.setAvailable(true);
        return p;
    }

    protected Pen pen(long id, String code) {
        Pen p = new Pen();
        p.setId(id);
        p.setCode(code);
        p.setName("Chuồng " + code);
        p.setFarm(farm);
        p.setCapacity(10);
        p.setStatus(vn.edu.fpt.beefcare.domain.enumeration.ActiveStatus.ACTIVE);
        return p;
    }

    private Cattle cattle(PurposeType purpose, Sex sex, LifeStage stage) {
        Cattle c = new Cattle();
        c.setId(nextId++);
        c.setDisplayCode("BO-" + c.getId());
        c.setEarTagNumber("VN-" + c.getId());
        c.setFarm(farm);
        c.setBreed(breed);
        c.setPurpose(purpose == PurposeType.BREEDING ? breedingPurpose : fattening);
        c.setSex(sex);
        c.setLifeStage(stage);
        c.setHerdStatus(HerdStatus.ACTIVE);
        c.setVersion(0);
        c.setBirthDate(TODAY.minusYears(3));
        cattleById.put(c.getId(), c);
        entryDates.put(c.getId(), LocalDate.of(2026, 6, 1));
        PenAssignment a = new PenAssignment();
        a.setId(nextId++);
        a.setCattle(c);
        a.setPen(penA);
        a.setFarm(farm);
        a.setFromDate(LocalDate.of(2026, 6, 1));
        placements.add(a);
        return c;
    }

    /** Bò đực vỗ béo ACTIVE, nhập đàn 2026-06-01, ở chuồng A-01. */
    protected Cattle steer() {
        return cattle(PurposeType.FATTENING, Sex.MALE, LifeStage.YOUNG_STOCK);
    }

    /** Bò cái trưởng thành mục đích sinh sản, ACTIVE. */
    protected Cattle cow() {
        return cattle(PurposeType.BREEDING, Sex.FEMALE, LifeStage.ADULT);
    }

    /** Bò đã xuất đàn 8 ngày trước. */
    protected Cattle exited(Cattle c) {
        c.setHerdStatus(HerdStatus.EXITED);
        c.setExitDate(TODAY.minusDays(8));
        return c;
    }

    protected Integer cattleVersion(Cattle c) {
        return versionOf(c);
    }
}
