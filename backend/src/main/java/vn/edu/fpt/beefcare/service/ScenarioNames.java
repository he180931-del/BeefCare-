package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.List;
import vn.edu.fpt.beefcare.domain.CodeSequence;
import vn.edu.fpt.beefcare.domain.Farm;
import vn.edu.fpt.beefcare.domain.enumeration.CodeType;

/**
 * Names and codes of the review scenario, in the formats the application itself issues, so the seeded farm reads like a
 * farm in real use. Cattle codes are fixed (BC-000001 to BC-000162) and serve as the scenario's anchors; voucher, receipt,
 * adjustment and health case codes come from the farm's own code sequences ({@link CodeSequenceService}), so a record
 * created later in the application continues the numbering.
 */
final class ScenarioNames {
    private ScenarioNames() {}

    static final int ACTIVE_HERD = 150;
    static final int EXIT_HISTORY = 12;
    static final String FIRST_ACTIVE = cattle(1);
    static final String LAST_ACTIVE = cattle(ACTIVE_HERD);
    static final String FIRST_EXITED = cattle(ACTIVE_HERD + 1);
    static final String LAST_EXITED = cattle(ACTIVE_HERD + EXIT_HISTORY);
    /** JPQL condition on a cattle alias: one of the 150 cattle of the active review herd. */
    static String activeHerd(String alias) { return alias + ".displayCode between '" + FIRST_ACTIVE + "' and '" + LAST_ACTIVE + "'"; }
    /** JPQL condition on a cattle alias: one of the 12 historical exited cattle. */
    static String exitHistory(String alias) { return alias + ".displayCode between '" + FIRST_EXITED + "' and '" + LAST_EXITED + "'"; }

    static String cattle(int number) { return String.format("BC-%06d", number); }
    static String exitedCattle(int index) { return cattle(ACTIVE_HERD + index); }
    /** The farm's own ear tags, numbered like the cattle. */
    static String earTag(int number) { return String.format("BV-%04d", number); }
    static String qrTag(Farm farm, int number) { return String.format("QR-%d-%06d", farm.getId(), number); }

    // Pens of the demo farm.
    static final String PEN_FATTENING_A = "VB-A";
    static final String PEN_FATTENING_B = "VB-B";
    static final String PEN_BREEDING = "SS-A";
    static final String PEN_CALVES = "BE-01";
    static final String PEN_YOUNG = "BT-01";
    static final List<String> PENS = List.of(PEN_FATTENING_A, PEN_FATTENING_B, PEN_BREEDING, PEN_CALVES, PEN_YOUNG);
    static String penName(String code) {
        return switch (code) {
            case PEN_FATTENING_A -> "Chuồng vỗ béo A";
            case PEN_FATTENING_B -> "Chuồng vỗ béo B";
            case PEN_BREEDING -> "Chuồng bò cái sinh sản";
            case PEN_CALVES -> "Chuồng bê";
            case PEN_YOUNG -> "Chuồng bò tơ";
            default -> code;
        };
    }

    // Trading partners of the demo farm.
    static final String LIVESTOCK_SELLER = "HTX Chăn nuôi Tản Viên";
    static final String HISTORICAL_SELLER = "Trại giống bò Suối Hai";
    static final String BEEF_BUYER = "Cơ sở giết mổ Phú Sơn";
    static final String FEED_SUPPLIER = "Đại lý thức ăn chăn nuôi Minh Phát";
    static final String PROCESSING_PARTNER = "Cơ sở chế biến thịt Tùng Lâm";

    // Feed catalogue (TA-01..TA-09 come from the starter catalogue).
    static final String FEED_HAY = "TA-10";
    static final String FEED_SILAGE = "TA-11";
    static final String FEED_CONCENTRATE = "TA-12";
    static final List<String> FEEDS = List.of(FEED_HAY, FEED_SILAGE, FEED_CONCENTRATE);
    static final String RATION = "KP-01";

    static String entryCode(CodeSequenceService codes, Farm farm, LocalDate date) {
        return String.format("PN-%d-%04d", date.getYear(), codes.next(farm.getId(), CodeType.HERD_ENTRY, date.getYear()));
    }
    static String exitCode(CodeSequenceService codes, Farm farm, LocalDate date) {
        return String.format("PX-%d-%04d", date.getYear(), codes.next(farm.getId(), CodeType.HERD_EXIT, date.getYear()));
    }
    static String feedReceiptCode(CodeSequenceService codes, Farm farm, LocalDate date) {
        return String.format("PNK-%d-%04d", date.getYear(), codes.next(farm.getId(), CodeType.FEED_RECEIPT, date.getYear()));
    }
    static String adjustmentCode(CodeSequenceService codes, Farm farm, LocalDate date) {
        return String.format("ĐCK-%d-%04d", date.getYear(), codes.next(farm.getId(), CodeType.STOCK_ADJUSTMENT, date.getYear()));
    }
    static String healthCaseCode(CodeSequenceService codes, Farm farm) {
        return String.format("HC-%04d", codes.next(farm.getId(), CodeType.HEALTH_CASE, 0));
    }

    /** Raises a farm code sequence to at least {@code last}, so the application's next code follows the seeded ones. */
    static void sequenceAtLeast(EntityManager em, Farm farm, CodeType type, int year, long last) {
        CodeSequence sequence = em.createQuery("select s from CodeSequence s where s.farmId=:farm and s.codeType=:type and s.periodYear=:year", CodeSequence.class)
            .setParameter("farm", farm.getId()).setParameter("type", type).setParameter("year", year).getResultStream().findFirst().orElse(null);
        if (sequence == null) {
            sequence = new CodeSequence();
            sequence.setFarmId(farm.getId()); sequence.setCodeType(type); sequence.setPeriodYear(year); sequence.setLastValue(last);
            em.persist(sequence);
        } else if (sequence.getLastValue() < last) {
            sequence.setLastValue(last);
        }
    }
}
