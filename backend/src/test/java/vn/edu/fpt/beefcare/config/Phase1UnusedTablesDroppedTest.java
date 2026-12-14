package vn.edu.fpt.beefcare.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.edu.fpt.beefcare.ServiceIntegrationTest;

/** Verifies Phase 1 Liquibase cleanup drops the four dead/legacy tables while keeping preserved tables intact. */
@ServiceIntegrationTest
class Phase1UnusedTablesDroppedTest {

    @Autowired
    DataSource dataSource;

    @Test
    void phase1MigrationDropsUnusedTablesAndPreservesRequiredTables() throws Exception {
        Set<String> tables = new HashSet<>();
        String execType = null;
        try (Connection connection = dataSource.getConnection()) {
            try (ResultSet rs = connection.getMetaData().getTables(null, connection.getSchema(), "%", new String[] { "TABLE" })) {
                while (rs.next()) {
                    String name = rs.getString("TABLE_NAME");
                    if (name != null) tables.add(name.toLowerCase(Locale.ROOT));
                }
            }
            try (PreparedStatement ps = connection.prepareStatement(
                     "select exectype from databasechangelog where id = '20261213000100-drop-unused-phase1-tables'");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) execType = rs.getString(1);
            }
        }

        assertThat(execType).isEqualTo("EXECUTED");
        assertThat(tables).doesNotContain(
            "feed_lot_allocation",
            "feed_inventory_lot",
            "manager_permission",
            "reminder_parameter"
        );
        assertThat(tables).contains(
            "farm_parameter_version",
            "feed_receipt_line",
            "feed_stock_movement",
            "farm_membership",
            "platform_access_change",
            "scenario_seed_run"
        );
    }
}
