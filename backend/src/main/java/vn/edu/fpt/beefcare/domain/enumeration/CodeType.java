package vn.edu.fpt.beefcare.domain.enumeration;

public enum CodeType {
    CATTLE,
    HERD_ENTRY,
    HERD_EXIT,
    QR_TAG,
    FEED_ITEM,
    FEED_RECEIPT,
    STOCK_ADJUSTMENT,
    /** Mã ca sức khỏe HC-nnnn, đếm theo trại (D64). */
    HEALTH_CASE,
    /** Mã phiếu thu chi thủ công nền tảng FR-nnnn, đếm toàn nền tảng với farm_id = 0 và period_year = 0 (D97). */
    MANUAL_FINANCE,
}
