package com.suncare.clinic.modules.clinical;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit, deliberate migration only. No Spring server, clean, repair or reset. */
class SqlClinicalImageMigrationIT {
    @Test
    void applyAndVerifyV25() {
        String database=System.getProperty("suncare.images.database","SuncareClinicMigrationTest");
        assertTrue(List.of("SuncareClinicMigrationTest","SuncareClinic").contains(database));
        var source=new DriverManagerDataSource("jdbc:sqlserver://127.0.0.1:1433;databaseName="+database+";integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true");
        var jdbc=new JdbcTemplate(source);
        assertEquals(database,jdbc.queryForObject("SELECT DB_NAME()",String.class));
        var before=snapshot(jdbc);
        int legacy=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.FileObject WHERE cloudinary_public_id IS NOT NULL AND url IS NOT NULL",Integer.class);
        var flyway=Flyway.configure().dataSource(source).defaultSchema("dbo").locations("classpath:db/migration").target("25").cleanDisabled(true).load();
        var applied=flyway.migrate();
        assertTrue(flyway.validateWithResult().validationSuccessful);
        assertEquals("25",flyway.info().current().getVersion().toString());
        assertEquals(0,flyway.migrate().migrationsExecuted);
        assertEquals(1516968922,jdbc.queryForObject("SELECT checksum FROM dbo.flyway_schema_history WHERE version='24' AND success=1",Integer.class));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM sys.columns c JOIN sys.types t ON t.user_type_id=c.user_type_id WHERE c.object_id=OBJECT_ID('dbo.FileObject') AND c.name='binary_data' AND t.name='varbinary' AND c.max_length=-1 AND c.is_nullable=1",Integer.class));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID('dbo.FileObject') AND name='CK_FileObject_storage' AND is_disabled=0 AND is_not_trusted=0",Integer.class));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM sys.indexes WHERE object_id=OBJECT_ID('dbo.FileObject') AND name='UX_FileObject_cloudinary_public_id' AND is_unique=1 AND has_filter=1",Integer.class));
        assertEquals(legacy,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.FileObject WHERE cloudinary_public_id IS NOT NULL AND url IS NOT NULL AND binary_data IS NULL",Integer.class));
        assertEquals(before,snapshot(jdbc));
        System.out.printf("P40.a %s V25 applied=%d; validate/replay/schema PASS; business snapshots unchanged%n",database,applied.migrationsExecuted);
    }
    private Map<String,String> snapshot(JdbcTemplate jdbc) {
        var result=new LinkedHashMap<String,String>();
        for(String table:jdbc.queryForList("SELECT name FROM sys.tables WHERE SCHEMA_NAME(schema_id)='dbo' AND name NOT IN ('flyway_schema_history','FileObject') ORDER BY name",String.class)) {
            var keys=jdbc.queryForList("SELECT c.name FROM sys.indexes i JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE i.object_id=OBJECT_ID(?) AND i.is_primary_key=1 ORDER BY k.key_ordinal",String.class,"dbo."+table);
            String order=keys.stream().map(name->"["+name.replace("]","]]")+"]").collect(java.util.stream.Collectors.joining(","));
            result.put(table,jdbc.queryForObject("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo.["+table.replace("]","]]")+"] ORDER BY "+order+" FOR JSON PATH,INCLUDE_NULL_VALUES)),2)",String.class));
        }
        return result;
    }
}
