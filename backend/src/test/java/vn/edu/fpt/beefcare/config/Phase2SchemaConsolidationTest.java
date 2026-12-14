package vn.edu.fpt.beefcare.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import vn.edu.fpt.beefcare.ServiceIntegrationTest;

/** Verifies Phase 2 (D97) schema consolidation: merged tables dropped, target columns & sequence row present. */
@ServiceIntegrationTest
class Phase2SchemaConsolidationTest {

    @Autowired
    DataSource dataSource;

    @Test
    void phase2MigrationConsolidatesTablesAndSeedsManualFinanceSequence() throws Exception {
        Set<String> tables = new HashSet<>();
        Set<String> ticketResolutionColumns = new HashSet<>();
        Set<String> supportHistoryColumns = new HashSet<>();
        Map<String, String> execTypes = new HashMap<>();
        Long manualFinanceLastValue = null;

        try (Connection connection = dataSource.getConnection()) {
            try (ResultSet rs = connection.getMetaData().getTables(null, connection.getSchema(), "%", new String[] { "TABLE" })) {
                while (rs.next()) {
                    String name = rs.getString("TABLE_NAME");
                    if (name != null) tables.add(name.toLowerCase(Locale.ROOT));
                }
            }
            for (String table : Set.of("ticket_resolution", "support_history")) {
                Set<String> target = "ticket_resolution".equals(table) ? ticketResolutionColumns : supportHistoryColumns;
                try (ResultSet rs = connection.getMetaData().getColumns(null, connection.getSchema(), table, "%")) {
                    while (rs.next()) {
                        String col = rs.getString("COLUMN_NAME");
                        if (col != null) target.add(col.toLowerCase(Locale.ROOT));
                    }
                }
                if (target.isEmpty()) {
                    try (ResultSet rs = connection.getMetaData().getColumns(null, connection.getSchema(), table.toUpperCase(Locale.ROOT), "%")) {
                        while (rs.next()) {
                            String col = rs.getString("COLUMN_NAME");
                            if (col != null) target.add(col.toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
            try (PreparedStatement ps = connection.prepareStatement(
                     "select id, exectype from databasechangelog where id like '20261213000200-%'");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) execTypes.put(rs.getString(1), rs.getString(2));
            }
            try (PreparedStatement ps = connection.prepareStatement(
                     "select last_value from code_sequence where farm_id = 0 and code_type = 'MANUAL_FINANCE' and period_year = 0");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) manualFinanceLastValue = rs.getLong(1);
            }
        }

        assertThat(execTypes).containsEntry("20261213000200-1-manual-finance-counter-to-code-sequence", "EXECUTED");
        assertThat(execTypes).containsEntry("20261213000200-2-manual-finance-history-to-record-revision", "EXECUTED");
        assertThat(execTypes).containsEntry("20261213000200-3-resolution-ack-to-ticket-resolution", "EXECUTED");
        assertThat(execTypes).containsEntry("20261213000200-4-internal-request-history-to-support-history", "EXECUTED");
        assertThat(execTypes).containsEntry("20261213000200-5-job08-technical-retention-indexes", "EXECUTED");

        assertThat(tables).doesNotContain(
            "manual_finance_code_counter",
            "manual_finance_history",
            "resolution_acknowledgment",
            "internal_request_history"
        );
        assertThat(tables).contains("code_sequence", "record_revision", "ticket_resolution", "support_history");
        assertThat(manualFinanceLastValue).isNotNull().isGreaterThanOrEqualTo(0L);

        assertThat(ticketResolutionColumns).contains(
            "acknowledged_by_id",
            "confirmed_at",
            "ack_comment",
            "ack_status",
            "reviewed_by_id",
            "reviewed_at"
        );
        assertThat(supportHistoryColumns).contains(
            "internal_request_id",
            "actor_role",
            "request_version",
            "outcome",
            "note"
        );
    }
}
