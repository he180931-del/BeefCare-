package vn.edu.fpt.beefcare.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Liquibase;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import liquibase.resource.CompositeResourceAccessor;
import liquibase.resource.DirectoryResourceAccessor;
import org.junit.jupiter.api.Test;

/**
 * Verifies the real upgrade path from the pre-Phase-1 schema (with populated legacy rows) through Phase 1
 * ({@code 20261213000100}) and Phase 2 ({@code 20261213000200}), confirming zero data loss across all 4 table merges
 * and preservation of {@code platform_access_change} (D96 / D97).
 */
public class Phase1And2UpgradeMigrationTest {

    private static final String PHASE1 = "config/liquibase/changelog/20261213000100_drop_unused_phase1_tables.xml";
    private static final String PHASE2 = "config/liquibase/changelog/20261213000200_consolidate_phase2_tables.xml";

    @Test
    void upgradeFromPrePhase1SchemaPreservesAllMigratedRowsOnH2PostgresMode() throws Exception {
        String dbName = "beefcare-d97-upgrade-" + UUID.randomUUID().toString().replace("-", "");
        // H2Database snapshots uppercase metadata identifiers; DATABASE_TO_UPPER=TRUE lets two sequential Liquibase runs
        // detect the existing DATABASECHANGELOG table while keeping PostgreSQL SQL syntax compatibility.
        String url = "jdbc:h2:mem:" + dbName + ";MODE=PostgreSQL;DATABASE_TO_UPPER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1";
        try (Connection c = DriverManager.getConnection(url, "sa", "")) {
            Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c));
            verifyUpgrade(c, database, null);
        }
    }

    @Test
    void upgradeFromPrePhase1SchemaHandlesIdCollisionsAndSynchronizesSequenceOnH2PostgresMode() throws Exception {
        String dbName = "beefcare-d97-collision-" + UUID.randomUUID().toString().replace("-", "");
        String url = "jdbc:h2:mem:" + dbName + ";MODE=PostgreSQL;DATABASE_TO_UPPER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1";
        try (Connection c = DriverManager.getConnection(url, "sa", "")) {
            Database database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c));
            verifyUpgradeWithIdCollisions(c, database);
        }
    }

    @FunctionalInterface
    private interface SqlSeeder {
        void seed(java.sql.Statement s) throws Exception;
    }

    private static void runUpgrade(Connection c, Database database, SqlSeeder seeder, SqlVerifier verifier) throws Exception {
        var folder = Files.createTempDirectory("beefcare-d97-upgrade-");
        var before = folder.resolve("before.xml");
        try (var source = Phase1And2UpgradeMigrationTest.class.getClassLoader().getResourceAsStream("config/liquibase/master.xml")) {
            String master = new String(Objects.requireNonNull(source).readAllBytes(), StandardCharsets.UTF_8);
            assertThat(master).contains(PHASE1, PHASE2);
            Files.writeString(
                before,
                master.lines().filter(line -> !line.contains(PHASE1) && !line.contains(PHASE2)).collect(Collectors.joining("\n"))
            );
        }
        try (var resources = new CompositeResourceAccessor(new DirectoryResourceAccessor(folder), new ClassLoaderResourceAccessor())) {
            new Liquibase("before.xml", resources, database).update(new Contexts("test"), new LabelExpression());
            try (var s = c.createStatement()) {
                seeder.seed(s);
            }
            new Liquibase("config/liquibase/master.xml", resources, database).update(new Contexts("test"), new LabelExpression());
            verifier.verify();
        } finally {
            Files.deleteIfExists(before);
            Files.deleteIfExists(folder);
        }
    }

    @FunctionalInterface
    private interface SqlVerifier {
        void verify() throws Exception;
    }

    /** Shared upgrade harness executed by both H2 (Surefire) and real PostgreSQL 16.15 (Failsafe). */
    public static void verifyUpgrade(Connection c, Database database, String schemaName) throws Exception {
        runUpgrade(
            c,
            database,
            s -> {
                s.execute("insert into app_user(id,email,full_name,account_status,version) values "
                    + "(91001,'pm@d97.test','PM User','ACTIVE',0),"
                    + "(91002,'owner@d97.test','Owner User','ACTIVE',0),"
                    + "(91003,'cs@d97.test','CS User','ACTIVE',0),"
                    + "(91004,'sa@d97.test','SA User','ACTIVE',0)");
                s.execute("insert into farm(id,name,location,contact,service_status,version) values "
                    + "(92001,'Trang trại D97','Hà Nội, Ba Vì','0900000001','ACTIVE',0)");

                // Item 1: manual_finance_code_counter -> code_sequence
                s.execute("update manual_finance_code_counter set last_value = 42 where id = 1");

                // Item 2: manual_finance_history -> record_revision (both FARM-scoped and GENERAL null-farm)
                s.execute("insert into manual_finance_record(id,record_code,type,category,amount_vnd,occurred_on,scope,farm_id,source_type,state,version,created_at,created_by_id) values "
                    + "(93001,'FR-0041','INCOME','OTHER_INCOME',500000,'2026-11-18','FARM',92001,'MANUAL','DRAFT',0,'2026-11-18 08:00:00',91001),"
                    + "(93002,'FR-0042','EXPENSE','SERVER_STORAGE',250000,'2026-11-19','GENERAL',null,'MANUAL','VOID',2,'2026-11-19 08:00:00',91001)");
                s.execute("insert into manual_finance_history(id,record_id,actor_id,action,changed_at,reason,before_json,after_json) values "
                    + "(93101,93001,91001,'CREATE','2026-11-18 08:00:00',null,null,'{\"state\":\"DRAFT\"}'),"
                    + "(93102,93002,91001,'VOID','2026-11-19 09:30:00','Nhập sai số tiền','{\"state\":\"POSTED\"}','{\"state\":\"VOID\"}')");

                // Item 3: resolution_acknowledgment -> ticket_resolution
                s.execute("insert into support_ticket(id,code,subject,category,priority,status,requester_id,farm_id,assigned_cs_id,latest_resolution_version,version,created_at,updated_at) values "
                    + "(94001,'TK-94001','Kiểm tra nâng cấp','FARM_SERVICE','NORMAL','CLOSED',91002,92001,91003,3,4,'2026-11-18 08:00:00','2026-11-20 10:00:00')");
                s.execute("insert into ticket_resolution(id,ticket_id,version_no,content,resolved_by_id,resolved_at) values "
                    + "(94101,94001,1,'Giải pháp v1',91003,'2026-11-18 09:00:00'),"
                    + "(94102,94001,2,'Giải pháp v2',91003,'2026-11-19 09:00:00'),"
                    + "(94103,94001,3,'Giải pháp chưa xác nhận',91003,'2026-11-20 09:00:00')");
                s.execute("insert into resolution_acknowledgment(id,resolution_id,requester_id,confirmed_at,comment,status,reviewed_by_id,reviewed_at) values "
                    + "(94201,94101,91002,'2026-11-18 10:00:00','Chưa ổn','SUPERSEDED',null,null),"
                    + "(94202,94102,91002,'2026-11-19 10:00:00','Đã ổn','EFFECTIVE',91003,'2026-11-20 10:00:00')");

                // Item 4: internal_request_history -> support_history (alongside ticket-level history)
                s.execute("insert into support_history(id,ticket_id,event_type,prior_state,new_state,occurred_at,actor_id) values "
                    + "(95001,94001,'CREATED',null,'OPEN','2026-11-18 08:00:00',91002)");
                s.execute("insert into internal_request(id,code,ticket_id,target_role,recipient_id,created_by_id,state,outcome,question,result_text,version,created_at,completed_at) values "
                    + "(95101,'IR-95101',94001,'PM',91001,91003,'DONE','CONFIRMED','Kiểm tra giúp','Đã kiểm tra',2,'2026-11-18 08:30:00','2026-11-18 12:00:00')");
                s.execute("insert into internal_request_history(id,internal_request_id,event_type,note,actor_id,actor_role,occurred_at,request_version,state,outcome) values "
                    + "(95201,95101,'CREATED','Kiểm tra giúp',91003,'CS','2026-11-18 08:30:00',1,'OPEN',null),"
                    + "(95202,95101,'COMPLETED','Đã kiểm tra',91001,'PM','2026-11-18 12:00:00',2,'DONE','CONFIRMED')");

                // Preserved table check (D96): platform_access_change row must survive Phase 1 + Phase 2.
                s.execute("insert into platform_access_change(id,app_user_id,action,role_before,status_before,role_after,status_after,reason,changed_by_id,changed_at) values "
                    + "(96001,91003,'GRANT',null,null,'CS','ACTIVE','Lịch sử trước D96',91004,'2026-11-01 08:00:00')");
            },
            () -> {
                // 4. Verify dropped tables are gone and preserved tables remain.
                Set<String> tables = new HashSet<>();
                String schemaPattern = schemaName == null ? c.getSchema() : schemaName;
                try (var rs = c.getMetaData().getTables(null, schemaPattern, "%", new String[] { "TABLE" })) {
                    while (rs.next()) {
                        String name = rs.getString("TABLE_NAME");
                        if (name != null) tables.add(name.toLowerCase(Locale.ROOT));
                    }
                }
                assertThat(tables).doesNotContain(
                    "feed_lot_allocation",
                    "feed_inventory_lot",
                    "manager_permission",
                    "reminder_parameter",
                    "manual_finance_code_counter",
                    "manual_finance_history",
                    "resolution_acknowledgment",
                    "internal_request_history"
                );
                assertThat(tables).contains(
                    "code_sequence",
                    "record_revision",
                    "ticket_resolution",
                    "support_history",
                    "platform_access_change",
                    "scenario_seed_run"
                );

                // 5. Verify Item 1 data migration: counter preserved at 42.
                try (var s = c.createStatement();
                     var r = s.executeQuery("select last_value from code_sequence where farm_id = 0 and code_type = 'MANUAL_FINANCE' and period_year = 0")) {
                    assertThat(r.next()).isTrue();
                    assertThat(r.getLong(1)).isEqualTo(42L);
                }

                // 6. Verify Item 2 data migration: both FARM and GENERAL history rows copied into record_revision.
                List<String> revisions = new ArrayList<>();
                try (var s = c.createStatement();
                     var r = s.executeQuery(
                         "select id, coalesce(cast(farm_id as varchar(30)), '-'), source_type, source_id, action, coalesce(reason, '-'), coalesce(before_snapshot, '-'), after_snapshot, actor_id "
                             + "from record_revision where source_type = 'ManualFinanceRecord' order by changed_at, id")) {
                    while (r.next()) {
                        assertThat(r.getLong(1)).isPositive();
                        revisions.add(String.join("|",
                            r.getString(2), r.getString(3), String.valueOf(r.getLong(4)),
                            r.getString(5), r.getString(6), r.getString(7), r.getString(8), String.valueOf(r.getLong(9))));
                    }
                }
                assertThat(revisions).containsExactly(
                    "92001|ManualFinanceRecord|93001|CREATE|-|-|{\"state\":\"DRAFT\"}|91001",
                    "-|ManualFinanceRecord|93002|VOID|Nhập sai số tiền|{\"state\":\"POSTED\"}|{\"state\":\"VOID\"}|91001"
                );

                // 7. Verify Item 3 data migration: SUPERSEDED, EFFECTIVE+reviewed, and unacknowledged resolutions.
                List<String> resolutions = new ArrayList<>();
                try (var s = c.createStatement();
                     var r = s.executeQuery(
                         "select id, version_no, content, coalesce(cast(acknowledged_by_id as varchar(30)), '-'), coalesce(ack_status, '-'), coalesce(ack_comment, '-'), coalesce(cast(reviewed_by_id as varchar(30)), '-'), case when reviewed_at is null then 'NULL' else 'SET' end "
                             + "from ticket_resolution where ticket_id = 94001 order by version_no")) {
                    while (r.next()) {
                        resolutions.add(String.join("|",
                            String.valueOf(r.getLong(1)), String.valueOf(r.getInt(2)), r.getString(3),
                            r.getString(4), r.getString(5), r.getString(6), r.getString(7), r.getString(8)));
                    }
                }
                assertThat(resolutions).containsExactly(
                    "94101|1|Giải pháp v1|91002|SUPERSEDED|Chưa ổn|-|NULL",
                    "94102|2|Giải pháp v2|91002|EFFECTIVE|Đã ổn|91003|SET",
                    "94103|3|Giải pháp chưa xác nhận|-|-|-|-|NULL"
                );

                // 8. Verify Item 4 data migration & audience isolation in support_history.
                List<Long> ticketTimelineIds = new ArrayList<>();
                try (var s = c.createStatement();
                     var r = s.executeQuery("select id from support_history where ticket_id = 94001 and internal_request_id is null order by id")) {
                    while (r.next()) ticketTimelineIds.add(r.getLong(1));
                }
                assertThat(ticketTimelineIds).containsExactly(95001L);

                List<String> irHistory = new ArrayList<>();
                try (var s = c.createStatement();
                     var r = s.executeQuery(
                         "select id, ticket_id, internal_request_id, event_type, new_state, actor_id, actor_role, request_version, coalesce(outcome, '-'), note "
                             + "from support_history where internal_request_id = 95101 order by occurred_at, id")) {
                    while (r.next()) {
                        assertThat(r.getLong(1)).isPositive();
                        irHistory.add(String.join("|",
                            String.valueOf(r.getLong(2)), String.valueOf(r.getLong(3)),
                            r.getString(4), r.getString(5), String.valueOf(r.getLong(6)), r.getString(7),
                            String.valueOf(r.getInt(8)), r.getString(9), r.getString(10)));
                    }
                }
                assertThat(irHistory).containsExactly(
                    "94001|95101|CREATED|OPEN|91003|CS|1|-|Kiểm tra giúp",
                    "94001|95101|COMPLETED|DONE|91001|PM|2|CONFIRMED|Đã kiểm tra"
                );

                // 9. Verify preserved platform_access_change row (D96).
                try (var s = c.createStatement();
                     var r = s.executeQuery("select reason from platform_access_change where id = 96001")) {
                    assertThat(r.next()).isTrue();
                    assertThat(r.getString(1)).isEqualTo("Lịch sử trước D96");
                }
            }
        );
    }

    /**
     * Regression check for Copilot PR #164 review findings:
     * 1. Pre-existing {@code code_sequence} rows (including {@code id = 1}) must not cause a PK collision.
     * 2. Colliding primary keys between {@code manual_finance_history} and {@code record_revision} must not silently drop rows.
     * 3. Colliding primary keys between {@code internal_request_history} and {@code support_history} must not silently drop rows.
     * 4. {@code sequence_generator} must remain ahead of migrated rows so subsequent inserts never collide.
     */
    public static void verifyUpgradeWithIdCollisions(Connection c, Database database) throws Exception {
        runUpgrade(
            c,
            database,
            s -> {
                s.execute("insert into app_user(id,email,full_name,account_status,version) values "
                    + "(91001,'pm@d97.test','PM User','ACTIVE',0),"
                    + "(91002,'owner@d97.test','Owner User','ACTIVE',0),"
                    + "(91003,'cs@d97.test','CS User','ACTIVE',0)");
                s.execute("insert into farm(id,name,location,contact,service_status,version) values "
                    + "(92001,'Trang trại D97','Hà Nội, Ba Vì','0900000001','ACTIVE',0)");

                // Existing code_sequence rows occupying id = 1 and a high id beyond default sequence_generator (1050).
                s.execute("insert into code_sequence(id,farm_id,code_type,period_year,last_value) values "
                    + "(1,92001,'FEED_ITEM',0,9),"
                    + "(97001,92001,'CATTLE',0,15)");
                s.execute("update manual_finance_code_counter set last_value = 42 where id = 1");

                // Unrelated record_revision rows colliding on ids 1 and 93101.
                s.execute("insert into record_revision(id,farm_id,source_type,source_id,action,reason,before_snapshot,after_snapshot,actor_id,changed_at) values "
                    + "(1,92001,'HerdEntry',88001,'CORRECT','Sửa cân','{}','{}',91002,'2026-11-10 08:00:00'),"
                    + "(93101,92001,'Vaccination',88002,'VOID','Hủy mũi tiêm','{}','{}',91002,'2026-11-11 08:00:00')");
                s.execute("insert into manual_finance_record(id,record_code,type,category,amount_vnd,occurred_on,scope,farm_id,source_type,state,version,created_at,created_by_id) values "
                    + "(93001,'FR-0041','INCOME','OTHER_INCOME',500000,'2026-11-18','FARM',92001,'MANUAL','POSTED',1,'2026-11-18 08:00:00',91001),"
                    + "(93002,'FR-0042','EXPENSE','SERVER_STORAGE',250000,'2026-11-19','GENERAL',null,'MANUAL','VOID',2,'2026-11-19 08:00:00',91001)");
                s.execute("insert into manual_finance_history(id,record_id,actor_id,action,changed_at,reason,before_json,after_json) values "
                    + "(1,93001,91001,'CREATE','2026-11-18 08:00:00',null,null,'{\"state\":\"DRAFT\"}'),"
                    + "(93101,93001,91001,'POST','2026-11-18 09:00:00',null,'{\"state\":\"DRAFT\"}','{\"state\":\"POSTED\"}'),"
                    + "(93102,93002,91001,'VOID','2026-11-19 09:30:00','Nhập sai số tiền','{\"state\":\"POSTED\"}','{\"state\":\"VOID\"}')");

                // Ticket support_history row colliding on id 95201 with internal_request_history.
                s.execute("insert into support_ticket(id,code,subject,category,priority,status,requester_id,farm_id,assigned_cs_id,latest_resolution_version,version,created_at,updated_at) values "
                    + "(94001,'TK-94001','Kiểm tra trùng ID','FARM_SERVICE','NORMAL','OPEN',91002,92001,91003,0,1,'2026-11-18 08:00:00','2026-11-18 12:00:00')");
                s.execute("insert into support_history(id,ticket_id,event_type,prior_state,new_state,occurred_at,actor_id) values "
                    + "(95201,94001,'CREATED',null,'OPEN','2026-11-18 08:00:00',91002)");
                s.execute("insert into internal_request(id,code,ticket_id,target_role,recipient_id,created_by_id,state,outcome,question,result_text,version,created_at,completed_at) values "
                    + "(95101,'IR-95101',94001,'PM',91001,91003,'DONE','CONFIRMED','Kiểm tra giúp','Đã kiểm tra',2,'2026-11-18 08:30:00','2026-11-18 12:00:00')");
                s.execute("insert into internal_request_history(id,internal_request_id,event_type,note,actor_id,actor_role,occurred_at,request_version,state,outcome) values "
                    + "(95201,95101,'CREATED','Kiểm tra giúp',91003,'CS','2026-11-18 08:30:00',1,'OPEN',null),"
                    + "(95202,95101,'COMPLETED','Đã kiểm tra',91001,'PM','2026-11-18 12:00:00',2,'DONE','CONFIRMED')");
            },
            () -> {
                // 1. code_sequence keeps existing rows and allocates a fresh non-colliding id for MANUAL_FINANCE.
                try (var s = c.createStatement();
                     var r = s.executeQuery("select id, last_value from code_sequence where farm_id = 0 and code_type = 'MANUAL_FINANCE' and period_year = 0")) {
                    assertThat(r.next()).isTrue();
                    assertThat(r.getLong(1)).isGreaterThan(97001L);
                    assertThat(r.getLong(2)).isEqualTo(42L);
                }
                try (var s = c.createStatement();
                     var r = s.executeQuery("select code_type, last_value from code_sequence where id in (1, 97001) order by id")) {
                    assertThat(r.next()).isTrue();
                    assertThat(r.getString(1)).isEqualTo("FEED_ITEM");
                    assertThat(r.getLong(2)).isEqualTo(9L);
                    assertThat(r.next()).isTrue();
                    assertThat(r.getString(1)).isEqualTo("CATTLE");
                    assertThat(r.getLong(2)).isEqualTo(15L);
                }

                // 2. All 3 manual_finance_history rows survive despite colliding ids 1 and 93101, and existing revisions remain untouched.
                try (var s = c.createStatement();
                     var r = s.executeQuery("select source_type from record_revision where id in (1, 93101) order by id")) {
                    assertThat(r.next()).isTrue();
                    assertThat(r.getString(1)).isEqualTo("HerdEntry");
                    assertThat(r.next()).isTrue();
                    assertThat(r.getString(1)).isEqualTo("Vaccination");
                }
                List<String> migratedRevisions = new ArrayList<>();
                try (var s = c.createStatement();
                     var r = s.executeQuery(
                         "select id, source_id, action, coalesce(reason, '-') from record_revision where source_type = 'ManualFinanceRecord' order by changed_at, id")) {
                    while (r.next()) {
                        assertThat(r.getLong(1)).isGreaterThan(93101L);
                        migratedRevisions.add(r.getLong(2) + "|" + r.getString(3) + "|" + r.getString(4));
                    }
                }
                assertThat(migratedRevisions).containsExactly(
                    "93001|CREATE|-",
                    "93001|POST|-",
                    "93002|VOID|Nhập sai số tiền"
                );

                // 3. All 2 internal_request_history rows survive despite colliding id 95201, and ticket timeline stays intact.
                try (var s = c.createStatement();
                     var r = s.executeQuery("select event_type, internal_request_id from support_history where id = 95201")) {
                    assertThat(r.next()).isTrue();
                    assertThat(r.getString(1)).isEqualTo("CREATED");
                    assertThat(r.getObject(2)).isNull();
                }
                List<String> migratedIrHistory = new ArrayList<>();
                try (var s = c.createStatement();
                     var r = s.executeQuery(
                         "select id, event_type, new_state, note from support_history where internal_request_id = 95101 order by occurred_at, id")) {
                    while (r.next()) {
                        assertThat(r.getLong(1)).isGreaterThan(95201L);
                        migratedIrHistory.add(r.getString(2) + "|" + r.getString(3) + "|" + r.getString(4));
                    }
                }
                assertThat(migratedIrHistory).containsExactly(
                    "CREATED|OPEN|Kiểm tra giúp",
                    "COMPLETED|DONE|Đã kiểm tra"
                );

                // 4. Subsequent sequence_generator allocation is strictly greater than all existing rows.
                try (var s = c.createStatement();
                     var r = s.executeQuery(
                         "select nextval('sequence_generator'), "
                             + "(select max(id) from code_sequence), "
                             + "(select max(id) from record_revision), "
                             + "(select max(id) from support_history)")) {
                    assertThat(r.next()).isTrue();
                    long nextId = r.getLong(1);
                    assertThat(nextId).isGreaterThan(r.getLong(2));
                    assertThat(nextId).isGreaterThan(r.getLong(3));
                    assertThat(nextId).isGreaterThan(r.getLong(4));
                }
            }
        );
    }
}
