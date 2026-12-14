# Câu hỏi còn mở trong bộ spec

Nguồn: mục 10 của 23 spec theo SRS 28/10/2026 (quyết định D12). Mỗi câu cần một quyết định. Câu nào làm thay đổi SRS thì sửa SRS trước, rồi sửa spec và ghi vào `docs/REQUIREMENT_DECISIONS.md`.

Cột **Quyết định**: để trống = chưa chốt; ghi `Theo đề xuất`, `Khác: …` hoặc `Hoãn`. **Người chốt** mặc định là chủ feature; câu chạm feature khác thì trao đổi với chủ feature đó.

Tổng: 123 câu – AnNT 28, DucNV 27, LamKD 19, TaiDX 28, TuanPQ 20, cả nhóm 1.

Ngày 07/11/2026 thêm 10 câu (FE-03 Q5, FE-12 Q5, FE-14 Q6, FE-23 Q7–Q12, Chung Q1) khi dọn thư mục `docs/`: lấy từ đối chiếu FE–BE phần thức ăn (01/11), đối chiếu Figma với frontend (02/11) và báo cáo triển khai backend (28–29/10).

Ngày 08/11/2026 thêm 5 câu (FE-02 Q5–Q9) khi làm UC-FE02-02 đến UC-FE02-05: chỗ SRS mâu thuẫn, đọc được hai cách hoặc cần chọn cách lưu.

Ngày 14/11/2026 thêm FE-03 Q6 khi làm UC-FE03-03 (D27): cách SCR-15 hiển thị link của lời mời đã hủy / hết hạn, hoãn sang UC4.

Ngày 09/11/2026 thêm FE-19 Q6: DucNV chốt cách tính số ngày còn lại trên SCR-57 (D14), sau đó xác nhận làm UC-FE19-01 gồm backend và nối SCR-57. FE-19 Q3 chốt riêng UC-01, còn UC-03, 04, 05 chờ xác nhận.

Ngày 16/11/2026 thêm FE-19 Q11: Owner muốn hủy yêu cầu thanh toán trong khi SRS (GBR-70) không cho hủy; chốt D38.

Ngày 18/11/2026: FE-16 Q2 được chốt kèm D41 (Owner có toàn bộ quyền của Manager và Technician trong trại).

| FE | Mã | Câu hỏi | Đề xuất trong spec | Quyết định | Người chốt | Ngày |
|---|---|---|---|---|---|---|
| FE-01 | Q1 | Vượt giới hạn 5 email / giờ: SRS không có mã thông báo riêng | Dùng MSG-COM-02 hoặc thêm MSG-FE01-17 "Bạn đã gửi quá nhiều yêu cầu, thử lại sau {time}" |  | LamKD |  |
| FE-01 | Q2 | Thêm mật khẩu khi xác thực Google đã quá 5 phút: SRS không ghi thông báo | Tự chuyển sang Google xác thực lại, không cần thông báo |  | LamKD |  |
| FE-01 | Q3 | Họ tên chỉ gồm ký tự đặc biệt / số có hợp lệ không? | Chỉ kiểm độ dài 2–100 sau trim (đúng như SRS) |  | LamKD |  |
| FE-01 | Q4 | SĐT có cho phép khoảng trắng / dấu chấm (`0912 345 678`) không? | Cho nhập, chuẩn hóa bỏ khoảng trắng và dấu chấm trước khi kiểm |  | LamKD |  |
| FE-01 | Q5 | "Trang đã yêu cầu trước khi đăng nhập" lưu ở đâu, bao lâu? | Lưu trong tham số `redirect` của URL, chỉ nhận đường dẫn nội bộ |  | LamKD |  |
| FE-02 | Q1 | UC-FE02-03 và UC-FE02-04 không có đặc tả Part II; luồng ở mục 5 suy từ Part I và SCR-11 / 12 | Chủ dự án xác nhận | Theo đề xuất: đã xác nhận luồng UC-FE02-03 và UC-FE02-04 (mục 5) | DucNV | 08/11/2026 |
| FE-02 | Q2 | Đổi múi giờ trại khi đã có dữ liệu: dữ liệu cũ hiển thị lại theo múi giờ mới? | Chỉ cho đổi khi trại chưa có bò, hoặc cảnh báo | D39: mọi trại dùng UTC+07:00 cố định. SCR-11 chỉ đọc. API chuẩn hóa các mã cũ cùng lệch +07:00; từ chối mã khác (MSG-COM-10). | Người dùng xác nhận | 17/11/2026 |
| FE-02 | Q3 | Danh mục tỉnh / thành: theo danh mục sau sáp nhập 2025 (34 tỉnh) hay 63 tỉnh cũ? | 34 tỉnh, lưu mã | Khác: 34 tỉnh, **lưu tên** (SRS không quy định lưu mã); backend từ chối tên ngoài danh sách (MSG-COM-10) | DucNV | 08/11/2026 |
| FE-02 | Q4 | "Số ngày còn lại" khi đang SUSPENDED có hiện không? | Vẫn hiện (kỳ dịch vụ không đổi khi tạm ngưng) | Theo đề xuất; không có kỳ hiện tại (hết kỳ, chờ thanh toán) thì hiện "—" | DucNV | 08/11/2026 |
| FE-02 | Q5 | Nút "Thanh toán để kích hoạt" / "Gia hạn" trên SCR-09 mở SCR-57 (UC-FE02-02 AF1) hay SCR-58 (bảng nút SCR-09; trigger UC-FE19-02)? SRS mâu thuẫn | SCR-58 kèm MSG-FE02-03 | Theo đề xuất: chờ thanh toán → SCR-58 lần đầu (`/dang-ky-goi`), hết hạn → SCR-58 gia hạn (`/goi-dich-vu/gia-han`), kèm banner MSG-FE02-03; sửa AF1 mục 5 | DucNV | 08/11/2026 |
| FE-02 | Q6 | UC-FE02-02 bước 2 đọc được là Manager / Technician không thấy trại không ACTIVE; AF3, bảng nút SCR-09 và TC-02-11 lại nói thẻ bị khóa | Hiện thẻ khóa kèm MSG-FE02-04 | Theo đề xuất | DucNV | 08/11/2026 |
| FE-02 | Q7 | AF4 "chỉ có 1 trại khả dụng → mở thẳng": "khả dụng" là gì, áp dụng lúc nào? | Chỉ ngay sau đăng nhập, khi danh sách có đúng 1 trại và trại đó ACTIVE; mở từ nút đổi trại thì vẫn hiện SCR-09 để còn "Đăng ký trại mới" | Theo đề xuất | DucNV | 08/11/2026 |
| FE-02 | Q8 | Manager / Technician mở SCR-11 (gõ đường dẫn hoặc link cũ): hiện MSG-COM-01 (TC-02-17) hay đưa về trang chủ? | Hiện MSG-COM-01 | Khác: đưa về trang chủ của vai trò, không tải dữ liệu trại; API vẫn trả 403 MSG-COM-01 | DucNV | 08/11/2026 |
| FE-02 | Q9 | Lịch sử thay đổi dịch vụ (Farm Service Change, mục 3.3) lưu ở bảng riêng hay trong audit? | Dùng audit đang có: mỗi lần tạm ngưng / khôi phục ghi một dòng `FARM_SERVICE_SUSPEND` / `FARM_SERVICE_RESTORE` gồm PM, thời điểm, trạng thái trước / sau, lý do; bất biến (BR-D29); không thêm bảng, không migration | Theo đề xuất | DucNV | 08/11/2026 |
| FE-03 | Q1 | UC-01 AF2 (email của thành viên INACTIVE): SRS không có mã thông báo | Thêm MSG-FE03-21 "{email} là thành viên đã ngưng. Kích hoạt lại thay vì mời?" kèm nút mở popup | Theo đề xuất, D25; giữ vai trò hiện tại, bắt buộc ngày hiệu lực/lý do | DucNV / người dùng xác nhận | 11/11/2026 |
| FE-03 | Q2 | UC-FE03-02, 05, 07 không có đặc tả Part II; luồng suy từ SCR | Chủ dự án xác nhận | Chốt riêng UC2 theo D26: BE + SCR-14, đọc khi trại không ACTIVE, PENDING/newest mặc định, paging/counts, hết hạn tại lần đọc, làm mới theo thao tác. Chốt UC5 theo D29: Owner xem ở mọi trạng thái dịch vụ, tab Quản lý/Kỹ thuật viên chỉ người ACTIVE, thêm thời điểm tham gia, A1 trả cả danh sách kèm counts/actions, bảng quyền đủ Table III-2. Chốt UC7 theo D31: A9/A10 + SCR-16, hiện cả tài khoản chưa xác minh, tìm tên/email giữ dấu, lọc vai trò ACTIVE (Không có gồm đã thu hồi), tên tiếng Việt, 20 dòng/trang, trại tham gia = membership ACTIVE, thêm `created_at`, bỏ SĐT, giờ Asia/Ho_Chi_Minh | DucNV / người dùng xác nhận | 12/11/2026, 14/11/2026 |
| FE-03 | Q3 | Đổi vai trò với ngày hiệu lực trong quá khứ: quyền áp dụng ngay hay tính lại quá khứ? | Áp dụng từ request kế tiếp; ngày hiệu lực chỉ để ghi lịch sử | Theo đề xuất, D30: chỉ chặn ngày tương lai theo múi giờ trại; ngày hiệu lực lưu ở lịch sử farm_membership_change | DucNV / người dùng xác nhận | 14/11/2026 |
| FE-03 | Q4 | Tài khoản bị tạm ngưng có được nhận lời mời / được cấp quyền platform không? | Không được cấp quyền platform khi đang tạm ngưng | Chốt riêng lời mời theo D25: được nhận nếu chưa là thành viên; chỉ chấp nhận sau khôi phục và còn hạn. Phần quyền platform trước chốt D33, nay đã xóa toàn bộ UC-FE03-09 theo D96 | DucNV / người dùng xác nhận | 11/11/2026, 14/11/2026, 08/12/2026 |
| FE-03 | Q5 | Sidebar SA có mục riêng "Quyền nhân sự nền tảng" theo Figma; SRS SCR-16 coi đây là popup của Tài khoản người dùng. FE đang theo Figma | Theo SRS (D12), sửa FE; nếu giữ Figma thì ghi quyết định mới vào `REQUIREMENT_DECISIONS.md` | Trước chốt D33 bỏ trang/sidebar và mở popup trên SCR-16; nay xóa hẳn cả popup và route chuyển hướng `/nen-tang/quyen/*` theo D96 | DucNV / người dùng xác nhận | 14/11/2026, 08/12/2026 |
| FE-03 | Q6 | Link của lời mời đã Hủy / hết hạn: SCR-15 phải hiện trạng thái và hạn (SRS dòng 3146), JOB-08 chỉ xóa hash sau 7 ngày (dòng 5628); code xóa hash ngay khi Hủy / JOB-02 nên chỉ báo "Liên kết không hợp lệ" | Giữ hash tới JOB-08; backend trả FE03-08 kèm trạng thái và hạn; SCR-15 hiển thị | Theo đề xuất, làm trong UC4 (D28): giữ hash tới JOB-08, MSG-FE03-08 kèm trạng thái và hạn, SCR-15 hiển thị | DucNV / người dùng xác nhận | 14/11/2026 |
| FE-04 | Q1 | UC-FE04-01 → 04 không có đặc tả Part II; luồng suy từ SCR-17 và popup | Chủ dự án xác nhận |  | AnNT |  |
| FE-04 | Q2 | "Tuổi / cân tối thiểu" khi bò chưa có lần cân nào | Kết quả "Không áp dụng" cho tiêu chí cân |  | AnNT |  |
| FE-04 | Q3 | Mã chuồng phân biệt hoa thường không (`c-01` và `C-01`)? | Không phân biệt; lưu chữ hoa |  | AnNT |  |
| FE-04 | Q4 | Ngưng chuồng với ngày hiệu lực trong quá khứ: có chặn các lần xếp đã ghi sau ngày đó không? | Không ảnh hưởng dữ liệu đã có |  | AnNT |  |
| FE-05 | Q1 | Độ dài tối đa của lý do đổi mục đích / giai đoạn: SRS không ghi | 500 ký tự như các popup khác |  | AnNT |  |
| FE-05 | Q2 | Lịch sử thay đổi hồ sơ xem ở đâu ngoài dòng thời gian? | Chỉ qua dòng thời gian (FE-16, chip "Mục đích / giai đoạn") |  | AnNT |  |
| FE-05 | Q3 | Định dạng mã thẻ do hệ thống tạo | Chuỗi ngẫu nhiên không đoán được, không chứa mã hiển thị |  | AnNT |  |
| FE-05 | Q4 | Đổi số tai có cần ngày hiệu lực và lý do không? (SRS chỉ bắt buộc cho mục đích, giai đoạn) | Không bắt buộc; vẫn lưu lịch sử |  | AnNT |  |
| FE-05 | Q5 | Lọc "Chờ xuất" trong trạng thái đàn có gồm cả phiếu chết PENDING không? | Có (cả 2 loại chờ) |  | AnNT |  |
| FE-06 | Q1 | UC-FE06-02, 04 không có đặc tả Part II; luồng suy từ SCR | Chủ dự án xác nhận |  | AnNT |  |
| FE-06 | Q2 | Mã thông báo khi trùng tên đối tác: SRS không có | Thêm MSG riêng hoặc dùng MSG-COM-10 kèm tham số |  | AnNT |  |
| FE-06 | Q3 | Sửa "Ngày nhập" của phiếu mua có cần kiểm với sự kiện của **mọi** bò trong phiếu không? | Có (áp cho mọi bò) |  | AnNT |  |
| FE-06 | Q4 | Chuồng nhận của phiếu FARM_BORN có kiểm tiêu chí chuồng không? | Có, như phiếu mua (GBR-21 áp cho UC-FE06-01) |  | AnNT |  |
| FE-06 | Q5 | "In phiếu" ra định dạng gì? | PDF A4 |  | AnNT |  |
| FE-07 | Q1 | Danh sách thông báo phân tab ở FE hay BE? | BE nhận `tab` và trả `counts` |  | TaiDX |  |
| FE-07 | Q2 | Rich text lưu dạng gì? | Markdown hoặc HTML đã lọc theo danh sách thẻ cho phép (đậm, nghiêng, ul, ol, a) |  | TaiDX |  |
| FE-07 | Q3 | Có xóa được nháp không? SRS không nêu | Có, chỉ tác giả |  | TaiDX |  |
| FE-07 | Q4 | Người nhận chọn tên bị đổi vai trò (Technician → Manager) trước khi đăng, tác giả là Manager | Bị loại khi đăng (R-07-05) |  | TaiDX |  |
| FE-08 | Q1 | Trạng thái VOIDED của bản ghi cân xuất hiện khi nào? (UC-03 chỉ có Sửa và Loại trừ) | Chỉ khi hủy nhập / hủy phiếu (hệ thống), người dùng không chọn | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-08 | Q2 | "Ngưỡng 20 %" và "30 ngày" có là tham số trại không? | Hằng số | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-08 | Q3 | Thang BCS 1–9 thì ô tổng hợp "BCS dưới 2,5" tính thế nào? | Quy đổi theo tỷ lệ thang, hoặc chỉ hiện với thang 1–5 | Quy đổi theo tỷ lệ thang: thang 1–9 dùng ngưỡng dưới 4,0 (tương đương 2,5 trên thang 1–5) | TuanPQ | 07/11/2026 |
| FE-09 | Q1 | Độ dài lý do dừng lịch: SRS không ghi | ≤ 500 | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-09 | Q2 | UC-FE09-01, 03, 04, 07 không có đặc tả Part II; luồng suy từ SCR | Chủ dự án xác nhận | Theo các màn hình SCR trong SRS 28/10 | TuanPQ | 07/11/2026 |
| FE-09 | Q3 | Sửa lịch đổi **vắc-xin** khi đã có mũi DONE có được không? | Không – dừng lịch và tạo lịch mới | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-09 | Q4 | "Gần đây" ở R-09-04 là bao nhiêu ngày? | Trong khoảng nhắc lại, mặc định 30 ngày | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-09 | Q5 | Mũi nhắc lại khi lịch có số mũi 1 và không có nhắc lại | Không tạo | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-10 | Q1 | "Diễn biến mới nhất" ở popup Cập nhật / Đóng ca có bắt buộc không? UC-03 E1 nói thiếu "progress, description" → MSG-COM-06 | Bắt buộc khi Giữ trạng thái; không bắt buộc khi Đóng / đổi trạng thái | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-10 | Q2 | UC-FE10-01 không có đặc tả Part II | Theo SCR-36, SCR-37 | Theo SCR-36, SCR-37 | TuanPQ | 07/11/2026 |
| FE-10 | Q3 | Code có "sửa việc đóng ca" (closure-correction) – SRS không có | Bỏ, hoặc bổ sung UC vào SRS | Bỏ: không làm chức năng sửa việc đóng ca (không có trong SRS); gỡ route hiện có khi làm FE-10 | TuanPQ | 07/11/2026 |
| FE-10 | Q4 | Chẩn đoán nghi ngờ có danh mục chuẩn không? | Không – chữ tự do + gợi ý từ dữ liệu trại | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-11 | Q1 | UC-FE11-01 không có đặc tả Part II | Theo SCR-38, SCR-39 | Theo SCR-38, SCR-39 | TuanPQ | 07/11/2026 |
| FE-11 | Q2 | Kiểm trùng 12 giờ áp cho phối giống không? (MSG-FE11-03 dùng "{event_type}") | Có cho cả động dục và phối, trừ phối lần hai có chủ ý (R-11-08) – cần chốt | Có, áp cho cả động dục và phối; trừ phối lần hai có chủ ý (R-11-08) | TuanPQ | 07/11/2026 |
| FE-11 | Q3 | Động dục trên bò Đã phối → trạng thái Động dục; nếu sau đó khám CÓ THAI cho lần phối cũ? | Khám CÓ THAI thắng (Table 3.4-3 "Any → PREGNANT") | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-12 | Q1 | UC-02 POST-2 viết "returns to OPEN" sau KHÔNG CÓ THAI – mâu thuẫn tên trạng thái | Hiểu là Chờ phối (AWAITING_BREEDING) theo Table 3.4-3 | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-12 | Q2 | UC-FE12-01 không có đặc tả Part II | Theo SCR-39 | Theo SCR-39 | TuanPQ | 07/11/2026 |
| FE-12 | Q3 | Bê "Đăng ký ngay" không có mã thẻ | Hệ thống cấp mã khi ghi sổ phiếu FARM_BORN (như SCR-25) | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-12 | Q4 | Người khám chọn thành viên hay chữ tự do – cần cả hai? | Cả hai, như người thực hiện ở các popup khác | Theo đề xuất | TuanPQ | 07/11/2026 |
| FE-12 | Q5 | Thẻ tai bê: Figma bắt buộc khi chọn "Đăng ký ngay", SRS không bắt buộc. FE (`CalvingPage`) đang theo Figma | Theo SRS (D12), sửa FE; nếu giữ Figma thì ghi quyết định mới vào `REQUIREMENT_DECISIONS.md` | Theo SRS, không bắt buộc (D36); để trống thì cấp mã khi ghi sổ phiếu FARM_BORN (Q3) | TuanPQ | 15/11/2026 |
| FE-13 | Q1 | Độ dài lý do bỏ đề xuất phiếu chết | ≤ 500 |  | AnNT |  |
| FE-13 | Q2 | UC-FE13-02, 04 không có đặc tả Part II | Theo SCR-41, SCR-76 và popup dùng chung |  | AnNT |  |
| FE-13 | Q3 | Phiếu PENDING có được thêm bò khác không? | Không – mỗi phiếu chết gắn đúng 1 con (GBR-95) |  | AnNT |  |
| FE-13 | Q4 | REM-13 nhắc "đạt cân xuất chuồng": có nút tạo phiếu xuất từ nhắc việc không? | Có, mở SCR-42 với bò đó (SRS: "Owner may start an exit voucher") |  | AnNT |  |
| FE-14 | Q1 | FE-14 không có đặc tả UC ở Part II | Dùng Part III + GBR làm nguồn; bổ sung Part II ở lần sửa SRS sau |  | TaiDX |  |
| FE-14 | Q2 | Có API chi tiết nhắc việc riêng? | Thêm A2; hoặc trả đủ chi tiết trong A1 |  | TaiDX |  |
| FE-14 | Q3 | Nhắc việc có gửi email / thông báo đẩy không? | Không – SRS chỉ nói hiển thị trong trại |  | TaiDX |  |
| FE-14 | Q4 | Thời gian giữ thông báo đã đọc | Giữ vô hạn; phân trang |  | TaiDX |  |
| FE-14 | Q5 | Chuông thông báo trên header cho vai trò nào | Owner (SCR-45), CS / PM / SA (SCR-46), PM (SCR-47) |  | TaiDX |  |
| FE-14 | Q6 | Thanh dưới của Technician: Figma có Trang chủ, Đàn bò, Quét QR, Sinh sản, Thức ăn, Tài khoản; SRS bảng 5.1-1 có Announcements, không có Tài khoản. FE đang theo Figma, thông báo mở từ trang chủ | Theo SRS (D12), sửa FE; nếu giữ Figma thì ghi quyết định mới vào `REQUIREMENT_DECISIONS.md` |  | TaiDX |  |
| FE-15 | Q1 | Không có đặc tả UC ở Part II | Dùng Part III + GBR |  | TaiDX |  |
| FE-15 | Q2 | Mã lỗi khi kỳ > 24 tháng | MSG-COM-10 với nội dung "tối đa 24 tháng" |  | TaiDX |  |
| FE-15 | Q3 | Có xuất báo cáo (Excel / PDF) không? | SRS không yêu cầu – ngoài phạm vi | D84: in báo cáo trên trình duyệt, có thể lưu PDF. Xuất Excel và API tải PDF ngoài phạm vi. | TaiDX | 26/11/2026 |
| FE-15 | Q4 | Kỳ mặc định SCR-49 | 30 ngày như SCR-48 |  | TaiDX |  |
| FE-15 | Q5 | Bộ lọc nào áp dụng cho từng RPT | RPT-03: bỏ giống / giai đoạn; RPT-07: chỉ chuồng; còn lại đủ 4 |  | TaiDX |  |
| FE-15 | Q6 | Cache dashboard | Tính tại thời điểm xem; nếu cache phải hiện thời điểm tính thực |  | TaiDX |  |
| FE-16 | Q1 | Không có đặc tả UC ở Part II | Dùng Part III + GBR-37 |  | AnNT |  |
| FE-16 | Q2 | SRS chỉ nói Manager có Sửa / Hủy trên dòng thời gian; Owner thì sao? | Owner theo quyền sửa của FE nguồn (đề xuất có, đồng nhất với tab nguồn) | Theo đề xuất (D41) | DucNV | 18/11/2026 |
| FE-16 | Q3 | Thứ tự mới nhất trước hay cũ nhất trước | Mới nhất trước |  | AnNT |  |
| FE-16 | Q4 | Trạng thái rỗng, phân trang | "Chưa có sự kiện"; tải thêm theo tháng |  | AnNT |  |
| FE-16 | Q5 | Sự kiện điều trị / đóng ca (FE-10) có Sửa / Hủy từ dòng thời gian? | Không – SRS chỉ liệt kê 5 popup |  | AnNT |  |
| FE-17 | Q1 | Không có đặc tả Part II, không có MSG riêng | Dùng MSG-COM | Theo đề xuất, D34; sửa mã theo bảng MSG-COM của SRS: COM-01 (không phải SA), COM-03 (tải lỗi), COM-04 (rỗng), COM-06 / 11 / 10 (khoảng ngày, kèm gợi ý cố định "Tối đa 12 tháng") | DucNV | 15/11/2026 |
| FE-17 | Q2 | Danh sách đầy đủ mã hành động + allowlist trường trước / sau cho từng mã | Lập bảng ở §3.2 thành phụ lục; mỗi FE nguồn khai báo khi ghi | Khác: D34, danh mục trung tâm ở backend (`PlatformAuditCatalog`, spec §3.2): 30 mã công khai / 8 loại đích, mã lưu giữ nguyên; trường trước / sau chọn khi đọc, không hiện lý do; FE nguồn giữ cách ghi | DucNV | 15/11/2026 |
| FE-17 | Q3 | Kích thước trang | 20 | Theo đề xuất, D34: 20, tối đa 100 | DucNV | 15/11/2026 |
| FE-17 | Q4 | Thời gian lưu giữ audit | Không xóa (append-only) | Theo đề xuất, D34: không có route sửa / xóa (405), không có job dọn | DucNV | 15/11/2026 |
| FE-17 | Q5 | Audit trong trại (thay đổi dữ liệu bò) | Không thuộc audit trung tâm; dùng Record Revision (FE-16) | Theo đề xuất, D34: vẫn ghi vào `audit_log` cho lịch sử trong trại nhưng ngoài danh mục, SCR-51 không hiện (A2 → MSG-COM-08) | DucNV | 15/11/2026 |
| FE-18 | Q1 | Technician có xem SCR-55, SCR-56 không? | Technician xem cả năm tab và lịch sử phiên bản ở chế độ chỉ đọc | D37: theo phân quyền đang chạy. Owner và Manager mới được ghi. | AnNT | 15/11/2026 |
| FE-18 | Q2 | SCR-54 không nêu mã và tên thuốc | Mã như giống; tên ≤ 150 như vắc-xin |  | AnNT |  |
| FE-18 | Q3 | SCR-55 không có trường Mô tả dù entity có | Thêm Mô tả ≤ 500 |  | AnNT |  |
| FE-18 | Q4 | Có xóa giống / thuốc / mục đích chưa dùng không? | Không – SRS chỉ cho xóa vắc-xin chưa dùng | D42: AnNT đồng ý; giống / thuốc / mục đích chỉ sửa hoặc ngưng / dùng lại, bỏ DELETE giống / mục đích; tham chiếu gồm lịch sử, không chỉ bò ACTIVE | AnNT | 22/11/2026 |
| FE-18 | Q5 | Tham số "Chuẩn bị đẻ trước" (30) dùng cho REM-05; "Khám thai sau phối" (28) cho REM-03 – xác nhận REM dùng tham số thay hằng số | Có – Table III-3 ghi giá trị mặc định |  | AnNT |  |
| FE-19 | Q1 | Rút phiên bản đã lên lịch chưa có route | Thêm A14 | D23: người dùng chốt backend + SCR-63, thêm POST /api/platform/plan-prices/{version}/withdraw với Idempotency-Key và expectedVersion | Người dùng / DucNV | 10/11/2026 |
| FE-19 | Q2 | Tra cứu SePay theo khoảng thời gian (SRS nêu "ID or period"), code chỉ có theo ID | Bổ sung tham số `from, to` | Người dùng chốt D19: làm cả theo mã và theo khoảng ngày VN (≤31 ngày, ≤200 dòng, chỉ đọc), PM lưu từng dòng thành chứng từ; webhook và tra cứu cùng giao dịch so theo trường nghiệp vụ | DucNV / người dùng | 10/11/2026 |
| FE-19 | Q3 | UC-FE19-01, 03, 04, 05 không có đặc tả Part II | Theo Part III + GBR; luồng tại mục 5 spec FE-19 | UC-01 đã chốt backend + SCR-57; UC-03 D16, UC-04 D17. Ngày 10/11 người dùng chốt cả sáu đề xuất phần xem UC-05 (D18): BE + SCR-62 hai tab/chi tiết/lịch sử, global counts, ALL mặc định, phân trang20/lọc, che mã còn4 số, refresh theo thao tác và giữ phiên. API-03 ID/khoảng ngày (Q2) và ghi đối soát để gói UC6 | DucNV / người dùng | 10/11/2026 |
| FE-19 | Q4 | Độ dài lý do khóa / mở khóa / rút phiên bản | ≤ 1.000 như quyết định | UC6 theo D19; D23 chốt phần rút bảng giá UC7: lý do trim ≥5 ký tự không phải khoảng trắng, ≤1.000 (Table III-1), lưu cùng người/giờ rút | DucNV / người dùng | 10/11/2026 |
| FE-19 | Q5 | Email cho Owner khi PAID – mẫu nội dung | Theo MSG-FE19-06 | D24: người dùng chốt tiếng Việt, trại/mã/tiền/kỳ hạn/kỳ đã mua/biên lai/link đúng trại; Owner hiện tại, không gỡ SUSPENDED; durable intent và retry độc lập≤24h, không gửi trùng | Người dùng / DucNV | 10/11/2026 |
| FE-19 | Q6 | Cách làm tròn số ngày còn lại trên SCR-57 | Giữ số ngày tròn 24 giờ, làm tròn xuống, thống nhất FE-02 và demo FE-19 | Theo đề xuất: còn 23 giờ → 0 ngày nhưng vẫn có bao phủ tới end; không có kỳ hiện tại → null / "—"; SUSPENDED vẫn đếm theo kỳ (D14) | DucNV | 09/11/2026 |
| FE-19 | Q7 | Bước đã nhận giao dịch trên SCR-59 có hoàn thành khi đúng mã/TK nhưng sai số tiền không? | Có; nhận chứng từ và xác nhận/cấp kỳ là hai bước riêng | Đã chốt theo đề xuất (D15): chứng từ xác thực, IN, đúng env/namespace/TK/mã được hiện đã nhận; vẫn PENDING nếu chưa đạt điều kiện PAID; mã sai không tự gắn | Người dùng / scope DucNV | 09/11/2026 |
| FE-19 | Q8 | SCR-59 tự cập nhật hay chỉ nút Kiểm tra lại? | Tự đọc lại mỗi 5 giây khi PENDING và giữ nút | Đã chốt (D15): không request chồng, dừng PAID/EXPIRED/rời màn, kiểm thêm một lần ở mốc hết hạn; làm backend + nối SCR-58/SCR-59 | Người dùng / scope DucNV | 09/11/2026 |
| FE-19 | Q9 | Giao dịch được PM tra cứu có cần duyệt thêm; lịch sử quyết định lưu yêu cầu liên quan thế nào? | Giao dịch hợp lệ tự xác nhận; lưu yêu cầu theo từng quyết định | Người dùng chốt D21: đủ GBR-72/84 tự PAID/cấp kỳ nguồn SEPAY như webhook; không khớp chỉ lưu chứng từ. ACCEPT luôn lưu yêu cầu xác nhận; HOLD/REJECT lưu ứng viên nếu có, không bắt buộc chọn; lịch sử cũ thiếu liên kết để null | Người dùng | 10/11/2026 |
| FE-19 | Q10 | Mã chính xác của yêu cầu X nhưng X không nhận được: PM chọn được yêu cầu nào? Tra cứu theo mã có cần `Idempotency-Key`? | Chỉ yêu cầu cùng trại X; mã giao dịch làm khóa | Người dùng chốt D22: ứng viên và ACCEPT chỉ trong trại của X (MSG-FE19-11 `OTHER_FARM`), mã gõ sai vẫn mọi trại; mã giao dịch SePay là request key theo BR-D24/GBR-88, không thêm header | Người dùng | 10/11/2026 |
| FE-19 | Q11 | Owner hủy yêu cầu thanh toán: SRS (GBR-70) không cho hủy, tạo nhầm kỳ hạn phải chờ hết 24 giờ mới tạo yêu cầu khác | Cho Owner hủy yêu cầu PENDING chưa hết hạn, chưa nhận giao dịch; lý do tùy chọn; tiền về trước lúc hủy vẫn xác nhận, sau lúc hủy chờ PM | Theo đề xuất, D38: sửa SRS GBR-70 / 72, UC-FE19-02, SCR-59 / 60; thêm A18, MSG-FE19-17 → 19 | DucNV / người dùng | 16/11/2026 |
| FE-20 | Q1 | Độ dài lý do bàn giao / trả về hàng đợi / đổi người nhận / hủy IR | ≤ 1.000 |  | LamKD |  |
| FE-20 | Q2 | Ghi chú tùy chọn khi Owner xác nhận – UI chưa có trường | Thêm ô "Nhận xét" (≤ 1.000) tùy chọn |  | LamKD |  |
| FE-20 | Q3 | UC-FE20-02, 03, 06, 08, 09 không có đặc tả Part II | Theo Part III + GBR |  | LamKD |  |
| FE-20 | Q4 | Đính kèm file vào ticket? | SRS không có – ngoài phạm vi |  | LamKD |  |
| FE-20 | Q5 | Thông báo email cho Owner khi CS trả lời? | Chỉ thông báo trong app (FE-14) trừ khi SRS bổ sung |  | LamKD |  |
| FE-21 | Q1 | Danh sách danh mục thu / chi | Cấu hình cố định qua A2; cần chốt danh sách |  | LamKD |  |
| FE-21 | Q2 | Thời gian lưu snapshot trước khi EXPIRED | 24 giờ |  | LamKD |  |
| FE-21 | Q3 | Độ dài lý do hủy | ≤ 500 |  | LamKD |  |
| FE-21 | Q4 | UC-FE21-01, 03, 04, 05, 08 không có đặc tả Part II | Theo Part III + GBR |  | LamKD |  |
| FE-21 | Q5 | Mã lỗi khi kỳ > 24 tháng | MSG-COM-10 |  | LamKD |  |
| FE-22 | Q1 | Không có đặc tả Part II | Theo Part III + GBR-87 |  | LamKD |  |
| FE-22 | Q2 | Người đã đăng nhập mở trang gốc → ở lại hay chuyển vào app? | Ở lại; header đổi "Đăng nhập" thành "Vào ứng dụng" |  | LamKD |  |
| FE-22 | Q3 | Header dính, SEO, ngôn ngữ thứ 2 | Header dính; chỉ tiếng Việt |  | LamKD |  |
| FE-22 | Q4 | Nội dung lấy từ API hay đóng gói FE | Đóng gói FE (đổi bằng triển khai), giá gọi API |  | LamKD |  |
| FE-23 | Q1 | Mã lỗi khi trùng mã TA-nn | Dùng nội dung như MSG-FE18-02 |  | TaiDX |  |
| FE-23 | Q2 | Bỏ nháp phiếu nhập / điều chỉnh, hủy phiên bản khẩu phần, dừng khẩu phần chưa có route | Thêm A5, A10 |  | TaiDX |  |
| FE-23 | Q3 | API kế hoạch khi mở popup ghi bữa | Thêm A12 | D85: A12 đã có. Khi chuồng chưa có khẩu phần, vẫn ghi lượng thực tế theo R-23-12. | TaiDX | 26/11/2026 |
| FE-23 | Q4 | "Điền nhanh theo khẩu phần" cho nhiều bữa: lưu 1 lần hay từng bữa? | Mở lần lượt từng popup đã điền sẵn để Manager xác nhận |  | TaiDX |  |
| FE-23 | Q5 | UC-FE23-01, 03, 04, 05, 07, 10, 11 không có đặc tả Part II | Theo Part III + GBR |  | TaiDX |  |
| FE-23 | Q6 | Giá vốn khi tồn về 0 rồi nhập lại | Giá vốn BQ = đơn giá của lần nhập mới |  | TaiDX |  |
| FE-23 | Q7 | `feedGroup`: sáu mã ở SRS Table III-6 là tập đóng hay danh mục mở? BE chỉ kiểm chuỗi ≤ 30 ký tự, OpenAPI không có enum | Tập đóng; BE và OpenAPI kiểm enum |  | TaiDX |  |
| FE-23 | Q8 | Danh sách phiếu nhập (SCR-78): lọc trạng thái / kỳ / nhà cung cấp, phân trang và công nợ làm ở BE hay FE? Hiện FE phải gọi API thanh toán cho từng phiếu để biết còn nợ | BE thêm lọc, phân trang và đã trả / còn nợ trong `ReceiptView` |  | TaiDX |  |
| FE-23 | Q9 | Lịch sử của phiếu nhập đã ghi sổ / đã hủy (SCR-79) lấy từ đâu? `ReceiptView` không có lịch sử | Dùng người, thời điểm ghi sổ / hủy, lý do hủy (spec §3) và danh sách thanh toán; không thêm API lịch sử riêng |  | TaiDX |  |
| FE-23 | Q10 | "Tồn trước → sau" trên phiếu nhập: chỉ là xem trước khi soạn hay phải lưu lại lúc ghi sổ? | Chỉ xem trước khi soạn; sau khi ghi sổ xem thẻ kho (A2) |  | TaiDX |  |
| FE-23 | Q11 | Hóa đơn đến sau khi đã ghi sổ có được đính kèm thêm vào phiếu không? Hiện BE từ chối vì phiếu chỉ đọc | Giữ như hiện tại: phiếu đã ghi sổ chỉ đọc |  | TaiDX |  |
| FE-23 | Q12 | Trạng thái "Sắp hết": Figma tính cả khi đủ dùng dưới 4 ngày; SRS là tồn ≤ mức tối thiểu. Mock đang theo Figma, backend theo SRS | Theo SRS (D12), sửa FE; nếu giữ Figma thì ghi quyết định mới vào `REQUIREMENT_DECISIONS.md` |  | TaiDX |  |
| Chung | Q1 | Outbox: sự kiện được ghi nhưng chưa có handler; thông báo trong app và email đang tạo trực tiếp trong transaction. Giữ outbox (thêm handler) hay bỏ ghi sự kiện không dùng? | Hoãn; không thêm handler gửi trùng thông báo / email khi chưa kiểm thiết kế | Đã chốt D97: bỏ ghi 7 sự kiện outbox không có handler; giữ nguyên các sự kiện có handler đang chạy (reminder, announcement, internal request) và bổ sung dọn `outbox_event` đã publish > 30 ngày trong JOB-08; vẫn không thêm consumer gây gửi trùng thông báo / email | Chủ dự án | 13/12/2026 |
