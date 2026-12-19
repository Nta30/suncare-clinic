package com.suncare.clinic.modules.scheduling;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Explicit V29 migration on the fixed test database only; no server, repair or clean. */
class StaffSchedulingMigrationIT {
    @Test
    void migrateValidateReplayAndVerifyConstraintsWithoutChangingLegacyData() {
        var source = new DriverManagerDataSource("jdbc:sqlserver://127.0.0.1:1433;databaseName=SuncareClinicMigrationTest;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true");
        var jdbc = new JdbcTemplate(source);
        assertEquals("SuncareClinicMigrationTest", jdbc.queryForObject("SELECT DB_NAME()", String.class));
        var columns = new LinkedHashMap<String, List<String>>();
        for (String table : jdbc.queryForList("SELECT name FROM sys.tables WHERE SCHEMA_NAME(schema_id)='dbo' AND name<>'flyway_schema_history' ORDER BY name", String.class)) {
            columns.put(table, jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(?) AND name NOT IN ('max_concurrent_staff','cancelled_at','cancelled_by','cancel_reason','replaces_assignment_id') AND NOT (OBJECT_NAME(object_id)='WorkAssignment' AND name='status') ORDER BY column_id", String.class, "dbo." + table));
        }
        // Keep all pre-existing columns, including rowversion and historic payment evidence.
        // Existing cancellation columns in other modules must not be excluded.
        for (String table : columns.keySet()) {
            if (!List.of("Room", "WorkSchedule", "WorkAssignment").contains(table)) {
                columns.put(table, jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(?) ORDER BY column_id", String.class, "dbo." + table));
            }
        }
        var before = snapshot(jdbc, columns);
        var history = jdbc.queryForList("SELECT installed_rank,version,checksum,success FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=28 ORDER BY installed_rank");
        assertEquals(28, history.size());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=0 OR TRY_CONVERT(int,version)>29", Integer.class));
        var flyway = Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .target("29").cleanDisabled(true).baselineOnMigrate(false).validateOnMigrate(true).load();
        // migrate validates applied checksums while allowing the new pending V29.
        // Standalone validate rejects pending migrations in this Flyway version.
        var migrated = flyway.migrate();
        assertTrue(migrated.migrationsExecuted == 0 || migrated.migrationsExecuted == 1);
        flyway.validate();
        assertEquals("29", flyway.info().current().getVersion().toString());
        assertEquals(0, flyway.migrate().migrationsExecuted);
        assertEquals(history, jdbc.queryForList("SELECT installed_rank,version,checksum,success FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=28 ORDER BY installed_rank"));
        assertEquals(before, snapshot(jdbc, columns), "All legacy values and rowversions must remain unchanged");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Room WHERE max_concurrent_staff IS NOT NULL", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE status<>'ACTIVE' OR replaces_assignment_id IS NOT NULL OR cancelled_at IS NOT NULL OR cancelled_by IS NOT NULL OR cancel_reason IS NOT NULL", Integer.class));
        assertEquals(6, jdbc.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE name IN ('CK_Room_max_concurrent_staff','CK_WorkSchedule_status','CK_WorkSchedule_cancellation','CK_WorkAssignment_status','CK_WorkAssignment_cancellation','CK_WorkAssignment_not_self_replacement') AND is_disabled=0 AND is_not_trusted=0", Integer.class));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE name IN ('FK_WorkSchedule_cancelled_by','FK_WorkAssignment_cancelled_by','FK_WorkAssignment_replaces') AND is_disabled=0 AND is_not_trusted=0 AND delete_referential_action=0", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM sys.indexes WHERE object_id=OBJECT_ID('dbo.WorkAssignment') AND name='UX_WorkAssignment_replaces' AND is_unique=1 AND has_filter=1", Integer.class));

        var tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        long consultation = jdbc.queryForObject("SELECT TOP(1) id FROM dbo.Room WHERE room_type='CONSULTATION'", Long.class);
        long lab = jdbc.queryForObject("SELECT TOP(1) id FROM dbo.Room WHERE room_type='LAB'", Long.class);
        long actor = jdbc.queryForObject("SELECT TOP(1) id FROM dbo.Account ORDER BY id", Long.class);
        long assignment = jdbc.queryForObject("SELECT TOP(1) id FROM dbo.WorkAssignment ORDER BY id", Long.class);
        for (String sql : List.of(
                "UPDATE dbo.Room SET max_concurrent_staff=0 WHERE id=" + lab,
                "UPDATE dbo.Room SET max_concurrent_staff=-1 WHERE id=" + lab,
                "UPDATE dbo.Room SET max_concurrent_staff=2 WHERE id=" + consultation,
                "UPDATE dbo.WorkSchedule SET status='INVALID' WHERE id=(SELECT schedule_id FROM dbo.WorkAssignment WHERE id=" + assignment + ")",
                "UPDATE dbo.WorkSchedule SET status='CANCELLED' WHERE id=(SELECT schedule_id FROM dbo.WorkAssignment WHERE id=" + assignment + ")",
                "UPDATE dbo.WorkAssignment SET status='INVALID' WHERE id=" + assignment,
                "UPDATE dbo.WorkAssignment SET status='CANCELLED' WHERE id=" + assignment,
                "UPDATE dbo.WorkAssignment SET replaces_assignment_id=id WHERE id=" + assignment,
                "UPDATE dbo.WorkAssignment SET replaces_assignment_id=-1 WHERE id=" + assignment)) {
            assertThrows(DataIntegrityViolationException.class, () -> tx.executeWithoutResult(status -> {
                status.setRollbackOnly();
                jdbc.update(sql);
            }), sql);
        }
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.update("UPDATE dbo.Room SET max_concurrent_staff=1 WHERE id=?", consultation);
            jdbc.update("UPDATE dbo.Room SET max_concurrent_staff=3 WHERE id=?", lab);
            long schedule = jdbc.queryForObject("INSERT INTO dbo.WorkSchedule(department_id,period_start,period_end,status) OUTPUT INSERTED.id SELECT TOP(1) department_id,'2000-01-01','2000-01-02','DRAFT' FROM dbo.WorkSchedule", Long.class);
            assertEquals(1, jdbc.update("UPDATE dbo.WorkSchedule SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancelled_by=?,cancel_reason=N'Schema test' WHERE id=?", actor, schedule));
            long successor = copyAssignment(jdbc, assignment, null);
            jdbc.update("UPDATE dbo.WorkAssignment SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancelled_by=?,cancel_reason=N'Replacement test' WHERE id=?", actor, assignment);
            assertEquals(1, jdbc.update("UPDATE dbo.WorkAssignment SET replaces_assignment_id=? WHERE id=?", assignment, successor));
            assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM dbo.WorkAssignment WHERE id=?", String.class, assignment));
        });
        assertThrows(DataIntegrityViolationException.class, () -> tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            copyAssignment(jdbc, assignment, assignment);
            copyAssignment(jdbc, assignment, assignment);
        }), "One predecessor cannot have two successors");
        assertThrows(DataIntegrityViolationException.class, () -> tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long other = jdbc.queryForObject("INSERT INTO dbo.WorkSchedule(department_id,period_start,period_end,status) OUTPUT INSERTED.id SELECT TOP(1) department_id,period_start,period_end,'DRAFT' FROM dbo.WorkSchedule", Long.class);
            long successor = copyAssignment(jdbc, assignment, null);
            jdbc.update("UPDATE dbo.WorkAssignment SET schedule_id=?,replaces_assignment_id=? WHERE id=?", other, assignment, successor);
        }), "Replacement must belong to the same schedule");
        assertEquals(before, snapshot(jdbc, columns), "Constraint fixtures must roll back");
        System.out.printf("P14.c.1 V29 applied=%d; validate/replay/legacy hashes/constraints/rollback PASS (%d business tables)%n", migrated.migrationsExecuted, before.size());
    }

    private long copyAssignment(JdbcTemplate jdbc, long id, Long predecessor) {
        return jdbc.queryForObject("""
                INSERT INTO dbo.WorkAssignment(schedule_id,staff_id,room_id,specialty_id,work_date,shift_id,mode,starts_at,ends_at,capacity,replaces_assignment_id)
                OUTPUT INSERTED.id
                SELECT schedule_id,staff_id,room_id,specialty_id,work_date,shift_id,mode,starts_at,ends_at,capacity,?
                FROM dbo.WorkAssignment WHERE id=?
                """, Long.class, predecessor, id);
    }

    private Map<String, String> snapshot(JdbcTemplate jdbc, Map<String, List<String>> columns) {
        var result = new LinkedHashMap<String, String>();
        columns.forEach((table, names) -> {
            var keys = jdbc.queryForList("SELECT c.name FROM sys.indexes i JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE i.object_id=OBJECT_ID(?) AND i.is_primary_key=1 ORDER BY k.key_ordinal", String.class, "dbo." + table);
            String selection = names.stream().map(this::quote).collect(Collectors.joining(","));
            String order = keys.stream().map(this::quote).collect(Collectors.joining(","));
            result.put(table, jdbc.queryForObject("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT " + selection + " FROM dbo." + quote(table) + " ORDER BY " + order + " FOR JSON PATH,INCLUDE_NULL_VALUES)),2)", String.class));
        });
        return result;
    }

    private String quote(String name) {
        return "[" + name.replace("]", "]]") + "]";
    }
}
