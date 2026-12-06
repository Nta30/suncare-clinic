package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Optional browser checks sharing the existing SQL test fixtures and cleanup. */
@EnabledIfSystemProperty(named = "suncare.browser", matches = "true")
@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "server.port=8081", "spring.flyway.enabled=false", "suncare.clinical.carryover-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic", "suncare.billing.facility-address=P20 fictional address"
})
class LabResultBrowserIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate browserJdbc;
    @Autowired private ObjectMapper browserJson;

    private Object fixture(String name) throws Exception {
        var method = OnsiteAppointmentBookingIT.class.getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(this);
    }

    private Object field(String name) throws Exception {
        var field = OnsiteAppointmentBookingIT.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(this);
    }

    @Test
    void browserLab() throws Exception { checkBrowser("LAB"); }

    @Test
    void browserImaging() throws Exception { checkBrowser("IMAGING"); }

    private void checkBrowser(String type) throws Exception {
        assertEquals("SuncareClinicMigrationTest", browserJdbc.queryForObject("SELECT DB_NAME()", String.class));
        long orderId = (long) fixture("resultSetup");
        String paymentBefore = paymentState(orderId);
        String deadlineBefore = browserJdbc.queryForObject("SELECT (SELECT fully_paid_at,validity_days,expires_at FROM dbo.ClinicalOrder WHERE id=? FOR JSON PATH)", String.class, orderId);
        if (type.equals("IMAGING")) browserJdbc.update("UPDATE dbo.Service SET result_type='IMAGING' WHERE id=(SELECT service_id FROM dbo.ClinicalOrder WHERE id=?)", orderId);
        var process = new ProcessBuilder("node", Path.of("../frontend/tests/lab-results.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST", Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("LAB_FIXTURE", browserJson.writeValueAsString(Map.of(
                "token", field("doctorToken"), "orderId", orderId, "roomId", field("labRoom"), "type", type,
                "url", "http://127.0.0.1:5178", "output", Path.of("target").toAbsolutePath().toString())));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/p27d-browser-" + type + ".log").toFile());
        var running = process.start();
        boolean finished = running.waitFor(180, TimeUnit.SECONDS);
        if (!finished) running.destroyForcibly();
        assertTrue(finished, "Browser timed out; see target/p27d-browser-" + type + ".log");
        assertEquals(0, running.exitValue(), "Browser failure; see target/p27d-browser-" + type + ".log");
        assertEquals(1, browserJdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultVersion WHERE order_id=?", Integer.class, orderId));
        assertEquals("DRAFT", browserJdbc.queryForObject("SELECT status FROM dbo.ResultVersion WHERE order_id=?", String.class, orderId));
        assertEquals("IN_PROGRESS", browserJdbc.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?", String.class, orderId));
        assertEquals("STARTED", browserJdbc.queryForObject("SELECT status FROM dbo.ClinicalQueueEntry WHERE order_id=?", String.class, orderId));
        assertEquals(0, browserJdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultAttachment a JOIN dbo.ResultVersion r ON r.id=a.result_version_id WHERE r.order_id=?", Integer.class, orderId));
        assertEquals(paymentBefore, paymentState(orderId));
        assertEquals(deadlineBefore, browserJdbc.queryForObject("SELECT (SELECT fully_paid_at,validity_days,expires_at FROM dbo.ClinicalOrder WHERE id=? FOR JSON PATH)", String.class, orderId));
    }

    private String paymentState(long orderId) {
        return browserJdbc.queryForObject("""
                SELECT (SELECT
                  (SELECT i.* FROM dbo.Invoice i WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY i.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS invoices,
                  (SELECT l.* FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY l.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS lines,
                  (SELECT p.* FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY p.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS payments,
                  (SELECT a.* FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY a.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS allocations
                FOR JSON PATH,WITHOUT_ARRAY_WRAPPER)
                """, String.class, orderId, orderId, orderId, orderId);
    }
}
