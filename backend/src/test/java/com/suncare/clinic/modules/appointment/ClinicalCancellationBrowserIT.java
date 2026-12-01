package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="suncare.browser",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false","suncare.clinical.expiry-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic","suncare.billing.facility-address=P20 fictional address"})
class ClinicalCancellationBrowserIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    private long encounter;
    private Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object...args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types); m.setAccessible(true); return m.invoke(this,args);
    }
    @AfterEach void cleanCancellation() {
        if(encounter!=0) db.update("""
                DELETE dbo.RefundRequest WHERE allocation_id IN (SELECT a.id FROM dbo.PaymentAllocation a
                JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?)
                """,encounter);
    }
    @Test void cancelPaidBrowser() throws Exception { runBrowser(true); }
    @Test void cancelUnpaidBrowser() throws Exception { runBrowser(false); }
    private void runBrowser(boolean paid) throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long[] orders=(long[])fixture("labSetup",new Class<?>[]{boolean.class},paid);
        long order=orders[0];
        encounter=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,order);
        String snapshot=db.queryForObject("SELECT (SELECT * FROM dbo.EncounterHistorySnapshot WHERE encounter_id=? FOR JSON PATH)",String.class,encounter);
        var config=new HashMap<String,Object>();
        config.put("paid",paid); config.put("orderId",order); config.put("otherOrderId",orders[1]); config.put("encounterId",encounter);
        config.put("orderCode",db.queryForObject("SELECT code FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
        config.put("otherCode",db.queryForObject("SELECT code FROM dbo.ClinicalOrder WHERE id=?",String.class,orders[1]));
        config.put("code",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,encounter));
        config.put("date",db.queryForObject("SELECT CONVERT(varchar(10),wa.work_date,23) FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id JOIN dbo.WorkAssignment wa ON wa.id=a.onsite_assignment_id WHERE e.id=?",String.class,encounter));
        config.put("actorId",fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId")));
        config.put("token",field("doctorToken")); config.put("otherToken",field("doctorTwoToken")); config.put("roomId",field("labRoom"));
        config.put("url","http://127.0.0.1:5178"); config.put("output",Path.of("target").toAbsolutePath().toString());
        var process=new ProcessBuilder("node",Path.of("../frontend/tests/clinical-cancellation.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("CANCELLATION_FIXTURE",json.writeValueAsString(config));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/p29c-browser-"+paid+".log").toFile());
        var running=process.start(); boolean done=running.waitFor(300,TimeUnit.SECONDS); if(!done) running.destroyForcibly();
        assertTrue(done,"Browser timed out"); assertEquals(0,running.exitValue(),"See target/p29c-browser-"+paid+".log");
        assertEquals("CANCELLED",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
        assertEquals("IN_PROGRESS",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
        assertEquals(snapshot,db.queryForObject("SELECT (SELECT * FROM dbo.EncounterHistorySnapshot WHERE encounter_id=? FOR JSON PATH)",String.class,encounter));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id=? AND to_status='CANCELLED'",Integer.class,order));
        assertEquals(paid?1:0,db.queryForObject("SELECT COUNT(*) FROM dbo.RefundRequest rr JOIN dbo.PaymentAllocation a ON a.id=rr.allocation_id JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id WHERE l.order_id=?",Integer.class,order));
        assertEquals(150000,db.queryForObject("SELECT amount FROM dbo.InvoiceLine WHERE order_id=?",Integer.class,order));
    }
}
