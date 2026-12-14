package vn.edu.fpt.beefcare.service;

import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import vn.edu.fpt.beefcare.domain.*;

/**
 * Seeds 11 months of interconnected historical farm announcements (FE-07), closed support tickets with
 * resolutions/acknowledgments and PM/SA internal requests (FE-20), and timestamped audit logs (FE-17)
 * spanning M-11 through M-1 so annual timelines and dashboards have continuous monthly history linked
 * directly to the real scenario farms, memberships, cattle, and platform staff.
 */
final class ScenarioActivityHistorySeed {

    private final EntityManager em;
    private final FarmClock clock;
    private final AuditService audit;

    ScenarioActivityHistorySeed(EntityManager em, FarmClock clock, AuditService audit) {
        this.em = em;
        this.clock = clock;
        this.audit = audit;
    }

    void ensure(Farm demoFarm, AppUser demoOwner, Instant asOf) {
        LocalDate today = clock.toFarmDate(asOf);
        ensureDemoFarmAnnouncements(demoFarm, demoOwner, today);
        ensureExtraFarmAnnouncements(today);
        ensureHistoricalSupportTickets(demoFarm, today);
        em.flush();
    }

    private void ensureDemoFarmAnnouncements(Farm farm, AppUser owner, LocalDate today) {
        AppUser manager = findUser("tranthilan@gmail.com");
        List<FarmMembership> memberships = em.createQuery(
            "select m from FarmMembership m where m.farm=:farm and m.status='ACTIVE' and m.role in ('MANAGER','TECHNICIAN')",
            FarmMembership.class)
            .setParameter("farm", farm).getResultList();
        if (memberships.isEmpty()) return;

        record AnnSpec(int monthsAgo, boolean byManager, String roles, String title, String body) {}
        List<AnnSpec> specs = List.of(
            new AnnSpec(11, false, "MANAGER,TECHNICIAN", "Đón lô bò vỗ béo đợt tháng 1",
                "Đầu tháng trại tiếp nhận 6 bò vỗ béo từ HTX Tản Viên về chuồng VB-A và VB-B. Anh em kiểm tra cân nhập, thẻ tai và sát trùng lối đi trước khi xếp chuồng."),
            new AnnSpec(10, true, "TECHNICIAN", "Kiểm tra tồn kho và nhập đợt thức ăn tháng 2",
                "Đã lên lịch nhập cỏ khô voi, ủ chua ngô và cám tinh từ Đại lý Minh Phát. Kỹ thuật viên kiểm đếm số bao và ghi đủ nhật ký cho ăn theo khẩu phần KP-01."),
            new AnnSpec(9, false, "MANAGER,TECHNICIAN", "Kế hoạch tiêm phòng Lở mồm long móng vụ Xuân",
                "Tháng 3 triển khai tiêm nhắc lại cho đàn bò sinh sản chuồng SS-A và bò vỗ béo mới nhập. Chuẩn bị gióng cố định từ 6h30 sáng và cập nhật số lô vắc-xin lên hệ thống."),
            new AnnSpec(8, true, "TECHNICIAN", "Vệ sinh chuồng trại và kiểm tra móng chân đầu mùa mưa",
                "Thời tiết bắt đầu ẩm ướt, đề nghị kỹ thuật viên rắc vôi khử trùng nền chuồng và theo dõi các con có dấu hiệu trầy xước móng để mở ca theo dõi sớm."),
            new AnnSpec(7, false, "MANAGER,TECHNICIAN", "Tổng cân kiểm tra tăng trọng đợt giữa năm",
                "Tuần này tổ chức cân toàn bộ bò sinh sản và các lô vỗ béo đã nhập từ đầu năm để đánh giá tốc độ tăng trọng bình quân và điều chỉnh lượng cám tinh."),
            new AnnSpec(6, true, "TECHNICIAN", "Biện pháp chống nóng và bổ sung điện giải tháng 6",
                "Nhiệt độ ngoài trời lên cao, mở quạt thông gió chuồng VB-A, VB-B và SS-A từ 10h đến 16h, đảm bảo nước uống sạch và theo dõi biểu hiện giảm ăn."),
            new AnnSpec(5, false, "MANAGER,TECHNICIAN", "Rà soát lịch tiêm phòng và ca bệnh tháng 7",
                "Quản lý đối chiếu các mũi tiêm định kỳ và ca rối loạn tiêu hóa trong tháng, đảm bảo ghi đủ thời gian ngưng thuốc trước khi lập phiếu xuất bán."),
            new AnnSpec(4, true, "MANAGER,TECHNICIAN", "Kiểm kê kho thức ăn và đối chiếu công nợ tháng 8",
                "Đề nghị chốt số liệu tồn kho cỏ khô, ủ chua và cám tinh cuối tháng 8, đồng thời đối chiếu công nợ với đại lý thức ăn và đơn vị thu mua bò."),
            new AnnSpec(3, false, "MANAGER,TECHNICIAN", "Theo dõi động dục và phối giống vụ Thu",
                "Các bò cái chuồng SS-A bước vào đợt động dục mùa Thu. Kỹ thuật viên ghi nhận thời điểm động dục, phối giống với bò đực BC-000106 và đặt lịch khám thai sau 35 ngày."),
            new AnnSpec(2, false, "MANAGER,TECHNICIAN", "Chuẩn bị chuồng BE-01 và BT-01 đón lô bê và bò tơ",
                "Trại chuẩn bị tiếp nhận lô bò tơ và bê mới trong tháng 10. Vệ sinh, khử trùng chuồng BE-01 và BT-01, rải rơm lót khô và chuyển sang khẩu phần tăng trưởng KP-01 v2."),
            new AnnSpec(1, true, "MANAGER,TECHNICIAN", "Đối soát nhập xuất đàn và công nợ tháng 11",
                "Hoàn tất nhập lô bò vỗ béo tháng 11 và rà soát lại các khoản thanh toán đợt 1, đợt 2 để chuẩn bị báo cáo dòng tiền cuối năm.")
        );

        for (AnnSpec spec : specs) {
            AppUser author = spec.byManager() && manager != null ? manager : owner;
            LocalDate pubDate = today.minusMonths(spec.monthsAgo()).withDayOfMonth(10);
            Instant publishedAt = pubDate.atTime(8, 30).atZone(FarmTimeZones.OFFSET).toInstant();
            seedAnnouncement(farm, author, memberships, spec.roles(), spec.title(), spec.body(), publishedAt);
        }
    }

    private void ensureExtraFarmAnnouncements(LocalDate today) {
        Farm luongSon = findFarm(ScenarioExtraFarmsSeed.LUONG_SON);
        Farm trangBom = findFarm(ScenarioExtraFarmsSeed.TRANG_BOM);
        AppUser thu = findUser("phamthithu@gmail.com");
        AppUser longOwner = findUser("trinhvanlong@gmail.com");
        if (luongSon != null && thu != null) {
            List<FarmMembership> ms = em.createQuery(
                "select m from FarmMembership m where m.farm=:farm and m.status='ACTIVE' and m.role in ('MANAGER','TECHNICIAN')",
                FarmMembership.class).setParameter("farm", luongSon).getResultList();
            if (!ms.isEmpty()) {
                seedAnnouncement(luongSon, thu, ms, "MANAGER", "Kế hoạch cân đàn và nhập cám quý 2 trại Lương Sơn",
                    "Anh Hùng sắp xếp cân toàn bộ 12 con bò chuồng VB-01 và SS-01, đồng thời kiểm tra tồn kho cám tinh trước khi đặt lô mới.",
                    today.minusMonths(6).withDayOfMonth(12).atTime(8, 0).atZone(FarmTimeZones.OFFSET).toInstant());
                seedAnnouncement(luongSon, thu, ms, "MANAGER", "Lịch tiêm nhắc lại vụ Thu trại Lương Sơn",
                    "Hoàn thành tiêm nhắc lại và cập nhật đầy đủ ngày cân, nhật ký cho ăn tháng 9 lên hệ thống BeefCare.",
                    today.minusMonths(3).withDayOfMonth(15).atTime(8, 0).atZone(FarmTimeZones.OFFSET).toInstant());
            }
        }
        if (trangBom != null && longOwner != null) {
            List<FarmMembership> ms = em.createQuery(
                "select m from FarmMembership m where m.farm=:farm and m.status='ACTIVE' and m.role in ('MANAGER','TECHNICIAN')",
                FarmMembership.class).setParameter("farm", trangBom).getResultList();
            if (!ms.isEmpty()) {
                seedAnnouncement(trangBom, longOwner, ms, "TECHNICIAN", "Theo dõi sức khỏe đàn bò mùa mưa trại Trảng Bom",
                    "Kiểm tra độ ẩm nền chuồng VB-01 và SS-01 hàng ngày, ghi nhận sớm mọi biểu hiện giảm ăn hoặc viêm móng.",
                    today.minusMonths(5).withDayOfMonth(14).atTime(8, 0).atZone(FarmTimeZones.OFFSET).toInstant());
            }
        }
    }

    private void seedAnnouncement(Farm farm, AppUser author, List<FarmMembership> allMembers, String recipientRoles,
                                  String title, String body, Instant publishedAt) {
        long existing = em.createQuery(
            "select count(v) from AnnouncementVersion v where v.announcement.farm=:farm and v.title=:title", Long.class)
            .setParameter("farm", farm).setParameter("title", title).getSingleResult();
        if (existing > 0) return;

        FarmMembership authorMembership = em.createQuery(
            "select m from FarmMembership m where m.farm=:farm and m.user=:user and m.status='ACTIVE'",
            FarmMembership.class).setParameter("farm", farm).setParameter("user", author)
            .getResultStream().findFirst().orElse(null);
        if (authorMembership == null) return;

        FarmAnnouncement ann = new FarmAnnouncement();
        ann.setFarm(farm);
        ann.setAuthor(authorMembership);
        ann.setState("PUBLISHED");
        ann.setRecipientRoles(recipientRoles);
        ann.setDraftAudienceRevision(0);
        em.persist(ann);
        em.flush();

        AnnouncementVersion version = new AnnouncementVersion();
        version.setAnnouncement(ann);
        version.setVersionNo(1);
        version.setTitle(title);
        version.setBody(body);
        version.setPublishedTime(publishedAt);
        em.persist(version);
        em.flush();

        Set<String> allowedRoles = Set.of(recipientRoles.split(","));
        int offsetHours = 1;
        for (FarmMembership m : allMembers) {
            if (m.getId().equals(authorMembership.getId())) continue;
            if (!allowedRoles.contains(m.getRole())) continue;
            AnnouncementRecipient rec = new AnnouncementRecipient();
            rec.setVersion(version);
            rec.setMembership(m);
            rec.setDeliveredTime(publishedAt.plus(Duration.ofMinutes(2)));
            rec.setReadTime(publishedAt.plus(Duration.ofHours(offsetHours++)));
            em.persist(rec);
        }
        audit.logAt(farm, author, "ANNOUNCEMENT_PUBLISH", "FarmAnnouncement", ann.getId(),
            Map.of("title", title, "versionNo", 1), publishedAt);
    }

    private void ensureHistoricalSupportTickets(Farm demoFarm, LocalDate today) {
        AppUser cs = findUser("buithimai@gmail.com");
        AppUser pm = findUser(ScenarioAccountSeed.PM_EMAIL);
        AppUser sa = findUser(ScenarioAccountSeed.SA_EMAIL);
        if (cs == null || pm == null || sa == null) return;

        AppUser hung = findUser(ScenarioAccountSeed.OWNER_EMAIL);
        AppUser thu = findUser("phamthithu@gmail.com");
        AppUser longOwner = findUser("trinhvanlong@gmail.com");
        Farm luongSon = findFarm(ScenarioExtraFarmsSeed.LUONG_SON);
        Farm trangBom = findFarm(ScenarioExtraFarmsSeed.TRANG_BOM);
        Farm ducTrong = findFarm(ScenarioExtraFarmsSeed.DUC_TRONG);
        Farm mocChau = findFarm(ScenarioExtraFarmsSeed.MOC_CHAU);
        if (hung == null || thu == null || longOwner == null) return;

        record TicketSpec(
            int monthsAgo, AppUser requester, Farm farm, String category, String priority,
            String subject, String description, String csReply,
            String internalRole, String internalQuestion, String internalResult,
            String resolution, String ackComment
        ) {}

        List<TicketSpec> specs = List.of(
            new TicketSpec(11, hung, demoFarm, "SYSTEM_USAGE", "NORMAL",
                "Hướng dẫn nhập lô bò vỗ béo đầu năm bằng file Excel",
                "Tôi chuẩn bị nhập 6 bò vỗ béo tháng 1, nhờ hướng dẫn cách điền đúng mẫu Excel để không bị lỗi mã chuồng VB-A.",
                "Chào anh Hùng, cột mã chuồng anh nhập đúng VB-A hoặc VB-B và định dạng ngày YYYY-MM-DD là hệ thống nhận ngay.",
                null, null, null,
                "Đã hướng dẫn sử dụng mẫu nhập Excel chuẩn theo mã chuồng của trại Ba Vì.",
                "Cảm ơn chị, tôi đã nhập thành công lô bò tháng 1."),
            new TicketSpec(10, thu, luongSon, "PAYMENT", "NORMAL",
                "Xuất lại hóa đơn xác nhận gói 2 năm trại Lương Sơn",
                "Nhờ hệ thống gửi lại thông tin mã biên nhận cho gói dịch vụ 2 năm tôi đã thanh toán để lưu sổ kế toán trại.",
                "Chào chị Thu, em đang nhờ bộ phận vận hành đối chiếu lại mã biên nhận RC của trại Lương Sơn.",
                "PM", "Nhờ anh kiểm tra mã biên nhận gói 2 năm của Trang trại bò Lương Sơn.",
                "Đã xác nhận gói 2 năm trạng thái PAID, biên nhận đã hiển thị sẵn trong mục Lịch sử thanh toán.",
                "Biên nhận thanh toán đã có sẵn trong mục Gói dịch vụ -> Lịch sử thanh toán của trại Lương Sơn.",
                "Tôi đã tải được biên nhận rồi, cảm ơn hỗ trợ."),
            new TicketSpec(9, hung, demoFarm, "SYSTEM_USAGE", "NORMAL",
                "Cách tạo lịch tiêm phòng LMLM cho nhóm bò sinh sản",
                "Tôi muốn lên lịch tiêm vụ Xuân chỉ cho đàn bò cái sinh sản ở chuồng SS-A mà không lẫn bò vỗ béo.",
                "Chào anh, khi tạo lịch tiêm anh chọn lọc theo chuồng SS-A hoặc chọn từng cá thể cần tiêm là được ạ.",
                null, null, null,
                "Đã hướng dẫn lọc đối tượng theo chuồng khi lập lịch tiêm phòng vụ Xuân.",
                "Đã tạo xong lịch tiêm tháng 3 rất gọn."),
            new TicketSpec(8, longOwner, trangBom, "ACCOUNT_ACCESS", "NORMAL",
                "Phân quyền kỹ thuật viên cho anh Nguyễn Văn Hùng tại trại Trảng Bom",
                "Tôi muốn thêm anh Hùng vào hỗ trợ kỹ thuật tại trại Trảng Bom, không biết tài khoản đã có trại riêng có nhận lời mời được không?",
                "Chào anh Long, em đã kiểm tra với quản trị hệ thống về quy tắc đa vai trò trên cùng tài khoản.",
                "SA", "Nhờ anh xác nhận tài khoản nguyenvanhung@gmail.com đủ điều kiện nhận vai trò TECHNICIAN tại trại Trảng Bom.",
                "Tài khoản đang ACTIVE, hoàn toàn hỗ trợ đa trại mỗi trại một vai trò theo GBR-12.",
                "Tài khoản BeefCare hỗ trợ tham gia nhiều trang trại với vai trò độc lập; anh gửi lời mời bình thường.",
                "Cảm ơn anh chị, anh Hùng đã vào được trại Trảng Bom."),
            new TicketSpec(7, hung, demoFarm, "SYSTEM_USAGE", "NORMAL",
                "Xem biểu đồ tăng trọng 6 tháng cho đàn bò sinh sản",
                "Tôi muốn kiểm tra tốc độ tăng trọng của bò BC-000061 từ đầu năm đến tháng 5 ở màn nào?",
                "Chào anh Hùng, anh mở Hồ sơ bò -> tab Tăng trưởng hoặc Báo cáo tăng trưởng RPT-07 chọn khoảng 6 tháng nhé.",
                null, null, null,
                "Đã hướng dẫn xem biểu đồ cân nặng theo cá thể và báo cáo tăng trọng theo kỳ.",
                "Tôi đã xem được đầy đủ các mốc cân từ tháng 1."),
            new TicketSpec(6, thu, luongSon, "FARM_SERVICE", "NORMAL",
                "Kiểm tra áp dụng bảng giá gói dịch vụ mới từ tháng 6",
                "Tôi thấy nền tảng vừa cập nhật bảng giá gói mới, gói 2 năm đang chạy của trại Lương Sơn có bị ảnh hưởng không?",
                "Chào chị Thu, em chuyển bộ phận vận hành xác nhận chính sách giá cho các gói đang còn hiệu lực.",
                "PM", "Nhờ anh xác nhận bảng giá mới có ảnh hưởng kỳ hạn đang chạy của trại Lương Sơn không.",
                "Kỳ hạn đã thanh toán giữ nguyên đến hết hạn; bảng giá mới chỉ áp dụng cho giao dịch gia hạn từ thời điểm hiệu lực.",
                "Gói đang hoạt động của trại Lương Sơn giữ nguyên quyền lợi đến hết hạn, không phát sinh phụ phí.",
                "Rõ ràng rồi, cảm ơn bộ phận hỗ trợ."),
            new TicketSpec(5, hung, demoFarm, "SYSTEM_USAGE", "NORMAL",
                "Kiểm tra thời gian ngưng thuốc trên hồ sơ bò trước khi xuất bán",
                "Khi bò vừa điều trị kháng sinh Oxytetracyclin 20% LA thì hệ thống có tự cảnh báo khi lập phiếu xuất bán không?",
                "Có anh ạ, hệ thống tự tính ngày hết thời gian ngưng thuốc từ phác đồ điều trị và cảnh báo khi xuất bán trước hạn.",
                null, null, null,
                "Đã giải thích cơ chế tự tính withdrawalEndDate và kiểm tra khi xác nhận phiếu xuất.",
                "Rất yên tâm, cảm ơn chị."),
            new TicketSpec(4, longOwner, mocChau, "FARM_SERVICE", "NORMAL",
                "Hỏi về lịch nhắc gia hạn trước khi hết gói của trại Mộc Châu",
                "Trại Mộc Châu sắp đến gần giai đoạn hết hạn gói 2 năm, hệ thống gửi nhắc trước bao nhiêu ngày?",
                "Chào anh Long, hệ thống mở cửa sổ gia hạn trước 90 ngày và gửi thông báo tự động tại các mốc trước khi hết hạn.",
                null, null, null,
                "Đã thông tin chi tiết cửa sổ gia hạn 90 ngày và các mốc thông báo tự động.",
                "Cảm ơn chị đã giải đáp."),
            new TicketSpec(3, hung, demoFarm, "SYSTEM_USAGE", "NORMAL",
                "Ghi nhận phối giống và liên kết bò đực giống BC-000106",
                "Khi nhập sự kiện phối giống mùa Thu cho bò cái BC-000072, tôi chọn nguồn đực nội bộ như thế nào?",
                "Chào anh Hùng, anh chọn nguồn đực INTERNAL rồi chọn mã BC-000106 để hệ thống tự nối phả hệ bê con sau này.",
                null, null, null,
                "Đã hướng dẫn ghi sự kiện động dục, phối giống nội bộ và đặt lịch khám thai sau 35 ngày.",
                "Tôi đã ghi xong sự kiện tháng 9 rồi."),
            new TicketSpec(2, hung, ducTrong, "PAYMENT", "HIGH",
                "Hỏi về trạng thái chỉ đọc khi trại Đức Trọng chuẩn bị hết hạn",
                "Trại Đức Trọng của tôi sắp hết hạn dịch vụ, nếu chưa gia hạn kịp thì dữ liệu đàn bò có bị mất không?",
                "Chào anh, em đã kiểm tra cùng PM về chính sách bảo toàn dữ liệu cho trại hết hạn.",
                "PM", "Nhờ anh xác nhận chính sách bảo toàn dữ liệu khi Trang trại bò Đức Trọng chuyển sang EXPIRED.",
                "Toàn bộ dữ liệu đàn bò, lịch sử cân và báo cáo được giữ nguyên ở chế độ chỉ đọc cho đến khi chủ trại gia hạn.",
                "Dữ liệu của trại Đức Trọng được bảo toàn nguyên vẹn ở chế độ chỉ đọc; khi gia hạn lại sẽ mở thao tác ngay.",
                "Cảm ơn anh chị, vậy tôi yên tâm sắp xếp gia hạn sau."),
            new TicketSpec(1, longOwner, trangBom, "PAYMENT", "HIGH",
                "Xác nhận gia hạn muộn gói 2 năm cho trại Trảng Bom",
                "Trại Trảng Bom vừa quá hạn 2 ngày và tôi đã chuyển khoản gia hạn gói 2 năm, nhờ kiểm tra giúp đã kích hoạt lại chưa.",
                "Chào anh Long, em đã chuyển PM xác nhận giao dịch SePay gia hạn muộn của trại Trảng Bom.",
                "PM", "Nhờ anh xác nhận giao dịch gia hạn gói 2 năm của Trang trại bò Trảng Bom đã kích hoạt ACTIVE.",
                "Giao dịch đã khớp SePay tự động, kỳ hạn 2 năm mới tính từ ngày thanh toán và trại đã trở lại ACTIVE.",
                "Trại Trảng Bom đã được kích hoạt lại trạng thái ACTIVE cho kỳ hạn 2 năm mới.",
                "Tôi đã vào thao tác bình thường được rồi, cảm ơn nhiều!")
        );

        for (TicketSpec s : specs) {
            long existing = em.createQuery("select count(t) from SupportTicket t where t.subject=:subject", Long.class)
                .setParameter("subject", s.subject()).getSingleResult();
            if (existing > 0) continue;

            LocalDate d = today.minusMonths(s.monthsAgo()).withDayOfMonth(16);
            Instant createdAt = d.atTime(9, 15).atZone(FarmTimeZones.OFFSET).toInstant();
            Instant claimedAt = createdAt.plus(Duration.ofMinutes(35));
            Instant repliedAt = claimedAt.plus(Duration.ofMinutes(40));
            Instant resolvedAt = repliedAt.plus(Duration.ofHours(s.internalRole() != null ? 4 : 2));
            Instant ackAt = resolvedAt.plus(Duration.ofHours(3));
            Instant closedAt = ackAt.plus(Duration.ofMinutes(30));

            SupportTicket ticket = new SupportTicket();
            ticket.setRequester(s.requester());
            ticket.setFarm(s.farm());
            ticket.setAssignedCs(cs);
            ticket.setCategory(s.category());
            ticket.setPriority(s.priority());
            ticket.setStatus("CLOSED");
            ticket.setSubject(s.subject());
            ticket.setCreatedAt(createdAt);
            ticket.setUpdatedAt(closedAt);
            ticket.setLatestResolutionVersion(1);
            em.persist(ticket);
            em.flush();
            ticket.setCode("TK-" + ticket.getId());

            message(ticket, s.requester(), "OWNER", "DESCRIPTION", s.description(), createdAt);
            message(ticket, cs, "CS", "REPLY", s.csReply(), repliedAt);

            history(ticket, null, "CREATED", null, "OPEN", s.requester(), null, null, null, null, createdAt);
            history(ticket, null, "CLAIM", "OPEN", "IN_PROGRESS", cs, null, null, null, null, claimedAt);
            history(ticket, null, "PUBLIC_REPLY", "IN_PROGRESS", "IN_PROGRESS", cs, null, null, null, null, repliedAt);

            if (s.internalRole() != null) {
                AppUser recipient = "SA".equals(s.internalRole()) ? sa : pm;
                Instant reqAt = repliedAt.plus(Duration.ofMinutes(15));
                Instant doneAt = reqAt.plus(Duration.ofHours(2));
                InternalRequest ir = new InternalRequest();
                ir.setTicket(ticket);
                ir.setTargetRole(s.internalRole());
                ir.setRecipient(recipient);
                ir.setCreatedBy(cs);
                ir.setState("DONE");
                ir.setOutcome("CONFIRMED");
                ir.setQuestion(s.internalQuestion());
                ir.setResultText(s.internalResult());
                ir.setCreatedAt(reqAt);
                ir.setCompletedAt(doneAt);
                em.persist(ir);
                em.flush();
                ir.setCode("IR-" + ir.getId());

                history(ticket, ir, "CREATED", null, "OPEN", cs, "CS", 1, null, null, reqAt);
                history(ticket, ir, "COMPLETED", null, "DONE", recipient, s.internalRole(), 2, "CONFIRMED", s.internalResult(), doneAt);
                audit.logAt(s.farm(), recipient, "INTERNAL_REQUEST_COMPLETE", "InternalRequest", ir.getId(),
                    Map.of("code", ir.getCode(), "ticketCode", ticket.getCode(), "outcome", "CONFIRMED"), doneAt);
            }

            TicketResolution res = new TicketResolution();
            res.ticket = ticket;
            res.versionNo = 1;
            res.content = s.resolution();
            res.resolvedBy = cs;
            res.resolvedAt = resolvedAt;
            res.acknowledgedBy = s.requester();
            res.confirmedAt = ackAt;
            res.ackComment = s.ackComment();
            res.ackStatus = "EFFECTIVE";
            res.reviewedBy = cs;
            res.reviewedAt = closedAt;
            em.persist(res);

            message(ticket, cs, "CS", "RESOLUTION", s.resolution(), resolvedAt);
            message(ticket, s.requester(), "OWNER", "ACKNOWLEDGMENT", s.ackComment(), ackAt);

            history(ticket, null, "RESOLVED", "IN_PROGRESS", "RESOLVED", cs, null, null, null, null, resolvedAt);
            history(ticket, null, "ACKNOWLEDGED", "RESOLVED", "RESOLVED", s.requester(), null, null, null, s.ackComment(), ackAt);
            history(ticket, null, "CLOSED", "RESOLVED", "CLOSED", cs, null, null, null, "Chủ trại đã xác nhận kết quả xử lý.", closedAt);

            audit.logAt(s.farm(), cs, "SUPPORT_TICKET_CLOSE", "SupportTicket", ticket.getId(),
                Map.of("code", ticket.getCode(), "category", s.category()), closedAt);
        }
    }

    private void message(SupportTicket ticket, AppUser author, String role, String type, String content, Instant at) {
        TicketMessage m = new TicketMessage();
        m.setTicket(ticket);
        m.setAuthor(author);
        m.setAuthorRole(role);
        m.setType(type);
        m.setAudience("PUBLIC");
        m.setContent(content);
        m.setCreatedAt(at);
        em.persist(m);
    }

    private void history(SupportTicket ticket, InternalRequest ir, String eventType, String priorState, String newState,
                         AppUser actor, String actorRole, Integer reqVersion, String outcome, String note, Instant at) {
        SupportHistory h = new SupportHistory();
        h.setTicket(ticket);
        h.setInternalRequest(ir);
        h.setEventType(eventType);
        h.setPriorState(priorState);
        h.setNewState(newState);
        h.setActor(actor);
        h.setActorRole(actorRole);
        h.setRequestVersion(reqVersion);
        h.setOutcome(outcome);
        h.setNote(note);
        h.setOccurredAt(at);
        em.persist(h);
    }

    private AppUser findUser(String email) {
        return em.createQuery("select a from AppUser a where lower(a.email)=:email", AppUser.class)
            .setParameter("email", email.toLowerCase(Locale.ROOT)).getResultStream().findFirst().orElse(null);
    }

    private Farm findFarm(String name) {
        return em.createQuery("select f from Farm f where f.name=:name", Farm.class)
            .setParameter("name", name).getResultStream().findFirst().orElse(null);
    }
}
