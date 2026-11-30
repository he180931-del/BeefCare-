# SPEC FE-08 – Tăng trưởng và điểm thể trạng (BCS)

| | |
|---|---|
| Feature | FE-08 Growth and BCS Monitoring |
| Use case | UC-FE08-01 → UC-FE08-03 |
| Người phụ trách | TuanPQ (BE + FE + test) · Review BE: AnNT · Review FE: LamKD |
| Nguồn duy nhất | SRS 28/10/2026: Part I §3.2 (Growth Assessment, Record Revision), §3.3 (BR-D14, BR-D15), Part II §8, Part III §8 (SCR-29, SCR-30, 2 popup), MSG-FE08, GBR-08, 26, 38 → 40, 89, 107; REM-01, REM-08, REM-13 |
| Trạng thái | ĐÃ CHỐT 07/11/2026 theo SRS 28/10 (quyết định D12); từ 28/11/2026 đối chiếu `docs/requirements/SRS_Report3_v1.2.txt` (D90) |

> Mọi dòng lấy từ SRS. Route ở mục 7 lấy theo code hiện có chỉ để nối API; dữ liệu vào / ra và mã lỗi theo SRS. Nhãn VN đối chiếu Figma tab 05.

---

## 1. Phạm vi

| UC | Tên | Tác nhân | Màn hình |
|---|---|---|---|
| UC-FE08-01 | Ghi cân và / hoặc BCS | Owner, Manager | Popup Ghi cân & BCS (từ SCR-30 hoặc REM-01) |
| UC-FE08-02 | Xem tăng trưởng đàn và của một con | Owner, Manager, Technician | SCR-29, SCR-30 |
| UC-FE08-03 | Sửa / xóa bản ghi cân | Owner, Manager | Popup Sửa bản ghi cân, popup Xóa lần đo (từ SCR-30 hoặc SCR-50) – D43 |

**Liên quan:** nhắc cân REM-01, gợi ý REM-08, đạt cân xuất chuồng REM-13 (FE-14); hiệu quả vỗ béo RPT-07 (FE-15); cân ở phiếu nhập / xuất **không phải** bản ghi tăng trưởng (GBR-92).

---

## 2. Vai trò và quyền

| Hành động | Owner | Manager | Technician |
|---|---|---|---|
| Xem SCR-29, SCR-30 | Có | Có | Có |
| Ghi, sửa, xóa | Có (D41) | Có | — (có thể được chọn là người đo) |

Cần trại ACTIVE, bò ACTIVE, không phải bê nháp (GBR-08, GBR-26).

---

## 3. Dữ liệu – Lần đánh giá tăng trưởng (Growth Assessment)

| Thuộc tính | Kiểu | Bắt buộc | Ràng buộc | Nguồn |
|---|---|---|---|---|
| Bò | Tham chiếu | Có | ACTIVE, đã đăng ký | UC-01 PRE-2 |
| Thời điểm đo | Ngày giờ | Có | Không ở tương lai, không trước ngày nhập đàn | GBR-38, BR-D14 |
| Thời điểm ghi | Ngày giờ hệ thống | Có | Lưu riêng với thời điểm đo | BR-D14 |
| Người đo | Thành viên ACTIVE | Có | Mặc định người ghi; có thể là Technician | UC-01 AF3 |
| Người ghi | Owner hoặc Manager | Có | Người dùng hiện tại | GBR-08, D41 |
| Phương pháp | D94: không còn nhập – lần cân ghi mới luôn là cân điện tử (`SCALE`); chỉ chấm BCS lưu `OTHER`. Bản ghi cũ thước dây / ước lượng khác vẫn đọc được | — | — | GBR-38, D94 |
| Cân (kg) | Số, 1 chữ số thập phân | Có khi không có BCS | 1–1.500 | Popup |
| Cơ sở | `MEASURED` / `ESTIMATED` **suy ra** từ phương pháp | — | Cân điện tử → MEASURED; bản ghi cũ thước dây / ước lượng khác và "Cân lúc nhập" ước tính → ESTIMATED | GBR-38 |
| BCS + phiên bản thang | Số | Có khi không có cân | Theo thang của trại (mặc định 1,0–5,0, bước 0,5) | GBR-38 |
| Ghi chú | Chuỗi dài | Không | ≤ 500 | Popup |
| Trạng thái | Enum | — | `VALID` → `EXCLUDED` (người dùng bấm Xóa – loại trừ mềm, D43) hoặc `VOIDED`; sửa giữ VALID kèm dấu "Đã sửa" | §3.2, GBR-40 |

**Lịch sử sửa (Record Revision):** loại bản ghi + ID, hành động (`CORRECT` / `EXCLUDE` / `VOID`), ghi chú (FE-08: không bắt buộc, có thể trống – D43), giá trị trước / sau, người, thời điểm; bất biến.

**Chỉ số suy ra:**

| Chỉ số | Công thức | Nguồn |
|---|---|---|
| Cân hiện tại | Cân VALID **MEASURED** mới nhất; nếu không có thì cân VALID ESTIMATED mới nhất; luôn hiện cơ sở | GBR-39 |
| ADG của một khoảng | (cân VALID cuối − cân VALID đầu trong khoảng) ÷ số ngày giữa hai lần; chỉ hiện khi hai lần cách nhau ≥ 14 ngày | GBR-39 |
| Thay đổi từng dòng lịch sử (D91) | kg chênh lệch so với lần cân VALID trước (kể cả cùng ngày); không tính ADG từng dòng | SCR-30, D91 |
| Dự kiến đạt cân xuất chuồng (bò FATTENING có cân mục tiêu) | Ngày cân VALID mới nhất + (cân mục tiêu − cân mới nhất) ÷ ADG 60 ngày; không hiện khi không có mục tiêu, không có 2 lần cân cách ≥ 14 ngày, hoặc ADG ≤ 0; ≥ mục tiêu → "Đạt cân mục tiêu" (REM-13) | GBR-107 |

---

## 4. Quy tắc nghiệp vụ

| Mã | Quy tắc | Nguồn |
|---|---|---|
| R-08-01 | Mỗi lần đánh giá có cân, BCS hoặc cả hai; không có cả hai → MSG-FE08-02. | GBR-38 |
| R-08-02 | Cân 1–1.500 kg → ngoài khoảng MSG-FE08-03. BCS phải thuộc thang của trại. | GBR-38, Popup |
| R-08-03 | Thời điểm đo không ở tương lai (MSG-COM-07), không trước ngày nhập đàn (MSG-COM-15). | GBR-38 |
| R-08-04 | Cơ sở luôn suy ra từ phương pháp, người dùng không chọn. D94: không chọn phương pháp; ghi / sửa số cân là cân điện tử. Sửa bản ghi cũ thước dây / ước lượng mà không đổi số cân thì giữ phương pháp, cơ sở và số đo cũ. | GBR-38, D94 |
| R-08-05 | Cân mới chênh hơn 20 % so với cân VALID gần nhất trong vòng 30 ngày → hỏi xác nhận MSG-FE08-04 trước khi lưu. | UC-01 AF1 |
| R-08-06 | Chỉ số chỉ dùng bản ghi VALID; EXCLUDED / VOIDED không vào tính toán, không vẽ trên biểu đồ, không hiện trong lịch sử đo và không đếm vào "Số lần đo" (D43). | GBR-39, GBR-40, D43 |
| R-08-07 | Sửa / xóa có ghi chú **không bắt buộc** (≤ 500 ký tự; D43, làm khác SRS vốn bắt buộc lý do); vẫn giữ giá trị gốc, người, thời điểm (Record Revision) trong cùng transaction; kiểm version (MSG-COM-05). Xóa là loại trừ mềm, không xóa vật lý. | GBR-40, BR-D15, GBR-89, D43 |
| R-08-08 | Sau ghi / sửa / xóa: tính lại cân hiện tại, ADG, dự kiến xuất chuồng; giải quyết REM-01 (khi ghi); đánh giá lại REM-08, REM-13. | UC-01 POST-2, UC-03 POST-3 |
| R-08-09 | Owner và Manager ghi / sửa / xóa (D41); Technician xem. | GBR-08 |
| R-08-10 | Bò EXITED / VOIDED: không ghi mới (MSG-COM-13). Bò trên phiếu chết PENDING: không ghi mới (MSG-COM-17) nhưng vẫn sửa / xóa được bản ghi cũ. | GBR-26 |
| R-08-11 | D92: "Cân lúc nhập" (nguồn `HERD_ENTRY`) do ghi sổ phiếu nhập tạo ra là lần cân đầu tiên của bò, tính như mọi bản ghi VALID (cân hiện tại, ADG, biểu đồ, tiến độ, điều kiện phối R-11-09a). Lịch sử đo ghi phương pháp "Cân lúc nhập · thực tế / ước tính" và thay Sửa / Xóa bằng "Sửa qua phiếu nhập"; API sửa / xóa trả MSG-FE08-07. Bản ghi đổi theo phiếu nhập (FE-06 R-06-12, R-06-14). | FE-06 R-06-02, D92 |

---

## 5. Luồng xử lý

### UC-FE08-01 Ghi cân & BCS
1. Popup: bò (chỉ đọc), thời điểm đo (mặc định bây giờ), người đo (mặc định mình).
2. Nhập cân (cân điện tử; D94 bỏ chọn phương pháp và thước dây).
3. Chọn BCS và / hoặc ghi chú → **Lưu**.
4. Kiểm R-08-01 → R-08-03, trạng thái bò; R-08-05 nếu cần.
5. Lưu + dòng thời gian → R-08-08 → MSG-FE08-01.

AF2 chỉ BCS → không cần trường cân · AF3 người đo là Technician · AF4 Hủy.

### UC-FE08-02 Xem
SCR-29 (danh sách đàn, ô tổng hợp, lọc) → mở SCR-30 của một con (chỉ số, biểu đồ, lịch sử đo).

### UC-FE08-03 Sửa / xóa (D43)
- **Sửa:** nút **Sửa** → popup Sửa bản ghi cân (cân, BCS, thời điểm đo – D94 bỏ phương pháp, vòng ngực, dài thân; ghi chú tùy chọn, điền sẵn ghi chú lần sửa gần nhất) → **Lưu chỉnh sửa** → kiểm như UC-01 + version → R-08-07 → R-08-08 → MSG-FE08-05.
- **Xóa:** nút **Xóa** → popup xác nhận "Xóa lần đo?" → **Xóa** → `EXCLUDE` (loại trừ mềm) + version → R-08-07 → R-08-08 → MSG-FE08-06.

---

## 6. Màn hình và trường

### SCR-29 Tăng trưởng & BCS (đàn)

| # | Trường | Loại | Nội dung |
|---|---|---|---|
| 1 | Search / Tìm | Ô chữ | Mã hiển thị hoặc số tai |
| 2 | Pen, Herd group, Life stage / Chuồng, Nhóm đàn, Giai đoạn | Dropdown | — |
| 3 | Period / Khoảng ADG | Chọn | 30 / 90 (mặc định) / 180 ngày |
| 3a | Tabs / Tab tình trạng | Tab | Tất cả / Quá hạn cân (n) / BCS thấp (n) / ADG thấp (n); số trên tab không đổi khi đổi tab. Nút "Xem" ở khối chỉ số mở tab tương ứng (D74) |
| 4 | Ô: Weighing overdue / Quá hạn cân | Số | Bò ACTIVE không có cân VALID trong chu kỳ cân (tham số, mặc định 30 ngày). D93: chữ "bò quá hạn cân (chu kỳ n ngày)" lấy n từ tham số |
| 5 | Ô: ADG below pen average / ADG thấp hơn TB chuồng | Số | Bò có ADG < ADG trung bình của chuồng trong khoảng. D93: chữ gọn "bò ADG dưới TB chuồng"; ô 6 "bò BCS dưới 2,5" |
| 6 | Ô: BCS below 2.5 / BCS dưới 2,5 | Số | BCS mới nhất < 2,5 |
| 7 | Ô: Weighed in cycle / Đã cân trong chu kỳ | Số | D93: "Đã cân x/y con (p%) trong n ngày": x = số bò có cân VALID trong chu kỳ cân, y = số bò theo bộ lọc (chưa lọc tab); thay "số lượt cân 30 ngày" |
| 7a | Ô: Herd average / ADG TB đàn | Số | D93: "ADG TB đàn · kỳ" = ADG trung bình các bò trong phạm vi tính được ADG; dòng phụ "y bò · BCS TB b" (b = BCS trung bình các bò đã chấm). Thay ô "Đang nuôi" (GAP-FE08-03) |
| 8 | Cattle / Bò | Cột | Mã hiển thị; dòng phụ giống · giới tính · tháng tuổi (D93, khi có ngày sinh) · chuồng |
| 9 | Pen / Chuồng | Cột | Mã – tên |
| 10 | Latest weight / Cân gần nhất | Cột | kg, kèm thay đổi so với lần cân VALID trước ("+25 kg" xanh / "−12 kg" đỏ); chỉ ghi "ước tính" khi cơ sở là ước tính (D93) |
| 11 | Weighed on / Ngày cân | Cột | Sắp xếp được; dòng phụ "Hôm nay" / "n ngày trước", tô cam khi quá hạn cân (D93) |
| 12 | ADG | Cột | kg/ngày theo khoảng đã chọn; "—" khi không tính được, dòng phụ nêu lý do: "Chưa cân trong kỳ" / "1 lần cân trong kỳ" / "Cách nhau dưới 14 ngày" (D93) |
| 13 | BCS | Cột | BCS gần nhất |
| 14 | Status / Tình trạng | Huy hiệu | Đủ các cờ của bò: Quá hạn cân / ADG thấp / BCS thấp; không có cờ → Bình thường (D74); D93: bò chưa có lần cân nào và chưa đến hạn → "Chưa cân" |
| 15 | Open / Mở | Thao tác dòng | Mở SCR-30 |

### SCR-30 Tab Cân & BCS

| # | Trường | Hiện với | Nội dung |
|---|---|---|---|
| 1 | Record weight & BCS / Ghi cân & BCS | Owner, Manager | Mở popup |
| 2 | Latest weight / Cân gần nhất | Tất cả | kg, ngày, cơ sở |
| 3 | Tăng cân bình quân (ADG) | | kg/ngày theo kỳ 90 ngày (bò Vỗ béo có cân mục tiêu: 60 ngày); nhãn ghi kỳ ("· 60 ngày"); D91: dòng phụ ghi đúng hai lần cân dùng để tính hai dòng "342 kg (01/10) → 99 kg (29/11)" / "Giảm 243 kg trong 59 ngày" hoặc lý do chưa tính được; số âm dùng dấu "−"; không quy đổi kg/tháng |
| 4 | Finishing projection / Dự kiến xuất chuồng | Bò FATTENING có cân mục tiêu | "Mục tiêu 450 kg · dự kiến dd/mm/yyyy (n ngày)", ô "Tính theo ADG" chỉ ghi "−4,12 kg/ngày" trên một dòng (D91; căn cứ đã có ở #3) / "Đạt cân mục tiêu" / "Chưa đủ số lần cân" / D91: có ADG 60 ngày mà ≤ 0 thì "Cân không tăng trong 60 ngày gần nhất nên chưa dự kiến được." |
| 4a | Tiến độ vỗ béo | Bò FATTENING có cân mục tiêu | D91: % = cân hiện tại ÷ cân mục tiêu (tối đa 100%), nhãn "cân mục tiêu"; dưới vòng "99 / 450 kg"; nhãn "Đã tăng n kg từ dd/mm" hoặc "Giảm n kg so với dd/mm" (màu cảnh báo) tính từ lần cân VALID đầu tiên |
| 5 | Latest BCS / BCS gần nhất | | Giá trị / thang (ví dụ "3,0 / 5"; D52 bỏ "thang trại v1") |
| 6 | Number of measurements / Số lần đo | | Số lần đo VALID (không đếm lần đã xóa), kèm "n đã sửa" |
| 7 | Weight chart / Biểu đồ cân | | Cân VALID theo thời gian; đo và ước tính dùng ký hiệu khác nhau; không vẽ bản ghi loại trừ; D91: vẽ mọi lần cân VALID (không cắt 120 ngày), mỗi ngày một điểm là lần cân cuối cùng trong ngày (cùng mốc ADG dùng) |
| 8 | Measured at / Thời điểm đo | | dd/mm/yyyy HH:mm, sắp xếp được; D94: lần đo chỉ có ngày (00:00) chỉ hiện dd/mm/yyyy |
| 9 | Weight, Method / Cân, Phương pháp | | kg; cân điện tử / thước dây (vòng ngực × dài) / ước lượng khác (thước dây, ước lượng chỉ còn ở bản ghi cũ – D94), kèm cơ sở |
| 10 | BCS | | — |
| 11 | Change / Thay đổi (D91) | | "+n kg" / "−n kg" so với lần cân VALID trước, dòng phụ "so với HH:mm" (cùng ngày) hoặc "so với dd/mm"; lần cân đầu "Lần cân đầu"; lần chỉ chấm BCS "—" |
| 12 | Measured by / Người đo | | Tên |
| 13 | Status / Trạng thái | | VALID (kèm "Đã sửa"); dòng EXCLUDED không hiện trong bảng, chỉ thấy nhãn "Đã xóa" khi mở đúng bản ghi từ dòng thời gian |
| 14 | Actions / Thao tác | Owner, Manager | Hai nút "Sửa" và "Xóa" (D43) |
| 15 | Next weighing / Lần cân tới | | Hạn từ REM-01; bò Vỗ béo kèm "≈ n kg" = cân gần nhất + ADG 60 ngày × số ngày, chỉ khi ADG > 0 (D91: ADG ≤ 0 ghi "Cân không tăng nên không ước tính", ô ADG bỏ quy đổi kg/tháng) |

### Popup Ghi nhận cân

Tên popup "Ghi nhận cân", không có dòng mô tả dưới tên; các ô không có chú thích phụ (giới hạn vẫn kiểm và báo lỗi như bảng dưới).

| # | Trường | Loại | Bắt buộc | Ràng buộc | Mặc định | Lỗi |
|---|---|---|---|---|---|---|
| 1 | Cattle / Bò | Chỉ đọc | — | Mã, tên, giống, giới tính, chuồng | — | — |
| 2 | Measured on / Ngày đo (D94) | Ngày | * | Không tương lai, không trước ngày nhập đàn; không chọn giờ phút – đo hôm nay thì tự lấy giờ hiện tại, ngày trước đó lấy đầu ngày | Hôm nay | MSG-COM-06, MSG-COM-07, MSG-COM-15 |
| 3 | Measured by / Người đo | Dropdown | — | Thành viên ACTIVE | Người dùng | — |
| 7 | Weight (kg) / Cân | Số (1 chữ số thập phân) | * khi không có BCS | 1–1.500; cân điện tử (D94: bỏ ô Phương pháp, Vòng ngực, Dài thân) | — | MSG-FE08-02, MSG-FE08-03 |
| 8 | BCS | Ô chọn, cùng hàng với Cân (D94) | * khi không có cân | "Không chấm" hoặc thang trại (mặc định 1,0–5,0 bước 0,5) | Không chấm | MSG-FE08-02 |
| 9 | Note / Ghi chú | Ô chữ dài | — | ≤ 500 | — | MSG-COM-10 |
| 10 | Cancel / Save assessment – Hủy / Lưu | Nút | — | — | — | MSG-FE08-04 (xác nhận), MSG-COM-13, MSG-COM-17, MSG-COM-02; thành công MSG-FE08-01 |

### Popup Sửa bản ghi cân (D43)

| # | Trường | Loại | Bắt buộc | Ràng buộc | Lỗi |
|---|---|---|---|---|---|
| 1 | Tiêu đề | Chỉ đọc | — | "Sửa bản ghi cân" · mã bò · thời điểm đo của bản ghi | — |
| 2 | Field / Current / New | Bảng | — | Dòng: Cân, BCS, Ngày đo (D94 bỏ Phương pháp, Vòng ngực, Dài thân; không đổi ngày thì giữ thời điểm cũ, đổi ngày thì lấy đầu ngày); ràng buộc như popup ghi | MSG-FE08-02, MSG-FE08-03, MSG-COM-07, MSG-COM-15 |
| 3 | Note / Ghi chú | Ô chữ dài | — | ≤ 500; điền sẵn ghi chú của lần sửa gần nhất | MSG-COM-10 |
| 4 | Hủy / Lưu chỉnh sửa | Nút | — | — | MSG-COM-05, MSG-COM-02; thành công MSG-FE08-05 |

### Popup Xóa lần đo (D43)

| # | Trường | Loại | Bắt buộc | Ràng buộc | Lỗi |
|---|---|---|---|---|---|
| 1 | Tiêu đề | Chỉ đọc | — | "Xóa lần đo?" · mã bò · thời điểm, cân, BCS, phương pháp của lần đo | — |
| 2 | Nội dung | Chỉ đọc | — | Lần đo không còn được tính vào cân hiện tại, ADG, dự kiến xuất bán và không hiện trong lịch sử đo | — |
| 3 | Hủy / Xóa | Nút | — | Gửi `EXCLUDE`, không cần ghi chú | MSG-COM-05, MSG-COM-02; thành công MSG-FE08-06 |

---

## 7. Hợp đồng dữ liệu FE ↔ BE

| # | Thao tác | Vào | Ra | Lỗi | Route (code hiện có) |
|---|---|---|---|---|---|
| A1 | Danh sách tăng trưởng đàn | `q?, penId?, herdGroup?, lifeStage?, flag? (WEIGHING_OVERDUE\|LOW_ADG\|LOW_BCS, D74), windowDays (30\|90\|180), page, size, sort?` | `{summary {WEIGHING_OVERDUE, LOW_ADG, LOW_BCS, WEIGHED_RECENTLY (D93)}, scopeCount, weighingIntervalDays, averageAdg?, averageBcs? (D93), items[{cattleId, code, breed, sex, pen, weightKg, basis, weighedOn, adg?, bcs?, flags, ageMonths?, changeKg?, windowWeighings (D93)}], total}` | COM-03 | `GET /api/farms/{farmId}/growth` |
| A2 | Tăng trưởng một con | `windowDays?` | `{latestWeight {kg, date, basis}, adg90, finishing {target?, projectedDate?, days?, reached, insufficient}, latestBcs {value, scale}, count, correctedCount, chart[{at, kg, basis}], history[{id, measuredAt, weightKg, method, girthCm?, lengthCm?, basis, bcs, adg?, measuredBy, status, corrected, version, source (MANUAL\|HERD_ENTRY, D92)}], nextWeighingDue}` | COM-08 | `GET /api/farms/{farmId}/cattle/{cattleId}/growth` |
| A3 | Ghi | `measuredAt, measuredById?, weightKg?, bcs?, note?, confirmLargeChange?` (D94 bỏ `method`, `girthCm`, `lengthCm`) + `Idempotency-Key` | Bản ghi | FE08-02, FE08-03, FE08-04 (cần `confirmLargeChange`), COM-07, COM-15, COM-13, COM-17, COM-02 | `POST /api/farms/{farmId}/cattle/{cattleId}/growth` |
| A4 | Sửa / xóa | `action: CORRECT\|EXCLUDE, values?, reason? (ghi chú tùy chọn ≤ 500, D43), expectedVersion` + `Idempotency-Key` | Bản ghi | FE08-02, FE08-03, COM-07, COM-10, COM-05, COM-02 | `POST /api/farms/{farmId}/cattle/{cattleId}/growth/{id}/correction` |

---

## 8. Thông báo

| Mã | Kiểu | Nội dung VN (đề xuất) |
|---|---|---|
| MSG-FE08-01 | Toast thành công | Đã lưu đánh giá cho {cattle_code}. |
| MSG-FE08-02 | Trên form | Hãy nhập cân, BCS hoặc cả hai. |
| MSG-FE08-03 | Dưới trường | Cân phải từ 1 đến 1.500 kg. |
| MSG-FE08-04 | Hộp thoại xác nhận | Cân mới ({new} kg) chênh hơn 20 % so với lần cân trước ({last} kg ngày {date}). Vẫn lưu? |
| MSG-FE08-05 | Toast thành công | Đã sửa bản ghi cân. Giá trị trước khi sửa vẫn được lưu trong lịch sử. |
| MSG-FE08-06 | Toast thành công | Đã xóa lần đo {measured_at}. (D43) |
| MSG-FE08-07 | Popup | Cân lúc nhập chỉ sửa hoặc xóa được qua phiếu nhập. (D92) |

---

## 9. Test case

| Mã | Given | When | Then | Tầng | Nguồn |
|---|---|---|---|---|---|
| TC-08-01 | Popup | Không có cân, không có BCS | MSG-FE08-02 | U, H | R-08-01 |
| TC-08-02 | Popup | Cân 0 / 1 / 1.500 / 1.500,1 | Lỗi / OK / OK / Lỗi | U, H | R-08-02 |
| TC-08-03 | Thang 1–5 bước 0,5 | BCS 3,3 / 5,5 | Lỗi | U, H | R-08-02 |
| TC-08-04 | Bò nhập 10/10 | Đo lúc 09/10 / ngày mai | MSG-COM-15 / MSG-COM-07 | I | R-08-03 |
| TC-08-05 | Bản ghi cũ thước dây 300 kg (D94) | Sửa chỉ BCS; rồi sửa cân 310 kg | Lần 1 giữ Thước dây · ước tính và số đo; lần 2 thành Cân điện tử · thực tế, bỏ số đo thước dây | U, I | R-08-04 |
| TC-08-06 | Ghi cân 322 kg (D94) | Lưu | Cân điện tử, cơ sở MEASURED; popup không có Phương pháp / thước dây; client không gửi phương pháp, cơ sở hay số đo thước dây | U, H | R-08-04 |
| TC-08-07 | Cân VALID 300 kg ngày 01/11 | Ghi 370 kg ngày 10/11 | Hỏi MSG-FE08-04; không xác nhận → không lưu | I, E | R-08-05 |
| TC-08-08 | Cân VALID 300 kg cách 31 ngày | Ghi 370 kg | Không hỏi | I | R-08-05 |
| TC-08-09 | MEASURED 320 (01/11), ESTIMATED 330 (05/11) | Cân hiện tại | 320 kg (MEASURED ưu tiên) | U | GBR-39 |
| TC-08-10 | 300 kg (01/10), 330 kg (31/10) | ADG 90 ngày | 1,0 kg/ngày | U | GBR-39 |
| TC-08-11 | 2 lần cân cách 10 ngày | ADG | "—" | U | GBR-39 |
| TC-08-12 | Xóa 1 lần đo | Xác nhận Xóa | Lần đo không được dùng tính ADG, không vẽ, không hiện trong lịch sử đo, không đếm vào Số lần đo; revision `EXCLUDE` vẫn lưu | U, I | R-08-06, D43 |
| TC-08-13 | Sửa 340 → 342 | Lưu, để trống ghi chú | Hiện 342 + "Đã sửa"; revision giữ 340, ghi chú null; trạng thái VALID | U, I | R-08-07, D43 |
| TC-08-14 | Sửa / xóa | Ghi chú 501 ký tự | MSG-COM-10; không lưu | U, H | R-08-07, D43 |
| TC-08-15 | Hai Manager cùng sửa | Người thứ hai lưu version cũ | MSG-COM-05 | I | R-08-07 |
| TC-08-16 | Có REM-01 cho bò | Ghi cân | REM-01 được giải quyết | I | R-08-08 |
| TC-08-17 | Bò FATTENING mục tiêu 450, ADG 60 ngày 1,0, cân 400 ngày 01/11 | Dự kiến | 20/12 (50 ngày) | U | GBR-107 |
| TC-08-18 | Bò FATTENING cân 455, mục tiêu 450 | — | "Đạt cân mục tiêu"; có REM-13 | I | GBR-107 |
| TC-08-19 | Technician | Gọi ghi cân | 403 | H | R-08-09 |
| TC-08-20 | Manager chọn Technician làm người đo | Lưu | Người đo = Technician, người ghi = Manager | I | UC-01 AF3 |
| TC-08-21 | Bò trên phiếu chết PENDING | Ghi mới / xóa bản ghi cũ | MSG-COM-17 / được | I | R-08-10 |
| TC-08-22 | Owner, trại ACTIVE, bò ACTIVE | Ghi cân & BCS, rồi sửa / xóa một bản ghi do Manager ghi | Thành công; người ghi = Owner; bản gốc giữ trong lịch sử sửa | H, I, E | R-08-09, D41 |
| TC-08-23 | Bò mua 300 kg ngày nhập, sau 30 ngày cân 330 kg (D92) | Mở SCR-30 | Lịch sử có "Cân lúc nhập · thực tế" không có Sửa / Xóa; ADG = 1,00 kg/ngày tính từ cân lúc nhập; gọi API sửa bản ghi đó → MSG-FE08-07 | I, E | R-08-11 |

---

## 10. Điểm SRS chưa rõ

| # | Câu hỏi | Đề xuất | Quyết định (07/11/2026) |
|---|---|---|---|
| Q1 | Trạng thái VOIDED của bản ghi cân xuất hiện khi nào? (UC-03 chỉ có Sửa và Loại trừ) | Chỉ khi hủy nhập / hủy phiếu (hệ thống), người dùng không chọn | Theo đề xuất |
| Q2 | "Ngưỡng 20 %" và "30 ngày" có là tham số trại không? | Hằng số | Theo đề xuất |
| Q3 | Thang BCS 1–9 thì ô tổng hợp "BCS dưới 2,5" tính thế nào? | Quy đổi theo tỷ lệ thang, hoặc chỉ hiện với thang 1–5 | Quy đổi theo tỷ lệ thang: thang 1–9 dùng ngưỡng dưới 4,0 (tương đương 2,5 trên thang 1–5) |

---

## 11. Lịch sử

| Ngày | Phiên bản SRS | Thay đổi | Người |
|---|---|---|---|
| 06/11/2026 | 28/10/2026 | Bản đầu, viết lại từ SRS; Route theo code hiện có | Claude (cho TuanPQ duyệt) |
| 07/11/2026 | 28/10/2026 | Nhóm chốt SRS 28/10 và bộ spec làm nguồn yêu cầu (D12). Câu hỏi mục 10 theo dõi tại `OPEN_QUESTIONS.md` | Tuấn |
| 07/11/2026 | 28/10/2026 | Chốt các câu hỏi mục 10 (cột Quyết định), ghi tại `OPEN_QUESTIONS.md` | Tuấn |
| 22/11/2026 | 28/10/2026 | D43: tách Sửa / Xóa (xóa = loại trừ mềm), ghi chú không bắt buộc, popup Xóa lần đo, MSG-FE08-06; popup Ghi nhận cân bỏ "Ước lượng khác" và ô cơ sở; ADG ghi số ngày thực tế | Tuấn |
| 24/11/2026 | 28/10/2026 | D72: danh sách tăng trưởng và tab hồ sơ theo Bento (khối Cần cân lại / Cần chú ý / Đang nuôi; khối Cân gần nhất cạnh biểu đồ); lịch sử đo bỏ cột Trạng thái | Tuấn |
| 24/11/2026 | 28/10/2026 | D74: tab lọc theo tình trạng ở danh sách tăng trưởng, nút "Xem" ở khối chỉ số; A1 thêm tham số `flag`; cột Tình trạng hiện đủ các cờ | Tuấn |
| 29/11/2026 | Report 3 v1.2 | D91: ADG tính theo ngày cân như backend; ô ADG ghi kỳ và hai lần cân dùng để tính; "Tính theo ADG" một dòng; lịch sử đo đổi cột ADG thành Thay đổi (kg); không ước tính cân khi ADG ≤ 0; dự kiến xuất bán nói rõ "cân không tăng"; tiến độ vỗ béo = cân hiện tại ÷ mục tiêu; biểu đồ một điểm mỗi ngày | Tuấn |
| 29/11/2026 | Report 3 v1.2 | D92: "Cân lúc nhập" là lần cân đầu tiên (R-08-11, MSG-FE08-07, TC-08-23); A2 `history[].source` | Tuấn |
| 29/11/2026 | Report 3 v1.2 | D93: danh sách tăng trưởng – ô "Đã cân x/y con", ô "ADG TB đàn" thay "Đang nuôi", chữ ô gọn; cột Bò có tháng tuổi, Cân gần nhất có thay đổi, Ngày cân có "n ngày trước", ADG trống có lý do, tình trạng "Chưa cân"; A1 bỏ `activeCount`, `WEIGHINGS_30_DAYS` | Tuấn |
| 29/11/2026 | Report 3 v1.2 | D94: popup ghi / sửa cân bỏ Phương pháp và thước dây (lần cân mới luôn là cân điện tử); BCS là ô chọn cùng hàng với Cân; chỉ chọn Ngày đo (mặc định hôm nay, tự lấy giờ hiện tại); A3 bỏ `method`, `girthCm`, `lengthCm` | Tuấn |
