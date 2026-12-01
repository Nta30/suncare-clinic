package com.suncare.clinic.modules.clinical;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

/** Explicit database configuration checks; no application server or scheduled jobs. */
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
class ServiceAnalyteConfigurationIT {
    private final String database = System.getProperty("suncare.analytes.database", "SuncareClinicMigrationTest");

    private DriverManagerDataSource dataSource() {
        assertTrue(List.of("SuncareClinicMigrationTest", "SuncareClinic").contains(database));
        return new DriverManagerDataSource("jdbc:sqlserver://127.0.0.1:1433;databaseName=" + database
                + ";integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true");
    }

    @Test
    void validateAppliedV24WithoutMigrating() throws Exception {
        var source = dataSource();
        var jdbc = new JdbcTemplate(source);
        var flyway = Flyway.configure().dataSource(source).defaultSchema("dbo")
                .locations("classpath:db/migration").cleanDisabled(true).load();
        assertTrue(flyway.validateWithResult().validationSuccessful);
        assertEquals(1516968922, jdbc.queryForObject("SELECT checksum FROM dbo.flyway_schema_history WHERE version='24' AND success=1", Integer.class));
        // Later migrations (e.g. V25 binary images) must not invalidate this V24 integrity check.
        assertTrue(flyway.info().current().getVersion().compareTo(org.flywaydb.core.api.MigrationVersion.fromVersion("24"))>=0);
        assertEquals(0, flyway.info().pending().length);
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns c JOIN sys.types t ON t.user_type_id=c.user_type_id
                WHERE c.object_id=OBJECT_ID('dbo.ServiceAnalyte') AND c.name='value_type'
                    AND t.name='varchar' AND c.max_length=16 AND c.is_nullable=0 AND c.default_object_id=0
                """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID('dbo.ServiceAnalyte')
                    AND name='CK_ServiceAnalyte_value_type' AND is_disabled=0 AND is_not_trusted=0
                """, Integer.class));
        for (String profile : List.of("", "-migrationmain")) {
            var properties = new java.util.Properties();
            try (var stream = getClass().getResourceAsStream("/application" + profile + ".properties")) {
                properties.load(stream);
            }
            assertEquals("false", properties.getProperty("spring.flyway.enabled"));
        }
        System.out.printf("P27.c %s: V24 checksum/schema valid; no migrate called; normal/main profile Flyway=false%n", database);
    }

    private Map<String, String> businessSnapshot(JdbcTemplate jdbc) {
        var snapshot = new LinkedHashMap<String, String>();
        var tables = jdbc.queryForList("""
                SELECT t.name FROM sys.tables t
                WHERE SCHEMA_NAME(t.schema_id)='dbo'
                  AND t.name NOT IN ('flyway_schema_history','ServiceAnalyte') ORDER BY t.name
                """, String.class);
        for (String table : tables) {
            var keys = jdbc.queryForList("""
                    SELECT c.name FROM sys.indexes i
                    JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id
                    JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
                    WHERE i.object_id=OBJECT_ID(?) AND i.is_primary_key=1 ORDER BY ic.key_ordinal
                    """, String.class, "dbo." + table);
            assertFalse(keys.isEmpty(), "Missing primary key: " + table);
            String order = keys.stream().map(key -> "[" + key.replace("]", "]]") + "]")
                    .collect(java.util.stream.Collectors.joining(","));
            String quoted = "dbo.[" + table.replace("]", "]]") + "]";
            snapshot.put(table, jdbc.queryForObject("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',"
                    + "(SELECT * FROM " + quoted + " ORDER BY " + order + " FOR JSON PATH,INCLUDE_NULL_VALUES)),2)", String.class));
        }
        return snapshot;
    }

    @Test
    @org.junit.jupiter.api.Order(1)
    void migrateValueTypeWithoutChangingBusinessData() {
        var source = dataSource();
        var jdbc = new JdbcTemplate(source);
        assertEquals(database, jdbc.queryForObject("SELECT DB_NAME()", String.class));
        var before = businessSnapshot(jdbc);
        long beforeCount = jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.ServiceAnalyte", Long.class);
        var flyway = Flyway.configure().dataSource(source).defaultSchema("dbo")
                .locations("classpath:db/migration").target("24").cleanDisabled(true).load();
        var migrated = flyway.migrate();
        assertTrue(flyway.validateWithResult().validationSuccessful);
        assertEquals(0, flyway.migrate().migrationsExecuted);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version='24' AND success=1", Integer.class));
        assertEquals(beforeCount, jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.ServiceAnalyte", Long.class));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns c WHERE c.object_id=OBJECT_ID('dbo.ServiceAnalyte')
                    AND c.name='value_type' AND (c.is_nullable=1 OR c.default_object_id<>0)
                """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns c JOIN sys.types t ON t.user_type_id=c.user_type_id
                WHERE c.object_id=OBJECT_ID('dbo.ServiceAnalyte') AND c.name='value_type'
                    AND t.name='varchar' AND c.max_length=16 AND c.is_nullable=0
                """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID('dbo.ServiceAnalyte')
                    AND name='CK_ServiceAnalyte_value_type' AND is_disabled=0 AND is_not_trusted=0
                """, Integer.class));
        assertEquals(before, businessSnapshot(jdbc));
        System.out.printf("P27.b %s: V24 executed=%d; replay=0; business tables unchanged=%d%n",
                database, migrated.migrationsExecuted, before.size());
    }

    private int seed(Connection connection, String expectedDatabase) throws Exception {
        String sql = "DECLARE @ExpectedDatabase nvarchar(128)=?;\n"
                + Files.readString(Path.of("scripts/Seed-ServiceAnalytes.sql"));
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, expectedDatabase);
            boolean result = statement.execute();
            int inserted = -1;
            while (true) {
                if (result) {
                    try (var rows = statement.getResultSet()) {
                        while (rows.next()) inserted = rows.getInt("analytes_inserted");
                    }
                } else if (statement.getUpdateCount() == -1) break;
                result = statement.getMoreResults();
            }
            assertTrue(inserted >= 0, "Missing seed report");
            return inserted;
        }
    }

    private String analyteSnapshot(JdbcTemplate jdbc) {
        return jdbc.queryForObject("""
                SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',
                    (SELECT * FROM dbo.ServiceAnalyte ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)),2)
                """, String.class);
    }

    @Test
    @org.junit.jupiter.api.Order(2)
    void seedApprovedCatalogAndReplayWithoutChangingRows() throws Exception {
        var source = dataSource();
        var jdbc = new JdbcTemplate(source);
        var before = businessSnapshot(jdbc);
        int initialCount = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ServiceAnalyte", Integer.class);
        assertTrue(initialCount == 0 || initialCount == 72, "Review unexpected analyte rows before seeding");
        int firstInserted;
        try (var connection = source.getConnection()) {
            firstInserted = seed(connection, database);
            assertEquals(72 - initialCount, firstInserted);
            String saved = analyteSnapshot(jdbc);
            assertEquals(0, seed(connection, database));
            assertEquals(saved, analyteSnapshot(jdbc), "Replay changed IDs, versions or catalog data");
        }
        var expectedCounts = new LinkedHashMap<String, Integer>();
        for (String code : List.of("CLS-ACID-URIC", "CLS-ALT", "CLS-AST", "CLS-CHOLESTEROL", "CLS-CREATININE",
                "CLS-CRP", "CLS-FT4", "CLS-GGT", "CLS-GLUCOSE", "CLS-HBA1C", "CLS-HBSAG", "CLS-HDL-C",
                "CLS-LDL-C", "CLS-TRIGLYCERID", "CLS-TSH", "CLS-URE")) expectedCounts.put(code, 1);
        expectedCounts.putAll(Map.of("CLS-CTM", 23, "CLS-DIEN-GIAI", 3, "CLS-APTT", 2, "CLS-PT", 3,
                "CLS-MAU-LANG", 2, "CLS-PROTEIN-NIEU", 2, "CLS-NUOC-TIEU", 21));
        var actualCounts = new LinkedHashMap<String, Integer>();
        jdbc.query("""
                SELECT s.code,COUNT(*) AS total FROM dbo.ServiceAnalyte a JOIN dbo.Service s ON s.id=a.service_id
                GROUP BY s.code ORDER BY s.code
                """, rows -> { actualCounts.put(rows.getString("code"), rows.getInt("total")); });
        assertEquals(expectedCounts, actualCounts);
        assertEquals(55, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ServiceAnalyte WHERE is_active=1", Integer.class));
        assertEquals(17, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ServiceAnalyte WHERE is_active=0", Integer.class));
        assertEquals(52, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ServiceAnalyte WHERE value_type='NUMERIC'", Integer.class));
        assertEquals(20, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ServiceAnalyte WHERE value_type='TEXT'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ServiceAnalyte WHERE reference_text IS NOT NULL", Integer.class));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.ServiceAnalyte a JOIN dbo.Service s ON s.id=a.service_id
                WHERE s.service_type<>'CLS' OR s.result_type IS NULL OR s.result_type<>'LAB'
                """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.ServiceAnalyte a JOIN dbo.Service s ON s.id=a.service_id
                WHERE s.code='CLS-PROTEIN-NIEU' AND a.is_active=1
                """, Integer.class));
        assertEquals(before, businessSnapshot(jdbc));
        System.out.printf("P27.b %s: seed inserted=%d; replay=0; rows=72, active=55, inactive=17, references=0%n", database, firstInserted);
    }

    @Test
    @org.junit.jupiter.api.Order(3)
    void valueTypeAndUniqueConstraintsRejectInvalidRows() throws Exception {
        assertEquals("SuncareClinicMigrationTest", database, "Write probes run only on the test database");
        var source = dataSource();
        var jdbc = new JdbcTemplate(source);
        String before = analyteSnapshot(jdbc);
        for (String type : new String[]{null, "BOOLEAN", "numeric", "TEXT ", ""}) {
            try (var connection = source.getConnection()) {
                connection.setAutoCommit(false);
                try (var statement = connection.prepareStatement("""
                        INSERT dbo.ServiceAnalyte(service_id,code,name,value_type,sort_order,is_active)
                        SELECT id,'P27_TYPE_PROBE',N'P27 type probe',?,10,0 FROM dbo.Service WHERE code='CLS-URE'
                        """)) {
                    statement.setString(1, type);
                    assertThrows(SQLException.class, statement::executeUpdate, "Accepted invalid type: " + type);
                } finally { connection.rollback(); }
            }
        }
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                assertEquals(1, statement.executeUpdate("""
                        INSERT dbo.ServiceAnalyte(service_id,code,name,value_type,sort_order,is_active)
                        SELECT id,'P27_CODE_PROBE',N'P27 numeric probe','NUMERIC',10,0 FROM dbo.Service WHERE code='CLS-URE'
                        """));
                assertEquals(1, statement.executeUpdate("""
                        INSERT dbo.ServiceAnalyte(service_id,code,name,value_type,sort_order,is_active)
                        SELECT id,'P27_CODE_PROBE',N'P27 text probe','TEXT',10,0 FROM dbo.Service WHERE code='CLS-ALT'
                        """));
                assertThrows(SQLException.class, () -> statement.executeUpdate("""
                        INSERT dbo.ServiceAnalyte(service_id,code,name,value_type,sort_order,is_active)
                        SELECT id,'P27_CODE_PROBE',N'P27 duplicate probe','TEXT',20,0 FROM dbo.Service WHERE code='CLS-URE'
                        """));
            } finally { connection.rollback(); }
        }
        assertEquals(before, analyteSnapshot(jdbc));
    }

    @Test
    @org.junit.jupiter.api.Order(4)
    void seedRejectsWrongDatabaseDefinitionAndServiceAndRollsBackInsertFailure() throws Exception {
        assertEquals("SuncareClinicMigrationTest", database, "Failure probes run only on the test database");
        var source = dataSource();
        var jdbc = new JdbcTemplate(source);
        assertEquals(72, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ServiceAnalyte", Integer.class));
        var businessBefore = businessSnapshot(jdbc);
        String before = analyteSnapshot(jdbc);
        try (var connection = source.getConnection()) {
            assertEquals(52710, assertThrows(SQLException.class, () -> seed(connection, "SuncareClinic")).getErrorCode());
        }
        for (String modification : List.of(
                "UPDATE dbo.ServiceAnalyte SET name=N'P27 conflicting definition' WHERE code='URATE'",
                "UPDATE dbo.Service SET result_type='IMAGING' WHERE code='CLS-URE'")) {
            try (var connection = source.getConnection()) {
                connection.setAutoCommit(false);
                try (var statement = connection.createStatement()) {
                    assertEquals(1, statement.executeUpdate(modification));
                    int expectedError = modification.contains("conflicting") ? 52715 : 52714;
                    assertEquals(expectedError, assertThrows(SQLException.class, () -> seed(connection, database)).getErrorCode());
                } finally { connection.rollback(); }
            }
        }
        try (var connection = source.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                assertEquals(1, statement.executeUpdate("DELETE dbo.ServiceAnalyte WHERE code='URATE'"));
                statement.execute("""
                        CREATE TRIGGER dbo.P27bAnalyteRollbackProbe ON dbo.ServiceAnalyte AFTER INSERT
                        AS THROW 52799, 'P27 seed rollback probe', 1;
                        """);
                assertEquals(52799, assertThrows(SQLException.class, () -> seed(connection, database)).getErrorCode());
            } finally { connection.rollback(); }
        }
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM sys.triggers WHERE name='P27bAnalyteRollbackProbe'", Integer.class));
        assertEquals(before, analyteSnapshot(jdbc));
        assertEquals(businessBefore, businessSnapshot(jdbc));
    }

    @Test
    @org.junit.jupiter.api.Order(5)
    void concurrentSeedReplaysUseIndependentSessionsWithoutChangingRows() throws Exception {
        assertEquals("SuncareClinicMigrationTest", database);
        var source = dataSource();
        var jdbc = new JdbcTemplate(source);
        String before = analyteSnapshot(jdbc);
        var sessions = java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.Callable<Integer> replay = () -> {
            try (var connection = source.getConnection(); var statement = connection.createStatement()) {
                try (var rows = statement.executeQuery("SELECT @@SPID")) { rows.next(); sessions.add(rows.getInt(1)); }
                barrier.await(15, java.util.concurrent.TimeUnit.SECONDS);
                return seed(connection, database);
            }
        };
        try {
            var first = pool.submit(replay);
            var second = pool.submit(replay);
            assertEquals(0, first.get(45, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(0, second.get(45, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, sessions.size());
        } finally { pool.shutdownNow(); }
        assertEquals(before, analyteSnapshot(jdbc));
    }
}
