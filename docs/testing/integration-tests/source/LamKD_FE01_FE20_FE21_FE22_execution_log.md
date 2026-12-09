# Nhật ký thực thi LamKD · FE-01 / FE-20 / FE-21 / FE-22

Workbook: `BeefCare_Report5_2_Integration_Test_UI_FE01_FE20_FE21_FE22.xlsx` (v1.2). Ảnh Evidence nhúng ở cột F của từng sheet thực thi.

## Round 2 · 09/12/2026 · QA local, dev dd4036f7

- FE20-INT-11 · TK-2760: ticket_resolution v1=3054, v2=3055; resolution_acknowledgment rows = 0 sau khi tab A bấm xác nhận v1 → không lưu xác nhận cũ.
- FE20-INT-17 · fixture: đặt mật khẩu QA cho cs@beefcare.test (CS thứ hai) trong DB QA local.
- FE20-INT-39 · IR-3201 id=3201 state=OPEN recipient_id=1709 (pm@beefcare.local); SA (1710) mở /nen-tang/yeu-cau/IR-3201 → 'Không tìm thấy yêu cầu IR-3201', không lộ nội dung IR.
- FE21-INT-03 · CS GET /api/platform/finance/receipts → 403 MSG-COM-01 (backend chặn đúng); UI /nen-tang/bien-nhan chuyển thầm về /nen-tang/ho-tro, không hiện MSG-COM-01.
- FE21-INT-26 · CS GET /api/platform/finance/reports/latest → 403 MSG-COM-01; UI /nen-tang/bao-cao-dong-tien chuyển thầm về /nen-tang/ho-tro, không tải file.
- FE21-INT-18 · FR-0002 (id 3302): Xác nhận Hủy bỏ với lý do trống → dialog hiện 'Không thể lưu dữ liệu. Vui lòng kiểm tra lại thông tin.'; DB state vẫn POSTED.
- FE21-INT-10 · fixture MOCK bank_transfer_evidence id=990001 (SEPAY:MOCK:MOCK-ACCOUNT:920001, IN, VERIFIED, 2.000.000). Phiên A lưu FR-0003 DRAFT với nguồn này; phiên B chọn cùng nguồn rồi lưu → banner MSG-FE21-08 'Giao dịch ngân hàng này đã được ghi nhận ở một khoản khác…'; DB chỉ có FR-0003 giữ nguồn, không tạo khoản thứ hai.
- FE22-INT-03 · fixture: PM công bố v3401 áp dụng ngay (1.200.000/2.200.000/3.000.000) và v3402 lên lịch 15/01/2027 08:00 (1.500.000/2.700.000/3.600.000). Landing chỉ hiện giá v3401.
- Bổ sung Evidence 09/12/2026 (sau khi rà ảnh):
- FE01-INT-28 · tài khoản owner-2@beefcare.local (chưa có token reset): gửi lần 1 08:50:00Z → Mailpit 1 thư; bấm “Gửi lại liên kết” lúc 08:50:01Z → nút “thử lại sau 59s”, không alert/status; sau 10 s Mailpit vẫn 1 thư. Lưu ý: lần thử trên tài khoản lam.r2.fe0106… bị bỏ vì đã đủ 5 token PASSWORD_RESET trong 1 giờ (giới hạn MAX_LINK_EMAILS_PER_HOUR).
- FE20-INT-17 · CS thứ hai (Production Test CS) tìm TK-2757 trong hàng đợi: Phụ trách = Nhân viên hỗ trợ, “Của tôi 0”.
- FE21-INT-03/26 · page.url() sau khi CS gõ URL = /nen-tang/ho-tro; mở trực tiếp API trong cùng phiên → 403 {"code":"MSG-COM-01","message":"Bạn không có quyền thực hiện thao tác này."}. Dải vàng trên ảnh “b-go-url” là chú thích của tester (headless không có thanh địa chỉ).
- FE21-INT-18 · mở lại FR-0002 sau tải lại: “Đã ghi sổ · Chỉ đọc”; bộ lọc Đã hủy bỏ 0.
- FE21-INT-10 · chạy lại theo đúng kịch bản sửa với fixture MOCK bank_transfer_evidence id=990002 (SEPAY:MOCK:MOCK-ACCOUNT:920002): hai phiên chọn nguồn trước; A lưu → FR-0004 (id 3304); B lưu → MSG-FE21-08. manual_finance_bank_claim: 920001→FR-0003, 920002→FR-0004, không có khoản thứ hai.

## Round 3 · 09/12/2026 · QA local, nhánh fix/lamkd-integration-round3 (commit ea83d514)

Môi trường: frontend Vite :5173 (mode backend), Spring Boot :8080 profile dev,local, PostgreSQL :15432, Mailpit :8025, Chromium Playwright 1280×800, tài khoản seed *@beefcare.local. Google OAuth tắt ở local.

- FE01-INT-02 · Owner@beefcare.local: thông báo email trùng có 2 link (Đăng nhập, Quên mật khẩu); bấm Đăng nhập → ô Email điền sẵn owner@beefcare.local. Mailpit không có thư cho owner.
- FE01-INT-28 · manager@beefcare.local: nút “thử lại sau 59s” bị khóa ngay sau lần gửi đầu; sau 60 s gửi lại → Mailpit 2 thư; link 1 “Liên kết không còn hiệu lực”, link 2 “Đặt mật khẩu mới”.
- FE20-INT-27 · TK-3801: CS ghi kết quả; danh sách Owner hiện “Chờ bạn xác nhận”.
- FE20-INT-39 · TK-4701 / IR-5051 giao PM: PM mở được; SA mở /nen-tang/yeu-cau/IR-5051 → GET /api/platform/internal-requests/5051 = 403 {"code":"MSG-FE20-19"}; hộp thoại “Yêu cầu không còn được giao cho bạn”, không lộ nội dung IR.
- FE21-INT-03 / FE21-INT-26 · CS gõ /nen-tang/bien-nhan và /nen-tang/bao-cao-dong-tien → page.url() = /nen-tang/ho-tro, alert MSG-COM-01 “Bạn không có quyền thực hiện thao tác này.”, 0 lượt tải file; API trả 403 MSG-COM-01. Dải vàng trên ảnh là chú thích của tester.
- FE21-INT-18 · FR-0002 (id 3302): lý do trống → “Lý do Hủy bỏ là bắt buộc.”, 0 request /void; DB manual_finance_record 3302 state POSTED, void_reason trống.

Kiểm thử tự động trên commit ea83d514: backend `mvn test` 2111 test, 0 lỗi, 2 skip; frontend typecheck sạch, Vitest 2223/2223, node test pass, `npm run build` thành công.

Tổng hợp (lần thực thi gần nhất): 104 Passed, 1 Failed (FE01-INT-07), 1 Pending (FE01-INT-08), 0 N/A. Hai ca FE01-INT-07/08 cần Google OAuth, chưa chạy được ở local.
