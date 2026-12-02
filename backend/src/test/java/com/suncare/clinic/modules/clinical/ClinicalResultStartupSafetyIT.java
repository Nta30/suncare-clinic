package com.suncare.clinic.modules.clinical;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

/** Check the real main-profile defaults, while forcing every database URL to the test DB. */
@SpringBootTest(properties = {
        "suncare.clinical.carryover-enabled=false",
        "spring.datasource.url=jdbc:sqlserver://127.0.0.1:1433;databaseName=SuncareClinicMigrationTest;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true",
        "spring.flyway.url=jdbc:sqlserver://127.0.0.1:1433;databaseName=SuncareClinicMigrationTest;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true"
})
@ActiveProfiles("migrationmain")
class ClinicalResultStartupSafetyIT {
    @Autowired private ApplicationContext context;
    @Autowired private Environment environment;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void mainProfileDoesNotCreateFlywayOrRunMigrations() {
        assertEquals("false", environment.getProperty("spring.flyway.enabled"));
        assertTrue(context.getBeansOfType(Flyway.class).isEmpty());
        assertEquals("SuncareClinicMigrationTest", jdbc.queryForObject("SELECT DB_NAME()", String.class));
        assertEquals(1516968922, jdbc.queryForObject(
                "SELECT checksum FROM dbo.flyway_schema_history WHERE version='24' AND success=1", Integer.class));
    }
}
