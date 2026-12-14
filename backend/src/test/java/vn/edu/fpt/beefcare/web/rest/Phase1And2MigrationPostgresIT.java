package vn.edu.fpt.beefcare.web.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import vn.edu.fpt.beefcare.config.DatabaseTestcontainer;
import vn.edu.fpt.beefcare.config.Phase1And2UpgradeMigrationTest;

/**
 * D97: verifies the full pre-Phase-1 -> Phase 1 -> Phase 2 upgrade path (preserving all rows across the 4 merged
 * tables and {@code platform_access_change}) against real PostgreSQL 16.15.
 */
class Phase1And2MigrationPostgresIT {

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    void upgradeFromPrePhase1SchemaPreservesAllMigratedRowsOnPostgres16() throws Exception {
        withIsolatedSchema((c, database, schema) -> Phase1And2UpgradeMigrationTest.verifyUpgrade(c, database, schema));
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    void upgradeFromPrePhase1SchemaHandlesIdCollisionsAndSynchronizesSequenceOnPostgres16() throws Exception {
        withIsolatedSchema((c, database, schema) -> Phase1And2UpgradeMigrationTest.verifyUpgradeWithIdCollisions(c, database));
    }

    @FunctionalInterface
    private interface SchemaTest {
        void run(java.sql.Connection c, liquibase.database.Database database, String schema) throws Exception;
    }

    private static void withIsolatedSchema(SchemaTest test) throws Exception {
        var container = DatabaseTestcontainer.databaseContainer;
        container.start();
        String schema = "d97_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        try (var c = DriverManager.getConnection(container.getJdbcUrl(), container.getUsername(), container.getPassword())) {
            assertThat(c.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
            assertThat(c.getMetaData().getDatabaseProductVersion()).startsWith("16.15");
            try (var s = c.createStatement()) {
                s.execute("create schema " + schema);
                s.execute("set search_path to " + schema);
            }
            var database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(new JdbcConnection(c));
            database.setDefaultSchemaName(schema);
            database.setLiquibaseSchemaName(schema);
            test.run(c, database, schema);
        }
    }
}
