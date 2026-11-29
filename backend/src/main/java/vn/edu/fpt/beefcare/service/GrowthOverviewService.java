package vn.edu.fpt.beefcare.service;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.fpt.beefcare.domain.Cattle;
import vn.edu.fpt.beefcare.domain.PenAssignment;
import vn.edu.fpt.beefcare.domain.enumeration.HerdStatus;
import vn.edu.fpt.beefcare.domain.enumeration.LifeStage;
import vn.edu.fpt.beefcare.domain.enumeration.Sex;
import vn.edu.fpt.beefcare.service.dto.GrowthDtos;

/**
 * Danh sách tăng trưởng cấp đàn (SCR-23 / SCR-29). ADG trung bình chuồng luôn tính trên mọi bò tính được ADG của
 * chuồng đó, không theo bộ lọc.
 */
@Service
public class GrowthOverviewService {

    /** Các cờ tình trạng của một con bò; cũng là giá trị hợp lệ của tham số lọc {@code flag} (D74). */
    static final List<String> FLAGS = List.of("WEIGHING_OVERDUE", "LOW_ADG", "LOW_BCS");

    /** Số đếm: bò có lần cân hợp lệ trong chu kỳ cân của trại (D93). */
    static final String WEIGHED_RECENTLY = "WEIGHED_RECENTLY";

    private static final Set<Integer> WINDOWS = Set.of(30, 90, 180);
    private static final Set<String> USABLE_STATUSES = Set.of("VALID", "CORRECTED");
    private static final BigDecimal LOW_BCS_THRESHOLD = new BigDecimal("2.5");
    private static final int MAX_PAGE = 100_000;
    private static final int MAX_SIZE = 200;

    /**
     * Một dòng của danh sách.
     *
     * @param ageMonths       tuổi theo tháng tính đến hôm nay; {@code null} khi không có ngày sinh (D93)
     * @param changeKg        cân gần nhất trừ lần cân hợp lệ ngay trước nó; {@code null} khi mới có một lần cân (D93)
     * @param windowWeighings số lần cân hợp lệ trong kỳ ADG, để giải thích ADG trống (D93)
     */
    public record Row(
        Long cattleId,
        String code,
        String earTag,
        String breed,
        Sex sex,
        LifeStage lifeStage,
        String herdGroup,
        Long penId,
        String penCode,
        String penName,
        BigDecimal weightKg,
        String basis,
        LocalDate weighedOn,
        BigDecimal adg,
        BigDecimal penAverageAdg,
        BigDecimal bcs,
        LocalDate nextWeighing,
        List<String> flags,
        Integer ageMonths,
        BigDecimal changeKg,
        int windowWeighings
    ) {}

    /**
     * Một trang danh sách. Tên schema GrowthHerdPage: tên Page dùng chung cho nhiều DTO danh sách trong OpenAPI.
     *
     * @param total                số dòng sau mọi bộ lọc (kể cả {@code flag})
     * @param summary              số đếm theo cờ và {@link #WEIGHED_RECENTLY}; theo bộ lọc nhưng không theo {@code flag}
     * @param scopeCount           số bò theo bộ lọc, chưa lọc {@code flag} – mẫu số của các số đếm (D93)
     * @param weighingIntervalDays chu kỳ cân của trại (tham số, mặc định 30 ngày)
     * @param averageAdg           ADG trung bình của các bò trong phạm vi tính được ADG; {@code null} khi không có (D93)
     * @param averageBcs           BCS trung bình của các bò trong phạm vi đã chấm BCS; {@code null} khi không có (D93)
     */
    @Schema(name = "GrowthHerdPage")
    public record Page(
        List<Row> items,
        long total,
        int page,
        int size,
        Map<String, Long> summary,
        int windowDays,
        long scopeCount,
        int weighingIntervalDays,
        BigDecimal averageAdg,
        BigDecimal averageBcs
    ) {}

    private final EntityManager em;
    private final FarmAccessService access;
    private final GrowthAssessmentService growth;
    private final CattleProfileService profiles;
    private final FarmClock clock;

    public GrowthOverviewService(
        EntityManager em,
        FarmAccessService access,
        GrowthAssessmentService growth,
        CattleProfileService profiles,
        FarmClock clock
    ) {
        this.em = em;
        this.access = access;
        this.growth = growth;
        this.profiles = profiles;
        this.clock = clock;
    }

    /**
     * Danh sách tăng trưởng cấp đàn.
     *
     * <p>Số đếm, {@code scopeCount} và các giá trị trung bình tính theo bộ lọc tìm kiếm / chuồng / nhóm đàn / giai đoạn
     * nhưng <b>không</b> theo {@code flag}, để số trên từng tab giữ nguyên khi đổi tab (D74).
     *
     * @param farmId    trại đang xem
     * @param q         từ khóa mã hiển thị hoặc số tai; {@code null} là không lọc
     * @param penId     chuồng hiện tại; {@code null} là tất cả
     * @param herdGroup nhóm đàn; {@code null} là tất cả
     * @param lifeStage giai đoạn; {@code null} là tất cả
     * @param flag      chỉ lấy bò có cờ này ({@link #FLAGS}); {@code null} là tất cả, giá trị khác → MSG-COM-10
     * @param window    kỳ tính ADG: 30, 90 hoặc 180 ngày
     * @param page      trang, bắt đầu từ 0
     * @param size      số dòng mỗi trang, 1–200
     * @param sort      {@code code}, {@code weighedOn} hoặc {@code adg}; thêm {@code -} để giảm dần
     * @return trang kết quả kèm số đếm theo cờ
     */
    @Transactional(readOnly = true)
    public Page list(Long farmId, String q, Long penId, String herdGroup, LifeStage lifeStage, String flag, int window, int page, int size, String sort) {
        FarmContext ctx = access.require(farmId, FarmAction.VIEW_CATTLE);
        if (!WINDOWS.contains(window)) {
            throw DomainException.invalid("windowDays");
        }
        if (flag != null && !FLAGS.contains(flag)) {
            throw DomainException.invalid("flag");
        }
        if (page < 0 || page > MAX_PAGE || size < 1 || size > MAX_SIZE) {
            throw DomainException.invalid("pagination");
        }
        Comparator<Row> order = comparator(sort);
        ZoneId zone = clock.zone();
        LocalDate today = clock.today();
        int interval = growth.weighingIntervalDays(ctx.farm());

        List<Cattle> active = em
            .createQuery("select c from Cattle c where c.farm.id=:f and c.herdStatus=:s order by c.displayCode", Cattle.class)
            .setParameter("f", farmId)
            .setParameter("s", HerdStatus.ACTIVE)
            .getResultList();
        Map<Long, PenAssignment> penByCattle = new HashMap<>();
        em
            .createQuery("select p from PenAssignment p join fetch p.pen where p.farm.id=:f and p.toDate is null", PenAssignment.class)
            .setParameter("f", farmId)
            .getResultList()
            .forEach(p -> penByCattle.put(p.getCattle().getId(), p));

        Map<Long, GrowthDtos.Summary> summaries = new HashMap<>();
        for (Cattle c : active) {
            summaries.put(c.getId(), growth.summary(c, window));
        }
        Map<Long, BigDecimal> penAverages = penAverages(active, penByCattle, summaries);

        String search = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        List<Row> rows = new ArrayList<>();
        long weighedRecently = 0;
        for (Cattle c : active) {
            PenAssignment assignment = penByCattle.get(c.getId());
            String group = profiles.herdGroup(c);
            if (!matches(c, assignment, group, search, penId, herdGroup, lifeStage)) {
                continue;
            }
            GrowthDtos.Summary s = summaries.get(c.getId());
            List<GrowthDtos.Record> weighings = usableWeighings(s);
            if (weighings.stream().anyMatch(r -> !farmDate(r, zone).isBefore(today.minusDays(interval)))) {
                weighedRecently++;
            }
            BigDecimal average = assignment == null ? null : penAverages.get(assignment.getPen().getId());
            rows.add(row(c, assignment, group, s, weighings, average, today, window, zone));
        }

        Map<String, Long> counts = new LinkedHashMap<>();
        for (String counted : FLAGS) {
            counts.put(counted, rows.stream().filter(r -> r.flags().contains(counted)).count());
        }
        counts.put(WEIGHED_RECENTLY, weighedRecently);
        long scopeCount = rows.size();
        BigDecimal averageAdg = average(rows.stream().map(Row::adg).toList(), 3);
        BigDecimal averageBcs = average(rows.stream().map(Row::bcs).toList(), 1);

        // D74: lọc theo cờ sau khi đã đếm, để số trên các tab không đổi theo tab đang chọn.
        if (flag != null) {
            rows.removeIf(r -> !r.flags().contains(flag));
        }
        rows.sort(order);
        int start = Math.min(page * size, rows.size());
        List<Row> items = List.copyOf(rows.subList(start, Math.min(start + size, rows.size())));
        return new Page(items, rows.size(), page, size, counts, window, scopeCount, interval, averageAdg, averageBcs);
    }

    /** Một dòng: cân gần nhất, thay đổi so với lần trước, ADG kỳ, BCS, tuổi và các cờ tình trạng. */
    private static Row row(
        Cattle c,
        PenAssignment assignment,
        String group,
        GrowthDtos.Summary s,
        List<GrowthDtos.Record> weighings,
        BigDecimal penAverage,
        LocalDate today,
        int window,
        ZoneId zone
    ) {
        GrowthDtos.Record current = s.currentWeight();
        List<String> flags = new ArrayList<>();
        if (s.nextWeighing() == null || s.nextWeighing().isBefore(today)) {
            flags.add("WEIGHING_OVERDUE");
        }
        if (s.adg() != null && penAverage != null && s.adg().compareTo(penAverage) < 0) {
            flags.add("LOW_ADG");
        }
        if (s.latestBcs() != null && s.latestBcs().compareTo(LOW_BCS_THRESHOLD) < 0) {
            flags.add("LOW_BCS");
        }
        LocalDate windowStart = today.minusDays(window);
        int windowWeighings = (int) weighings.stream().filter(r -> !farmDate(r, zone).isBefore(windowStart)).count();
        Integer ageMonths = c.getBirthDate() == null ? null : (int) ChronoUnit.MONTHS.between(c.getBirthDate(), today);
        return new Row(
            c.getId(),
            c.getDisplayCode(),
            c.getEarTagNumber(),
            c.getBreed().getName(),
            c.getSex(),
            c.getLifeStage(),
            group,
            assignment == null ? null : assignment.getPen().getId(),
            assignment == null ? null : assignment.getPen().getCode(),
            assignment == null ? null : assignment.getPen().getName(),
            current == null ? null : current.weightKg(),
            current == null ? null : current.basis(),
            current == null ? null : farmDate(current, zone),
            s.adg(),
            penAverage,
            s.latestBcs(),
            s.nextWeighing(),
            List.copyOf(flags),
            ageMonths,
            changeSincePrevious(current, weighings),
            windowWeighings
        );
    }

    /** ADG trung bình mỗi chuồng, trên mọi bò đang nuôi của chuồng tính được ADG. */
    private static Map<Long, BigDecimal> penAverages(
        List<Cattle> active,
        Map<Long, PenAssignment> penByCattle,
        Map<Long, GrowthDtos.Summary> summaries
    ) {
        Map<Long, List<BigDecimal>> byPen = new HashMap<>();
        for (Cattle c : active) {
            PenAssignment assignment = penByCattle.get(c.getId());
            BigDecimal adg = summaries.get(c.getId()).adg();
            if (assignment != null && adg != null) {
                byPen.computeIfAbsent(assignment.getPen().getId(), id -> new ArrayList<>()).add(adg);
            }
        }
        Map<Long, BigDecimal> averages = new HashMap<>();
        byPen.forEach((id, values) -> averages.put(id, average(values, 3)));
        return averages;
    }

    /** Bò có khớp các bộ lọc (trừ {@code flag}) không. */
    private static boolean matches(
        Cattle c,
        PenAssignment assignment,
        String group,
        String search,
        Long penId,
        String herdGroup,
        LifeStage lifeStage
    ) {
        if (penId != null && (assignment == null || !penId.equals(assignment.getPen().getId()))) {
            return false;
        }
        if (lifeStage != null && lifeStage != c.getLifeStage()) {
            return false;
        }
        if (herdGroup != null && !herdGroup.equals(group)) {
            return false;
        }
        String text = (c.getDisplayCode() + " " + Objects.toString(c.getEarTagNumber(), "")).toLowerCase(Locale.ROOT);
        return search.isEmpty() || text.contains(search);
    }

    /** Các lần cân hợp lệ có cân nặng, cũ trước mới sau. */
    private static List<GrowthDtos.Record> usableWeighings(GrowthDtos.Summary s) {
        List<GrowthDtos.Record> list = new ArrayList<>(
            s.records().stream().filter(r -> r.weightKg() != null && USABLE_STATUSES.contains(r.status())).toList()
        );
        list.sort(Comparator.comparing(GrowthDtos.Record::measuredAt).thenComparing(GrowthDtos.Record::id));
        return list;
    }

    /** Cân gần nhất trừ lần cân hợp lệ ngay trước nó (cùng cách với cột "Thay đổi" ở hồ sơ bò, D91). */
    private static BigDecimal changeSincePrevious(GrowthDtos.Record current, List<GrowthDtos.Record> weighings) {
        if (current == null) {
            return null;
        }
        int index = -1;
        for (int i = 0; i < weighings.size(); i++) {
            if (weighings.get(i).id().equals(current.id())) {
                index = i;
            }
        }
        return index <= 0 ? null : current.weightKg().subtract(weighings.get(index - 1).weightKg());
    }

    private static LocalDate farmDate(GrowthDtos.Record r, ZoneId zone) {
        return r.measuredAt().atZone(zone).toLocalDate();
    }

    /** Trung bình các giá trị khác {@code null}, làm tròn {@code scale} chữ số; {@code null} khi không có giá trị. */
    private static BigDecimal average(List<BigDecimal> values, int scale) {
        List<BigDecimal> present = values.stream().filter(Objects::nonNull).toList();
        if (present.isEmpty()) {
            return null;
        }
        return present.stream().reduce(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal.valueOf(present.size()), scale, RoundingMode.HALF_UP);
    }

    /** Thứ tự sắp xếp theo tham số {@code sort}; giá trị lạ → MSG-COM-10. */
    private static Comparator<Row> comparator(String sort) {
        String order = sort == null ? "code" : sort;
        boolean desc = order.startsWith("-");
        String field = desc ? order.substring(1) : order;
        Comparator<Row> comparator = switch (field) {
            case "code" -> Comparator.comparing(Row::code);
            case "weighedOn" -> Comparator.comparing(Row::weighedOn, Comparator.nullsLast(Comparator.naturalOrder()));
            case "adg" -> Comparator.comparing(Row::adg, Comparator.nullsLast(Comparator.naturalOrder()));
            default -> throw DomainException.invalid("sort");
        };
        return desc ? comparator.reversed() : comparator;
    }
}
