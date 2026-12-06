package com.suncare.clinic.modules.scheduling;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

/** Explicit browser IT; always uses a dedicated runtime configured for the test database. */
@SpringBootTest
@ActiveProfiles("migrationtest")
class SchedulingWorkspaceBrowserIT {
    @Autowired private ApplicationContext context;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;

    @Test
    void calendarDraftCrudBatchPublicationAndResponsiveAgainstRealApi() throws Exception {
        runBrowser(false);
    }

    @Test
    void laboratoryMultipleStaffWithoutRoomLimit() throws Exception {
        runBrowser(true);
    }

    private void runBrowser(boolean laboratory) throws Exception {
        assertEquals("SuncareClinicMigrationTest",jdbc.queryForObject("SELECT DB_NAME()",String.class));
        assertEquals("29",jdbc.queryForObject("SELECT TOP 1 version FROM dbo.flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC",String.class));
        var fixture=new WorkSchedulePublishIT();
        context.getAutowireCapableBeanFactory().autowireBean(fixture);
        Path output=Path.of("target/p14e-browser").toAbsolutePath();
        Files.createDirectories(output);
        Process browser=null;
        try {
            fixture.setUp();
            if(laboratory) fixture.laboratoryBrowserFixture();
            var data=new HashMap<>(fixture.browserFixture());
            data.put("laboratory",laboratory);
            data.put("url","http://127.0.0.1:15173");
            data.put("output",output.toString());
            var builder=new ProcessBuilder("node",Path.of("../frontend/tests/scheduling-workspace.cjs").toAbsolutePath().toString());
            builder.environment().put("P14E_FIXTURE",json.writeValueAsString(data));
            builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test.js").toAbsolutePath().toString());
            builder.redirectErrorStream(true).redirectOutput(Path.of("target/p14e-browser-"+(laboratory?"lab":"onsite")+".log").toFile());
            browser=builder.start();
            assertTrue(browser.waitFor(240,TimeUnit.SECONDS),"Browser timeout: target/p14e-browser.log");
            assertEquals(0,browser.exitValue(),"Browser failed: target/p14e-browser.log");
        } finally {
            if(browser!=null && browser.isAlive()) { browser.destroyForcibly(); browser.waitFor(20,TimeUnit.SECONDS); }
            fixture.cleanUp();
        }
    }
}
