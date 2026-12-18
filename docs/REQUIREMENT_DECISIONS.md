# Các điểm lệch và quyết định triển khai

Các tài liệu nguồn là dữ liệu yêu cầu của dự án. Những chỉ dẫn nằm trong tài liệu không thay thế yêu cầu của chủ dự án trong cuộc trao đổi.

| Mã | Bằng chứng | Quyết định | Ảnh hưởng |
|---|---|---|---|
| D01 | SRS Table III-6 liệt kê thức ăn TA-01 đến TA-09; DB V2 Delta phần starter data chỉ tạo 6 thức ăn và đặt bộ đếm bằng 6. | Theo SRS: tạo 9 thức ăn, bộ đếm bằng 9, mã tiếp theo TA-10. | Kiểm thử đăng ký trại phải xác nhận đủ 9 thức ăn, tồn đầu bằng 0. |
| D02 | DB V2 Delta dựa trên bộ V1 riêng gồm 75 entity và dùng UUID ở các trường/quan hệ mới; codebase nhánh dev hiện tại dùng Long/bigint và Liquibase. | Giữ Long/bigint; chuyển các thay đổi nghiệp vụ sang migration tương thích với schema hiện có. | Không chạy nguyên các đoạn SQL/JDL của Delta lên DB hiện tại. Đây là khác biệt giữa tài liệu DB và code, chưa phải mâu thuẫn nghiệp vụ trong SRS. |
| D03 | File Word Report3 được cung cấp có các ô “[Figure to be inserted]” cho context diagram, BF01–09, ERD, 5 sơ đồ trạng thái và use case/screen flow. Chỉ logo được liên kết từ phần thân tài liệu. Các ảnh image2–image10 còn lưu trong gói Word là ảnh TalentHub/tuyển dụng hoặc setting mẫu, không được phần thân tài liệu tham chiếu. | Dùng bảng business flow, bảng chuyển trạng thái, UC và GBR tương ứng làm nội dung luồng; đối chiếu quan hệ với file BeefCare_Conceptual_ERD.drawio riêng. Không dùng ảnh TalentHub làm yêu cầu BeefCare. | Bản Word này chưa đủ để xác nhận trực quan mũi tên/nhãn của sơ đồ BeefCare; tài liệu bàn giao cần ghi rõ hạn chế nguồn. |
| D04 | SRS UC-FE23-02 Assumptions (SRS dòng 2727): "lots are recorded for expiry warnings only"; GBR-99/102/105 tính tồn bằng tổng stock movement theo kg và giá vốn bình quân gia quyền; SCR-77 chỉ có cột "Lot near expiry". DB V2 Delta không có FEFO. Handoff 28/10 lại đề xuất "hoàn thiện FEFO thật". | Theo SRS, chủ dự án xác nhận ngày 28/10/2026: không phân bổ xuất kho theo lô. Lô và hạn dùng lưu trên dòng phiếu nhập; "Lot near expiry" là lô có hạn gần nhất trong 30 ngày của các phiếu POSTED. Bảng `feed_inventory_lot`/`feed_lot_allocation` (migration 00800) không được đọc/ghi, không phải nguồn tính tồn; **từ 13/12/2026 (D97) hai bảng này đã được drop bằng changelog mới `20261213000100_drop_unused_phase1_tables.xml`** (giữ nguyên file 00800 để bảo toàn checksum Liquibase). | Không thêm logic lô vào nhập/hủy/điều chỉnh/cho ăn. Nếu sau này SRS đổi sang FEFO thì làm bằng changeSet mới và backfill. |
| D05 | UC-FE01-02 E1: "The message does not reveal which value is wrong". Mã cũ trả 403 cho tài khoản chỉ dùng Google nhưng 401 cho sai mật khẩu. | Tài khoản chỉ dùng Google đăng nhập bằng mật khẩu nhận đúng như sai mật khẩu: 401 `MSG-FE01-01`, không đếm lần khóa. | Hai test xác thực đổi kỳ vọng sang 401. |
| D06 | UC-FE01-05 AF1: "the email advises signing in with Google; no password is created". Mã cũ không gửi gì. | Gửi email hướng dẫn đăng nhập bằng Google qua hàng đợi mail bền vững (template `GOOGLE_SIGN_IN_ADVICE`), cùng giới hạn 5 mail/giờ, không link, không token; job bỏ mail nếu tài khoản đã có mật khẩu lúc gửi. | Câu trả lời của API vẫn giống hệt mọi địa chỉ. |
| D07 | UC-FE01-06 AF1/AF2 cần "re-authenticate with Google (sign-in within the last 5 minutes)"; SRS không có mã thông báo riêng cho trường hợp chưa xác thực lại. | Thời điểm đăng nhập Google được lưu trong session; trong 5 phút, đổi mật khẩu không cần mật khẩu hiện tại (chỉ khi tài khoản có Google subject). Thiếu xác thực lại: 403 `MSG-COM-01`, `params.reason=google_reauthentication_required`. | FE gọi `POST /api/account/google-reauthentication` rồi chuyển tới Google. |
| D08 | JOB-05 (24.5) và GBR-71 (không tạo yêu cầu thanh toán khi SUSPENDED). | Trại SUSPENDED không nhận thông báo mở gia hạn và sắp hết hạn, chỉ nhận thông báo đã hết hạn. Thông báo "đã hết hạn" dùng chung event key với JOB-04 để chỉ có một thông báo trong app, email gửi một lần. Lần chạy chỉ tạo thông báo của chính ngày đó (không bù ngày bị lỡ, theo "Job fails"). | Nếu chủ dự án muốn báo cả trại SUSPENDED thì bỏ một điều kiện trong `SubscriptionNoticeJob`. |
| D09 | SCR-61 "Search: Farm name or subscription code"; schema không có mã gói (subscription code). | Tìm theo tên trại hoặc mã thanh toán (payment code) của các kỳ đã mua; không tự đặt mã gói mới. | Cần chủ dự án xác nhận nếu SRS muốn một mã riêng. |
| D10 | SCR-48 "Getting started": hai bước "Review breeds and production purposes", "Check farm parameters" không có dữ liệu chứng minh đã xem. | Bước dữ liệu (chuồng, thuốc, mời thành viên, phiếu nhập đầu tiên) suy ra từ dữ liệu; ba bước xem lại (giống/mục đích, tham số, liều vaccine) xong khi đã sửa dữ liệu tương ứng hoặc người dùng đánh dấu. Trạng thái lưu ở `farm.onboarding_steps_done` / `onboarding_dismissed_at` có sẵn. | Không thêm migration. |
| D11 | GBR-14, MSG-COM-12, UC-FE02-02 AF1: trại không ACTIVE chỉ còn thông tin trại, gói dịch vụ và hỗ trợ. Test cũ của FE04/06/13 kỳ vọng vẫn đọc được dữ liệu vận hành. | Giữ hành vi của mã: cả đọc lẫn ghi dữ liệu vận hành đều trả `MSG-COM-12`. Test cũ được sửa theo SRS. | Không đổi API. |
| D12 | Repo có hai bản SRS: `docs/requirements/SRS_2026-10-28.txt` (86 SCR) và `SRS_2026-11-01_SEP490_G35_Report.txt` trên nhánh LamKD (104 SCR, đánh số khác, ví dụ Tồn kho thức ăn SCR-77 ↔ SCR-111). Spec cũ trong `docs/superpowers/specs/` viết trước khi chốt. | Nhóm chốt ngày 07/11/2026: nguồn yêu cầu để triển khai và nghiệm thu là SRS 28/10 cùng 23 spec trong `docs/requirements/specs/`. Mã UC, SCR, MSG, GBR theo bản 28/10. Bản 01/11 không dùng. Spec trong `docs/superpowers/specs/` chỉ để tham khảo lịch sử. | Mọi PR, test case (TC-xx-nn) và báo cáo 5.1–5.5 dẫn theo SRS 28/10 và spec. Checklist dùng số SCR bản 01/11 phải đổi về bản 28/10. Câu hỏi còn mở theo dõi tại `docs/requirements/specs/OPEN_QUESTIONS.md`; route thiếu tại `MISSING_ROUTES.md`. **Từ 28/11/2026, phần chọn SRS 28/10 được thay bằng D90 (Report 3 v1.2).** |
| D13 | 19 câu hỏi mục 10 của spec FE-08 → FE-12 (`docs/requirements/specs/OPEN_QUESTIONS.md`). | Chủ feature (Tuấn) chốt ngày 07/11/2026 theo đề xuất trong spec. Điểm cần lưu ý: FE-10 Q3 bỏ chức năng sửa việc đóng ca vì SRS không có; FE-08 Q3 thang BCS 1–9 dùng ngưỡng dưới 4,0; FE-11 Q2 kiểm trùng 12 giờ áp cho cả động dục và phối, trừ phối lần hai có chủ ý; FE-12 Q1 sau kết quả KHÔNG CÓ THAI con cái về Chờ phối theo Table 3.4-3. | Không đổi yêu cầu trong SRS. Route sửa đóng ca hiện có trong code được gỡ khi làm FE-10. Test case viết theo quyết định này. |
| D14 | SRS Part III §19.1.1 SCR-57 yêu cầu số ngày tới cuối kỳ hiện tại nhưng chưa quy định làm tròn. `FarmWorkspaceService.details` dùng `Duration.toDays()`; `subscriptionRules.daysUntil` dùng `Math.floor`. FE-02 Q4 đã chốt không có kỳ hiện tại thì hiện "—", SUSPENDED vẫn đếm theo kỳ. | Văn Đức (DucNV) xác nhận ngày 09/11/2026: giữ số ngày tròn 24 giờ, làm tròn xuống, tối thiểu 0. Còn 23 giờ → 0 ngày nhưng vẫn có bao phủ tới đúng end; không có kỳ hiện tại → null / "—". SUSPENDED không dừng đếm kỳ hiện tại. | Làm rõ hiển thị SCR-57 và thống nhất FE-02 / FE-19; không đổi thời điểm kỳ, bao phủ [start, end), trạng thái dịch vụ hoặc tạm ngưng. Bổ sung R-19-16, FE-19 Q6 và tiêu chí TC-19-36; đây là quyết định yêu cầu, chưa phải bằng chứng API / UI đã được kiểm chứng. |

| D15 | UC-FE19-02, SCR-58/59: cần chốt phạm vi, ý nghĩa bước nhận giao dịch trước xác nhận và cách tự cập nhật màn hình. | Người dùng xác nhận ngày 09/11/2026 trong phiên: làm backend + nối SCR-58/SCR-59, gồm tạo/mở lại/đọc chi tiết. Chứng từ đã xác thực, chiều vào, đúng môi trường/namespace/tài khoản/mã được thể hiện đã nhận dù sai số tiền; chỉ shared confirmation hợp lệ mới PAID/cấp kỳ. SCR-59 tự đọc lại mỗi 5 giây khi PENDING, không request chồng; dừng khi PAID/EXPIRED hoặc rời màn hình, giữ nút Kiểm tra lại; kiểm tra thêm một lần khi hết thời gian. | Bổ sung mốc nhận/xác nhận có nguồn lưu thật và API readback; không suy giờ xác nhận từ giờ ngân hàng. Không mở rộng sang danh sách lịch sử, UI đối soát/công bố giá hoặc bật SePay LIVE. |

| D16 | UC-FE19-03, SCR-60, Q3: cần xác nhận scope, tìm mã, biên ngày và cách làm mới lịch sử. | Người dùng xác nhận cả bốn đề xuất ngày 09/11/2026: backend + SCR-60, dùng lại SCR-59 của UC2; tìm chứa một phần mã không phân biệt hoa/thường, mặc định mọi trạng thái và ngày, mới nhất theo requestedAt trước; khoảng ngày tạo bao gồm trọn from/to theo Asia/Ho_Chi_Minh, cho nhập riêng từng đầu, from > to báo MSG-COM-11. Tải mới khi vào màn, thay filter/trang, trở lại từ SCR-59 hoặc bấm Làm mới; polling 5 giây áp dụng SCR-59 theo D15. | Chốt phần UC-03 của Q3. Theo Table III-1: 20 dòng/trang, giữ bộ lọc trong phiên; PAID/EXPIRED xem panel chỉ đọc như SCR-60. Bổ sung paging/filter/sort ở API A3, giữ quyền Owner hiện tại và dữ liệu snapshot; không thay logic xác nhận/cấp kỳ. |

| D17 | UC-FE19-04 / SCR-61 thiếu đặc tả Part II (FE-19 Q3); trang hiện có dùng demo, thiếu coverage/paging/sort và liên kết thanh toán cụ thể. D09 chưa diễn giải trường mã subscription trong chi tiết. | Người dùng xác nhận ngày 09/11/2026 thực hiện cả sáu đề xuất: hoàn thiện backend + nối SCR-61 hiện có và phần đọc đúng thanh toán nguồn ở SCR-62. CURRENT = có kỳ bao phủ now; FUTURE_ONLY = không có kỳ hiện tại, có kỳ tương lai; NONE = không có cả hai, gồm chưa mua và đã hết hạn; độc lập với SUSPENDED. Áp dụng D09: nhận diện bằng tên trại, tìm tên trại hoặc mã thanh toán của kỳ PAID, không tạo/hiển thị mã subscription giả. Hiển thị và lọc ngày xác nhận đến theo ngày cuối phục vụ (end trừ một đơn vị thời gian trước khi đổi sang Asia/Ho_Chi_Minh); nhận độc lập hai đầu ngày, khoảng đảo MSG-COM-11. Lần mua mới nhất theo confirmedAt của PAID; phân biệt chưa có subscription với đã đăng ký nhưng chưa có kỳ mua. Tìm contains không phân biệt hoa/thường; mặc định mọi lọc, confirmedUntil giảm dần, null cuối; 20 dòng/trang, giữ lọc trong phiên, làm mới theo thao tác/vào màn/quay lại hoặc nút Làm mới. | Chốt riêng UC-04 của Q3; dùng lại trang và API sẵn có, bổ sung contract/tests theo ma trận tại 879cf0f7^:docs/reviews/FE19_UC04_REVIEW.md. Trạng thái đọc suy ra tại một clock, kỳ vẫn [start,end), max(end) gồm kỳ tương lai, mở gia hạn = end − 90 ngày; không thay nghiệp vụ ghi tiền/cấp kỳ. Đây là quyết định yêu cầu, chưa phải bằng chứng đã kiểm chứng hay READY_FOR_FE. |

SRS mô tả ERD ở mức khái niệm: các dòng chi tiết, lịch sử và phiên bản nằm trong phần mô tả entity. Việc cần thêm bảng chi tiết so với các ô trên sơ đồ là triển khai quan hệ đó, không tự nó là mâu thuẫn.

Mỗi vấn đề mới cần ghi phần nguồn cụ thể, quyết định và ảnh hưởng đến API/dữ liệu. Nếu SRS và ERD không đủ để giải quyết một mâu thuẫn nghiệp vụ, phải trao đổi với chủ dự án trước khi chốt phần phụ thuộc.

### D18 — UC-FE19-05 (10/11/2026)

Người dùng xác nhận cả sáu đề xuất: backend + nối SCR-62 hiện có cho phần xem
hai tab, tổng hợp, chi tiết, ứng viên và lịch sử. API-03 (ID/khoảng ngày, Q2)
và mọi thao tác ghi đối soát để gói UC6. Tổng hợp toàn hệ thống độc lập lọc;
PENDING chỉ khi now < expiresAt; Cần xem gồm UNMATCHED/NEEDS_REVIEW chưa khóa,
HOLD/HELD và khóa có ô riêng. Mặc định Tất cả/không giới hạn ngày; chứng từ
theo bankPaidAt desc/id desc, yêu cầu theo requestedAt desc/id desc; tìm mã/tên
trại contains không phân biệt hoa thường và lọc trạng thái hiệu lực. Danh sách
che mã chỉ còn bốn số cuối, chi tiết PM xem đầy đủ. Tải khi vào màn/đổi
tab/lọc/trang/quay lại/Làm mới; giữ lọc/trang trong phiên, không polling.

Chốt phần xem UC-05 của Q3; phân trang 20 và ngày VN theo SRS III-1/GBR-66.
Ma trận, test và giới hạn: `879cf0f7^:docs/reviews/FE19_UC05_REVIEW.md`. GET không ghi
tiền/cấp kỳ/đổi chứng từ; không suy sai thời gian từ trạng thái EXPIRED. Phần
tra cứu và ghi UC6 ghi rõ là hoãn, chưa chứng nhận toàn SCR-62/READY_FOR_FE.

### D19 — UC-FE19-06 (10/11/2026)

Người dùng đồng ý cả năm đề xuất:

1. SCR-62 giữ **một ô** "Lý do và tham chiếu chứng từ" (SRS 4961), tối đa
   1.000 ký tự cho quyết định ACCEPT/HOLD/REJECT và lý do khóa/mở khóa (Q4);
   A9 bỏ `references?`. Migration mới mở rộng `review_reason` lên 1.000, không
   sửa migration đã chạy.
2. LOCK / UNLOCK / RETURN_VERIFIED được lưu thành dòng `evidence_review` (SRS
   815), audit vẫn ghi. Lịch sử SCR-62 đọc bảng này; dữ liệu cũ chỉ có audit
   vẫn hiển thị, không trùng.
3. Ghi hoàn trả có ngày hoàn trả bắt buộc (cột mới), ngày Việt Nam, không ở
   tương lai và không trước ngày ngân hàng nhận; ghi một lần, sau đó bất biến.
4. Tra cứu SePay (API-03, Q2) làm cả theo mã giao dịch và theo khoảng ngày:
   khoảng ngày trả danh sách để PM lưu từng giao dịch thành chứng từ. Cùng giao
   dịch đến từ webhook và tra cứu được so theo trường nghiệp vụ, không theo hash
   payload, để không trả 409 sai.
5. Làm tiếp trên nhánh `feat/fe19-goi-thanh-toan`, tách commit code và docs.

Theo SRS không cần quyết thêm: lỗi theo MSG-FE19-11/COM-05/COM-06/COM-02,
`Idempotency-Key` cho lệnh ghi, mã chính xác thì không bắt chọn ứng viên,
không khóa hoàn trả giao dịch chiều ra. Ma trận và bằng chứng:
`879cf0f7^:docs/reviews/FE19_UC06_REVIEW.md`.

### D20 — Giao dịch chuyển ra không vào hàng "Cần xem" (10/11/2026)

Người dùng chọn phương án (a) sau review runtime UC-06. Bước 1 của
UC-FE19-06 (SRS 2447) chỉ coi là cần xem các trường hợp tiền vào: mã không
khớp, yêu cầu hết hạn, không có yêu cầu, sai số tiền. Giao dịch chuyển ra
không thể trả cho yêu cầu nào, nên chứng từ chiều ra chưa được PM quyết định
có trạng thái hiển thị `NO_ACTION` ("Không cần xử lý"), không tính vào ô
"Chứng từ cần xem" và không có trong bộ lọc "Cần xem"; vẫn xem được ở "Tất cả".
Chứng từ chưa có chiều (dữ liệu cũ) vẫn coi là cần xem. PM vẫn có thể Tạm giữ
hoặc Từ chối chứng từ chiều ra; khi đó trạng thái theo quyết định. Điều chỉnh
quy tắc đếm của D18. Bằng chứng: `879cf0f7^:docs/reviews/FE19_UC06_REVIEW.md`.

### D21 — UC-FE19-06: xác nhận từ tra cứu và yêu cầu liên quan trong lịch sử (10/11/2026)

Người dùng xác nhận hai đề xuất trong phiên:

1. Giao dịch tìm lại qua SePay được tự xác nhận nếu đủ toàn bộ điều kiện
   GBR-72/84, dùng chung cơ chế xác nhận với webhook, nguồn SEPAY. Không thêm
   bước PM duyệt cho giao dịch hợp lệ. Không khớp thì chỉ lưu chứng từ để PM
   đối soát; tra cứu theo khoảng vẫn chỉ đọc. Chạy lại không cấp trùng kỳ hay
   biên lai; thanh toán không gỡ SUSPENDED.
2. Mỗi dòng Evidence Review lưu riêng yêu cầu thanh toán liên quan tại lúc
   quyết định. ACCEPT luôn lưu yêu cầu được xác nhận (kể cả tìm bằng mã chính
   xác); HOLD/REJECT lưu yêu cầu PM chọn nếu có và vẫn được lưu khi không chọn.
   Liên kết này chỉ là ngữ cảnh lịch sử, không phân bổ tiền hay cấp dịch vụ.
   Không suy liên kết của lịch sử cũ từ thanh toán được phân bổ cuối cùng.

Bổ sung phần `related payment request` từng hoãn trong báo cáo UC6; thay quy
ước HOLD/REJECT bỏ qua `paymentId` của D19. Không bật SePay LIVE hoặc mở rộng
JOB-06. Ma trận và bằng chứng tại `879cf0f7^:docs/reviews/FE19_UC06_REVIEW.md`.

### D22 — UC-FE19-06: mã chính xác chỉ cấp cho trại của mã; mã giao dịch là khóa tra cứu (10/11/2026)

Người dùng chọn hai đề xuất sau review UC6:

1. Khi nội dung chuyển khoản có mã chính xác của yêu cầu X, PM chỉ được chấp
   nhận chứng từ cho một yêu cầu **cùng trại với X** (kể cả chính X). Danh sách
   ứng viên chỉ gồm yêu cầu của trại đó; chọn yêu cầu trại khác bị MSG-FE19-11
   `OTHER_FARM`, không phân bổ gì. Trường hợp Owner dùng lại mã của yêu cầu cũ
   đã hết hạn để trả cho yêu cầu mới của cùng trại vẫn được chấp nhận. Mã gõ sai
   hoặc không có mã: giữ GBR-72, ứng viên gồm mọi trại.
2. Tra cứu SePay theo mã (`POST …/lookup/{transactionId}`) không thêm
   `Idempotency-Key`: mã giao dịch SePay là request key theo BR-D24/GBR-88. Gọi
   lại cùng mã luôn trả chứng từ và kết quả đầu, không cấp kỳ hai lần.

Cùng đợt review (không cần quyết thêm, theo SRS): xác nhận và JOB-04 khóa trại
trước khi đọc subscription (GBR-72/73); tra cứu ghi PM thực hiện vào audit
(GBR-86), nguồn xác nhận vẫn SEPAY (D21); giao dịch chiều ra không gửi thông báo
cần đối soát (D20); dữ liệu SePay không lưu được khi tra cứu là 502. Ma trận và
bằng chứng tại `879cf0f7^:docs/reviews/FE19_UC06_REVIEW.md`.

### D23 — UC-FE19-07: công bố, rút và lịch sử bảng giá (10/11/2026)

Người dùng xác nhận cả năm đề xuất trong phiên, sau khi làm rõ rằng thời điểm
công bố do hệ thống tự ghi và khác thời điểm hiệu lực do PM chọn:

1. Hoàn thiện backend và nối SCR-63 hiện có; kiểm giá hiệu lực cho yêu cầu mới
   và trang công khai; yêu cầu đã phát hành và kỳ đã mua giữ nguyên.
2. Bổ sung `POST /api/platform/plan-prices/{version}/withdraw` (Q1), lý do rút
   bắt buộc, ít nhất 5 ký tự không phải khoảng trắng và tối đa 1.000 ký tự theo
   Table III-1 (chốt phần UC7 của Q4). Lưu lý do/người/giờ rút, giữ lịch sử;
   backend kiểm lại điều kiện strictly before effectiveAt, revision và key.
3. Bỏ nút Lưu nháp; không thêm API/bảng lưu nháp. Giữ nội dung khi lỗi, hỏi trước
   khi hủy chỉnh sửa; không lấy dữ liệu demo để thay lỗi backend.
4. Công bố ngay không tự hủy lịch tương lai, kể cả lịch có số phiên bản nhỏ hơn;
   chọn giá bằng thời điểm hiệu lực. Phiên bản đã rút không chiếm mốc thời gian,
   cho phép công bố phiên bản thay thế tại mốc đó.
5. Lịch sử 20 dòng/trang, mới công bố trước; đủ giá chính xác, trạng thái, hiệu
   lực, người/giờ công bố và thông tin rút. Tải khi vào màn, công bố/rút thành
   công, Làm mới và tới mốc hiệu lực; không polling định kỳ.

Giữ mã phiên bản backend hiện có (`PlanVersion.id`, không cam kết liên tiếp);
frontend không tự dự đoán max+1. Metadata cũ chỉ lấy từ audit công bố thật, thiếu
thì null / “—”, không suy từ effectiveAt. Ma trận, contract thay đổi và bằng
chứng tại `879cf0f7^:docs/reviews/FE19_UC07_REVIEW.md`.

### D24 — UC-FE19-08: nhận webhook, xử lý bền vững và email thanh toán (10/11/2026)

Người dùng đồng ý cả năm đề xuất sau khi đọc spec19/UC8:

1. Làm API-02, JOB-06 và phần JOB-07 của thanh toán, dùng chung cho webhook,
   tra cứu và PM xác nhận; không kích hoạt consumer cho các sự kiện outbox của
   feature khác (Chung Q1 vẫn mở).
2. Giữ `POST /api/webhooks/sepay`, thêm alias SRS
   `POST /api/v1/payments/sepay/webhook`. Cả hai xác thực HMAC/raw body như SRS,
   chỉ trả `200 {"success":true}` sau khi chứng từ và job cùng commit; 200 chưa
   có nghĩa PAID. API-03/simulator giữ kết quả thành công ngay như hiện có,
   chạy chung bộ xử lý chứng từ đã lưu; lỗi kỹ thuật sau lưu còn job để retry.
3. JOB-06 retry sau1/5/15 phút, rồi mỗi giờ, giới hạn24h tính từ lỗi đầu;
   sau đó dừng tự động, giữ dữ liệu/lỗi để PM xử lý trên SCR-62, thông báo một
   lần. Lỗi kỹ thuật phân biệt sai mã/số tiền; D20 vẫn loại thông báo đối soát
   cho chiều ra. Job không ghi đè quyết định/khóa PM hoặc phân bổ đã commit.
4. Mã trong `code`, `referenceCode`, `content` mâu thuẫn hoặc nhiều mã khác nhau
   thì không chọn mã đầu; giữ chứng từ cho PM. Giao lặp vẫn theo dữ liệu nghiệp
   vụ D19/D22, không theo hash payload đơn thuần.
5. Q5 chốt email tiếng Việt cho Owner hiện tại: trại, mã thanh toán, số tiền,
   kỳ hạn, kỳ đã xác nhận, biên lai và link đúng trại, dựa MSG-FE19-06. Không
   tuyên bố gỡ SUSPENDED. Lưu ý định gửi cùng PAID, chống trùng; gửi/retry độc
   lập đến24h, kiểm lại quyền/người nhận lúc gửi.

Không quyết lại các luật đã rõ: GBR-72/73/84, cửa sổ ngân hàng [tạo,hết hạn),
khóa theo trại, không cấp trùng, không gỡ tạm ngưng. Mốc kỷ niệm 29/02 theo
GBR-73 suy từ chuỗi kỳ đã mua liên tục, không tạo mốc lịch sử giả. Chỉ kiểm
MOCK/PostgreSQL/Mailpit local; chưa SePay LIVE hay READY_FOR_FE. Ma trận,
test, readback và runtime: `879cf0f7^:docs/reviews/FE19_UC08_REVIEW.md`.

Review UC8 (10/11/2026), người dùng đồng ý sửa cả bốn điểm:

1. Tra cứu/simulator giữ lease job ngay trong commit lưu; JOB-06 không lấy chen
   vào làm mất kết quả trả ngay của D21. Request chết thì lease hết hạn và job
   retry như E3.
2. Giao lặp tăng số lần giao bằng bulk update, không đổi version chứng từ, nên
   quyết định PM đang mở không bị MSG-COM-05 vô cớ.
3. Trường chữ của giao dịch đã xác thực (gateway, referenceCode, accountNumber,
   code) luôn được lưu đủ: chọn nới cột theo giới hạn body 65.536 byte thay vì
   từ chối 400 hoặc làm hỏng cả khoảng tra cứu 502 (R-19-08, E3).
4. Metadata lời gọi bị 401 giữ 30 ngày rồi JOB-08 xóa; không lưu được metadata
   vẫn trả 401.

### D25 — UC-FE03-01: gửi lời mời thành viên (11/11/2026)

Người dùng đồng ý cả bốn đề xuất trong phiên:

1. Email thuộc membership INACTIVE trả `MSG-FE03-21`, kèm `email` và
   `membershipId`, để Owner mở popup Kích hoạt lại của UC6. Không tạo lời mời,
   không tự kích hoạt hoặc đổi vai trò. Popup vẫn yêu cầu ngày hiệu lực và lý
   do; kích hoạt lại giữ vai trò hiện tại của membership.
2. Tài khoản SUSPENDED chưa là thành viên trại vẫn được nhận lời mời. Trạng thái
   này tiếp tục chặn đăng nhập/chấp nhận; chỉ có thể chấp nhận sau khi tài khoản
   được khôi phục và lời mời còn hạn. Quy tắc membership ACTIVE/INACTIVE vẫn
   được kiểm trước; không công bố trạng thái tài khoản platform cho Owner.
3. Thành công lưu lời mời và ý định gửi email dùng `MSG-FE03-01` với nội dung
   “Đã tạo lời mời tới {email}. Hệ thống đang gửi email.”, kèm hạn chính xác.
   Không coi HTTP thành công là email đã đến. Lỗi nhà cung cấp giữ lời mời
   PENDING, retry tăng dần tối đa 24 giờ theo JOB-07; không rollback nghiệp vụ.
   Gửi lại dùng thông báo tương ứng: đã cập nhật lời mời, hệ thống đang gửi
   email (MSG-FE03-05), giữ cùng lời mời thay vì tuyên bố tạo lời mời mới.
4. Scope gồm backend, popup Mời từ SCR-13/SCR-14, gửi email và đọc lại kết quả;
   nối nhánh Gửi lại (UC3) và Kích hoạt lại (UC6), kiểm phần phụ thuộc được dùng.
   UC4 Chấp nhận lời mời là gói riêng; không chứng nhận toàn UC3/UC6 hoặc FE-03.

Chốt FE-03 Q1 và riêng phần nhận lời mời của Q4; phần cấp quyền platform của
Q4 vẫn mở. Giữ tên field API hiện có `validityDays` (3/7/14, mặc định 7), đồng
bộ spec thay cho tên mô tả `validDays`; không đổi route. Ghi kiểm thử và giới
hạn tại `879cf0f7^:docs/reviews/FE03_UC01_REVIEW.md`; quyết định chưa phải READY_FOR_FE.

### D26 — UC-FE03-02: xem lời mời của trại (12/11/2026)

Người dùng xác nhận cả sáu đề xuất trong phiên, sau khi đọc spec FE-03 Q2:

1. Hoàn thiện backend và SCR-14: danh sách, tab, số lượng, phân trang, sắp xếp,
   tải/lỗi/rỗng. Tái dùng popup Mời UC1 và các lệnh UC3; chỉ kiểm phần phụ thuộc
   được sử dụng, không chứng nhận toàn UC3/UC4 hoặc toàn FE-03.
2. Owner có membership ACTIVE được xem lời mời đúng trại ở mọi trạng thái dịch
   vụ, gồm PENDING_PAYMENT/EXPIRED/SUSPENDED, để thu hồi quyền truy cập. Mời và
   Gửi lại vẫn cần trại ACTIVE; Hủy chỉ áp dụng lời mời còn PENDING, chưa hết hạn.
   Đây là ngoại lệ đọc phục vụ việc hủy ở GBR-14, không mở dữ liệu vận hành khác.
3. Lần đầu mở chọn PENDING; mặc định lastSentAt giảm dần, bấm cột để đảo chiều.
   Khi bằng thời điểm, id giảm dần giữ thứ tự ổn định. Giữ lựa chọn theo từng
   trại/tài khoản trong phiên; đổi tab hoặc chiều sắp xếp trở về trang đầu.
4. Tại một clock của mỗi lần đọc, PENDING có expiresAt <= now được trả và đếm
   như EXPIRED, không có thao tác. GET không sửa bản ghi/version/audit/mail;
   JOB-02 và luồng ghi tiếp tục quản lý trạng thái lưu.
5. API danh sách trả `{items,total,page,size,counts,asOf}`, thay cho mảng.
   `counts` có đủ PENDING/ACCEPTED/EXPIRED/CANCELLED, tính trên toàn trại trước
   lọc/phân trang; `total` theo bộ lọc hiện tại. UI 20 dòng/trang theo Table III-1.
   Cập nhật đồng bộ UC1; tra lời mời xung đột bằng ID, không chỉ tìm ở trang đầu.
6. Tải lại khi vào/quay lại màn, đổi tab/trang/sắp xếp, sau Mời/Gửi lại/Hủy hoặc
   bấm Làm mới. Không polling định kỳ.

Chốt riêng UC2 của FE-03 Q2; UC5 và UC7 vẫn mở. `hasAccount` tiếp tục chỉ báo
có tài khoản tại lần đọc, không công bố trạng thái tài khoản platform (D25).
Ngày giờ hiển thị theo múi giờ trại (Table III-1), mặc định Asia/Ho_Chi_Minh.
Ma trận, kiểm thử và giới hạn ghi tại `879cf0f7^:docs/reviews/FE03_UC02_REVIEW.md`;
quyết định yêu cầu không tự tạo bằng chứng READY_FOR_FE.

### D27 — UC-FE03-03: gửi lại / hủy lời mời đang chờ (14/11/2026)

Người dùng chọn cả bốn đề xuất trong phiên, sau khi đọc spec FE-03 và SRS
UC-FE03-03:

1. Gửi lại vô hiệu link cũ: mỗi lần gửi lại tạo token mới, chỉ link trong email
   mới nhất mở được lời mời; link cũ báo lời mời không còn hiệu lực. Theo mẫu
   "link mới thay link cũ" của FE-01 (UC-FE01-01 AF4, UC-FE01-05 AF2, SCR-04).
   Vẫn là cùng lời mời; email, vai trò, số ngày hiệu lực giữ nguyên, hạn tính
   lại từ lần gửi (GBR-16).
2. Không giới hạn số lần Gửi lại: SRS không đặt giới hạn cho lời mời, không áp
   giới hạn 60 giây / 5 lần mỗi giờ của email xác minh FE-01. Chống bấm trùng
   bằng Idempotency-Key và khóa nút khi đang gửi; rủi ro Owner gửi lặp email
   được ghi trong review.
3. Xác nhận Hủy (MSG-FE03-06) là hộp thoại modal với nút "Quay lại" /
   "Hủy lời mời", giữ version đã thấy khi mở (TC-03-45). Thông báo thành công
   MSG-FE03-05/07 vẫn là banner như UC1.
4. Hiển thị link sau khi Hủy (SCR-15 "Lời mời không còn hiệu lực" kèm trạng thái
   và hạn, JOB-08 chỉ xóa hash sau 7 ngày) chuyển sang UC4, làm cùng trường hợp
   EXPIRED (FE-03 Q6). UC3 giữ hành vi hiện có: Hủy xóa hash, link không cấp gì
   (POST-2) và SCR-15 báo "Liên kết không hợp lệ".

Triển khai đi kèm, không đổi route/DTO: khóa dòng lời mời khi Gửi lại/Hủy; thứ tự
lỗi COM-01 → FE03-04 (chỉ Gửi lại) → COM-08 (lời mời không thuộc trại) →
FE03-08 kèm trạng thái hiện tại, kể cả khi version cũ → COM-05. PENDING đã quá
hạn báo EXPIRED theo clock của lần gọi mà không ghi; JOB-02 vẫn quản lý trạng
thái lưu. Audit Gửi lại ghi lastSentAt/expiresAt trước/sau, audit Hủy ghi
statusBefore/statusAfter (GBR-86). Frontend hiện MSG-FE03-08 kèm trạng thái và
tải lại danh sách khi lời mời đã đổi; lỗi lưu giữ hộp thoại và cùng key để thử
lại. Spec A5/A6 dùng tên field `expectedVersion` như code. Kiểm thử và giới hạn
ghi tại `879cf0f7^:docs/reviews/FE03_UC03_REVIEW.md`; quyết định chưa phải READY_FOR_FE.

### D28 — UC-FE03-04: chấp nhận lời mời (14/11/2026)

Người dùng chọn cả bốn đề xuất trong phiên, sau khi đọc SRS UC-FE03-04, SCR-15 và
đối chiếu code:

1. Sửa tối thiểu phần đăng nhập/điều hướng dùng chung (FE-01) trong UC4, chỉ ở
   frontend: link lời mời đang mở khi chưa đăng nhập được nhớ trong trình duyệt
   (localStorage, 24 giờ, xóa khi dùng) và mở lại sau khi đăng nhập Google hoặc
   xác minh email (UC-FE01-02 AF2, UC4 AF3). Complete Owner Profile (SCR-07) chỉ
   là đích khi tài khoản chưa có trại nào và chưa có vai trò platform (UC-FE01-02
   bước 6, AF4); Manager/Technician được mời vào thẳng trại của mình. Không đổi
   backend FE-01; ghi chú cho chủ FE-01 (LamKD) trong review.
2. Báo Owner khi lời mời được chấp nhận bằng email tiếng Việt qua hàng đợi JOB-07:
   ý định gửi lưu cùng transaction chấp nhận (GBR-64), một email mỗi membership
   (BR-D22), retry tối đa 24 giờ, xác định lại Owner ACTIVE lúc gửi và bỏ nếu
   người nhận mất quyền. Không thêm thông báo trong app (SCR-45 chỉ có tab gói
   dịch vụ và hỗ trợ).
3. Mở lại link đã chấp nhận (AF2): nếu đúng email và membership còn ACTIVE thì
   SCR-15 hiện "đã tham gia" với nút Vào trại; membership đã ngưng hoặc trường hợp
   khác là link đã dùng (E1, MSG-FE03-08 kèm ACCEPTED).
4. Lệnh Chấp nhận không dùng Idempotency-Key: token trong link là khóa của ý định,
   gọi lại trả cùng membership (GBR-17). Spec A8 sửa theo, response trả
   `{membershipId, farmId, farmName, role, status}`.

Đi kèm theo quyết định UC3 (D27 mục 4, FE-03 Q6): hash của link được giữ sau khi
Hủy hoặc hết hạn (kể cả JOB-02) đến khi JOB-08 xóa sau 7 ngày; link vẫn không cấp
gì vì trạng thái được kiểm. A7 trả `{status, farmId, farmName, timeZone, email,
role, invitedBy, sentAt, expiresAt, membershipId?}` cho đúng email được mời; lỗi
MSG-FE03-08 kèm `status` và `expiresAt`. "Gửi lúc" là lần gửi cuối. Vào trại sau
khi chấp nhận đi qua kiểm tra của SCR-09 (quyền và dịch vụ) rồi tải lại phiên.
Kiểm thử và giới hạn ghi tại `879cf0f7^:docs/reviews/FE03_UC04_REVIEW.md`; quyết định chưa
phải READY_FOR_FE.

### D29 — UC-FE03-05: xem thành viên trại (14/11/2026)

Người dùng đồng ý cả sáu đề xuất trong phiên, sau khi đọc SRS SCR-13 (dòng
3043–3080), Table III-1, GBR-14 và đối chiếu code. Chốt phần UC5 của FE-03 Q2:

1. Phạm vi UC5 là A1 và SCR-13: danh sách, tab, số đếm, sắp xếp, phân trang,
   bảng quyền, tải/rỗng/lỗi và nút thao tác đúng điều kiện. Nút mở popup có sẵn
   của UC6; popup và lệnh đổi vai trò / ngưng / kích hoạt lại không được chứng
   nhận ở UC5.
2. Owner có membership ACTIVE xem SCR-13 ở mọi trạng thái dịch vụ, vì GBR-14 cho
   Owner ngưng thành viên khi trại không ACTIVE và việc đó cần thấy danh sách.
   Khi trại không ACTIVE chỉ còn Ngưng; Mời, Đổi vai trò, Kích hoạt lại bị khóa
   kèm ghi chú (cách làm của SCR-14). Manager chỉ xem khi trại ACTIVE (MSG-COM-12);
   Technician không xem (Table III-2, TC-03-26). GBR-14 trong SRS 28/10 ghi ngoại
   lệ chỉ đọc này, như D26 đã làm cho lời mời.
3. Tab: "Tất cả" là mọi dòng trả về (với Owner gồm chính Owner và người đã ngưng);
   "Quản lý" / "Kỹ thuật viên" chỉ người ACTIVE của vai trò đó; "Đã ngưng" là
   membership INACTIVE. Mỗi người chỉ thuộc một trong các nhóm Owner, Quản lý,
   Kỹ thuật viên, Đã ngưng. Manager không có tab Đã ngưng nên không nhận số này.
4. Ngày tham gia là cột `joined_at` mới (SRS Part I §3.2 "joined time"), ghi một
   lần khi tạo membership (đăng ký trại cho Owner, chấp nhận lời mời); đổi vai trò,
   ngưng, kích hoạt lại không đổi. Dữ liệu cũ lấy từ audit `MEMBER_ACCEPT`, rồi
   `FARM_REGISTER` (Owner), rồi `accepted_at` của lời mời cùng email, cuối cùng
   `effective_date`. SCR-13 hiện mm/yyyy theo múi giờ trại.
5. A1 trả cả danh sách của trại (trại nhỏ; FE-08 chọn người cân và popup Mời khi
   gặp MSG-FE03-21 cần cả danh sách) dạng `{farmName, timeZone, serviceStatus,
   counts{all, managers, technicians, inactive?}, items}`; mỗi dòng `{id, userId,
   fullName, email, role, status, joinedAt, version, actions[]}`. Bỏ `reason` và
   `effectiveDate` của lần đổi gần nhất (SCR-13 không có; Manager không được thấy
   ghi chú của Owner). Giữ tên `id`/`userId` như code, spec A1 sửa theo. Thứ tự
   mặc định theo tên tiếng Việt A→Z, không phân biệt hoa thường; chưa có tên thì
   theo email; bằng nhau theo id; bấm cột để đảo; không ghim Owner. Frontend chia
   20 dòng/trang và nhớ tab/chiều sắp xếp theo tài khoản + trại trong phiên.
6. Bảng "Quyền theo vai trò" theo đúng Table III-2: 17 nhóm × 3 vai trò, nội dung
   ô lấy từ SRS. Bảng dùng chung nên popup Mời và dữ liệu mô phỏng của SCR-08 đổi
   theo; mức FULL/RESTRICTED/NO khớp backend SCR-08 (`AccountResource`). Tóm tắt 3
   dòng ở SCR-15 giữ nguyên.

Đi kèm, không cần quyết riêng: Technician bị chặn ở A1 (trước đây lọt qua quyền
`VIEW_CATALOGUES`); Manager mở được SCR-13 (trước đây trang gọi API chi tiết trại
chỉ dành cho Owner); nhãn "Đã ngưng" / "Ngưng" theo spec; tải lại khi vào màn,
sau thao tác và nút Làm mới, không polling. Kiểm thử và giới hạn ghi tại
`879cf0f7^:docs/reviews/FE03_UC05_REVIEW.md`; quyết định chưa phải READY_FOR_FE.

### D30 — UC-FE03-06: đổi vai trò / ngưng / kích hoạt lại thành viên (14/11/2026)

Người dùng đồng ý cả sáu đề xuất trong phiên, sau khi đọc SRS UC-FE03-06 (dòng
1817–1830), popup (3115–3130), MSG-FE03-11/12/13, Table III-1 và đối chiếu code:

1. Phạm vi: popup "Đổi vai trò / Ngưng thành viên", lệnh A2 và tải lại SCR-13, gồm cả
   lối Kích hoạt lại từ popup Mời (MSG-FE03-21, D25). Giữ tên trường `role` như code;
   spec A2 sửa theo (trước ghi `newRole`).
2. Lịch sử lưu ở bảng mới `farm_membership_change`, chỉ thêm: hành động, vai trò và
   trạng thái cũ/mới, ngày hiệu lực, lý do, người làm, thời điểm; cùng transaction với
   membership và audit. Audit ghi giá trị trước/sau (GBR-86), không ghi lý do.
3. Ngày hiệu lực chỉ để ghi lịch sử (chốt FE-03 Q3): quyền đổi từ request kế tiếp của
   thành viên kể cả khi chọn ngày trong quá khứ; chỉ chặn ngày tương lai, "hôm nay" theo
   múi giờ trại.
4. Lý do bỏ khoảng trắng đầu cuối, 5–500 ký tự, ít nhất 5 ký tự không phải khoảng trắng
   (Table III-1 dòng 2789 + popup); ngắn hơn hoặc dài hơn → MSG-COM-10, trống → MSG-COM-06.
5. Xác nhận ngay trong popup [Quay lại] [Xác nhận]: MSG-FE03-11 (ngưng), MSG-FE03-12
   (đổi vai trò) và câu riêng cho kích hoạt lại (SRS không có mã): "Kích hoạt lại
   {member} với vai trò {role}? Người này vào lại {farm} từ thao tác kế tiếp." Thành
   công MSG-FE03-13. Hủy khi đã nhập → MSG-COM-14.
6. Thứ tự kiểm sau khi khóa dòng membership: COM-01 (không phải Owner) → COM-08
   (membership không thuộc trại) → COM-01 (đích là Owner) → dữ liệu COM-06/07/10 →
   đổi vai trò người INACTIVE (COM-10, `field=action`) → FE03-04 (trại không ACTIVE, chỉ
   đổi vai trò / kích hoạt lại) → FE03-20 (đã đúng, kể cả version cũ) → COM-05. Lệnh bị
   từ chối không ghi gì. Frontend: FE03-20 / FE03-04 / COM-05 / COM-08 hiện lý do, đóng
   popup, tải lại danh sách, không tự thử lại bằng version mới; lỗi lưu / mạng giữ popup
   và cùng Idempotency-Key.

Đã có sẵn, chỉ thêm test: quyền mới áp dụng từ request kế tiếp (GBR-09); bản ghi giữ tác
giả; thông báo nháp của Manager bị ngưng vẫn riêng tư và không sửa được (AF2). Ghi nhận,
không làm trong UC6: thành viên vừa bị ngưng đang mở trang sẽ nhận MSG-COM-01 ở thao tác
kế tiếp, chưa tự chuyển về SCR-09 (SRS không quy định). Kiểm thử và giới hạn ghi tại
`879cf0f7^:docs/reviews/FE03_UC06_REVIEW.md`; quyết định chưa phải READY_FOR_FE.

### D31 — UC-FE03-07: xem tài khoản người dùng (14/11/2026)

Người dùng đồng ý cả tám đề xuất trong phiên, sau khi đọc SRS SCR-16 (dòng 3150–3177), danh
sách UC (1114), ma trận quyền (1375), User Account (461–468), UC-FE03-09 PRE-2 (1858),
GBR-10/11, Table III-1 (2789–2794) và đối chiếu code. Chốt phần UC7 của FE-03 Q2:

1. Phạm vi: A9, A10 và SCR-16 (tìm, lọc, sắp xếp, phân trang, khung chi tiết, tải / rỗng /
   lỗi), nối chế độ backend cho danh sách và chi tiết. Nút Tạm ngưng / Khôi phục (UC8), Quyền
   nền tảng (UC9) và lịch sử A11 giữ như cũ, không được chứng nhận ở UC7; ở chế độ backend
   chúng vẫn báo "chưa tích hợp". FE-03 Q4, Q5 để sang UC8 / UC9.
2. Danh sách gồm cả tài khoản đăng ký mật khẩu chưa xác minh email, hiện "Chưa xác minh". SRS
   tự mâu thuẫn: dòng 467 nói tài khoản chỉ được tạo khi đã xác minh, còn dòng 1858 và 3168
   ngầm có tài khoản chưa xác minh; code tạo `app_user` ngay khi đăng ký. Đã xác minh = có
   Google subject hoặc identity `jhi_user` cùng email đã kích hoạt (như SCR-08).
3. Tìm kiếm chỉ theo tên hoặc email (bỏ SĐT): bỏ khoảng trắng đầu cuối, không phân biệt hoa
   thường, giữ dấu, tìm chứa chuỗi; `%` và `_` là ký tự thường; tối đa 100 ký tự (short text,
   Table III-1).
4. Lọc CS / PM / SA theo vai trò platform đang ACTIVE; "Không có" (`NONE`) gồm người chưa có
   vai trò và người bị thu hồi. API vẫn trả vai trò đang lưu kèm `platformAccessStatus`; cột
   hiện "Không có" kèm chú thích "CS đã thu hồi". Tham số sai (`status`, `platformRole`,
   `page`, `size`, `sort`, `dir`, `q` quá dài, sai kiểu) → 400 MSG-COM-10 kèm `params.field`.
5. Sắp xếp theo tên tiếng Việt A→Z (collation ICU `vi-x-icu` có sẵn trong PostgreSQL 16.15;
   chưa có tên thì theo email), rồi email, rồi id; `dir=desc` đảo cả ba. Backend phân trang 20
   dòng (`page` từ 0, `size` 1–100). Đổi bộ lọc hoặc chiều sắp xếp về trang 1; ô tìm, bộ lọc
   và chiều sắp xếp được giữ trong phiên theo tài khoản SA.
6. "Trại tham gia" chỉ đếm membership ACTIVE, không xét trạng thái dịch vụ; vai trò theo thứ tự
   Chủ trại → Quản lý → Kỹ thuật viên, ví dụ "3 (Chủ trại, Quản lý)"; không có trại → "0".
7. A10: cột mới `app_user.created_at` (Part I §3.2 "created time", migration
   `20261114000300`; dữ liệu cũ lấy từ `jhi_user.created_date`, rồi thời điểm liên kết cách
   đăng nhập sớm nhất, rồi lúc chấp nhận điều khoản, cuối cùng lúc nâng cấp). Đăng nhập cuối là
   giá trị mới hơn giữa `password_last_used_at` và `google_last_used_at`. Thêm `signInMethods`,
   đăng ký Chủ trại kèm thời điểm, tên các trại sở hữu, vai trò / trạng thái / version quyền
   platform. Bỏ `phone` khỏi mọi phản hồi tài khoản (cả tạm ngưng, khôi phục, quyền platform).
   Frontend đọc chi tiết bằng A10 theo id trên URL; id không tồn tại → 404 MSG-COM-08.
8. Ngày giờ SCR-16 hiện dd/mm/yyyy HH:mm theo Asia/Ho_Chi_Minh (Table III-1 dòng 2790).

Đi kèm, không cần quyết riêng: nhãn "Tạm khóa / Mở khóa" đổi thành "Tạm ngưng / Khôi phục"
trên SCR-16 và hộp thoại UC8; bỏ N+1 (fetch join quyền platform, đếm membership và kiểm xác
minh theo cả trang); lỗi DB khi GET → MSG-COM-03. Kiểm thử và giới hạn ghi tại
`879cf0f7^:docs/reviews/FE03_UC07_REVIEW.md`; quyết định chưa phải READY_FOR_FE.

### D32 — UC-FE03-08: tạm ngưng / khôi phục tài khoản (14/11/2026)

Người dùng đồng ý cả bảy đề xuất trong phiên ("theo đề xuất"), sau khi đọc SRS UC-FE03-08 (dòng
1833–1850), SCR-16 (3154–3174), ma trận quyền (1376, chú thích 1440), User Account (461–468),
Table III-1 (2789, 2794, 2795), GBR-04 (5771), GBR-10 (5777), GBR-77 (5872), BR-D06 (934),
MSG-FE03-14 → 20 (5981–5987), SCR-67 "Needs attention" (5061) và đối chiếu code:

1. Tạm ngưng chỉ chặn đăng nhập (mọi cách, phiên đang mở bị từ chối ở request kế tiếp); không thu
   hồi vai trò platform hay membership. Khôi phục đưa tài khoản về ACTIVE; vai trò / membership đã
   bị thu hồi hoặc ngưng riêng vẫn giữ nguyên (MSG-FE03-15, POST-2). CS bị tạm ngưng vẫn có vai trò
   CS ACTIVE trong DB nhưng không còn "khả dụng"; SA bị tạm ngưng không được tính là SA ACTIVE.
2. Lịch sử ở bảng mới `app_user_status_change` (Liquibase `20261114000400`), chỉ thêm: hành động
   (SUSPEND / RESTORE), trạng thái trước / sau, lý do, SA thực hiện, thời điểm; cùng transaction với
   tài khoản và audit. Audit `ACCOUNT_SUSPEND` / `ACCOUNT_RESTORE` ghi trước / sau, không ghi lý do
   (như D30). SCR-16 không có trường lịch sử nên UC8 không thêm UI; A11 để sang UC9.
3. Lý do bỏ khoảng trắng đầu cuối, 5–500 ký tự, ít nhất 5 ký tự không phải khoảng trắng (Table III-1
   dòng 2789 + SCR-16 dòng 3171): trống → MSG-COM-06, ngoài khoảng → MSG-COM-10 (`field=reason`).
4. Tạm ngưng và khôi phục được cả tài khoản chưa xác minh email (D31 cho hiện loại này); bỏ lỗi
   MSG-FE03-18 của lệnh khôi phục (thông báo đó thuộc UC9).
5. Phiếu hỗ trợ chưa CLOSED của CS bị tạm ngưng về hàng đợi chưa giao ngay trong transaction tạm
   ngưng (giữ trạng thái, lịch sử `AUTO_REQUEUE`, thông báo CS khả dụng); job 60 giây giữ làm lưới an
   toàn (bước 6 dòng 1842, GBR-77).
6. "Đánh dấu cần giao lại" yêu cầu nội bộ OPEN được tính lúc đọc: `InternalView.needsReassignment`
   = OPEN và người nhận không còn khả dụng (tài khoản bị tạm ngưng hoặc mất vai trò); SCR-68 hiện
   "Người nhận không còn khả dụng – cần đổi người nhận". Không thêm cột; tự hết khi khôi phục; UC9
   dùng lại. Màn của chính người nhận (SCR-69) luôn `false`.
7. A10 trả `actions[]` do backend tính: `SUSPEND` cho tài khoản ACTIVE không phải của SA đang xem,
   `RESTORE` cho tài khoản SUSPENDED. Frontend chỉ hiện ô lý do và nút theo `actions`; tài khoản của
   chính SA hiện "Bạn không thể tạm ngưng tài khoản của chính mình." Backend vẫn kiểm FE03-17 khi lưu.

Đi kèm, không cần quyết riêng: thứ tự kiểm sau khi khóa dòng COM-01 → COM-08 (404) → dữ liệu
(COM-06 / COM-10; thiếu `reason` / `version` / `Idempotency-Key` bị chặn ở tầng HTTP với `field`) →
FE03-17 (tự tạm ngưng) → FE03-20 (`{target: email, value: status}`, kể cả version cũ) → COM-05 →
FE03-17 (SA cuối cùng); FE03-17 là 409 cho cả hai trường hợp; lệnh bị từ chối không ghi gì.
`Idempotency-Key` bắt buộc (cùng key + dữ liệu trả kết quả đầu, khác dữ liệu → COM-19). Sửa race SA
cuối cùng: lệnh tạm ngưng khóa cả dòng tài khoản của SA đang thao tác (khóa dòng, không nạp entity)
theo thứ tự id, đọc lại từ DB rằng SA đó còn ACTIVE (không → COM-01) và còn SA ACTIVE khác; đếm SA
bằng truy vấn đọc DB, dùng chung cho thu hồi quyền ở UC9 (khóa dòng SA đang thao tác cho UC9 làm khi
làm UC9). Frontend: MSG-FE03-14 / 15 / 16 / 17 theo spec; lỗi FE03-17 / FE03-20 / COM-05 / COM-08
đóng hộp thoại, hiện lý do trên khung chi tiết, tải lại A9 + A10, giữ lý do đã nhập; lỗi lưu / mạng
giữ hộp thoại và cùng khóa. Runtime tìm ra lỗi có từ trước: hết hạn phiên dùng `Set.of(login, email)`
nên tài khoản có login trùng email (mọi tài khoản thật) làm lệnh tạm ngưng trả 500; đã sửa, có test
hồi quy. Phiên đã đăng ký bị hết hạn khi tạm ngưng nên request kế tiếp là 401, đăng nhập lại là
MSG-FE01-03. Kiểm thử và giới hạn ghi tại `879cf0f7^:docs/reviews/FE03_UC08_REVIEW.md`; quyết định chưa phải
READY_FOR_FE.

### D33 — UC-FE03-09: quyền nhân viên nền tảng (14/11/2026)

> **Đã bị thay thế bởi D96 (08/12/2026):** chức năng SA cấp / đổi / thu hồi / khôi phục quyền nhân viên nền tảng (`UC-FE03-09`, Report 3 v1.2 `UC-FE03-06`) đã bị xóa khỏi giao diện, API backend (`A11`, `A13`) và OpenAPI. Bảng `platform_access_change` (migration `20261114000500`) và thực thể `PlatformStaffAccess` vẫn được giữ trong DB / backend để phân quyền hệ thống và bảo toàn lịch sử cũ.

Người dùng đồng ý cả sáu đề xuất trong phiên ("thực hiện theo đề xuất"), sau khi đọc SRS UC-FE03-09
(dòng 1852–1869), popup "Platform Staff Access" (3179–3190), thực thể CS / PM / SA (497–517), GBR-10
(5777), GBR-11 (5778), BR-D06 (934), ma trận quyền (1377, chú thích 1440), SCR-16 (1514),
MSG-FE03-17 → 20 (5984–5987) và đối chiếu code. Chốt FE-03 Q4 (phần quyền nền tảng) và Q5:

1. (FE-03 Q5) Theo SRS: bỏ mục sidebar và trang "Quyền nhân sự nền tảng" (`/nen-tang/quyen`) làm theo
   Figma; nút "Quyền nền tảng" mở popup ngay trên SCR-16 (`/nen-tang/tai-khoan/{id}?m=access`); link cũ
   `/nen-tang/quyen/{id}` chuyển sang đó, `/nen-tang/quyen` về SCR-16. Danh sách nhân sự = bộ lọc vai trò
   CS / PM / SA của SCR-16.
2. Lịch sử ở bảng mới `platform_access_change` (Liquibase `20261114000500`), chỉ thêm: hành động, vai
   trò và trạng thái trước / sau, lý do, SA thực hiện, thời điểm; cùng transaction với quyền và audit.
   Audit `PLATFORM_ACCESS_*` chỉ ghi trước / sau (bỏ lý do, như D30 / D32). A11 đọc bảng này, trả
   `[{id, action, roleBefore, statusBefore, roleAfter, statusAfter, reason, byName, byEmail, at}]`, mới nhất
   trước, tối đa 100 dòng; chỉ lịch sử vai trò. Khi nâng cấp (PostgreSQL), các mục audit
   `PLATFORM_ACCESS_*` cũ được chép sang (NONE → null, thiếu lý do → "(không ghi lý do)"); audit giữ
   nguyên.
3. (FE-03 Q4) Tài khoản đang SUSPENDED: chặn Cấp / Đổi / Khôi phục bằng mã mới **MSG-FE03-22** "Tài khoản
   {email} đang tạm ngưng. Hãy khôi phục tài khoản trước khi cấp, đổi hoặc khôi phục quyền."; vẫn cho
   Thu hồi.
4. SA không đổi / thu hồi quyền của chính mình (SRS dòng 517: thu hồi "by another System Admin"): popup
   trên tài khoản của chính mình chỉ xem lịch sử; backend trả MSG-COM-01.
5. Lệnh không khớp trạng thái: giá trị yêu cầu đã có hiệu lực (Cấp / Đổi sang đúng vai trò đang ACTIVE,
   Thu hồi khi đã REVOKED, Khôi phục khi đã ACTIVE) → MSG-FE03-20 `{target: email, value: role|status}`;
   còn lại (Cấp khi đã có quyền khác, Đổi / Thu hồi khi không có vai trò ACTIVE, Khôi phục khi chưa có
   quyền) → MSG-COM-05. Không bao giờ tạo vai trò ACTIVE thứ hai (TC-03-29).
6. A10 trả `accessActions[]` do backend tính: theo quyền đang lưu GRANT / CHANGE + REVOKE / RESTORE; tài
   khoản bị tạm ngưng hoặc chưa xác minh chỉ còn REVOKE (nếu có vai trò ACTIVE); tài khoản của chính SA
   rỗng. Frontend chỉ hiện hành động có trong danh sách; rỗng thì popup hiện lý do và lịch sử.

Đi kèm, không cần quyết riêng (theo D32): `Idempotency-Key` bắt buộc; lý do 5–500 ký tự; thứ tự kiểm sau
khi khóa dòng (cả dòng của SA đang thao tác, theo thứ tự id) COM-01 → COM-08 → dữ liệu (`operation`,
`role`, `reason`) → của chính mình (COM-01) → tạm ngưng (FE03-22) → chưa xác minh (FE03-18) → trạng thái
(FE03-20 / COM-05) → version (COM-05) → SA đang thao tác còn ACTIVE (COM-01) → SA cuối cùng (FE03-17);
lệnh bị từ chối không ghi gì. CS mất quyền (thu hồi, hoặc đổi sang PM / SA) → phiếu chưa CLOSED về hàng
đợi trong cùng lệnh (lịch sử `AUTO_REQUEUE` cause `CS_ACCESS_REMOVED`); PM / SA mất quyền → yêu cầu nội bộ
OPEN tự có `needsReassignment=true` (D32). Frontend: popup "Quyền nhân viên nền tảng", lý do là ô chữ dài,
ghi chú SA cuối cùng cố định, MSG-FE03-18 / 19 / 22 theo spec, hủy khi đã nhập hỏi lại (MSG-COM-14), lỗi
nghiệp vụ đóng popup và tải lại, lỗi lưu / mạng giữ popup và cùng khóa. Kiểm thử và giới hạn ghi tại
`879cf0f7^:docs/reviews/FE03_UC09_REVIEW.md`; quyết định chưa phải READY_FOR_FE.

### D34 — UC-FE17-01: lịch sử audit nền tảng (15/11/2026)

Người dùng đồng ý toàn bộ đề xuất K1–K12 trong phiên ("theo đề xuất"), sau khi đọc spec FE-17, SRS §3.2 J
Audit Log Entry (dòng 870–876), SCR-51 (4647–4667), GBR-86 (5885), GBR-88 (5887), NFR-S11 / NFR-R01 (5748,
5755), bảng MSG-COM (5925–5935), các UC có ghi audit (FE-02 1715, FE-06 1953 / 1989, FE-13 2373 / 2391, FE-19
2465 / 2483, FE-23 2720, JOB 5574) và đối chiếu code. Chốt FE-17 Q1–Q5:

1. (K1, Q5) Một bảng `audit_log`. SCR-51 chỉ hiện các mã trong **danh mục audit trung tâm**
   (`PlatformAuditCatalog`) theo 6 nhóm của GBR-86; audit của dữ liệu trại (bò, chăm sóc, lâm sàng, phiếu,
   thức ăn, danh mục…) vẫn ghi và vẫn phục vụ lịch sử trong trại nhưng SA không thấy; A2 của mục ngoài danh
   mục trả 404 MSG-COM-08 như mục không tồn tại.
2. (K2) Không đổi mã đã lưu (các nơi khác đọc lại). Danh mục ánh xạ mã lưu → mã công khai dạng SRS; API trả
   và nhận mã công khai.
3. (K3, Q2) Danh mục 30 mã / 8 loại đích của SCR-51: ACCOUNT_SUSPENDED / RESTORED; PLATFORM_ACCESS_GRANTED /
   CHANGED / REVOKED / RESTORED; MEMBERSHIP_JOINED / ROLE_CHANGED / DEACTIVATED / REACTIVATED;
   FARM_REGISTERED, FARM_SERVICE_SUSPENDED / RESTORED, FARM_SERVICE_STATUS_CHANGED (JOB-04, "System");
   PAYMENT_CONFIRMED (mọi `*_PAYMENT_PAID`), EVIDENCE_REVIEWED; FINANCE_RECORD_POSTED / VOIDED; TICKET_CREATED /
   ASSIGNED / HANDED_OVER / RELEASED / WAITING_CUSTOMER / RESOLVED / ACKNOWLEDGED / CLOSED / REOPENED;
   INTERNAL_REQUEST_CREATED / UPDATED / COMPLETED. Không hiện: lời mời, yêu cầu / hết hạn thanh toán, lưu và
   hoàn trả chứng từ, giá gói (`PlanVersion` không thuộc 8 loại đích), nháp và báo cáo thu chi, trả lời /
   ghi chú / phân loại ticket, sửa hồ sơ trại. `OWNERSHIP_TRANSFERRED` của spec bỏ (SRS không có UC chuyển chủ
   trại); `MEMBERSHIP_REMOVED` đổi thành `MEMBERSHIP_DEACTIVATED` theo FE-03.
4. (K4) Cột mới `audit_log.actor_role`: vai trò lúc thực hiện. Hành động nền tảng lấy vai trò nhân viên
   ACTIVE (SA / PM / CS), hành động trong trại lấy vai trò thành viên ACTIVE (OWNER / MANAGER / TECHNICIAN),
   thiếu bên này thì lấy bên kia; lệnh có `FarmContext` dùng vai trò đã kiểm. Hệ thống: rỗng. Dòng cũ để
   trống ("—"), không suy từ vai trò hiện tại.
5. (K5) Cột mới `audit_log.correlation_id`. Filter `CorrelationIdFilter` nhận `X-Request-Id` của client nếu
   là chuỗi 8–64 ký tự `[A-Za-z0-9._-]`, nếu không thì tạo UUID; trả lại trong header `X-Request-Id`, đưa vào
   MDC (`[%X{correlationId}]` trong log). Mỗi lượt job định kỳ có ID riêng (task decorator của scheduler).
   Dòng cũ để trống. Liquibase `20261114000600` (2 cột + index `logged_at,id` và `action,logged_at`).
6. (K6) Một chỗ ghi duy nhất `AuditService` (MANDATORY transaction; lặp key không ghi thêm theo GBR-88): 6
   service nền tảng và job (FE-02, FE-03, FE-19, FE-21, SePay, JOB-04) thôi tự tạo `AuditLog`, nội dung
   details giữ nguyên. Ticket: `SUPPORT_PROCESS` tách thành `SUPPORT_<CLAIM|HANDOVER|RELEASE|CLASSIFY|
   ASK_CUSTOMER>`; details ticket có `statusBefore` (khi biết), `status`, `assignee` (tên CS phụ trách). Yêu
   cầu nội bộ ghi đích `InternalRequest` (id của yêu cầu) với trạng thái trước / sau và người nhận.
7. (K7, R-17-04) Trước / sau: mỗi mã có danh sách trường riêng (role, status, assignee, name, decision,
   amountVnd, termYears, periodStart, periodEnd, receiptCode), đọc từ các dạng nguồn đang ghi
   (`xBefore/xAfter`, `fromX/toX`, `before{x}/after{x}`, một giá trị = sau); "NONE" bỏ. **Không hiện lý do**
   (như D30 / D32 / D33), nội dung ticket, chứng từ ngân hàng, bí mật. Không sửa cách ghi của FE nguồn (SCR-11
   của FE-02 vẫn đọc lý do từ audit).
8. (K8, Q1, Q3) A1 `from`, `to` bắt buộc (ngày lịch giờ Asia/Ho_Chi_Minh, tính cả hai đầu, MSG-COM-06);
   `from` sau `to` → MSG-COM-11; quá 12 tháng (`to` > `from` + 12 tháng theo `plusMonths`) → MSG-COM-10
   `field=dateRange`. Mặc định 7 ngày gồm hôm nay (hôm nay − 6 → hôm nay). Ô Người thực hiện: tìm một phần tên
   hoặc email (không phân biệt hoa thường); "Hệ thống" / "System" → `system=true` (không dùng chung với
   `actor`). `dir=desc|asc` (mặc định mới nhất trước), 20 dòng / trang, tối đa 100. Spec ghi sai mã MSG, sửa
   theo bảng MSG-COM của SRS: không phải SA → MSG-COM-01, tải lỗi → MSG-COM-03, không có kết quả → MSG-COM-04
   [Xóa bộ lọc]. Màn hình có dòng gợi ý cố định "Tối đa 12 tháng" vì nội dung MSG-COM-10 cố định.
9. (K9) Đích hiện tên lúc đọc (gom theo loại, không N+1): tài khoản → họ tên, không có tên thì email che
   (`ng***@domain`); thành viên → "tên · trại"; trại → tên; thanh toán / duyệt chứng từ → mã thanh toán; bản
   ghi thu chi, ticket, yêu cầu nội bộ → mã. Người thực hiện: tên (hoặc email che), chữ viết tắt, vai trò; danh
   sách không hiện email.
10. (K10) A3 `GET /api/platform/audit/actions` trả `[{code, targetType}]` từ danh mục; frontend giữ nhãn tiếng
    Việt, mã lạ hiện nguyên mã.
11. (K11) Bỏ nút Xuất CSV và dropdown người thực hiện của frontend (SRS không có); thay bằng ô tìm theo SRS.
    Tên mục menu đổi thành "Lịch sử audit" theo tên SCR-51.
12. (K12) Ngoài phạm vi: đổi / đặt lại mật khẩu (FE-01) chưa ghi audit, TC-17-06 kiểm bằng allowlist; job trả
    ticket về hàng đợi không ghi audit; mục `SUPPORT_PROCESS` cũ không hiện. Ghi ở `MISSING_ROUTES.md`.
    Q4: audit không xóa, không có job dọn.

Hợp đồng (thay đổi phá vỡ, FE chưa nối trước đây): A1 `GET /api/platform/audit?from&to&actor|system&action&
targetType&dir&page&size` → `{items[{id, time, actor{id, name, initials, role}|null, action, targetType,
targetLabel}], total, page, size}`; A2 `GET /api/platform/audit/{id}` → `{id, time, actor, farm{id, name}|null,
action, targetType, targetId, targetLabel, before{}, after{}, correlationId}`; A3 như trên. Không có route sửa /
xóa (405). Kiểm thử và giới hạn ghi tại `879cf0f7^:docs/reviews/FE17_UC01_REVIEW.md`; quyết định chưa phải
READY_FOR_FE.

### D35 — FE-10: popup Cập nhật / Đóng ca có ô chọn diễn biến; bắt buộc khi lưu thành lần theo dõi (14/11/2026; mã cũ D30, đổi khi gộp FE-03 / FE-17 vào `dev` vì trùng D30 của UC-FE03-06)

SRS mục 3.2 yêu cầu mỗi lần theo dõi có diễn biến (Tốt hơn / Không đổi / Xấu
hơn), nhưng popup Cập nhật / Đóng ca (Part III §10) chỉ có ô chữ "Diễn biến mới
nhất". Bản trước của adapter tự suy diễn biến từ kết quả (Khỏi → Tốt hơn, Chết →
Xấu hơn, còn lại → Không đổi), tức là ghi một giá trị người dùng không chọn.

Quyết định (TuanPQ):

1. Popup có nhóm radio "Diễn biến" cạnh ô "Diễn biến mới", không chọn sẵn.
2. Bắt buộc khi lệnh tạo lần theo dõi: Giữ trạng thái (ô chữ bắt buộc theo
   FE-10 Q1), hoặc ô chữ có nội dung. Thiếu → `MSG-COM-06` dưới nhóm radio.
   Đổi trạng thái / Đóng ca mà ô chữ trống thì không tạo theo dõi, không bắt buộc.
3. A5 `POST …/health-cases/{caseId}/status` thêm `progress?`; có
   `latestProgress` mà thiếu `progress` → 400 `MSG-COM-06 {field: progress}`.
   Backend không tự điền giá trị mặc định. Frontend (backend và local) gửi / lưu
   đúng giá trị người dùng chọn; bỏ đoạn tự suy.

Nhãn diễn biến trong FE theo spec FE-10 (Tốt hơn / Không đổi / Xấu hơn). Test:
TC-10-27, TC-10-28.

### D36 — FE-11 / FE-12: thẻ tai bê "Đăng ký ngay" không bắt buộc; các chốt triển khai sinh sản (15/11/2026)

FE-12 Q5: Figma bắt buộc thẻ tai khi chọn "Đăng ký ngay", SRS (§3.5, SCR-40 dòng
13) không bắt buộc. Quyết định (TuanPQ): **theo SRS (D12), không bắt buộc**, khớp
Q3 — bê đăng ký ngay không có thẻ được cấp mã khi ghi sổ phiếu nhập FARM_BORN
(FE-06). Khi có nhập vẫn kiểm ≤ 50 ký tự và trùng mã (MSG-FE12-08). FE bỏ lỗi bắt
buộc, chế độ local tự cấp mã như backend.

Các chốt triển khai khi đối chiếu spec FE-11 / FE-12 mục 7 với code (TuanPQ):

1. P1: người quan sát / thực hiện / khám / đỡ đẻ có thể là thành viên ACTIVE
   (`observer_id`, `performer_id`, `examiner_id`, `attendant_id` — changeset mới,
   FK `app_user`, nullable) hoặc tên ngoài (cột chữ cũ). Người quan sát mặc định
   là người ghi.
2. P2: kiểm trùng 12 giờ (MSG-FE11-03) cho cả động dục và phối; không hỏi khi lần
   phối cùng `linkedEstrusId` với lần phối VALID trước (phối lần hai có chủ ý,
   R-11-08) hoặc client gửi `confirmDuplicate=true`.
3. P3: bản ghi có bản ghi phụ thuộc → 409 MSG-FE11-07 `{records, dependents[]}`.
   MSG-FE12-02 chỉ cho mâu thuẫn khám / thai; MSG-FE12-12 cho thai đã đóng và đẻ
   trùng trong 30 ngày.
4. P4: lần đẻ thứ hai của cùng bò mẹ trong 30 ngày bị chặn 409 MSG-FE12-12.
5. P5: liên kết sai bò / sai loại / đã hủy giữ MSG-COM-05; chỉ thời điểm sớm hơn
   sự kiện liên kết → MSG-FE11-10 `{event, time, field}`.
6. P6: 1–4 bê mỗi lần đẻ (R-12-08, BR-D19).
7. P7: khám CÓ THAI không có phối liên kết và không có số tháng → thai OPEN không
   có ngày dự kiến, trả `episode.notice = MSG-FE12-11`.
8. Thiếu tham số trại thì không dùng giá trị mặc định: không có thời gian mang
   thai → không tính ngày (`parameterMissing`, MSG-FE11-08); khám CÓ THAI khi đã
   có thai OPEN → xác nhận thai đó (AF2), không báo lỗi; diễn biến thai bắt buộc
   chi tiết ≤ 1.000 ký tự.

Chi tiết và bảng lệch: `cc64a5ba:docs/agent-context/FE-11-12-progress.md`. Test:
TC-11-xx, TC-12-xx trong `ReproductionResourceTest`.

### D37 — FE-18: quyền xem danh mục và tham số (15/11/2026)

Technician trong trại được xem cả năm tab SCR-52 đến SCR-56, gồm mục đích nuôi, tham số đang hiệu lực và lịch sử phiên bản. Owner và Manager mới được thực hiện thao tác quản trị danh mục hoặc lưu phiên bản tham số, theo quyền của trại. Việc đổi mục đích của một con bò vẫn thuộc quyền Owner trong FE-05.

Q1 được chốt theo phân quyền thực tế của API và giao diện. Đối chiếu TC-18-01 và `CatalogueFe18Test.q1TechnicianViewsEveryTabButCannotWrite`.

### D38 — FE-19: Owner hủy yêu cầu thanh toán (16/11/2026)

SRS 28/10 không cho hủy: yêu cầu thanh toán bất biến 24 giờ (GBR-70), chỉ JOB-03 kết
thúc yêu cầu chưa trả, nên tạo nhầm kỳ hạn thì phải chờ hết hạn. Người dùng (DucNV, chủ
FE-19) chọn làm chức năng hủy thật sau khi đọc GBR-70, GBR-72, thực thể Payment Request,
UC-FE19-02, SCR-59 / SCR-60 (Part III 19.1.3–19.1.4), ma trận quyền và đối chiếu code.
Chốt FE-19 Q11, cả bốn điểm theo đề xuất:

1. Chỉ Owner của trại hủy được (cùng quyền tạo yêu cầu, ở mọi trạng thái dịch vụ); lý do
   tùy chọn, trim, ≤ 1.000 ký tự, rỗng = không ghi.
2. Chỉ hủy yêu cầu `PENDING` chưa hết hạn và **chưa nhận giao dịch**: cùng điều kiện với
   bước "Đã nhận giao dịch" của SCR-59 (D15: chứng từ đã xác thực, chiều vào, đúng môi
   trường / namespace / TK / mã, kể cả sai số tiền) hoặc đã có chứng từ phân bổ. Đã nhận →
   mã mới **MSG-FE19-19**; không còn PENDING chưa hết hạn → MSG-COM-05.
3. Tiền về sau khi hủy: cửa sổ nhận tiền của yêu cầu đã hủy là `[tạo, lúc hủy)`. Giờ ngân
   hàng trước lúc hủy vẫn được xác nhận như thường (`CANCELLED` → `PAID`, cấp kỳ, giữ giờ
   hủy); đúng hoặc sau lúc hủy thì không tự cấp kỳ, chứng từ chờ PM (PM chấp nhận cũng bị
   chặn `OUTSIDE_WINDOW`) và hoàn trả theo UC-FE19-06.
4. `CANCELLED` là trạng thái cuối, không còn chặn tạo yêu cầu mới (BR-D23 chỉ tính PENDING
   chưa hết hạn).

SRS sửa tại chỗ: định nghĩa Payment request, thực thể Payment Request (thuộc tính, vòng
đời), GBR-70, GBR-72, UC-FE19-02 (POST-3, AF3, AF6, E7, E8, thêm GBR-72 vào quy tắc),
SCR-59 (trạng thái, QR, nút Hủy yêu cầu), SCR-60 (lọc, trạng thái, chi tiết), ma trận quyền
("View / request / cancel payment"); bảng thông báo thêm MSG-FE19-17 → 19 ngay sau
MSG-FE19-16, các dòng sau đánh số lại (205 → 259 thành 208 → 262).

Đi kèm, không cần quyết riêng: route A18 `POST /api/farms/{farmId}/subscription/payments/{paymentId}/cancel`
với `Idempotency-Key` bắt buộc, không có `expectedVersion` (trạng thái là điều kiện duy nhất
có thể đổi, được kiểm sau khi khóa); khóa dòng trại rồi yêu cầu như thao tác xác nhận; audit
`PAYMENT_REQUEST_CANCELLED` trong trại (ngoài danh mục FE-17, như `PAYMENT_REQUEST`); không
gửi thông báo / email; migration thêm `cancelled_at`, `cancelled_by_id`, `cancel_reason` cho
`payment`; `PaymentDTO` thêm `cancelledAt`, `cancelReason`; lọc trạng thái A3 / A12 nhận
`CANCELLED`. PM: yêu cầu đã hủy chỉ là ứng viên (A8) cho giao dịch có giờ NH trước lúc hủy; chứng từ
về sau lúc hủy có kết quả khớp mới `REQUEST_CANCELLED` (SCR-62 #6). Spec FE-19 §3.3, §5, §6, §7, §8, §9 (TC-19-97 → 109), §10 (Q11), §11.

### D39 — Múi giờ nghiệp vụ cố định UTC+07:00 (17/11/2026)

1. Toàn bộ BeefCare dùng UTC+07:00 cho ngày nghiệp vụ, kiểm ngày tương lai, hiển thị giờ, nhập giờ, nhắc việc và các job theo lịch. Mốc đổi ngày là 17:00 UTC. Khoảng ngày lọc tính từ 00:00 ngày bắt đầu đến trước 00:00 ngày sau ngày kết thúc, cùng độ lệch +07:00.
2. SCR-11 hiện múi giờ ở chế độ chỉ đọc. API giữ trường `timeZone` với giá trị chuẩn `Asia/Ho_Chi_Minh`; các mã UTC+7 cũ được chuẩn hóa khi lưu. Migration chuẩn hóa trường của các trại hiện có.
3. Thời điểm lưu là instant với hợp đồng API giữ nguyên. Dữ liệu chỉ có ngày như ngày sinh, ngày chuyển chuồng và hạn sử dụng giữ nguyên giá trị lịch. Giờ nhập từ ô ngày-giờ được diễn giải ở UTC+07:00.

### D40 — FE-20: danh mục quyết định phạm vi của yêu cầu hỗ trợ (17/11/2026)

FE-20 liệt kê danh mục và phạm vi nhưng chưa quy định quan hệ giữa hai trường, khiến yêu cầu Thanh toán hoặc Dịch vụ trang trại có thể được gửi ở phạm vi tài khoản và không gắn trại.

Quyết định (LamKD):

1. `ACCOUNT_ACCESS` chỉ dùng phạm vi `ACCOUNT`; giao diện tự chọn "Không gắn trại", khóa lựa chọn "Trang trại" và gửi `farmId = null`.
2. `PAYMENT` và `FARM_SERVICE` chỉ dùng phạm vi `FARM`; giao diện tự chọn "Trang trại", khóa lựa chọn "Không gắn trại", hiện "Danh mục này bắt buộc gắn với trang trại." và bắt buộc chọn một trại thuộc Owner.
3. `SYSTEM_USAGE` và `OTHER` cho phép người dùng chọn `ACCOUNT` hoặc `FARM`; nếu chọn `FARM` thì bắt buộc chọn trại, nếu chọn `ACCOUNT` thì `farmId = null`.
4. Frontend kiểm tra để phản hồi ngay trên màn hình; backend kiểm tra lại ma trận danh mục/phạm vi trước khi tạo ticket để không thể bỏ qua bằng cách gọi API trực tiếp. Hợp đồng JSON không thêm trường mới.

### D41 — Owner có toàn bộ quyền của Manager và Technician trong trại (18/11/2026)

SRS 28/10 cho Owner chỉ xem tăng trưởng, tiêm phòng, sức khỏe, sinh sản và sổ cho ăn
(Table III-2, GBR-08, GBR-102, GBR-103) và không đưa nhắc REM-11 cho Owner (Table III-3,
GBR-104). Trại nhỏ không có Manager thì Owner không ghi được dữ liệu chăm sóc. Người dùng
(DucNV) chọn gộp quyền sau khi đối chiếu Table III-2, `FarmAction` và các màn hình. Chốt
theo đề xuất:

1. Owner ghi, sửa, loại trừ / hủy như Manager ở FE-08 (cân, BCS), FE-09 (lịch tiêm, ghi
   tiêm, hoãn mũi), FE-10 (mở ca, theo dõi, điều trị, đổi trạng thái, đóng ca), FE-11 /
   FE-12 (động dục, phối, khám thai, diễn biến thai, đẻ) và FE-23 (bản ghi cho ăn), kể cả
   Sửa / Hủy trên dòng thời gian (FE-16 Q2). Quy tắc lưu giữ nguyên: lý do, version,
   Idempotency-Key, kiểm phụ thuộc. Owner sửa / hủy được bản ghi do Manager tạo và ngược
   lại, đúng quy tắc hiện có của Manager; người ghi là tài khoản thực hiện.
2. Quyền của Technician đều là quyền xem và đã nằm trong quyền Owner, trừ nhắc REM-11
   (bữa ăn chưa ghi). Owner nay nhận REM-11, tức thấy mọi nhắc việc của trại.
3. Chỉ gộp quyền, không thêm màn hình: Owner dùng các màn hình sẵn có (menu Chăm sóc và
   route đã mở cho Owner), không vào giao diện điện thoại của Technician (`/kt`, SCR-74,
   SCR-86). Owner giữ các quyền riêng (phiếu xuất, thu tiền, người mua, thành viên, gói
   dịch vụ, thông tin trại, đổi mục đích bò). Quyền của Manager và Technician không đổi.
4. Dòng "Danh mục và tham số" của Table III-2 sửa thành "Quản lý tất cả" cho Owner, khớp
   D37 và code (`MANAGE_CATALOGUES`, `MANAGE_CARE_CATALOGUES` đã gồm Owner); bảng cũ lệch
   với code từ trước.

SRS sửa tại chỗ: Table III-2 (bảy dòng), chú thích ¹⁰ về nhắc việc của Owner, bảng menu
theo vai trò (nút ghi chuyển sang dòng Farm Owner), GBR-08, GBR-102, GBR-103, GBR-104,
Table III-3 (REM-11), tab Thức ăn của SCR-44, mô tả tóm tắt và Primary Actor / PRE-1 của
20 UC ghi (UC-FE08-01, 03; UC-FE09-02 → 06, 08; UC-FE10-02 → 05; UC-FE11-02 → 04;
UC-FE12-02 → 06; UC-FE23-08, 09), danh sách màn hình SCR-30 → 34, 37, 39, 40, 83, đoạn mở
đầu các tab / popup ghi, các nút "(Manager)", câu chỉ đọc của Owner ở SCR-39 và SCR-83,
trường "Fed by". Bước luồng UC còn ghi "Manager selects…" đọc là Owner hoặc Manager (GBR-08,
GBR-102 ghi rõ). Business flow và NFR-U02 mô tả người ghi điển hình, không phải quy tắc
quyền, giữ nguyên.

Đi kèm, không cần quyết riêng: backend thêm OWNER vào `MANAGE_GROWTH`, `MANAGE_HEALTH`,
`MANAGE_REPRODUCTION`, `MANAGE_FEEDING`; REM-11 trong `FarmReminderQueryService` và
`FeedManagementService` gồm Owner; bảng quyền SCR-08 (`AccountResource`) theo Table III-2
mới. Frontend hiện nút ghi / sửa cho Owner (đang kiểm `role === 'MANAGER'`) và bảng quyền
SCR-08 / SCR-13 / popup Mời. Không migration, không đổi hình dạng API; mô tả 403 trong
OpenAPI cập nhật. Test case: TC-08-19, TC-09-28, TC-10-24, TC-11-20, TC-12-26 còn Technician
(403); TC-23-02 đổi thành Owner ghi thành công; TC-14-16, TC-23-27 thêm Owner nhận REM-11;
thêm TC-08-22, TC-09-31, TC-10-29, TC-11-25, TC-12-27, TC-14-27, TC-16-17. Spec FE-03 §3.4,
FE-08 → FE-12 §1, §2, quy tắc quyền, bảng nút; FE-14 §2, Table III-3, SCR-44; FE-16 §2,
R-16-07, Q2; FE-23 §1, §2, R-23-11, R-23-13, SCR-83, popup Ghi bữa ăn. FE-08 → FE-12 thuộc
TuanPQ, FE-23 thuộc TaiDX, FE-14 / FE-16 thuộc AnNT: cần báo các chủ feature.

### D42 — FE-18: vòng đời danh mục, ngưng / dùng lại và quyền xóa (22/11/2026)

AnNT đồng ý phương án trong phiên: "Được, sửa theo đề xuất của bạn đi, sửa spec trước rồi hẵng code". Chốt FE-18 Q4 theo phạm vi SRS 28/10, GBR-67 / 68, BR-D12 / 32 và SCR-52 → 56:

1. Giống, thuốc và mục đích không được xóa, kể cả chưa dùng; chỉ sửa theo điều kiện hoặc ngưng / dùng lại cùng ID. Vắc-xin chưa từng tham chiếu được xóa sau xác nhận; đã tham chiếu thì chỉ ngưng. Bỏ ba DELETE giống / thuốc / mục đích đang mở ngoài SRS, cả UI lẫn API; gọi đường cũ trả 405, không có tác dụng dữ liệu / audit xóa.
2. Tham chiếu tính cả liên kết còn lưu trong nháp, lịch, bản ghi đã hủy, bò đã xuất và tiêu chí chuồng lịch sử; số bò ACTIVE bằng 0 không chứng minh chưa dùng. Mã đã tham chiếu bị khóa; loại mục đích đã được bò hoặc tiêu chí chuồng dùng bị khóa.
3. Ngưng chỉ chặn chọn mới, không đổi hồ sơ bò / dữ liệu cũ hoặc tự hủy lịch. Phiếu nháp kiểm lại danh mục lúc ghi sổ. Sửa danh mục giữ snapshot đã chốt, gồm tên và thông tin ngưng thịt. Màn quản trị mặc định ACTIVE; lọc INACTIVE / Tất cả để Dùng lại, API vẫn đọc được dữ liệu cũ.
4. Giữ quyền D37 / D41: Owner và Manager quản lý, Technician xem cả năm tab / lịch sử. Giữ phiên bản tham số bất biến, ghi chú nguồn, ngày hiệu lực UTC+07:00 (D39), phân biệt CURRENT / SCHEDULED; không viết lại sự kiện cũ.
5. Mỗi phiên sửa gửi version đã đọc ban đầu. Backend kiểm lại quyền, version và tham chiếu trong giao dịch; phối hợp khóa giữa xóa vắc-xin và tạo tham chiếu, không để tham chiếu mồ côi.

Thứ tự thực hiện: cập nhật spec / câu hỏi / quyết định trước, sau đó sửa code và kiểm chứng. Quyết định này chưa tự chứng nhận API hoặc UI; bằng chứng nằm ở kiểm thử của gói triển khai.

### D43 — FE-08: tách Sửa / Xóa bản ghi cân, ghi chú không bắt buộc (22/11/2026)

TuanPQ (chủ FE-08) chốt trong phiên: "Xóa dùng cách đề xuất", và "vẫn bỏ ràng buộc lý do, ghi quyết định vào REQUIREMENT_DECISIONS". Làm khác R-08-07 và popup "Sửa / Loại trừ bản ghi cân" của spec FE-08 (SRS 28/10, UC-FE08-03):

1. Bảng lịch sử đo (SCR-30) có hai nút riêng: **Sửa** và **Xóa**, thay cho nút "Sửa · Loại trừ" và ô chọn hành động trong popup.
2. Popup **Sửa bản ghi cân** chỉ để sửa giá trị. Ô "Lý do *" đổi thành **Ghi chú**, không bắt buộc, tối đa 500 ký tự; khi mở, điền sẵn ghi chú của lần sửa gần nhất.
3. **Xóa** hiện popup xác nhận, không cần ghi chú. Phía máy chủ vẫn là loại trừ mềm (`action: EXCLUDE`, trạng thái `EXCLUDED`), không xóa vật lý: lần đo không vào tính toán (R-08-06), không vẽ, không hiện trong lịch sử đo và không đếm vào "Số lần đo"; mở đúng bản ghi từ dòng thời gian vẫn thấy nhãn "Đã xóa".
4. BR-D15 giữ nguyên phần còn lại: mỗi lần sửa / xóa vẫn lưu Record Revision với giá trị trước / sau, người và thời điểm trong cùng transaction, kiểm version (MSG-COM-05). Chỉ ghi chú (`reason`) có thể `null`.

Đi kèm: `GrowthDtos.Correction.reason` bỏ `@NotBlank` (giữ `@Size(max = 500)`); `RecordRevisionService` thêm `recordWithOptionalNote` cho FE-08, hàm `record` của các feature khác vẫn bắt buộc lý do. Không migration (cột `reason`, `correction_reason` đã cho phép null), không đổi route hay hình dạng response; OpenAPI vốn không đánh dấu `reason` bắt buộc.

Cùng đợt (đã merge ở PR #64), TuanPQ yêu cầu gọn giao diện FE-08: popup ghi đổi tên "Ghi nhận cân", bỏ lựa chọn "Ước lượng khác" khi ghi mới (bản ghi cũ vẫn hiển thị / sửa được, backend vẫn nhận `OTHER`), bỏ ô "Cơ sở số liệu" và các dòng chú thích; chỉ số ADG ghi số ngày và số lần cân thực tế thay cho nhãn cố định "ADG 60 / 90 ngày" (công thức GBR-39 / GBR-107 không đổi).

Spec FE-08 đã cập nhật theo quyết định này: UC-FE08-03, R-08-06, R-08-07, SCR-30 (mục 3, 4, 6, 9, 13, 14), popup Ghi nhận cân, popup Sửa bản ghi cân, popup Xóa lần đo mới, hợp đồng A4, MSG-FE08-05 và MSG-FE08-06 mới, TC-08-12 → TC-08-14.

### D44 — FE-09: bỏ số lô vắc-xin khỏi ghi tiêm (22/11/2026)

TuanPQ (chủ FE-09) chốt trong phiên: "xóa trường này, ko ý nghĩa vì tôi ko quản lí số lượng", chọn phương án ẩn hẳn số lô cũ. Trang trại không quản lý tồn kho vắc-xin theo lô, nên số lô gõ tay không dùng được để truy vết. Làm khác R-09-08 và SCR-33 của spec FE-09 (SRS 28/10, GBR-42):

1. Màn Ghi nhận tiêm, popup Sửa / Hủy bản ghi tiêm và popup sửa trên dòng thời gian hồ sơ bò không còn ô Số lô; tiêm tại trại không còn bắt buộc số lô (gỡ MSG-FE09-05).
2. Không nơi nào trên giao diện hiển thị số lô, kể cả bản ghi cũ: cột "Lô · liều" đổi thành "Liều" ở hồ sơ tiêm của bò và trang Lịch sử tiêm; màn kỹ thuật viên và dòng thời gian bỏ phần "lô …".
3. Dữ liệu cũ không xóa: cột `batch_no` giữ nguyên (không migration). API `POST /vaccinations` và `/vaccinations/{id}/correction` vẫn nhận `batchNo` tùy chọn (≤ 50 ký tự) để tương thích; frontend không gửi nữa, nên sửa bản ghi giữ nguyên số lô cũ trong DB.

Đi kèm: `VaccinationCommandService` bỏ kiểm "bắt buộc số lô khi ON_FARM", giữ giới hạn 50 ký tự khi có gửi. Không đổi route hay hình dạng response. Spec FE-09 đã cập nhật: bảng dữ liệu, R-09-08, UC ghi tiêm / sửa, popup ghi tiêm (mục 3), bảng hồ sơ và Lịch sử tiêm, popup sửa, hợp đồng A6, MSG-FE09-05, TC-09-13. "Số lô" của nhập kho thức ăn (FE-23) không thuộc quyết định này.

### D45 — FE-09: kiểm liều, đường tiêm "Khác" và số ngày ngưng thịt (23/11/2026)

TuanPQ (chủ FE-09) chốt trong phiên: liều chỉ nhận số dương; chọn đường tiêm "Khác" thì phải cho nhập và bắt buộc không để trống; ngưng thịt chỉ là số nguyên, "nếu người dùng không chọn thì tự để là 0". Bổ sung cho popup Ghi tiêm và popup Sửa bản ghi tiêm của spec FE-09 (SCR-33, mục 5 – 7):

1. **Liều** (không bắt buộc): nếu nhập phải là số dương, có thể kèm đơn vị bắt đầu bằng chữ cái ("2", "2,5 ml", "1 liều"); từ chối 0, số âm, chữ, khoảng "1-2 ml". Frontend báo "Liều không hợp lệ."; backend kiểm lại liều do người dùng gửi (liều tham chiếu lấy từ danh mục không kiểm lại).
2. **Đường tiêm "Khác"**: hiện ô "Đường tiêm khác", bắt buộc, tối đa 255 ký tự. Mô tả lưu thẳng vào cột `route` (thay cho mã `OTHER`) và hiển thị lại đúng chữ đã nhập; gửi `OTHER` trơn bị từ chối với `field = routeOther`. Không migration (cột `route` varchar(255)).
3. **Ngưng thịt**: số nguyên 0 – 365, giữ cho phép 0 vì có vắc-xin không cần ngưng thịt. Ô để trống được ghi là 0 ngày. Backend không còn làm tròn ngầm số thập phân (trước đây `1.5` thành `1`): trường `withdrawalDays` của ghi tiêm và sửa bản ghi đọc bằng `WholeNumberDeserializer`, gửi số thập phân trả HTTP 400.

Đi kèm: `VaccinationCommandService` thêm `requireValidDose`, `requireRouteDescription`, `requireWithdrawalDays` (Javadoc tiếng Việt, hằng số đặt đầu class); `CareDtos.RecordVaccinations` / `CorrectVaccination` gắn deserializer cho `withdrawalDays`. Không đổi route API hay hình dạng response; client API không gửi `withdrawalDays` vẫn lấy theo danh mục vắc-xin như cũ.

### D46 — FE-09: bỏ hoãn mũi tiêm, khóa lịch đã hoàn thành và điều kiện sửa lịch (23/11/2026)

TuanPQ (chủ FE-09) chốt trong phiên: lịch tiêm xong hết "phải khóa lịch đấy chứ sao lại còn cho chỉnh sửa để dùng lại"; "hoãn không có ý nghĩa" – con nào chưa tiêm được thì sửa lịch bỏ con đó ra; bỏ tab Sắp tới; số ngày "Đến hạn" theo tham số trại; đồng ý bảng quy tắc sửa lịch và cách chuyển dữ liệu hoãn cũ. Làm khác UC-FE09-06, R-09-05, R-09-12, GBR-43 (tab) và SCR-31 / SCR-32 / SCR-33 của spec FE-09 (SRS 28/10):

1. **Bỏ hoãn mũi**: không còn API `POST /scheduled-doses/{doseId}/defer` (trả 404), popup Hoãn, lựa chọn "Hoãn" từng con khi ghi theo lô, trạng thái `DEFERRED`, tab "Đã hoãn", MSG-FE09-06 / 11. Hủy bản ghi tiêm thì mũi quay về PLANNED (lịch đã dừng thì CANCELLED).
2. **Lịch đã hoàn thành**: lịch ACTIVE không còn mũi PLANNED (đã tiêm hoặc đã hủy hết) được suy ra là "đã hoàn thành" (`completed` trong A2), hiện nhãn trên thẻ lịch và bị khóa: không sửa, không thêm bò (backend trả MSG-COM-05 `schedule_completed`); màn Quản lý lịch ẩn nút Lưu và Dừng. Lịch có nhắc lại sinh mũi nhắc mới sau mỗi lần tiêm mũi cuối nên chỉ kết thúc khi dừng. Hủy một bản ghi làm mũi quay về PLANNED thì lịch tự mở lại.
3. **Điều kiện sửa lịch đang chạy**: chưa ai tiêm thì sửa tự do; đã có mũi DONE thì khóa vắc-xin (như Q3), ngày bắt đầu và khoảng cách giữa mũi; số mũi không giảm dưới mũi đã tiêm, không đổi khi đã bắt đầu loạt nhắc lại; vẫn đổi được tên, nhắc lại, thêm / bỏ bò. Bò thêm vào lịch có ngày bắt đầu đã qua thì mũi 1 hạn hôm nay (trước đây bị quá hạn ngay khi thêm).
4. **Tab danh sách mũi**: Tất cả · Quá hạn · Đến hạn trong N ngày · Đã tiêm. N = `VACCINATION_LEAD_DAYS` của phiên bản tham số trại đang hiệu lực (mặc định 7). Mũi còn xa hạn chỉ hiện ở "Tất cả".
5. **Dữ liệu cũ**: changeset mới `20261123000100_vaccination_remove_deferral` chuyển mũi DEFERRED về PLANNED, hạn = ngày hẹn mới nếu có, tăng version; cột `deferral_reason`, `new_expected_date`, `deferral_note` giữ nguyên (không còn dùng). Không sửa migration cũ.

Đi kèm: `VaccinationCommandService` viết lại phần sửa lịch thành các hàm nhỏ (`applyName`, `applyVaccine`, `applyDates`, `applyBooster`, `applyDoseCount`, `applyTarget`, `planMissingDoses`, `isCompleted`) theo Java Code Convention, Javadoc tiếng Việt; `CareDtos` bỏ `DeferDose`, `DoseResult`, trường hoãn của `VaccinationAnimal` / `ScheduledDoseView` và `deferredCount` của `VaccinationBatchResult`; `VaccinationCommandResource` viết lại. OpenAPI và API catalog đã sinh lại. Phần chỉ đọc trạng thái hoãn của FE-04 (xuất đàn), FE-14 (nhắc việc REM-06) và FE-15 (dashboard, báo cáo) **không sửa**: sau migration không còn mũi DEFERRED nên các nhánh đó không còn chạy; trang Tổng quan vẫn tự giữ "Đến hạn 7 ngày" của FE-15 – cần báo chủ các feature nếu muốn thống nhất.

### D47 — FE-09: lọc và "Chọn tất cả" ở danh sách mũi tiêm (23/11/2026)

TuanPQ (chủ FE-09) yêu cầu trong phiên: trang Tiêm phòng không có cách chọn nhanh mà phải ấn từng mũi; lọc "như lúc chọn bò cho vào phiếu". Bổ sung cho SCR-31 (SRS chỉ có ô chọn từng dòng):

1. **Bộ lọc** như màn chọn bò vào phiếu xuất: Tìm kiếm (mã / tên bò), Chuồng, Nhóm đàn – kết hợp VÀ, áp cho bảng và số đếm trên tab; bỏ lọc bằng lựa chọn "Tất cả" của từng ô (không có nút Xóa lọc riêng). Hệ thống không có khái niệm "khu" (chuồng chỉ có mã, tên, sức chứa) nên gom theo chuồng.
2. **Chọn tất cả**: ô đầu cột chọn mọi mũi chưa tiêm khớp lịch đang xem + tab + bộ lọc, kể cả các trang chưa mở; bấm lại để bỏ; thêm nút "Bỏ chọn".
3. **Một lần ghi một vắc-xin**: màn ghi tiêm theo lô dùng một vắc-xin cho cả lô và backend từ chối mũi của lịch khác vắc-xin, nên "Chọn tất cả" chỉ bật khi các mũi khớp bộ lọc cùng vắc-xin (đang xem tất cả các lịch thì tắt, gợi ý chọn một lịch); chọn tay lẫn vắc-xin thì báo và khóa nút "Ghi nhận".

Chỉ đổi frontend (lọc trên dữ liệu A2 đã đọc); không đổi backend, route hay DTO. Spec FE-09 SCR-31 đã cập nhật (mục 6a, 7).

### D48 — FE-09: lịch đã hoàn thành không chiếm trang Tiêm phòng (23/11/2026)

TuanPQ (chủ FE-09) nêu trong phiên: để thẻ lịch đã hoàn thành ở trang Tiêm phòng thì sẽ "cộng dồn vô hạn"; đồng ý phương án chỉ đổi giao diện:

1. Hàng thẻ SCR-31 chỉ hiện lịch đang chạy (còn mũi chờ tiêm); dòng phụ đếm đúng số lịch đang chạy.
2. Lịch đã hoàn thành (D46) gom vào mục "Lịch đã hoàn thành (n)", mặc định đóng; mở ra và chọn thẻ để xem lại các mũi đã tiêm của lịch đó.
3. Chưa chọn lịch nào thì danh sách mũi chỉ gồm lịch đang chạy; lịch sử tiêm đầy đủ vẫn ở SCR-35.
4. SCR-32 theo ảnh mẫu TuanPQ duyệt: dropdown "Lịch tiêm" chia nhóm "Đang chạy" / "Đã hoàn thành" (chỉ hiện nhóm có lịch; chưa chọn hiện "Chọn lịch tiêm"), mặc định mở lịch đang chạy đầu tiên; nút "⊕ Tạo lịch mới" (cùng cỡ ô chọn) ngay bên phải mở form trống tiêu đề "Tạo lịch tiêm" (bỏ mục "+ Lịch mới" trong dropdown); nút lưu "Lưu lịch" khi tạo, "Lưu thay đổi" khi sửa, ẩn khi lịch đã hoàn thành; thẻ "Thông tin lịch" có nhãn "Đã hoàn thành".

Không lưu trạng thái COMPLETED vào DB (vẫn suy ra như D46): không migration, không đổi API. Spec FE-09 SCR-31 mục 4 đã cập nhật.

### D49 — Lỗi điều kiện nghiệp vụ hiện popup, lỗi nhập liệu hiện dưới ô (23/11/2026)

TuanPQ chốt trong phiên: "tất cả các lỗi liên quan đến điều kiện bắt buộc phải hiện popup báo, chỉ các lỗi về validate dữ liệu hiện đỏ dưới trường dữ liệu". Phát hiện khi tạo lịch tiêm cho chuồng có bò đang chờ xác nhận chết: màn hình chỉ hiện "Không thể lưu dữ liệu…" dạng dòng đỏ, không nói lý do.

1. **Lỗi điều kiện** (bò đang chờ xác nhận chết / mất MSG-COM-17, bò đã rời đàn MSG-COM-13, lịch đã khóa, dữ liệu vừa bị thay đổi MSG-COM-05, chưa chọn mũi, chọn lẫn vắc-xin…) hiện bằng popup `NoticeDialog` (component dùng chung mới trong `shared/ui`, nút "Đã hiểu"), nội dung nói rõ đối tượng và cách xử lý.
2. **Lỗi nhập liệu** (bắt buộc, định dạng, giới hạn) giữ chữ đỏ dưới đúng ô.
3. Đã áp cho FE-09: Quản lý lịch, Ghi nhận tiêm, popup Sửa / Hủy bản ghi tiêm, trang Tiêm phòng; MSG-COM-17 / COM-13 có câu tiếng Việt kèm mã bò và ngày.

Phạm vi các feature khác (FE-08, FE-10 → FE-12 và của thành viên khác) chưa áp – cần thống nhất với nhóm trước khi đổi đồng loạt.

### D50 — FE-09: "Ngày tiêm" và đọc nghiêm ô số (23/11/2026)

TuanPQ yêu cầu trong phiên: đổi "Ngày bắt đầu" thành "Ngày tiêm" ở SCR-32; "tuyệt đối không tự ý lưu null khi không đọc được chữ, phải báo lỗi validate dưới các trường nhập".

1. SCR-32 "Ngày bắt đầu" → **"Ngày tiêm"** (ngày dự kiến mũi 1); các câu báo lỗi / khóa D46 đổi theo. Trường API vẫn là `firstDueDate`.
2. Lỗi phát hiện: ô Số mũi, Cách giữa mũi, Nhắc lại sau (SCR-32) và Ngưng thịt (SCR-33, popup Sửa) là ô số của trình duyệt – gõ chữ thì trình duyệt trả chuỗi rỗng, nên "Nhắc lại sau" bị lưu null và "Ngưng thịt" thành 0 ngày mà không báo. Đổi sang ô chữ bàn phím số và đọc nghiêm (`parseIntField`): để trống mới là không nhập; gõ chữ, số thập phân, số âm → chữ đỏ dưới ô ("… phải là số nguyên từ … đến …"), không gửi lên máy chủ.
3. Backend vẫn kiểm lại: trường số nguyên nhận chữ hoặc số thập phân trả 400 (D45), không đổi thành null.

### D51 — Rà phần nhập liệu chăm sóc theo D49 / D50 (FE-08, FE-10, FE-11/12) (23/11/2026)

TuanPQ yêu cầu trong phiên: áp quy tắc D49 (lỗi điều kiện → popup, lỗi nhập liệu → chữ đỏ dưới ô) và D50 (không âm thầm lưu null / 0 khi gõ sai) cho cân nặng – thể trạng, sức khỏe – điều trị, sinh sản.

1. **FE-08 cân nặng – thể trạng:** ô Cân nặng, Vòng ngực, Dài thân chéo đổi sang ô chữ bàn phím số, đọc nghiêm (nhận "325", "325,5", "325.5"); gõ sai → chữ đỏ dưới ô ("Cân nặng phải là số, ví dụ 325 hoặc 325,5."), không tự tính cân thước dây từ số đọc sai. Lỗi chung của popup Ghi nhận / Sửa / Xóa lần đo hiện bằng `NoticeDialog`.
2. **FE-10 sức khỏe – điều trị:** ô số vốn đã đọc nghiêm; lỗi chung (không gắn ô) của 5 popup (mở ca, theo dõi, điều trị, cập nhật trạng thái, sửa bản ghi) chuyển sang `NoticeDialog`.
3. **FE-11/12 sinh sản:** kiểm tra sự kiện trả lỗi theo ô (`reproductionIssues`, khóa trùng tên tham số backend); lỗi có ô hiện dưới ô trong popup ghi động dục / phối / khám thai / diễn biến, lỗi điều kiện (bò không còn nuôi, không phải bò cái, không có thai kỳ mở…) hiện popup. Ô Số tháng chửa, Cân sơ sinh (màn ghi đẻ) và Cân sơ sinh trong popup Sửa kết quả bê đổi sang ô chữ đọc nghiêm — sửa lỗi gõ chữ vào cân bê khi sửa bị gửi đi thành `null` (xóa cân) mà không báo. Màn ghi đẻ bỏ dòng tóm tắt đỏ: lỗi có ô đã đỏ dưới ô, lỗi không gắn ô hiện popup.
4. **Backend:** các trường số nguyên người dùng nhập — `estimatedMonths` (khám thai, sửa sự kiện), `courseDays` / `withdrawalDays` (ghi và sửa điều trị), `doseCount` / `intervalDays` / `boosterIntervalMonths` (tạo và sửa lịch tiêm) — dùng `WholeNumberDeserializer`: gửi `2.7` hoặc `"3"` trả 400 thay vì bị cắt ngầm thành 2. Không đổi route, không migration.

Feature của thành viên khác chưa áp (chờ nhóm thống nhất như ghi chú ở D49).

### D52 — Rút gọn chú thích trong các tab chăm sóc; chốt hai câu hỏi còn mở (23/11/2026)

TuanPQ chốt trong phiên:

1. Quản lý lịch tiêm **không** tự bỏ qua bò đang chờ xác nhận chết / mất khi chọn theo chuồng: vẫn báo popup (D49) để người dùng tự bỏ con đó ra.
2. Quy tắc popup / lỗi dưới ô (D49, D51) **không** tự áp cho feature của thành viên khác.
3. Hạn chế chữ thừa: giữ gợi ý giúp nhập đúng (khoảng giá trị, đơn vị, khi nào bắt buộc); bỏ hoặc rút ngắn câu giải thích lặp lại tiêu đề hay nói cách hệ thống hoạt động. Áp cho FE-08 → FE-12, ví dụ:
   - SCR-32: bỏ "Các điều kiện kết hợp với nhau (VÀ)"; dòng dưới tiêu đề từ "Lịch tiêm Tháng 11 · đang chạy từ 23/11/2026" thành "Đang chạy" / "Đã hoàn thành" (tên lịch đã ở ô chọn lịch); ghi chú khóa / sửa lịch rút còn một câu.
   - FE-08: bỏ "Chỉ vẽ bản ghi hợp lệ", "thang trại v1", công thức cân thước dây trong gợi ý ô.
   - FE-10: gợi ý số ngày điều trị còn "1 – 30 ngày"; bỏ "Lấy từ danh mục, có thể sửa", "Được lưu thành 1 lần theo dõi".
   - FE-11/12: bỏ chú thích cách đọc dòng thời gian, cách tính cửa sổ phối, cơ sở ngày dự kiến; chế độ chỉ xem ghi "Chế độ chỉ xem."
   - Trạng thái trống bỏ câu phụ khi tiêu đề đã đủ nghĩa.

Chỉ đổi chữ hiển thị, không đổi dữ liệu, API hay quy tắc.

### D53 — FE-09: Sửa / Xóa bản ghi tiêm tách như FE-08; bản ghi đã xóa không hiện (23/11/2026)

TuanPQ chốt trong phiên: "bản ghi đã hủy thật ra cũng là xóa vì chẳng có ý nghĩa theo dõi gì"; "popup sửa và xóa cũng thể hiện tương tự như bên cân nặng, xóa thì chỉ hiện popup xác nhận tách hẳn không dùng chung với sửa". Làm theo D43 (FE-08), khác R-09-14 / UC-FE09-08 cũ:

1. Tab Tiêm phòng (SCR-34) có hai nút riêng **Sửa** và **Xóa** thay cho "Sửa · Hủy" và ô chọn hành động trong popup.
2. Popup **Sửa bản ghi tiêm** chỉ để sửa giá trị; "Lý do *" đổi thành **Ghi chú** không bắt buộc (≤ 500), điền sẵn ghi chú lần sửa gần nhất.
3. **Xóa** là popup xác nhận "Xóa mũi tiêm?", không có ô lý do. Phía máy chủ vẫn là xóa mềm (`POST …/void`, trạng thái `VOIDED`): mũi theo lịch quay lại chưa tiêm (R-09-14), ngày hết ngưng thịt tính lại, Record Revision vẫn lưu trước / sau, người và thời điểm (BR-D15).
4. Bản ghi `VOIDED` **không còn** trong lịch sử tiêm của bò (SCR-34) và lịch sử toàn đàn (SCR-35): `CareReadService.vaccinationHistory` lọc bỏ; không còn dòng mờ "(đã hủy)".

Backend: `VaccinationCommandService` sửa / xóa dùng `RecordRevisionService.recordWithOptionalNote`; `reason` trống lưu `null`, > 500 vẫn trả MSG-COM-10. Không migration (`status_reason`, `record_revision.reason` đã cho phép null), không đổi route; `reason` trong OpenAPI vốn không đánh dấu bắt buộc. Dừng lịch (A5) vẫn bắt buộc lý do.

### D54 — FE-19: vào thẳng Tổng quan sau khi thanh toán (23/11/2026)

DucNV (chủ FE-19) chốt trong phiên: khi BeefCare nhận trạng thái PAID, chủ trại được đưa thẳng vào Tổng quan của đúng trại; popup "Thanh toán thành công" hiện một lần tại đó, kèm mã thanh toán và kỳ dịch vụ; bấm Tiếp tục để đóng popup và ở lại Tổng quan; áp dụng cho cả mua lần đầu và gia hạn. Nếu trại đang tạm ngưng hoặc chưa thể truy cập, popup vẫn xác nhận đã thanh toán, nêu lý do và cho thử vào lại. Làm khác SRS 28/10 (UC-FE19-02 AF4, SCR-59 "Enter farm / Back to subscription": gia hạn về SCR-57; MSG-FE19-06 kiểu Toast):

1. SCR-59 bỏ nút "Vào trại" / "Về gói dịch vụ". Mỗi lần đọc được `PAID` (tự tải, Kiểm tra lại, tải lại sau hủy bị từ chối, mở lại hướng dẫn của yêu cầu đã PAID), màn hiện "Đang vào trại…" và kiểm trại một lần qua bước của SCR-09 (FE-02 A5). Trại `ACTIVE` → lưu trại cho tab và nạp lại vào SCR-48, thay SCR-59 trong lịch sử tab.
2. MSG-FE19-06 đổi từ toast sang hộp thoại trên SCR-48 của đúng trại, chỉ cho Owner, một lần (giữ trong sessionStorage của tab, đọc xong thì xóa). Mở SCR-48 trực tiếp không hiện. Không lưu được xác nhận thì vẫn vào trại, chỉ thiếu hộp thoại.
3. Không vào được → hộp thoại MSG-FE19-06 trên SCR-59 kèm nguyên nhân, [Thử vào trại lại] và [Đóng xác nhận] (về màn nguồn). Trại không `ACTIVE` (vd. đã thanh toán nhưng vẫn SUSPENDED theo R-19-11) → Owner đọc MSG-FE02-03; từ nay mọi chỗ dùng bước vào trại của SCR-09 với Owner (cả quét QR) đều hiện MSG-FE02-03 thay vì MSG-FE02-04 "Vui lòng liên hệ Chủ trại".

Đi kèm: chỉ frontend; không đổi API, DTO, OpenAPI hay DB, không có lệnh ghi mới. Spec FE-19 (UC-FE19-02, SCR-59 #3 / #7 / #8 / #10, MSG-FE19-06, TC-19-108, TC-19-110 → 112) và FE-15 (SCR-48 #10) đã cập nhật; SRS chưa sửa.

### D55 — FE-06 / FE-12: bê sinh tại trại – bố mẹ chỉ đọc và bê không sống (23/11/2026)

AnNT (chủ FE-06) chốt trong phiên ngày 22–23/11/2026: theo SRS (UC-FE06-01 bước 4, AF1, GBR-31, GBR-93) và R-06-18, dữ liệu sinh của bê sinh tại trại lấy từ lần đẻ và **chỉ đọc** ở phiếu nhập.

1. **Bố mẹ chỉ đọc.**
   - Mẹ = bò mẹ của lần đẻ.
   - Bố = đực giống / nguồn tinh của lần phối liên kết thai. Không có thì "Không rõ" (R-12-12).
   - Gỡ lệnh `POST /pending-calves/{calfId}/parentage`: route trả 405 cho client cũ và không còn trong OpenAPI. Màn SCR-25 không còn ô chọn bò mẹ, bò bố, nguồn tinh.
   - Phiếu chỉ chọn kết quả bê nguồn, không tạo dòng bê trực tiếp thiếu lần đẻ. Payload phiếu không được ghi đè bố mẹ hoặc dữ liệu sinh từ nguồn.
   - Ghi sai bố mẹ thì sửa bản ghi nguồn: lần phối hoặc lần đẻ theo FE-11 / FE-12 (R-12-15, có lý do, version). Không sửa ở phiếu nhập.
2. **Dữ liệu cũ không xóa.**
   - Cột `assigned_dam_id`, `assigned_sire_id`, `assigned_sire_source`, `assigned_external_sire_code` của `calf_outcome` giữ nguyên, không migration.
   - Backend thôi đọc các cột này khi hiện bê chờ và khi ghi sổ.
   - Bò đã đăng ký trước đây giữ nguyên cha mẹ đã lưu trên hồ sơ bò.
3. **Bê sinh ra nhưng không sống** có ba trường hợp, không thêm trạng thái mới:
   - **Chết khi sinh**: ghi ở lần đẻ, kết quả bê `STILLBORN` (FE-12 §3.5). Giới tính được "Không rõ", không cân bắt buộc. Không bao giờ đăng ký, không tạo hồ sơ bò, không vào danh sách bê chờ (R-06-19, MSG-FE06-04). Lần đẻ vẫn đóng thai CALVED.
   - **Sống lúc sinh, chết trước khi đăng ký**: ở danh sách bê chờ (SCR-25), "Đánh dấu chết trước đăng ký", bắt buộc lý do (A12, R-06-20, R-12-13). Kết quả bê **giữ LIVE**, trạng thái đăng ký `DIED_BEFORE_REGISTRATION`, REM-09 được giải quyết. Không tạo hồ sơ bò, không lập phiếu xuất. Không hoàn tác được nên phải qua hộp thoại xác nhận.
   - **Đã đăng ký rồi chết**: là bò trong đàn, ghi bằng phiếu xuất loại chết (FE-13) như mọi con bò khác.
   - Sửa nhầm "chết khi sinh" ↔ "sống" chỉ làm được ở lần đẻ khi bê chưa đăng ký và chưa đánh dấu chết trước đăng ký (R-12-13, R-12-15).

### D56 — Cài đặt tài khoản dùng chung và chuyển trại nhanh (23/11/2026)

Chủ dự án xác nhận cập nhật tài liệu theo hành vi giao diện đã chốt, giữ nguyên hệ thống mã của SRS 28/10:

1. Không tạo `UC-FE01-04A` hoặc `SCR-08A`. `SCR-08` vẫn là màn hình logic **Cài đặt**, nhưng được mở bằng popup dùng chung từ menu tài khoản sau khi người dùng đăng nhập; không còn trang hồ sơ độc lập có thanh điều hướng riêng. Popup có header **Cài đặt**, sidebar hai mục **Hồ sơ** và **Quyền theo vai trò**, vùng nội dung cuộn độc lập và các khối Bento sáng. Các route hồ sơ cũ chuyển về trang phù hợp với phiên. Riêng `/tai-khoan` là route callback tương thích và giữ query mở popup khi có.
2. Mục Hồ sơ chỉ sửa họ tên và số điện thoại liên hệ; email và phương thức đăng nhập chỉ đọc. Nút **Lưu thay đổi** nằm trong khối Thông tin cá nhân và không yêu cầu xác thực lại mật khẩu. Đổi hoặc thêm mật khẩu vẫn theo UC-FE01-06 / D07. Nút **Xác minh bằng Google** bắt đầu OAuth; xác minh có hiệu lực 5 phút trong session. Callback đi qua `/tai-khoan?m=doi-mat-khau&googleReauthenticated=true`; route tương thích giữ query, chuyển về trang phù hợp với phiên và mở lại SCR-08 cùng popup con. Sau xác minh chỉ hỏi mật khẩu mới và xác nhận, không hỏi mật khẩu hiện tại.
3. Mục Quyền theo vai trò là bảng tham khảo cố định Table III-2 cho Owner, Manager và Technician, không phụ thuộc membership hoặc trại hiện tại, không cấp quyền và không gọi API quyền membership. Các dòng `NO` được ẩn; API quyền membership giữ lại để tương thích.
4. Mọi khung giao diện đã đăng nhập dùng cùng menu avatar + họ tên với đúng hai mục **Hồ sơ của tôi** và **Đăng xuất**. **Hồ sơ của tôi** mở popup SCR-08 tại trang hiện tại; **Đăng xuất** kết thúc phiên và xóa trại đang chọn.
5. Trong không gian trại, tên trại trên thanh trên cùng mở bộ chuyển nhanh. Chọn trại `ACTIVE` kiểm lại quyền / trạng thái, xóa dữ liệu và bộ lọc trại trước rồi mở trang chủ đúng vai trò; chọn trại không `ACTIVE` hoặc **Quản lý trang trại** mở SCR-09.

Ảnh hưởng: cập nhật SRS UC-FE01-04, UC-FE02-02, SCR-08, SCR-09, quy ước thanh trên cùng và chú thích Table III-2; cập nhật spec FE-01 / FE-02 và test case tương ứng. Đây là thay đổi điều hướng và trình bày quyền, không đổi schema dữ liệu hay hình dạng API hồ sơ / danh sách trại.

### D57 — Tài khoản Google phải chấp thuận điều khoản BeefCare (23/11/2026)

Chủ dự án chốt bổ sung bước chấp thuận sau Google OAuth: Google chỉ xác minh danh tính/email, không thay người dùng đồng ý Điều khoản sử dụng và Chính sách dữ liệu của BeefCare.

1. Tài khoản có phương thức Google và `termsAccepted = false` phải thấy popup **Điều khoản và chính sách** trước mọi chức năng đã đăng nhập. Người dùng email đã chấp thuận trong popup lúc đăng ký và tài khoản Google đã chấp thuận không bị hỏi lại.
2. Dùng một popup văn bản chung có hai tab Điều khoản sử dụng và Chính sách dữ liệu, checkbox và nút **Đồng ý và xác nhận**. Đăng ký email chỉ gọi API sau khi form hợp lệ và người dùng xác nhận trong popup; lỗi tạm thời giữ popup cùng dấu tick để thử lại, còn đóng hoặc tải lại sẽ yêu cầu tick lại. Đóng popup ở luồng Google sẽ đăng xuất. Không bắt buộc cuộn hết nội dung.
3. `POST /api/account/terms-acceptance` chỉ đặt `termsAccepted = true` và `termsAcceptedAt` ở lần đầu; gọi lại giữ nguyên thời điểm. Không hoàn tất đăng ký Owner, không tạo trại/membership, không cấp vai trò hoặc gói.
4. Khi chưa chấp thuận, backend vẫn cho đọc hồ sơ, lấy CSRF, chấp thuận và đăng xuất; API nghiệp vụ khác trả `403` + `MSG-FE01-14` nhưng không hủy phiên. OAuth redirect ưu tiên `/chap-nhan-dieu-khoan` trước luồng Owner/chọn trại; frontend kiểm lại profile để không phụ thuộc riêng redirect.
5. Dùng hai cột hiện có `terms_accepted`, `terms_accepted_at`; chưa thêm phiên bản điều khoản hoặc migration. Khi có quy trình ban hành nhiều phiên bản sẽ quyết định migration và luồng chấp thuận lại riêng.

### D58 — FE-20: Product chốt hướng priority, evidence, IR attachment và deadline (24/11/2026)

Chủ dự án chốt hướng nghiệp vụ FE-20 sau khi xem phiếu D-FE20-01…06:

1. Hệ thống tự tính và sắp xếp priority ban đầu của ticket. Owner có quyền sửa
   priority của ticket của mình sau khi ticket được tạo; giao diện không để Owner
   tự đặt priority ban đầu. Hợp đồng tiếp theo phải chốt thời điểm cuối được sửa,
   optimistic version và history/audit cho thay đổi đó.
2. Evidence attachment chỉ nhận **PDF, JPEG, PNG**. Các giới hạn số lượng/dung
   lượng, quarantine, kiểm signature/MIME, malware scan, trạng thái reject,
   retention/xóa/legal hold và audit chưa được chốt; implementation không được
   lấy giá trị mặc định làm policy.
3. CS không phụ trách vẫn được xem và tải evidence bình thường. Contract Security
   còn phải xác định chính xác role boundary, audit download và thu hồi quyền khi
   role bị mất; quyền này không cấp mutation ticket cho CS không phụ trách.
4. PM/SA được nhận evidence khi **CS chủ động chọn đính kèm** vào IR gửi named
   recipient. Không auto-share toàn bộ attachment của ticket. Contract phải có
   attachment selection bất biến theo IR revision, authorization/revoke khi IR
   reassign/cancel, download audit và không public URL/storage key.
5. Với `SYSTEM_USAGE` và `OTHER`, CS phụ trách chọn gửi IR cho PM hoặc SA theo
   tình huống. Server phải kiểm named recipient đang khả dụng và không được suy
   ra/đổi role bằng UI fallback. Matrix hiện hành giữ `ACCOUNT_ACCESS → SA` và
   `PAYMENT`/`FARM_SERVICE → PM`.
6. Supplement có deadline, reminder và `EXPIRED`; timeout không được tự đóng
   ticket. Trước implementation cần chốt bắt buộc/tùy chọn, timezone, cadence/
   channel reminder, transition/blocker khi hết hạn, action Owner/CS, waiver/
   cancel actor, retention file nháp/upload và audit.

Ảnh hưởng: đồng bộ spec FE-20 và phiếu quyết định. D58 là quyết định Product;
không thay thế Security sign-off cho file/download/retention hoặc expiry policy.
Vì vậy implementation supplement/attachment/deadline vẫn bị chặn ở contract
gate; các slice không phụ thuộc các gap phải tuân WBS và impact analysis riêng.
### D58 — FE-10: gộp "Ghi theo dõi" và "Cập nhật / Đóng ca" thành "Cập nhật ca bệnh"; Mở ca không còn nối vào ca đang có (23/11/2026)

TuanPQ duyệt đợt 1 của bản đánh giá FE-10. Hai popup cũ dẫm chân nhau (người dùng không biết lúc nào bấm "Ghi theo dõi", lúc nào bấm "Cập nhật trạng thái"), và "Thêm vào ca đang có" ở popup Mở ca trùng việc với chúng. Làm khác UC-FE10-03 (hai popup) và UC-FE10-02 bước chọn ca của SRS 28/10:

1. Thẻ ca chỉ còn hai nút: **Ghi điều trị** và **Cập nhật ca bệnh**.
2. Popup **Cập nhật ca bệnh**: thời điểm, thân nhiệt, diễn biến, mô tả, chẩn đoán / cờ truyền nhiễm, trạng thái ca (Giữ / Chuyển mạn tính hoặc Mở lại / Đóng ca → kết quả, người xác nhận). Một thời điểm dùng cho lần theo dõi, ngày mạn tính và lúc đóng ca. Giữ trạng thái → phần theo dõi bắt buộc; đổi trạng thái → tùy chọn, có nhập ô nào thì cần đủ diễn biến và mô tả (giữ D35, không tự điền diễn biến). Lỗi nhập liệu dưới ô, lỗi điều kiện popup (D49).
3. Phần theo dõi và trạng thái lưu **trong một giao dịch** qua A5 (`POST …/health-cases/{id}/status` thêm `observedAt`, `temperatureC`); không gọi hai API liên tiếp từ giao diện.
4. Popup **Mở ca** luôn mở ca mới (một bò có thể có nhiều ca – GBR-45). Bò đang có ca thì popup nhắc mã ca và có nút "Cập nhật ca …" chuyển sang đúng ca.
5. Backend vẫn nhận `existingCaseId` ở A3 và giữ A4 (`/observations`) để không đổi hợp đồng; giao diện không dùng nữa. Không migration.

Spec FE-10 đã cập nhật: UC-FE10-02/03, R-10-01, SCR-37 dòng 7, popup Mở ca dòng 8, popup Cập nhật ca bệnh (thay popup Ghi theo dõi và Cập nhật / Đóng ca), A3–A5, TC-10-04/05/07/27/29.

### D59 — FE-10: ghi điều trị cho ca theo dõi dài hạn có thể giữ trạng thái (23/11/2026)

TuanPQ duyệt đợt 2 của bản đánh giá FE-10. GBR-45 cho ca CHRONIC tự về OPEN mỗi khi ghi điều trị, khiến điều trị duy trì (vitamin, thuốc bổ, kháng viêm định kỳ) đẩy ca về Đang mở và người dùng phải chuyển lại.

1. Popup Ghi điều trị của ca CHRONIC có ô **"Chuyển ca về Đang mở (bỏ chọn nếu chỉ điều trị duy trì)"**, mặc định chọn (giữ hành vi SRS).
2. Bỏ chọn → ca giữ CHRONIC; sức khỏe của bò là "Theo dõi" (không phải "Đang điều trị"); ngày ngưng thịt vẫn tính từ điều trị (GBR-46 không phụ thuộc trạng thái ca).
3. A6 thêm `returnToOpen?` (thiếu = `true`); không migration, phản hồi `returnedToOpen` giữ nguyên. Thay MSG-FE10-10 bằng ô chọn này.

### D60 — FE-10: trạng thái ca hiển thị bằng tiếng Việt, "Theo dõi dài hạn" thay "mạn tính" (23/11/2026)

TuanPQ yêu cầu thuật ngữ sát nghĩa tiếng Việt và giao diện hoàn toàn tiếng Việt. SRS định nghĩa CHRONIC là *long-term monitoring* – trạng thái quản lý ca, không phải chẩn đoán "bệnh mạn tính".

1. Nhãn: `OPEN` → **Đang mở**, `CHRONIC` → **Theo dõi dài hạn**, `CLOSED` → **Đã đóng** (huy hiệu: "Đang mở · ngày n", "Theo dõi dài hạn · từ dd/mm/yyyy", "Đã đóng · Khỏi"); tab danh sách "Theo dõi dài hạn (n)".
2. Hành động: "Chuyển theo dõi dài hạn", "Chuyển về đang mở" (không dùng "Mở lại" để dành cho việc mở lại ca đã đóng ở đợt 4).
3. Mã trong DB / API / code giữ nguyên `OPEN`, `CHRONIC`, `CLOSED`; chỉ đổi chữ hiển thị (một nguồn `CASE_STATUS_LABEL`). Spec FE-10 đổi theo, gồm các chỗ viết "mãn tính".

### D61 — FE-10: thân nhiệt ngoài 35–43 °C hỏi xác nhận thay vì chặn (23/11/2026)

TuanPQ duyệt: 35–43 °C là ngưỡng cần kiểm tra lại, không phải giới hạn sinh lý; bò hạ thân nhiệt hoặc sốt cao vẫn phải ghi được.

1. Ngoài **30,0–45,0 °C** → chặn, lỗi dưới ô MSG-FE10-06 (số gõ nhầm, ví dụ `395`, `3,9`). Frontend và backend cùng kiểm.
2. Trong 30,0–45,0 nhưng ngoài **35,0–43,0 °C** → popup "Kiểm tra lại thân nhiệt" (MSG-FE10-06a) với nút "Kiểm tra lại" / "Xác nhận lưu". Đây là bước trên giao diện; API không thêm trường.
3. Để trống → vẫn lưu. Sửa ô thân nhiệt thì lỗi cũ của ô biến mất (trước đây lỗi đỏ còn sau khi xóa trống ô).
4. Áp dụng ở Mở ca sức khỏe, Cập nhật ca bệnh, Sửa bản ghi theo dõi. Không làm khoảng tham chiếu theo nhóm bò.

### D62 — FE-10 / FE-13: mở lại ca sức khỏe đã đóng; bác phiếu chết / mất thì mở lại ca (23/11/2026)

TuanPQ duyệt đợt 4 của bản đánh giá FE-10; chủ FE-13 đồng ý. Trước đây ca đã đóng không mở lại được (đóng nhầm phải mở ca mới, lịch sử bị tách), và bác phiếu chết / mất để bò ACTIVE nhưng ca vẫn ghi "Chết".

1. **Mở lại ca** (FE-10, nút ở bảng "Các ca trước", popup lý do bắt buộc ≤ 500): ca về Đang mở, xóa kết quả / ngày đóng / người xác nhận / "theo dõi dài hạn từ"; lưu Record Revision hành động `REOPEN` và nhật ký `HEALTH_CASE_REOPEN`.
2. Điều kiện: **Khỏi** → bò còn nhận sự kiện; **Chết / Mất tích** → bò còn trong đàn, phiếu PENDING của ca bị bác (lý do = lý do mở lại, REM-12 giải quyết) trong cùng transaction; phiếu đã xác nhận → bò EXITED → MSG-COM-13; **CLOSED_BY_EXIT** → không bao giờ (MSG-COM-05). Ca Khỏi: Owner và Manager (MANAGE_HEALTH); ca Chết / Mất tích: **chỉ Owner** vì phải bác phiếu xuất (MANAGE_EXIT_VOUCHERS, GBR-34) – TuanPQ chốt.
3. **Bác phiếu chết / mất PENDING** (FE-13) → ca nguồn mở lại cùng lý do, thông báo MSG-FE13-10. Thay "ca giữ kết quả" của GBR-95 / R-13-09.
4. API `POST …/health-cases/{caseId}/reopen` (`reason`, `expectedVersion`); A2 trả thêm `version` cho ca đã đóng. Không migration. Một lớp dùng chung `HealthCaseReopener` cho cả hai đường.

### D63 — Dọn form nhập bò mua ngoài SCR-24 (23/11/2026)

An chốt theo brief PR-K, áp dụng cho popup thêm / sửa con của phiếu mua ngoài:

1. Chỉ nhập **Tháng sinh (ước tính)**; có tháng gửi ngày 01 và ESTIMATED, trống gửi UNKNOWN. Nháp / Excel có EXACT giữ nguyên ngày đầy đủ và độ chính xác khi không sửa tháng.
2. Chỉ một ô **Cân nhập (kg)**, không chọn cơ sở cân. Có cân nhập tay gửi MEASURED, không cân gửi null. Dòng ESTIMATED từ Excel / nháp cũ giữ nguyên nếu không đổi số cân; đổi số cân chuyển MEASURED. Đây là điều chỉnh yêu cầu chọn Weight basis của popup trong SRS; Excel vẫn giữ cột cơ sở cân và bảng vẫn hiện UT.
3. Theo con chỉ một ô **Giá con (đ)** lưu vào unitPrice; theo kg nhập đơn giá và hiện thành tiền chỉ đọc. Không gán trước giá hoặc tháng sinh cho con mới. Giá luôn nhập được.
4. Cảnh báo của tóm tắt SCR-24 và tiêu chí chuồng trong popup hiện đỏ nhưng vẫn không chặn lưu; lỗi dữ liệu / sức chứa vẫn kiểm như trước.
5. Con mới chỉ vào phiếu sau khi lưu popup; hủy không để dòng rỗng. Con đã có trong nháp luôn được xóa sau xác nhận, kể cả chưa có mã bò. Thẻ tai tùy chọn (tối đa 30), nhắc bổ sung đặc điểm khi chưa có thẻ.
6. Mục đích nuôi lấy danh mục ACTIVE theo ID và purposeType, giới hạn SIRE cho đực và BREEDING cho cái. Cách ly nhập đàn là ngày theo dõi riêng sau mua, khác cách ly thịt; không trước ngày nhập, có +14/+21 ngày, phải giữ qua mở lại nháp và hiện trên hồ sơ khi còn hiệu lực.

Không đổi backend, OpenAPI, migration, nhập Excel, sửa hồ sơ FE-05 hay nghiệp vụ bê sinh tại trại. Các điều kiện backend và giới hạn field hiện hành tiếp tục áp dụng.

### D64 — FE-10: mã ca sức khỏe đếm theo trại (24/11/2026)

SRS §3.2 và spec FE-10: mã ca `HC-nnnn`, duy nhất trong trại. Code cũ lấy ID toàn hệ thống (`HC-` + 6 chữ số), nên trại mới có vài ca đã thấy HC-008001 và số nhảy cóc theo các trại khác.

1. Mã ca lấy từ bộ đếm theo trại như các mã nghiệp vụ khác (`CodeSequenceService`, loại `HEALTH_CASE`, BR-D34): `HC-0001`, `HC-0002`…; không đặt lại theo năm; quá 9999 thì dài thêm.
2. Ca tạo trước giữ nguyên mã (đã hiện ở phiếu xuất, nhắc việc, lịch sử). Số mới trùng một mã cũ trong trại thì lấy số kế tiếp.
3. Không migration: `code_sequence.code_type` là chuỗi, không có ràng buộc danh sách.

### D65 — FE-10 / FE-18: liều thuốc số + đơn vị; số ngày dùng; "Ghi chú" thay "Lời khuyên thú y" (24/11/2026)

TuanPQ duyệt, chủ FE-18 đồng ý. Liều là chữ tự do ("30ml", "30 cc", "3 ống"), liều tham chiếu của thuốc dài tới 100 ký tự trong khi ô Liều khi ghi điều trị chỉ 50, thuốc chưa có đường dùng bị tự điền "Khác", ghi chú chung của thuốc hiện như "Tham chiếu" liều, và Tiêm phòng đã nhập số + đơn vị.

1. **Liều = số + đơn vị** (ml, lít, mg, g, viên, gói, liều) cho ghi / sửa điều trị và liều tham chiếu của thuốc; vẫn lưu một chuỗi ("30 ml", tối đa 50) nên không đổi API / DB. Không làm liều theo thể trọng trong ô liều (TuanPQ chốt): ghi ở Ghi chú của thuốc; liều điều trị là lượng thực tế mỗi lần. Liều cũ không theo chuẩn hiện nguyên văn và giữ nguyên nếu người dùng không nhập lại.
2. Liều tham chiếu chỉ điền sẵn khi đường dùng trùng đường của thuốc; đổi đường khác thì bỏ liều điền sẵn và báo "Liều tham chiếu chỉ áp cho …". Thuốc chưa có đường dùng thì để trống.
3. "Liệu trình (ngày)" → **"Số ngày dùng (mỗi ngày 1 lần)"** kèm "Tổng: liều × số ngày"; "Mũi cuối" → **"Ngày dùng cuối"** (đúng GBR-46: một đợt cùng thuốc, liều, đường mỗi ngày một lần).
4. "Lời khuyên thú y" → **"Ghi chú"** (gợi ý: lời dặn của thú y, phản ứng sau dùng thuốc); API giữ `veterinaryAdvice`. Ghi chú của thuốc hiện "Ghi chú thuốc: …" dưới ô Thuốc.
5. Danh mục thuốc gợi ý: thuốc nhiều dạng (tiêm / uống) tạo mỗi dạng một mục, vì liều và ngày ngưng thịt khác nhau.

### D66 — FE-10 / FE-09: màn danh sách Sức khỏe & Điều trị và bảng mũi Tiêm phòng theo Bento (24/11/2026)

TuanPQ: màn danh sách rối, các khối giống nhau, màu không mang thông tin, bo góc không thống nhất, rời rạc. Màn Sức khỏe để **xem ca nào cần chú ý và đi tới hồ sơ bò**; không ghi nhận trực tiếp.

1. **SCR-36** một hàng 3 khối (5 + 4 + 3): **Ca chưa đóng** (khối nổi bật, số đang mở / đang điều trị, thanh tỷ lệ theo mức độ Nặng · Trung bình · Nhẹ); **khối cảnh báo** xanh nhạt "Không có ca cần xử lý gấp" hoặc đỏ nhạt "Cần chú ý ngay" khi có ca nặng / nghi truyền nhiễm, ba dòng ca nặng (nút Xem lọc ngay) · nghi truyền nhiễm · đang điều trị; **Theo dõi dài hạn**. Không có ô "Đã đóng trong kỳ" (không giúp việc trước mắt).
2. Tab gạch chân, bộ lọc (tìm, mức độ, chuồng – cùng kiểu ô) và bảng gom trong **một khối**. Kỳ chỉ hiện ở tab Đã đóng / Tất cả. Bảng gộp cột Chuồng vào dòng phụ của Bò, vạch màu đầu dòng theo mức độ, nền đỏ nhạt khi nghi truyền nhiễm, cả dòng bấm được (chuột, Enter / Space) mở tab Sức khỏe của bò. Mọi khối bo 16, ô điều khiển bo 12.
3. **Sửa lỗi:** tab Theo dõi dài hạn trước đây bị lọc theo kỳ – nay luôn hiện đủ như Đang mở.
4. A1 `counts` (Map) thêm `treating`, `severe`, `moderate`, `mild`, `contagious` cho ca chưa đóng; không đổi schema OpenAPI, không migration.
5. **Tiêm phòng (SCR-31):** giữ phần trên (thẻ lịch, nút); khối danh sách mũi làm cùng kiểu – tab gạch chân, bộ lọc, thanh "Ghi nhận n mũi đã chọn" và bảng trong một khối; cột Chuồng gộp vào dòng phụ của Bò; vạch màu đầu dòng theo hạn tiêm (quá hạn đỏ, đến hạn vàng, đã tiêm xanh); trạng thái trống nằm trong khối.

### D67 — FE-11 / FE-12: xác nhận có thai bằng quan sát, tiêu chí sau đẻ, gọn khung phối (24/11/2026)

TuanPQ duyệt sau khi đánh giá bản nhận xét luồng Sinh sản. Trại nhỏ không có siêu âm nên bò phối xong kẹt ở "Đã phối", không có ngày đẻ dự kiến và không vào nhóm sắp đẻ.

1. **Khám thai bằng quan sát:** thêm phương pháp `OBSERVATION` "Quan sát – không lên giống lại". Thẻ "Lần phối gần nhất" (bò Đã phối) có nút **"Xác nhận có thai (quan sát)"** từ ngày thứ 21 sau phối, mở popup Ghi khám thai điền sẵn Có thai + Quan sát + lần phối liên kết. Vẫn là một lần khám CÓ THAI nên đúng GBR-51 / R-11-06; không tự suy ra mang thai, không migration.
2. **Điều kiện phối (GBR-55, chỉ cảnh báo):** bò đã từng đẻ thêm tiêu chí "Sau đẻ ≥ N ngày" (`POSTPARTUM_INTERVAL`, N = tham số Sau sinh, mặc định 45). Bò chỉ thiếu lần cân thì huy hiệu tổng "Cần cân lại" (vàng); quy tắc cân giữ như chốt 15/11/2026.
3. **Lên giống giả khi mang thai:** R-11-04 giữ chặn; MSG-FE11-05 chỉ đường ghi ở Diễn biến thai (loại Theo dõi).
4. **Khung phối:** giữ khung giờ theo tham số trại (REM-02), bỏ thanh 24 giờ, chỉ hiện một dòng chữ.
5. Không làm: rút còn 3 trạng thái, nới quy tắc không làm mồ côi (sửa trường không gây mâu thuẫn vẫn làm được), gộp hai spec – thay bằng bảng tham chiếu chéo ở đầu FE-11 và FE-12.

### D68 — FE-11 / FE-12: tab Sinh sản (SCR-39) theo Bento, tránh loạn thông tin (24/11/2026)

TuanPQ: khối trạng thái là bảng số dày đặc, nhiều ô "—" và "0", thông tin lặp (ngày sau đẻ, cân gần nhất), không rõ việc tiếp theo.

1. **Khối trạng thái (nổi bật, 7/12):** chỉ tên trạng thái (lớn), "từ ngày", một ô **việc tiếp theo** theo trạng thái – Chờ phối: theo dõi lên giống; Động dục: cửa sổ phối gợi ý; Đã phối: số ngày đã phối và ngày khám được; Mang thai: ngày dự kiến đẻ, còn n ngày (thanh tiến độ); Sau sinh: ngày n / 45 và ngày phối lại được (thanh tiến độ) – rồi các nút ghi.
2. **Khối ngữ cảnh (5/12)** đổi theo trạng thái: Điều kiện xét phối (Chờ phối / Động dục / Sau sinh) dạng danh sách gọn, xanh nhạt khi đạt hết, vàng nhạt khi chỉ còn điều kiện "chờ được" (chưa cân lại, chưa đủ ngày sau đẻ), đỏ nhạt khi chưa đạt tuổi / cân / có ca bệnh; Lần phối gần nhất (Đã phối); Thai kỳ hiện tại (Mang thai).
3. **Chỉ số sinh sản** thành khối trắng riêng, chỉ hiện chỉ số đã có giá trị (không "—"); đặt cạnh Lịch sử sinh bê khi bò đã đẻ. Bỏ khỏi khối trạng thái các ô lặp (ngày sau đẻ, cân gần nhất – cân nằm trong điều kiện phối). Khối Cửa sổ phối riêng gộp vào khối trạng thái.

### D69 — FE-11 / FE-12: Sửa / Xóa bản ghi sinh sản tách riêng như Cân nặng và Tiêm phòng (24/11/2026)

TuanPQ: dòng thời gian Sinh sản làm giống các phần khác (D43 FE-08, D53 FE-09).

1. Dòng thời gian có hai nút riêng **Sửa** và **Xóa** (thay "Sửa · Hủy"); popup không còn ô chọn hành động.
2. Popup **Sửa**: bảng giá trị hiện tại / mới; "Lý do *" → **Ghi chú** không bắt buộc (≤ 500).
3. **Xóa**: popup xác nhận "Xóa … ?" kèm câu ảnh hưởng, không có ô lý do; vẫn hỏi lại khi bản ghi đang được liên kết (động dục có phối liên kết, khám đang xác nhận thai) và vẫn chặn khi làm mồ côi bản ghi sau (MSG-FE11-07). Phía máy chủ vẫn là xóa mềm (`VOIDED`) có Record Revision.
4. Bản ghi `VOIDED` không hiện ở dòng thời gian sinh sản.
5. Backend `ReproductionCommandService`: ghi chú trống lưu `null`, > 500 → MSG-COM-10; dùng `RecordRevisionService.recordWithOptionalNote`. Không migration (`status_reason` cho phép null), không đổi route.

### D70 — FE-11 / FE-12: bỏ "Nguồn dữ liệu" khỏi giao diện Sinh sản (24/11/2026)

TuanPQ: ghi trực tiếp hay ghi bù từ sổ tay thì ý nghĩa vẫn là lưu một sự kiện; phân biệt thêm chỉ tốn thời gian đọc và gây rối. Đã kiểm: `dataSource` không tham gia quy tắc, nhắc việc hay chỉ số nào (chỉ được lưu).

1. Bỏ ô "Nguồn dữ liệu" ở popup Ghi phối, Ghi khám thai, Ghi diễn biến thai, màn Ghi đẻ và các popup Sửa; bỏ cột "Nguồn dữ liệu" ở dòng thời gian sinh sản.
2. Mọi bản ghi mới lưu `DIRECT_OBSERVATION` (mặc định sẵn có của backend khi không gửi). Bản ghi cũ giữ giá trị đã lưu.
3. Không đổi API / DB: `dataSource` vẫn là trường tùy chọn của A1–A8, không migration. Lệch SRS (Data source của các popup sinh sản) – ghi nhận tại đây.

### D71 — FE-11 / FE-12: màn danh sách Sinh sản theo Bento; popup Xóa báo thẳng; gọn popup ghi (24/11/2026)

1. **Danh sách Sinh sản (SCR-38)** cùng khung với Sức khỏe (D66): một hàng 3 khối – **Việc cần làm** (nổi bật: động dục cần phối, đến hạn khám thai, sắp đẻ 30 ngày, mỗi dòng có "Xem" mở tab tương ứng), **Cần chú ý** (đỏ nhạt khi có bò chưa đủ điều kiện phối / quá hạn thụ thai, xanh nhạt khi không), **Đang mang thai**. Tab gạch chân, bộ lọc và bảng gom trong một khối; tab mặc định là tab đầu tiên có bò theo thứ tự việc gấp; cột Giống / Chuồng gộp vào dòng phụ của Bò; vạch vàng đầu dòng khi có việc tới hạn; trạng thái trống không lồng khung.
2. **Popup Xóa** (D69): bản ghi đang có bản ghi phụ thuộc (động dục có phối liên kết, phối có khám thai, khám đã xác nhận thai có diễn biến / lần đẻ, lần đẻ có bê đã đăng ký) → báo thẳng "Không xóa được: …" và chỉ có nút Đóng, thay cho hỏi "Vẫn xóa?" rồi bị máy chủ từ chối.
3. **Popup ghi sinh sản:** bỏ ô "Bò cái" chỉ đọc (lặp dòng phụ; dòng phụ thêm số tai); "Mô tả (không bắt buộc)" → "Mô tả". Không hiện khung phối trong popup vì giao diện không có tham số giờ phối của trại; khung phối chính xác hiện ở khối trạng thái sau khi lưu.

### D72 — FE-08: màn Tăng trưởng & BCS theo Bento (24/11/2026)

1. **Danh sách tăng trưởng (SCR-23)** cùng khung với Sức khỏe (D66) và Sinh sản (D71): một hàng 3 khối – **Cần cân lại** (nổi bật: số bò quá chu kỳ cân 30 ngày, kèm số lượt cân 30 ngày qua), **Cần chú ý** (đỏ nhạt khi có bò BCS < 2,5 hoặc ADG thấp hơn trung bình chuồng, xanh nhạt "Thể trạng ổn" khi không), **Đang nuôi**. Bộ lọc và bảng gom trong một khối; cột Giống / Giới tính / Chuồng gộp vào dòng phụ của Bò; vạch đầu dòng đỏ (BCS thấp) / vàng (ADG thấp, quá hạn cân); cả dòng bấm được mở tab Tăng trưởng của hồ sơ bò; trạng thái trống không lồng khung. Chưa thêm tab theo tình trạng vì API chưa có bộ lọc này.
2. **Tab Tăng trưởng & BCS ở hồ sơ bò** (bò không có dự kiến xuất bán): thay 5 ô ngang nhau bằng một khối nổi bật **Cân gần nhất** đặt cạnh biểu đồ – số kg lớn, ngày · cơ sở, tăng cân bình quân, thể trạng (BCS), lần cân tới. "Lần cân tới" chỉ tô màu khi quá hạn (đỏ) hoặc còn ≤ 7 ngày (vàng). Bò Vỗ béo có dự kiến xuất bán giữ bố cục cũ.
3. **Lịch sử đo:** tiêu đề kèm số dòng; bỏ cột Trạng thái, chỉ còn nhãn "Đã sửa" / "Đã xóa" cạnh thời điểm đo; chú thích rút còn một câu.

### D73 — FE-10: Sửa / Xóa bản ghi theo dõi, điều trị như các màn chăm sóc khác (24/11/2026)

1. Dòng diễn biến ca có hai nút riêng **Sửa** và **Xóa** thay cho "Sửa · Hủy" mở một popup có ô chọn hành động; lần ghi mở ca chỉ có Sửa (R-10-11 giữ nguyên). Đồng nhất với Cân nặng (D43), Tiêm phòng (D53) và Sinh sản (D69).
2. **Ghi chú không bắt buộc** khi sửa / xóa (tối đa 500 ký tự). Popup Xóa chỉ xác nhận, vẫn hiện ngày hết ngưng thịt trước → sau. Record Revision vẫn lưu giá trị trước / sau, người và thời điểm (BR-D15).
3. Bản ghi đã xóa (VOIDED) không còn hiện trong diễn biến ca và popup xem lại ca đã đóng; số đếm "Diễn biến & điều trị" không tính bản ghi đã xóa.
4. Migration mới `20261124000100_health_optional_void_note` bỏ hai ràng buộc `ck_observation_void_reason`, `ck_treatment_void_reason` (bắt buộc lý do khi VOIDED); migration cũ không sửa, dữ liệu cũ giữ nguyên. API không đổi hình dạng: trường `reason` vẫn nhận, chỉ thôi bắt buộc.

### D74 — FE-08: lọc danh sách tăng trưởng theo tình trạng (24/11/2026)

1. Danh sách tăng trưởng (SCR-23) có tab **Tất cả / Quá hạn cân / BCS thấp / ADG thấp**, kèm số bò từng tab. Nút **Xem** ở khối "Cần cân lại" và "Cần chú ý" mở tab tương ứng, như Sinh sản (D71).
2. API A1 `GET /api/farms/{farmId}/growth` thêm tham số tùy chọn `flag` (`WEIGHING_OVERDUE`, `LOW_ADG`, `LOW_BCS`); giá trị khác → MSG-COM-10. Lọc theo cờ áp sau khi đếm, nên `summary` giữ nguyên khi đổi tab; `total` là số dòng sau mọi bộ lọc.
3. Một con bò có thể có nhiều cờ (ví dụ vừa quá hạn cân vừa BCS thấp): cột Tình trạng hiện đủ các cờ; vạch đầu dòng đỏ khi có BCS thấp, vàng khi có cờ khác.

### D75 — FE-05: danh sách Đàn bò theo Bento (24/11/2026)

1. SCR-18 cùng khung với Sức khỏe (D66), Sinh sản (D71), Cân nặng (D72): tab nhóm đàn kiểu gạch chân, bộ lọc và bảng trong **một khối**; trạng thái trống nằm trong khối, không lồng khung.
2. Hàng bộ lọc chính: Tìm, Trạng thái đàn, Chuồng, Sức khỏe. Giống, Giới tính, Giai đoạn, Mục đích, Dữ liệu cân và Sắp xếp gom sau nút **Bộ lọc khác (n)**; n là số bộ lọc đang áp (không tính Sắp xếp), có bộ lọc đang áp thì tự mở.
3. Bảng còn 6 cột: Bò (dòng phụ giống · giới tính · tuổi), Chuồng, Mục đích · Giai đoạn, Cân gần nhất (dòng phụ ngày cân), Tình trạng, Sinh sản. Trạng thái đàn chỉ hiện khi khác Đang nuôi (Chờ xuất, Đã xuất, Đã hủy).
4. Màu chỉ bật khi có chuyện: "Khỏe" là chữ xám; Sinh sản "Không áp dụng" để trống; vạch đầu dòng đỏ khi đang điều trị, vàng khi theo dõi / cách ly thịt / chờ xuất. Đang điều trị luôn đỏ kể cả khi nhãn gộp với ngưng thịt.
5. Cả dòng bấm được (chuột, Enter / Space) mở hồ sơ bò; 10 con mỗi trang, theo `size` máy chủ trả về nếu có.

### D76 — FE-06: popup Thêm / Sửa con nhập thành tiền, chọn năm sinh, chỉ tên vaccine (25/11/2026)

An chốt, điều chỉnh D63 cho popup thêm / sửa con của phiếu mua ngoài (SCR-24):

1. Phiếu mới mặc định **Theo con**; popup chỉ có ô **Thành tiền (đ)** của con đó, lưu vào `unitPrice` với `pricingBasis = PER_HEAD` như trước. Bảng dòng bò không hiện cột đơn giá khi tính theo con. Nút **Theo kg** vẫn giữ (GBR-91/92): theo kg vẫn nhập đơn giá (đ/kg) và thành tiền chỉ đọc. Nháp / phiếu cũ giữ cách tính đã lưu. Không suy ngược đơn giá từ thành tiền vì `unitPrice` là số nguyên VND.
2. **Tháng sinh (ước tính)** chọn bằng hai ô **Năm** (năm nhập lùi 20 năm, khớp tuổi tối đa 240 tháng) và **Tháng** (tháng sau tháng nhập bị khóa trong năm nhập). Đủ cả hai → `YYYY-MM-01` / ESTIMATED; trống cả hai → UNKNOWN; chỉ chọn một trong hai → chặn lưu "Chọn đủ tháng và năm sinh, hoặc để trống cả hai.". Xóa tháng sinh không xóa giai đoạn đã chọn.
3. Chi tiết tiêm phòng trước nhập đàn còn một ô **Tên vaccine** (gợi ý tên vaccine ACTIVE của danh mục, không hiện mã); tên trùng danh mục (không phân biệt hoa thường) gửi kèm `vaccineId`, còn lại là chữ tự do `vaccineName` — đúng §3.3 "vắc-xin ACTIVE hoặc chữ tự do".

4. Bảng **Danh sách bò trong phiếu** chưa có con nào hiện một dòng **Trống** và ẩn dòng tổng.

Không đổi backend, OpenAPI, migration hay nhập Excel.

### D77 — FE-06: mẫu Excel nhập bò tiếng Việt, in phiếu không có nút (25/11/2026)

An yêu cầu "bản Excel chuẩn để input vào thành phiếu nhập" và in phiếu không lẫn nút:

1. `GET …/entry-vouchers/import-template` trả file 3 trang: **Danh sách bò** (trang đầu, trang duy nhất được đọc khi nhập; chỉ dòng tiêu đề), **Hướng dẫn** (từng cột: bắt buộc, cách nhập, giá trị hợp lệ, 2 dòng ví dụ) và **Danh mục** (giống, mục đích đang dùng và chuồng ACTIVE của trại). Trang 1 có danh sách chọn cho Giới tính, Độ chính xác, Cơ sở cân, Giống, Chuồng, Mục đích; cột Số tai định dạng văn bản để giữ số 0 ở đầu.
2. Tiêu đề cột theo nhãn tiếng Việt của spec FE-06 (popup Nhập bò từ Excel #1): Số tai, Giống, Giới tính, Ngày sinh hoặc Tuổi (tháng), Độ chính xác, Màu lông, Cân, Cơ sở cân, Chuồng, Mục đích, Đơn giá, Cách ly đến. Thứ tự và số cột giữ đúng SRS; file dùng tiêu đề tiếng Anh của SRS vẫn nhập được.
3. Bộ nhập nhận thêm giá trị tiếng Việt: Độ chính xác `Chính xác / Ước tính / Không rõ`, Cơ sở cân `Cân thực tế / Ước tính`; Đơn giá ở ô chữ bỏ dấu chấm phân cách nghìn ("85.000" = 85000).
4. Popup nhập Excel hiện lỗi / cảnh báo từng dòng bằng tiếng Việt theo tên cột (dựng từ `code` + `field`), không hiện mã `CHK-…` hay câu tiếng Anh. Dòng đã thêm giữ nguyên tuổi (tháng), màu lông, cách ly đến khi lưu nháp lại.
5. In / xuất PDF chi tiết phiếu nhập, phiếu xuất: ẩn mọi nút, cột Thao tác, ghi chú hướng dẫn, nền trang; hai cột xếp thành một cột để nội dung không bị đẩy sang trang sau.

Không đổi route, DTO, OpenAPI hay migration.

### D78 — Hồ sơ bò: tiêu đề gọn, tóm tắt tiêm phòng có số liệu (26/11/2026)

Rà soát SCR-19 và các tab chăm sóc sau D66–D75:

1. **Tiêu đề hồ sơ (SCR-19 #3, #4).** Dòng tóm tắt có thêm **cân gần nhất** ở cuối: "342 kg* (18/10/2026)"; "*" là cân ước tính, bỏ trống khi chưa có lần cân. Huy hiệu bỏ **nhóm đàn** (đã có ở cột Mục đích và bộ lọc SCR-18) và bỏ huy hiệu **Đang nuôi**; chỉ Chờ xuất, Đã xuất và Nhập nhầm – đã hủy mới hiện. Thứ tự còn lại: sức khỏe → nghi truyền nhiễm → cách ly thịt → sinh sản.
2. **Tóm tắt chăm sóc – Tiêm phòng (SCR-19 #21).** Backend trả thêm `vaccinationOverdue` trong trạng thái suy ra của hồ sơ: số mũi còn chờ tiêm (PLANNED) của lịch đang chạy (ACTIVE) đã qua ngày dự kiến. Giao diện hiện "n mũi quá hạn" (đỏ) khi n > 0, "Đúng lịch" khi n = 0, "—" khi không có số liệu (bò đã xuất đàn). Trước đó ô này luôn là "—".
3. **Tab Tiêm phòng (SCR-34).** Thêm khối **Tình trạng tiêm phòng** đầu tab: Đã tiêm (số lần còn hiệu lực), Còn theo lịch, Quá hạn, kèm dải cảnh báo "Ngưng sử dụng thịt đến dd/mm/yyyy" khi còn hiệu lực. Khối chỉ đổi nền khi có mũi quá hạn. Tab chuyển sang khung Bento như Sức khỏe (D66), Sinh sản (D71), Cân nặng (D72); ghi chú cuối trang rút còn một dòng.
4. **Ngày cân gần nhất.** Hồ sơ và danh sách bò đọc `latestWeightDate` nhưng backend chưa bao giờ trả trường này, nên ngày cân luôn trống (SCR-18 #15 "342 kg · 12/10" và SCR-19 #17). Projection hồ sơ bổ sung `latestWeightDate` lấy từ thời điểm đo của lần cân hợp lệ gần nhất, quy về ngày theo giờ trại.
5. **Tab Sinh sản** đã chỉ hiện cho bò cái từ trước; giữ nguyên.

Không đổi route, migration hay quyền.

### D79 — Hồ sơ bò gọn cho điện thoại: tab Tổng quan, dòng thời gian, khối gập (26/11/2026)

Tiếp D78, xử lý các điểm còn lại của bản rà soát hồ sơ bò. Nguyên tắc chung: khối nào gập thì **luôn kèm một dòng tóm tắt** để thông tin hay dùng vẫn thấy ngay, không phải mở.

1. **SCR-19 còn 6 tab (5 với bò đực).** Lịch sử chuồng (SCR-20) và Thẻ QR (SCR-21) thành hai khối gập cuối tab Tổng quan. Dòng tóm tắt khi gập: "Tên chuồng · từ ngày · n/sức chứa con" và "Mã thẻ · cấp ngày". Liên kết cũ `?tab=barns` / `?tab=qr` mở tab Tổng quan với khối tương ứng mở sẵn và cuộn tới.
2. **Tóm tắt chăm sóc bấm được.** Mỗi ô mở tab chứa số liệu gốc: Cân gần nhất / ADG / BCS → Cân & BCS; Sức khỏe, Cách ly thịt → Sức khỏe; Sinh sản → Sinh sản (bò đực chỉ là chữ "Không áp dụng"); Tiêm phòng → Tiêm phòng.
3. **Thông tin cá thể gọn.** Khối Định danh gộp vào Thông tin cá thể. Luôn hiện Giống, Ngày sinh · tuổi, Mục đích, Giai đoạn (kèm gợi ý REM-08) và Cách ly nhập đàn khi còn hiệu lực. Mã hiển thị, số tai, giới tính (đã có ở tiêu đề), nguồn nhập, bố mẹ, tên gọi, mô tả nằm sau "Xem thêm". Chuồng hiện tại không lặp lại lần thứ ba.
4. **Dòng thời gian (SCR-50).** Thêm chip **Chăm sóc** (Cân & BCS, Tiêm phòng, Sức khỏe, Sinh sản), là chip mặc định khi bò có sự kiện chăm sóc; chưa có thì mặc định "Tất cả" để không mở ra trang trống. Mỗi sự kiện một dòng: tiêu đề + giá trị, nhãn, ngày; bấm tiêu đề để xem chi tiết, lý do, thời điểm xảy ra / ghi và người ghi. Có "Mở rộng tất cả"; bật "Hiện chỉnh sửa" thì mọi dòng tự mở vì đó là lúc soát lý do.
5. **Tab Sức khỏe (SCR-37).** Khối Tình trạng sức khỏe thêm dòng **Từ trước đến nay**: tổng số ca, tổng lần điều trị, tháng của ca gần nhất. Không thêm "số ngày ngưng thịt tích lũy" vì các đợt ngưng chồng lên nhau và con số không giúp quyết định gì.
6. **Tab Sinh sản (SCR-39).** Chỉ số sinh sản gập sẵn, dòng tóm tắt giữ số lứa và lần đẻ gần nhất. Lịch sử sinh bê hiện lứa gần nhất, "Xem n lứa trước" mở phần còn lại. Dòng thời gian sinh sản hiện 5 sự kiện mới nhất trong khoảng đã chọn, "Xem thêm n sự kiện" mở hết; khi mở từ dòng thời gian hồ sơ (một bản ghi nguồn) thì không gập. Lịch sử chỉnh sửa gập sẵn, kèm số lần sửa.
7. **Bỏ ghi chú rối mắt trên toàn ứng dụng (theo D52).** Bỏ mọi dòng chữ nhỏ cuối màn chỉ mô tả màn hình hoặc liệt kê quyền vai trò – hồ sơ bò và các tab chăm sóc, đàn bò, nhập / xuất đàn, chuồng, thức ăn, danh mục và tham số, thông báo trại, tổng quan và báo cáo, thành viên và lời mời, gói dịch vụ, hỗ trợ, audit. Chỉ giữ: dữ liệu ("Số liệu tính lúc …" ở Tổng quan trại, "Cập nhật lúc …" ở Lời mời) và câu giúp nhập liệu hoặc giải thích một giá trị – "Nhập lịch sử" không tính ngày ngưng (Ghi tiêm); bê sống mặc định lưu nháp, "Đăng ký ngay" cần chuồng và mục đích (Ghi đẻ); "—" ở ADG (Cân nặng); điều kiện phối chỉ để tham khảo; Kỹ thuật viên chỉ xem.

Không đổi API, DTO, OpenAPI hay migration.

### D81 — FE-10: sửa / xóa bản ghi của ca đã đóng ngay trong "Xem ca" (26/11/2026)

Lỗi: lần điều trị thuộc ca đã đóng (Khỏi / Chết / Mất tích) ghi sai số ngày ngưng thịt thì cảnh báo cách ly thịt treo đến hết ngày ngưng và không có cách sửa – popup "Xem ca" chỉ đọc, adapter backend cũng không nhận bản ghi của ca đã đóng ("Bản ghi chưa được tải"). Spec chỉ khóa ca đóng do xuất đàn (R-10-13); backend đã cho sửa đúng như vậy.

1. Popup "Xem ca" của ca đã đóng có Sửa / Xóa trên từng dòng diễn biến cho Chủ trại và Quản lý (lần ghi mở ca chỉ Sửa), dùng chính popup Sửa / Xóa của ca đang mở (R-10-10): ngưng thịt trước → sau, ghi chú không bắt buộc, lưu lịch sử thay đổi. Ca CLOSED_BY_EXIT và bò đã rời đàn vẫn chỉ xem; Kỹ thuật viên chỉ xem.
2. Lưu xong tải lại popup và tab Sức khỏe, nên ngày ngưng thịt, cảnh báo cách ly và trạng thái sức khỏe cập nhật ngay.
3. Không đổi R-18-18: sửa số ngày ngưng trong danh mục thuốc vẫn không viết lại bản ghi đã ghi; muốn đổi bản ghi cũ thì sửa từng bản ghi như trên.

Không đổi API, DTO hay migration.

### D82 — FE-05 / FE-06 / FE-09 / FE-11: khai báo lúc nhập đàn đi tiếp vào hồ sơ bò (26/11/2026)

Lỗi: khai báo tiêm / bệnh / sinh sản lúc nhập đàn chỉ được lưu, không đọc lại ở đâu – hồ sơ không có SCR-19 #11, tab Sinh sản luôn trả `declaredPregnancyMonths = null` nên bò khai mang thai vẫn hiện "Chờ phối", và mũi tiêm gõ tên tự do (FE-06 §3.3 cho phép) bị bỏ im lặng vì `vaccination.vaccine_id` bắt buộc.

1. **Hồ sơ bò (SCR-19 #11):** `entry.declarations[]` trả mọi nhóm khai báo (VACCINATION / DISEASE / REPRODUCTION, KNOWN / NONE / UNKNOWN). Giao diện hiện mục "Khai báo khi nhập" sau "Xem thêm"; "Không rõ" giữ là "Không rõ" (GBR-30). Mọi vai trò xem được; sửa qua phiếu nhập. Bò sinh tại trại hoặc đã hủy nhập không có mục.
2. **Mũi tên tự do:** thành bản ghi HISTORICAL chỉ có tên (`vaccine_name_snapshot`), `vaccine_id` để trống. Migration mới `20261126000100` bỏ NOT NULL và thêm ràng buộc `ck_vaccination_vaccine_or_name`: chỉ HISTORICAL có tên được thiếu vắc-xin; ON_FARM vẫn bắt buộc (entity cũng kiểm). Sửa dòng nhập khớp mũi tự do theo tên (không phân biệt hoa thường) để thay đúng bản ghi, không nhân đôi. Popup sửa bản ghi tiêm mặc định "Giữ: <tên>" thay vì tự đổi sang vắc-xin đầu danh mục. Mọi bản ghi HISTORICAL khai lúc nhập nay lưu tên snapshot.
3. **Sinh sản (SCR-39 #3, SCR-38):** `declaredPregnancy {estMonths, entryDate}` có khi bò cái đang nuôi được khai "mang thai: Có" và chưa có khám thai (mọi kết quả) hoặc lần đẻ VALID từ ngày nhập, và trạng thái chưa là Đã phối / Mang thai. Tab hiện "Khai báo mang thai ~n tháng (chưa khám)", nút chính Ghi khám thai; Ghi phối giống / Ghi động dục hỏi cảnh báo trước (không chặn). Danh sách: huy hiệu, Việc cần làm "Khám thai", Thời hạn = hạn REM-03.
4. Giữ nguyên: khai báo mang thai **không** mở giai đoạn mang thai, khai báo bệnh **không** tạo ca (FE-06 §3.3); REM-03 vẫn do đối soát nhắc việc đóng.

API: thêm `Entry.declarations`, `Declaration`, `DeclaredVaccine`, `WorklistItem.declaredPregnancy`, `DeclaredPregnancy`; `declaredPregnancyMonths` của A2 đổi thành `declaredPregnancy`. Migration mới, không sửa migration đã áp dụng.

### D83 — FE-07 / FE-14: mở đúng thông báo và làm rõ trạng thái nhắc việc (26/11/2026)

1. SCR-26 mở chi tiết theo mã trong liên kết, kể cả khi danh sách của Chủ trại hoặc Quản lý đang rỗng hay không chứa mã đó. A2 dùng route chi tiết theo trại đã có. Backend kiểm lại quyền, phiên bản đã gửi và quyền xem nháp của tác giả. Người nhận mở bản mới nhất thì đánh dấu lượt gửi tương ứng đã đọc; mở bản cũ không đánh dấu bản mới.
2. SCR-44 tách ba trường hợp: nguồn chưa có nhắc việc, có dữ liệu nhưng bộ lọc không khớp, và tải lỗi. Câu hướng dẫn bám theo trạng thái và không đổi quy tắc sinh hoặc đối soát nhắc việc.
3. SCR-45 mở lịch sử đúng yêu cầu thanh toán theo mã đích và `farmId` khi có. Route vẫn kiểm tra quyền ở trại sở hữu yêu cầu.

### D84 — FE-15: mở lại hướng dẫn, làm rõ dữ liệu và in báo cáo quản lý (26/11/2026)

1. SCR-48 có nút **Hướng dẫn** để mở lại danh sách bước đã ẩn hoặc đã hoàn thành. **Ẩn hướng dẫn** điều khiển tự hiện; **Đóng** khung mở thủ công chỉ áp dụng cho lần xem hiện tại.
2. SCR-49 tách tiêu chí đang chỉnh và kết quả đã chạy, giữ kỳ, bộ lọc và thời điểm tính trên kết quả. Dùng nhãn nghiệp vụ thay cho ký hiệu cỡ mẫu khó hiểu. Dòng giải thích RPT-01 nêu điều kiện tính đàn cuối kỳ khi không có bò đủ điều kiện. Các chỉ số và quy tắc tính giữ theo dữ liệu báo cáo.
3. RPT-01 đến RPT-07 có bản in A4 dọc, lề 14 mm, dùng kết quả đã chạy và giữ chi tiết dù đang thu gọn. **In / xuất** mở hộp thoại in của trình duyệt, cho phép lưu PDF. Q3 của FE-15 áp dụng phạm vi này; xuất Excel và API tải file nằm ngoài phạm vi.

### D85 — FE-23: phiếu nhập thức ăn, bản in và ghi cữ không có khẩu phần (26/11/2026)

1. SCR-79 cho chọn **Người nhận hàng** trong danh sách gợi ý hoặc nhập tên tự do; lưu chữ tối đa 100 ký tự theo SRS. Tăng / giảm **Số lượng** theo bước 0,1 đơn vị. Giữ độ chính xác khi nhập tay và đọc phiếu đã lưu. Ô **Đơn vị** hiện tên đơn vị đã chọn và quy đổi theo danh mục.
2. SCR-79, SCR-81, SCR-83 và SCR-85 có bản in riêng từ dữ liệu tương ứng. In A4 dọc có lề, kiểm cả trường hợp chuyển màn trong cùng tab. Báo cáo tiêu thụ cần giữ khoảng trống quanh nội dung khi cấu hình in đặt lề bằng 0.
3. Làm rõ luồng có sẵn của SCR-83: khi chuồng chưa có khẩu phần hiệu lực, Chủ trại / Quản lý vẫn dùng nút **Ghi cữ cho ăn** để ghi thực tế và trừ kho. Điều kiện tạo mới hoặc sửa khẩu phần có hiệu lực từ ngày mai giữ theo GBR-101 và R-23-08.

### D86 — FE-15: Báo cáo thu chi của trại (26/11/2026)

1. Sidebar **Quản trị** đổi **Báo cáo** thành **Báo cáo quản lý**, giữ đường dẫn và RPT-01 → RPT-07. Thêm **Báo cáo thu chi** ngay sau mục đó.
2. Báo cáo tổng hợp khoản thu xuất đàn, chi nhập đàn, chi nhập thức ăn đã ghi. Chủ trại xem thêm khoản đã trả gói dịch vụ của trại. Dùng ngày tiền phát sinh và quyền của chứng từ nguồn; ghi thu, trả, hủy và theo dõi nợ vẫn thực hiện tại chứng từ gốc.
3. Dòng tiền của trại dùng API theo trại, có kỳ, bộ lọc, tổng thu / chi / ròng và danh sách mở được chứng từ. Quy tắc nguồn, giao diện và ca nghiệm thu nằm trong [spec Báo cáo thu chi của trại](requirements/specs/FE-15-bao-cao-thu-chi-trai.md).

### D87 — FE-04 / FE-06 / FE-13: spec theo code hiện tại của phần nhập, xuất đàn và chuồng (26/11/2026)

An yêu cầu "sửa lại spec cho giống code của tôi" sau bản rà soát spec ↔ code ngày 26/11. Ghi lại các hành vi đã chốt trong lúc làm PR-K, PR-M, PR-P mà spec chưa có:

1. **Sau khi lưu quay về danh sách.** Ghi sổ hoặc lưu nháp phiếu nhập (SCR-24, SCR-25) về SCR-23; xác nhận hoặc lưu nháp phiếu xuất SCR-42 về SCR-41 (PR-P mục 9 đã bỏ việc mở SCR-75). SCR-43 giữ như cũ: xác nhận → SCR-76, bỏ / bác → SCR-41, kèm thông báo.
2. **Giá phiếu mua phải > 0.** Đơn giá (theo kg) hoặc thành tiền (theo con) bắt buộc và lớn hơn 0, kiểm ở popup và khi ghi sổ. Phiếu xuất vẫn cho 0 như spec FE-13.
3. **Sửa được mã chuồng** khi sửa chuồng (FE-04), không đổi DB; lịch sử chuồng hiện mã hiện tại.
4. Spec FE-06 đưa D63 / D76 / D77 vào thẳng bảng trường; bỏ ghi chú SCR-23 #21 và SCR-41 #17 theo D79.

Phần spec có mà code chưa làm, giữ trong spec và ghi là việc còn lại: toast MSG-FE06-01 / 05 / 10 và MSG-FE13-02 / 06 sau khi lưu, ảnh dòng bò (backend A19 đã có), mở bản in thẻ QR sau ghi sổ. Không đổi API, DTO, OpenAPI hay migration.


### D88 — Report 3: gộp use case từ 136 xuống 103 (27/11/2026)

TuanPQ chốt trong phiên: 136 use case là quá nhiều cho nhóm 5 người, gộp theo mức "khoảng 100" và đánh số lại liền mạch.

1. **Gộp, không bỏ chức năng.** Gộp các use case chồng lấn (xem sinh sản FE-11/FE-12, sửa / hủy thai và đẻ, xem thuê bao của PM vào FE-02) và các nhóm thêm / sửa / đổi trạng thái đơn giản thành "Manage …" (danh mục FE-18, chuồng, lời mời, thành viên, tài khoản, phiếu thu chi nháp, thông báo nền tảng, trả lời ticket). Nghiệp vụ lõi (nhập đàn, xuất đàn, ca bệnh, thức ăn, thanh toán) giữ nguyên.
2. **Mã mới chỉ dùng trong báo cáo.** Report 3 v1.17 dùng mã mới; Report 4 và Report 5.1–5.3 dẫn theo mã mới. Code, test, OpenAPI và spec trong `docs/requirements/specs/` giữ mã cũ, không đổi tên. Đối chiếu tại [UC_ID_MAPPING.md](requirements/UC_ID_MAPPING.md).
3. Bổ sung cho D12: nguồn nghiệp vụ vẫn là SRS 28/10 và 23 spec; chỉ phần đánh số use case trong báo cáo đổi theo bảng đối chiếu.

Không đổi API, DTO, DB hay hành vi.

### D90 — Nguồn yêu cầu chuyển sang Report 3 v1.2 (28/11/2026)

DucNV chốt trong phiên: bỏ `docs/requirements/SRS_2026-10-28.txt`, dùng Report 3 v1.2 làm SRS. Số D89 đã được dùng trên nhánh `lamkd2` (spec FE-21/FE-22), nên quyết định này lấy số D90.

1. **Nguồn yêu cầu.** Bản gốc là `docs/Reports/BeefCare_Report3_Software Requirement Specification_v1.2.docx`. Bản để tra cứu là [SRS_Report3_v1.2.txt](requirements/SRS_Report3_v1.2.txt), được sinh từ file Word, cùng định dạng `[P…]` / `[TABLE block …]` với bản cũ. Phần chọn SRS của D12 được thay như sau: nguồn để triển khai và nghiệm thu là Report 3 v1.2 cùng 23 spec trong `docs/requirements/specs/`. Thứ tự ưu tiên giữ nguyên: quyết định trong file này → SRS → spec → OpenAPI/code. Khi sửa file Word, phải sinh lại bản `.txt` trong cùng PR bằng `docs/tools/docx_to_srs_txt.py`.
2. **Mã giữ nguyên số.** SCR, GBR, MSG, REM, JOB, API và BF giữ cùng số với SRS 28/10; câu chữ được viết gọn lại nhưng nghĩa không đổi. Mã mới: SCR-87 Farm Cash Report (D86), MSG-FE08-06, MSG-FE10-14, MSG-FE13-10.
3. **Mã use case.** v1.2 dùng 103 mã mới theo D88, khớp cột "Mã mới" trong [UC_ID_MAPPING.md](requirements/UC_ID_MAPPING.md). Code, test, OpenAPI và spec vẫn giữ mã cũ. Khi đọc v1.2 cho một UC cũ, tra mã mới qua bảng này.
4. **BR-D bị đánh số lại.** v1.2 còn 34 BR-D, được đánh số lại từ BR-D11. Code, test và spec giữ số BR-D của SRS 28/10. Bảng đối chiếu số cũ → mới nằm trong [UC_ID_MAPPING.md](requirements/UC_ID_MAPPING.md). Có 4 quy tắc không còn trong danh sách BR-D của v1.2 nhưng vẫn áp dụng vì đã triển khai: BR-D22 (một nhắc việc / thông báo cho mỗi nguồn), BR-D29 (audit chỉ ghi thêm), BR-D30 (snapshot báo cáo bất biến), BR-D31 (optimistic version, GBR-89).
5. **Mã không còn trong v1.2 nhưng code, test hoặc spec đang dùng.** Gồm NFR-xx (v1.2 mục IV.2 mô tả chất lượng bằng bảng, không gắn mã), RPT-01 → RPT-07, BR-D22 / 29 / 30 / 31 và MSG-FE09-05 / 06 / 11. Các mã này giữ nguyên nghĩa theo SRS 28/10. Xem lại bản cũ bằng `git show cc64a5ba:docs/requirements/SRS_2026-10-28.txt`. Riêng GBR-108, MSG-FE05-13 và MSG-FE22-02 đã ra khỏi phạm vi từ 26/10 (bỏ truy xuất công khai), không cần giữ.
6. **Số mục, số bảng và số dòng SRS** đã ghi trong spec và các quyết định trước đây (ví dụ "Part III §15, Table III-4", "SRS dòng 2727") là của SRS 28/10, không dò lại theo v1.2.
7. **Lệch nội dung.** v1.2 là bản rút gọn. Khi v1.2 không có một chi tiết mà spec hoặc quyết định đã chốt có, thì vẫn theo spec / quyết định. Khi v1.2 nói khác spec, ghi vào `docs/requirements/specs/OPEN_QUESTIONS.md` để người phụ trách feature chốt; không tự sửa code theo v1.2.

8. **Bảng tra API.** Bỏ bảng tra API dạng HTML (`api-handoff.html`, `backend-workflow.html`) và script `docs/tools/generate_api_catalog.py` sinh bảng đó; script này đọc SRS 28/10 và gắn API với số UC cũ nên không dùng tiếp được. Contract API là `docs/api/openapi.json`; trạng thái bàn giao từng API ghi trong PR theo `backend/AGENTS.md`.
9. **Tài liệu đã gỡ.** Khi tài liệu còn lại cần dẫn tới bằng chứng đã gỡ khỏi repo, ghi dạng `<commit>:<đường dẫn>` (ví dụ `879cf0f7^:docs/reviews/FE19_UC05_REVIEW.md`, `cc64a5ba:docs/agent-context/FE-11-12-progress.md`) và mở bằng `git show <commit>:<đường dẫn>`.

Không đổi API, DTO, DB hay hành vi.
### D91 — FE-08: ADG trên tab Tăng trưởng & BCS dễ hiểu khi bò sụt cân hoặc cân nhiều lần trong ngày (29/11/2026)

Lỗi QA: bò cân 3 lần trong ngày 29/11 (150 → 350 → 100 kg). Tab hiện ADG −4,10 ở ô tổng nhưng cột ADG từng dòng lại ra −7,13 hoặc "—" không rõ lý do; "Cân tới ≈ −23 kg"; "≈ −123 kg/tháng"; dự kiến xuất bán báo "Chưa đủ số lần cân" dù có 5 lần cân; biểu đồ thành vạch thẳng đứng.

1. **Một định nghĩa ADG.** ADG chỉ còn ở ô tổng (GBR-39: cân cuối − cân đầu trong kỳ, cách ≥ 14 ngày). Frontend tính theo ngày cân, bỏ giờ, như backend (trước đây tính cả giờ nên lệch số). Nhãn ghi kỳ ("Tăng cân bình quân (ADG) · 60 ngày"; khối của bò không Vỗ béo "· 90 ngày"). Dòng phụ ghi đúng hai lần cân dùng để tính thay cho "n lần cân": hai dòng "342 kg (01/10) → 99 kg (29/11)" / "Giảm 243 kg trong 59 ngày". Số âm dùng dấu "−". Bỏ quy đổi kg/tháng.
1a. **Ô "Tính theo" của dự kiến xuất bán** đổi nhãn thành "Tính theo ADG" và chỉ ghi "−4,12 kg/ngày" trên một dòng; số ngày và hai lần cân đã có ở ô ADG.
1b. **Tiến độ vỗ béo** = cân hiện tại ÷ cân mục tiêu (tối đa 100%), nhãn dưới số % là "cân mục tiêu". Trước đây tính theo chặng (phần đã tăng ÷ (mục tiêu − cân đầu)) nên bò sụt cân hiện 0% cạnh "99 / 450 kg". Nhãn dưới ghi "Đã tăng n kg từ dd/mm" (bỏ "/ kế hoạch kg") hoặc "Giảm n kg so với dd/mm".
2. **Lịch sử đo:** cột "ADG (kg/ngày)" đổi thành "Thay đổi": "+n kg" / "−n kg" so với lần cân hợp lệ trước, dòng phụ "so với HH:mm" (cùng ngày) hoặc "so với dd/mm". Lần cân đầu ghi "Lần cân đầu", lần chỉ chấm BCS ghi "—". Bỏ dòng chú thích "ADG của từng dòng…".
3. **ADG ≤ 0:** không ngoại suy cân ở ô "Cân tới" (ghi "Cân không tăng nên không ước tính"), bỏ quy đổi kg/tháng, ô ADG tô màu cảnh báo; nhãn "Giảm n kg" ở tiến độ vỗ béo dùng màu cảnh báo thay màu xanh.
4. **Dự kiến xuất bán:** backend vẫn trả `INSUFFICIENT_WEIGHTS` cho cả hai trường hợp; giao diện phân biệt bằng `adg60`: có ADG mà ≤ 0 thì ghi "Cân không tăng trong 60 ngày gần nhất nên chưa dự kiến được.", còn lại giữ "Chưa đủ số lần cân hợp lệ để dự kiến."
5. **Biểu đồ:** vẽ mọi lần cân hợp lệ, bỏ giới hạn 120 ngày (bò cân thưa chỉ còn 1 điểm); mỗi ngày một điểm là lần cân cuối cùng trong ngày (cùng mốc ADG dùng làm cân cuối kỳ). Mọi lần cân vẫn có trong lịch sử đo. Tab kỹ thuật viên đổi tiêu đề "Cân nặng 3 tháng" thành "Cân nặng theo thời gian".
6. Giữ nguyên: không chặn hay gộp nhiều lần cân trong một ngày; cảnh báo lệch > 20% (MSG-FE08-04) giữ nguyên.

Chỉ đổi frontend. Không đổi API, DTO, DB hay backend.
### D92 — FE-06 / FE-08 / FE-11: cân lúc nhập đàn là lần cân đầu tiên của bò (29/11/2026)

Lỗi QA: cân trên phiếu nhập chỉ nằm ở phiếu, tab Tăng trưởng & BCS không biết tới nên bò mua về phải tự ghi lại lần cân đầu; ADG, biểu đồ và tiến độ vỗ béo bắt đầu từ lần cân tay đầu tiên.

1. **Ghi sổ phiếu nhập** (FE-06 R-06-02): dòng có cân tạo một bản ghi cân VALID nguồn `HERD_ENTRY` ("Cân lúc nhập"): ngày = ngày nhập của dòng (bê sinh tại trại: ngày sinh, cân sơ sinh), cân điện tử khi cơ sở là thực tế, ước lượng khác khi ước tính, người đo = người ghi sổ. Dòng không có cân thì không tạo.
2. **Sửa dòng nhập** (R-06-12): bản ghi đổi theo cân / cơ sở cân mới của con được chọn, lưu lịch sử sửa kèm lý do. Từ 18/12/2026, sửa một con chỉ cập nhật dữ liệu riêng của con đó và tính lại tổng phiếu. Ngày nhập, người bán, số giấy kiểm dịch và biển số xe bị khóa trong thao tác này. Bỏ cân thì loại trừ. **Hủy dòng / phiếu** (R-06-14, R-06-15): bản ghi VOIDED; bản ghi này không tính là sự kiện chặn hủy (giống mũi "Nhập lịch sử", D82).
3. **Tab Tăng trưởng** (FE-08 R-08-11): bản ghi tính như mọi lần cân VALID. Lịch sử đo ghi "Cân lúc nhập · thực tế / ước tính", thay Sửa / Xóa bằng "Sửa qua phiếu nhập"; API sửa / xóa trả MSG-FE08-07 "Cân lúc nhập chỉ sửa hoặc xóa được qua phiếu nhập." (popup).
4. **Điều kiện phối** (FE-11 R-11-09a): "Cân lúc nhập" được tính như lần cân VALID – thay chốt 15/11/2026 "cân lúc nhập đàn không tính" (TuanPQ chốt lại 29/11).
5. **Dữ liệu cũ:** migration mới `20261129000100` thêm `growth.source` (mặc định MANUAL), `growth.herd_entry_id` (khóa ngoại, duy nhất), ràng buộc `ck_growth_source`, và bù "Cân lúc nhập" cho mọi dòng phiếu đã ghi sổ còn hiệu lực có cân, bò chưa bị hủy nhập (chỉ thêm, không sửa hay xóa dữ liệu có sẵn). Không sửa migration đã áp dụng.

API: A2 `history[].source` (`MANUAL` | `HERD_ENTRY`). Mã mới MSG-FE08-07.
### D93 — FE-08: danh sách tăng trưởng đàn rõ số liệu hơn (29/11/2026)

Theo góp ý giao diện SCR-29 (mục 1–8 được duyệt; giữ quy tắc "ADG dưới trung bình chuồng" của SRS, không gộp bộ lọc Nhóm đàn / Giai đoạn).

1. **Tình trạng "Chưa cân":** bò chưa có lần cân nào và chưa đến hạn không còn ghi "Bình thường".
2. **Ngày cân** kèm "Hôm nay" / "n ngày trước", tô cam khi quá hạn cân.
3. **Cân gần nhất** bỏ chữ "· thực tế" lặp ở mọi dòng; chỉ ghi "ước tính" khi cân là ước tính.
4. **ADG trống** nêu lý do theo số lần cân hợp lệ trong kỳ: "Chưa cân trong kỳ" / "1 lần cân trong kỳ" / "Cách nhau dưới 14 ngày". Bỏ dòng chú thích cuối trang.
5. **Cân gần nhất** kèm thay đổi so với lần cân hợp lệ trước ("+25 kg" xanh, "−12 kg" đỏ), cùng cách với cột "Thay đổi" của hồ sơ (D91).
6. **Tháng tuổi** trong dòng phụ của cột Bò (khi có ngày sinh).
7. **Ô "Cần cân lại":** "bò quá hạn cân (chu kỳ n ngày)" với n là tham số chu kỳ cân của trại (trước ghi cứng 30); dòng dưới "Đã cân x/y con (p%) trong n ngày" thay "số lượt cân trong 30 ngày".
8. **Ô "Đang nuôi" thành "ADG TB đàn · kỳ"** kèm "y bò · BCS TB b". Số đếm, phạm vi và trung bình theo bộ lọc nhưng không theo tab (D74). Chữ trong ô "Cần chú ý" gọn lại để không xuống dòng: "bò BCS dưới 2,5", "bò ADG dưới TB chuồng".

API A1 (`GET /growth`): thêm `scopeCount`, `weighingIntervalDays`, `averageAdg`, `averageBcs`, `summary.WEIGHED_RECENTLY`, và mỗi dòng `ageMonths`, `changeKg`, `windowWeighings`; bỏ `activeCount` (GAP-FE08-03, nay là `scopeCount`) và `summary.WEIGHINGS_30_DAYS`. Không đổi DB.
### D94 — FE-08: ghi cân chỉ bằng cân điện tử, popup gọn (29/11/2026)

1. **Bỏ ô Phương pháp và thước dây** ở popup Ghi nhận cân và popup Sửa bản ghi cân. Lần cân ghi mới luôn là cân điện tử (`SCALE`, cơ sở thực tế); chỉ chấm BCS lưu `OTHER` như trước. Bỏ công thức thước dây (88,4 × vòng ngực² × dài thân) ở frontend và backend.
2. **Bản ghi cũ** đo bằng thước dây / ước lượng khác vẫn hiện đúng phương pháp và số đo trong lịch sử. Sửa bản ghi đó mà không đổi số cân (chỉ BCS, thời điểm) thì giữ nguyên phương pháp, cơ sở và số đo; đổi số cân thì thành cân điện tử và bỏ số đo thước dây.
3. **BCS** là ô chọn ("Không chấm", 1,0 … 5,0) cùng hàng với ô Cân, thay dải 9 nút chiếm cả chiều ngang.
4. "Cân lúc nhập" (D92) giữ cơ sở theo phiếu nhập (ước tính → `OTHER`).
5. **Ngày đo thay Thời điểm đo:** không chọn giờ phút, mặc định hôm nay. Đo hôm nay thì tự lấy giờ hiện tại; chọn ngày trước đó thì lấy đầu ngày (không biết giờ thật). Popup sửa giữ nguyên thời điểm cũ khi không đổi ngày. Lịch sử đo hiện giờ khi có; lần đo chỉ có ngày (00:00) chỉ hiện ngày; cột "Thay đổi" so với lần trước cùng ngày ghi giờ khi có, không có giờ thì ghi "lần trước cùng ngày".

API A3 / A4 `Measurement`: bỏ `method`, `heartGirthCm`, `bodyLengthCm` (backend bỏ qua nếu client cũ vẫn gửi). Không đổi DB; cột `heart_girth_cm`, `body_length_cm` giữ cho bản ghi cũ.
### D95 — FE-11 / FE-12: popup Ghi phối giống và Ghi khám thai gọn, ẩn / hiện theo lựa chọn (29/11/2026)

1. **Phối tự nhiên:** hiện "Nguồn đực giống" (mặc định Trong trại). Trong trại → "Đực giống trong trại *" (bò đực ACTIVE của trại). Ngoài trại → "Giống đực giống *". Không hiện mã tinh, nhà cung cấp; backend không lưu hai trường này cho phối tự nhiên.
2. **Thụ tinh nhân tạo:** không hiện nguồn đực giống – backend luôn lưu `EXTERNAL` (tinh từ ngoài trại), bỏ qua `sireSource` / `sireCattleId` client gửi. Hiện "Giống tinh *" (bắt buộc), "Mã ống tinh / lô tinh", "Nhà cung cấp tinh".
3. Tách nhãn "Giống tinh / đực giống" thành hai ô riêng theo phương pháp; chỉ gửi các trường đang hiện.
4. **Người thực hiện:** ô chọn thành viên, mặc định tài khoản đang đăng nhập; mục "Khác (nhập tên)" mở ô nhập tên người ngoài.
5. **Sửa lần phối:** thụ tinh nhân tạo không được gắn bò đực trong trại (`sireSource` không hợp lệ); đổi sang phối tự nhiên thì bỏ mã tinh và nhà cung cấp.
6. **Ghi chú** ở popup Ghi phối giống và Ghi khám thai đồng bộ với các popup khác: ô nhiều dòng, "Tối đa 500 ký tự", trải hết chiều ngang.
7. **Nút "Thêm"** ở tab Sinh sản ẩn khi mọi thao tác trong menu (Ghi khám thai, Ghi sự kiện đẻ) đã có nút riêng – không mở menu rỗng.
8. **Popup Ghi khám thai (FE-12):** kết quả chỉ còn Có thai / Không có thai (bỏ "Chưa xác định"; bản ghi cũ vẫn đọc được, popup Sửa không cho chọn lại); phương pháp `OBSERVATION` đổi nhãn thành "Quan sát lên giống"; người khám là ô chọn như Người thực hiện; bỏ ô "Cơ sở ngày dự kiến đẻ" (cơ sở đã ở dòng phụ của Ngày dự kiến đẻ); số tháng chửa và ngày dự kiến đẻ chỉ hiện khi Có thai.
9. **Ô chọn người** (Người thực hiện, Người khám, Người đỡ đẻ) chỉ hiện tên thành viên, không kèm chức vụ.
10. **Trang Ghi sự kiện đẻ (FE-12 SCR-40):** bỏ "Sót nhau", "Kiểu đẻ", "Tình trạng bò mẹ sau đẻ" và "Cơ sở cân" của bê; người đỡ đẻ là ô chọn mặc định tài khoản đang dùng. Ô "Mã thẻ tai / QR" đổi nhãn thành "Số thẻ tai", bỏ chú thích dưới ô. Bố cục: khối thông tin một hàng 4 ô (Bò mẹ · Thai liên kết · Thời điểm đẻ · Người đỡ đẻ); mỗi bê hàng 1 Kết quả · Giới tính · Cân sơ sinh · Hình thức đăng ký, hàng 2 (bê sống) Mã thẻ · Chuồng · Giống · Mục đích. Cân sơ sinh không kèm cơ sở là cân thực tế (backend mặc định `MEASURED`). Lần đẻ mới để trống kiểu đẻ / tình trạng bò mẹ (migration mới `20261129000200` bỏ NOT NULL, không gán sẵn "Bình thường" / "Tốt"); sót nhau lưu `false`. Popup Sửa lần đẻ (tab Sinh sản và dòng thời gian) chỉ còn sửa thời điểm đẻ, người đỡ đẻ; sửa cân bê thì cơ sở là cân thực tế. Bản ghi cũ giữ nguyên các giá trị đã có.

API A4 giữ nguyên trường; chỉ đổi quy tắc bắt buộc theo phương pháp. Không đổi DB.
### D96 — FE-03: xóa chức năng SA cấp / đổi / thu hồi / khôi phục quyền nhân viên nền tảng (`UC-FE03-09` / `UC-FE03-06`) (08/12/2026)

Thay thế D33 và hoàn tất yêu cầu ẩn nút "Quyền nền tảng" trên SCR-16 trước đó (29/11/2026):

1. **Xóa toàn bộ luồng UI và API quản lý quyền nền tảng (`UC-FE03-09`, Report 3 v1.2 `UC-FE03-06`):**
   - **Frontend (SCR-16):** bỏ nút "Quyền nền tảng", bỏ popup "Quyền nhân viên nền tảng" (`AccessDialog`), bỏ query `?m=access`, bỏ route chuyển hướng `/nen-tang/quyen/*` (`StaffAccessRoutes`), bỏ hàm gọi `A11` / `A13` và quy tắc liên quan.
   - **Backend & OpenAPI:** gỡ endpoint **A11** (`GET /api/platform/accounts/{id}/history`) và **A13** (`POST /api/platform/accounts/{id}/platform-access`), gỡ `changePlatformAccess()` / `history()` / `PlatformAccessRequest` / `AccessHistoryItem` / `PlatformAccessChange` (entity & repository), gỡ hai trường `platformAccessVersion` và `accessActions` khỏi DTO `AccountDetail` (**A10**), và gỡ hai mã lỗi chỉ dùng cho luồng này (`MSG-FE03-18`, `MSG-FE03-22`).
2. **Những phần giữ nguyên:**
   - **Phân quyền nền tảng (`PlatformStaffAccess` & `PlatformAccessService`):** giữ nguyên để xác thực và phân quyền `SA` / `PM` / `CS` trên toàn bộ hệ thống; việc cấp/thu hồi vai trò nhân viên nền tảng được quản trị ngoài ứng dụng (seed / vận hành DB).
   - **Hiển thị chỉ-đọc trên SCR-16 (`A9`, `A10`):** giữ cột và bộ lọc "Vai trò nền tảng" (`Tất cả`, `Không có`, `CS`, `PM`, `SA`, kèm chú thích vai trò đã thu hồi nếu có) cùng luồng tạm ngưng / khôi phục tài khoản (`UC-FE03-08` / **A12**, D32).
   - **Lịch sử audit nền tảng (`FE-17` / `SCR-51`):** giữ loại đích `PLATFORM_ACCESS` và các mã `PLATFORM_ACCESS_GRANTED` / `CHANGED` / `REVOKED` / `RESTORED` ở chế độ chỉ-đọc cho các bản ghi lịch sử đã ghi trước D96 (không phát sinh bản ghi mới qua API).
   - **Cơ sở dữ liệu & Liquibase:** không sửa hay xóa migration đã áp dụng `20261114000500_platform_access_change.xml` và không drop bảng `platform_access_change` để tránh lỗi checksum Liquibase và tránh mất dữ liệu lịch sử cũ.
3. **Tài liệu nguồn:** giữ nguyên bản gốc đã chốt `docs/requirements/SRS_Report3_v1.2.txt`; cập nhật `docs/REQUIREMENT_DECISIONS.md` (D96), `docs/requirements/specs/FE-03-thanh-vien-quyen.md`, `docs/requirements/specs/FE-17-audit-nen-tang.md`, `docs/requirements/UC_ID_MAPPING.md` và `docs/api/openapi.json`.

API: xóa `GET /api/platform/accounts/{id}/history` (A11) và `POST /api/platform/accounts/{id}/platform-access` (A13); `AccountDetail` (A10) bỏ `platformAccessVersion` và `accessActions`. Không đổi DB.

### D97 — Tinh gọn cơ sở dữ liệu (Phase 1 + Phase 2), dọn Outbox không handler và mở rộng retention JOB-08 (13/12/2026)

Sau rà soát toàn bộ 157 changelog Liquibase (94 bảng ban đầu: 92 bảng production + 2 bảng `local`/`test`), thực hiện tinh gọn schema qua 2 migration mới (tuyệt đối không sửa/xóa các changelog đã áp dụng để bảo toàn checksum Liquibase), đưa tổng số bảng về **86 bảng** (84 bảng production + 2 bảng `local`/`test`) mà **không thay đổi API/OpenAPI hay hành vi nghiệp vụ**:

1. **Phase 1 — Drop 4 bảng thừa / legacy (`20261213000100_drop_unused_phase1_tables.xml`, 94 → 90 bảng):**
   - Drop `feed_lot_allocation`, `feed_inventory_lot` (FEFO đã bỏ theo D04), `manager_permission` (quyền cố định theo vai trò Table III-2, D29/D56) và `reminder_parameter` (đã thay hoàn toàn bởi `farm_parameter_version`).
   - Gỡ các thao tác ghi thừa vào `reminder_parameter` và `feed_inventory_lot` trong `FarmParameterCommandService`, `StarterCatalogueService` và các class demo seed; xóa các entity/repository/JHipster scaffold tương ứng.
   - Giữ nguyên `platform_access_change` (bảo toàn dữ liệu lịch sử trước D96) và `scenario_seed_run` (`DemoSeedRunner` chạy trên `@Profile("!test")`).
2. **Phase 2 — Gộp 4 bảng nhỏ / trùng cấu trúc (`20261213000200_consolidate_phase2_tables.xml`, 90 → 86 bảng):**
   - **FE-21 bộ đếm mã (`manual_finance_code_counter` → `code_sequence`):** chuyển bộ đếm mã `FR-nnnn` sang `code_sequence` với `farm_id = 0`, `code_type = 'MANUAL_FINANCE'`, `period_year = 0` (di chuyển giá trị `last_value` trước khi drop bảng cũ).
   - **FE-21 lịch sử thu chi (`manual_finance_history` → `record_revision`):** chuyển lịch sử `ManualFinanceRecord` sang bảng `record_revision` dùng chung với `source_type = 'ManualFinanceRecord'`, `source_id = record_id` và index `ix_record_revision_source(source_type, source_id, changed_at, id)`.
   - **FE-20 xác nhận kết quả (`resolution_acknowledgment` → `ticket_resolution`):** gộp quan hệ 1:0..1 bằng 6 cột nullable (`acknowledged_by_id`, `confirmed_at`, `ack_comment`, `ack_status`, `reviewed_by_id`, `reviewed_at`) trên `ticket_resolution` (5 cột nội dung kết quả ban đầu giữ `updatable = false`), loại bỏ truy vấn N+1 khi tải ticket.
   - **FE-20 lịch sử yêu cầu nội bộ (`internal_request_history` → `support_history`):** gộp vào `support_history` qua 5 cột nullable (`internal_request_id` FK tới `internal_request`, `actor_role`, `request_version`, `outcome`, `note`) và index `ix_support_history_internal_request_time`. Mọi truy vấn dòng thời gian ticket bắt buộc lọc `internal_request_id IS NULL` để giữ nguyên tuyệt đối ranh giới hiển thị giữa Owner / CS / PM / SA.
3. **Outbox & `JOB-08` (`DataRetentionJob`, chốt `OPEN_QUESTIONS.md` Chung Q1):**
   - Gỡ 7 lệnh `outbox.enqueue(...)` không có consumer/handler nào lắng nghe (`CATTLE_QR_ISSUED`, `FARM_REGISTERED`, `FARM_UPDATED`, `FEED_RECEIPT_DRAFT_UPDATED`, `FEED_STOCK_ADJUSTMENT_DRAFT_SAVED`, `SUPPORT_REQUEUED`, `SUPPORT_UPDATED`); giữ nguyên các outbox event đang có handler (`ReminderEventOutboxHandler`, `AnnouncementNotificationOutboxHandler`, `InternalRequest*OutboxHandler`) và vẫn không thêm consumer gây gửi trùng thông báo/email.
   - Mở rộng `DataRetentionJob` (`JOB-08`, chạy 02:00 hàng ngày, xóa từng batch 5.000 dòng, mốc 30 ngày) cho 4 bảng kỹ thuật để tránh phình DB vô hạn:
     - `outbox_event`: chỉ xóa dòng đã xử lý (`published_at IS NOT NULL AND published_at < now - 30d`).
     - `idempotency_record`: xóa dòng có `created_at < now - 30d`.
     - `email_delivery_job`: chỉ xóa dòng kết thúc (`status IN ('SENT', 'FAILED', 'CANCELLED')`) có `event_key IS NULL` và `created_at < now - 30d` (bảo toàn vĩnh viễn các dòng mang `event_key` dedup như `PAYMENT_PAID:<id>`, `MEMBER_JOINED:<id>`).
     - `bank_evidence_job`: chỉ xóa job đã kết thúc (`status IN ('DONE', 'FAILED')` và `completed_at < now - 30d`); **giữ nguyên vĩnh viễn `bank_transfer_evidence`**.
   - Bổ sung 2 index hỗ trợ dọn định kỳ: `ix_email_delivery_retention(status, created_at)` và `ix_bank_evidence_job_retention(status, completed_at)`.

API & OpenAPI: không đổi route, DTO hay contract (`docs/api/openapi.json` giữ nguyên 100%). DB giảm 8 bảng (94 → 86) qua 2 migration cộng thêm, bảo toàn dữ liệu hiện có.
