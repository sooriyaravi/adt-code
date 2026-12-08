package com.arrowdatatech.adt_production_report;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Run only against disposable, loopback PostgreSQL databases named adt_flyway_test_*. */
@EnabledIfEnvironmentVariable(named = "ADT_FLYWAY_TEST_V89_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/adt_flyway_test_.*")
class FlywayMigrationIntegrationTest {
    private static final String LOCATION = "classpath:db/migration";
    private static final String RECORD_ID = "a8600000-0000-4000-8000-000000000099";
    private static final String PROJECT_ID = "a8600000-0000-4000-8000-000000000101";
    private static final String JOB_ID = "a8600000-0000-4000-8000-000000000102";
    private static final String DRAFT_ID = "a8600000-0000-4000-8000-000000000103";
    private static final String SOURCE_ID = "a8600000-0000-4000-8000-000000000104";

    private String url(String name) {
        String url = System.getenv(name);
        assertNotNull(url);
        assertTrue(url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/adt_flyway_test_[a-z0-9_]+"),
                "Only disposable loopback test databases are permitted");
        return url;
    }

    private Flyway flyway(String url, boolean stopAtV89) {
        var config = Flyway.configure().dataSource(url, System.getenv("ADT_FLYWAY_TEST_USER"),
                System.getenv("ADT_FLYWAY_TEST_PASSWORD")).locations(LOCATION).cleanDisabled(true);
        if (stopAtV89) config.target(MigrationVersion.fromVersion("89"));
        return config.load();
    }

    private List<String> history(String url) throws Exception {
        var rows = new ArrayList<String>();
        try (var connection = DriverManager.getConnection(url, System.getenv("ADT_FLYWAY_TEST_USER"),
                System.getenv("ADT_FLYWAY_TEST_PASSWORD"));
             var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT version || ':' || checksum FROM flyway_schema_history WHERE version IN ('90','91','92','93','94') ORDER BY installed_rank")) {
            while (result.next()) rows.add(result.getString(1));
        }
        return rows;
    }

    @Test
    void v89UpgradePreservesRecordsAndMatchesFreshV94History() throws Exception {
        String v89Url = url("ADT_FLYWAY_TEST_V89_URL");
        String v94Url = url("ADT_FLYWAY_TEST_V94_URL");
        assertNotEquals(v89Url, v94Url);

        Flyway v89 = flyway(v89Url, true);
        v89.migrate();
        assertEquals("89", v89.info().current().getVersion().toString());
        try (var connection = DriverManager.getConnection(v89Url, System.getenv("ADT_FLYWAY_TEST_USER"),
                System.getenv("ADT_FLYWAY_TEST_PASSWORD")); var statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO production_split_suffixes(id,category,code,name,numbering,active) " +
                    "VALUES ('" + RECORD_ID + "','FM','legacy','Legacy Case','repeat',FALSE)");
            statement.executeUpdate("INSERT INTO projects(id,name) VALUES ('" + PROJECT_ID + "','Flyway legacy project')");
            statement.executeUpdate("INSERT INTO jobs(id,project_id,job_id_code,title_name,status) VALUES ('" +
                    JOB_ID + "','" + PROJECT_ID + "','FLYWAY-1','Legacy Work Details','PENDING')");
            statement.executeUpdate("INSERT INTO production_work_drafts(id,job_id,chapter,assigned_date,status) VALUES ('" +
                    DRAFT_ID + "','" + JOB_ID + "','Legacy Article','2026-12-07','Pending')");
            statement.executeUpdate("INSERT INTO production_work_groups(id,materialized) VALUES ('" + DRAFT_ID + "',FALSE)");
            statement.executeUpdate("INSERT INTO production_source_files(id,job_id,filename,page_count) VALUES ('" +
                    SOURCE_ID + "','" + JOB_ID + "','legacy.pdf',17)");
        }

        Flyway upgraded = flyway(v89Url, false);
        assertEquals(5, upgraded.migrate().migrationsExecuted);
        upgraded.validate();
        assertEquals("94", upgraded.info().current().getVersion().toString());
        try (var connection = DriverManager.getConnection(v89Url, System.getenv("ADT_FLYWAY_TEST_USER"),
                System.getenv("ADT_FLYWAY_TEST_PASSWORD")); var statement = connection.createStatement()) {
            try (var row = statement.executeQuery("SELECT id,code,name,active FROM production_split_suffixes WHERE id='" + RECORD_ID + "'")) {
                assertTrue(row.next());
                assertEquals(RECORD_ID, row.getString("id"));
                assertEquals("legacy", row.getString("code"));
                assertEquals("LEGACY CASE", row.getString("name"));
                assertFalse(row.getBoolean("active"));
                assertFalse(row.next());
            }
            try (var row = statement.executeQuery("SELECT count(*) FROM production_work_timestamps")) {
                assertTrue(row.next());
                assertEquals(0, row.getInt(1));
            }
            try (var row = statement.executeQuery("SELECT d.chapter,d.assigned_date,g.task_scope FROM production_work_drafts d JOIN production_work_groups g ON g.id=d.id WHERE d.id='" + DRAFT_ID + "'")) {
                assertTrue(row.next());
                assertEquals("Legacy Article", row.getString(1));
                assertEquals("2026-12-07", row.getDate(2).toString());
                assertNull(row.getString(3));
                assertFalse(row.next());
            }
            try (var row = statement.executeQuery("SELECT filename,page_count,page_count_detected FROM production_source_files WHERE id='" + SOURCE_ID + "'")) {
                assertTrue(row.next());
                assertEquals("legacy.pdf", row.getString(1));
                assertEquals(17, row.getInt(2));
                assertNull(row.getObject(3));
                assertFalse(row.next());
            }
            try (var row = statement.executeQuery("SELECT count(*) FROM role_permissions rp JOIN roles r ON r.id=rp.role_id JOIN permissions p ON p.id=rp.permission_id WHERE r.name='Admin' AND p.code='production_work_details.manage'")) {
                assertTrue(row.next());
                assertEquals(1, row.getInt(1));
            }
        }

        Flyway fresh = flyway(v94Url, false);
        fresh.migrate();
        fresh.validate();
        assertEquals("94", fresh.info().current().getVersion().toString());
        assertEquals(history(v89Url), history(v94Url));
        assertEquals(5, history(v94Url).size());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "ADT_FLYWAY_TEST_RECONCILED_URL", matches = "jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/adt_flyway_test_.*")
    void manuallyReconciledCloneValidatesWithoutRepair() throws Exception {
        String url = url("ADT_FLYWAY_TEST_RECONCILED_URL");
        Flyway reconciled = flyway(url, false);
        reconciled.validate();
        assertEquals("94", reconciled.info().current().getVersion().toString());
        assertEquals(0, reconciled.migrate().migrationsExecuted);
        assertEquals(5, history(url).size());
    }
}
