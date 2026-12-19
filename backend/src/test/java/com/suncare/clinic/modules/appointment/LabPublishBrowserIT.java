package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="suncare.browser",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic","suncare.billing.facility-address=P20 fictional address"})
class LabPublishBrowserIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate publishJdbc;
    @Autowired private ObjectMapper publishJson;
    private Object field(String name) throws Exception { var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name);f.setAccessible(true);return f.get(this); }
    @Test void publishLabBrowser() throws Exception { run("LAB"); }
    @Test void publishImagingBrowser() throws Exception { run("IMAGING"); }
    private void run(String type) throws Exception {
        assertEquals("SuncareClinicMigrationTest",publishJdbc.queryForObject("SELECT DB_NAME()",String.class));
        var setup=OnsiteAppointmentBookingIT.class.getDeclaredMethod("resultSetup");setup.setAccessible(true);long id=(long)setup.invoke(this);
        String moneyBefore=financialState(id);
        String deadlineBefore=publishJdbc.queryForObject("SELECT (SELECT fully_paid_at,validity_days,expires_at FROM dbo.ClinicalOrder WHERE id=? FOR JSON PATH)",String.class,id);
        if(type.equals("IMAGING")) publishJdbc.update("UPDATE dbo.Service SET result_type='IMAGING' WHERE id=(SELECT service_id FROM dbo.ClinicalOrder WHERE id=?)",id);
        var image=new BufferedImage(320,180,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
        g.setColor(new java.awt.Color(255,253,248));g.fillRect(0,0,320,180);g.setColor(new java.awt.Color(244,185,66));g.fillOval(30,30,80,80);
        g.setColor(new java.awt.Color(38,52,44));g.drawString("P27.f DEMO",140,80);g.dispose();ImageIO.write(image,"png",Path.of("target/p27f-demo.png").toFile());
        var process=new ProcessBuilder("node",Path.of("../frontend/tests/lab-publish.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("PUBLISH_FIXTURE",publishJson.writeValueAsString(Map.of("token",field("doctorToken"),"otherToken",field("doctorTwoToken"),"patientToken",field("patientOneToken"),"orderId",id,"roomId",field("labRoom"),"type",type,"url","http://127.0.0.1:5178","output",Path.of("target").toAbsolutePath().toString())));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/p27f-browser-"+type+".log").toFile());
        var running=process.start();boolean done=running.waitFor(300,TimeUnit.SECONDS);if(!done)running.destroyForcibly();
        assertTrue(done,"Browser timed out");assertEquals(0,running.exitValue(),"See target/p27f-browser-"+type+".log");
        assertEquals("COMPLETED",publishJdbc.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,id));
        assertEquals("PUBLISHED",publishJdbc.queryForObject("SELECT status FROM dbo.ResultVersion WHERE order_id=?",String.class,id));
        assertEquals("DONE",publishJdbc.queryForObject("SELECT status FROM dbo.ClinicalQueueEntry WHERE order_id=?",String.class,id));
        assertEquals("IN_PROGRESS",publishJdbc.queryForObject("SELECT e.status FROM dbo.Encounter e JOIN dbo.ClinicalOrder o ON o.encounter_id=e.id WHERE o.id=?",String.class,id));
        assertEquals(1,publishJdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id=? AND to_status='COMPLETED'",Integer.class,id));
        assertEquals(moneyBefore,financialState(id));
        assertEquals(deadlineBefore,publishJdbc.queryForObject("SELECT (SELECT fully_paid_at,validity_days,expires_at FROM dbo.ClinicalOrder WHERE id=? FOR JSON PATH)",String.class,id));
        assertEquals(1,publishJdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultVersion WHERE order_id=? AND confirmed_by IS NOT NULL AND confirmed_at IS NOT NULL AND published_by IS NOT NULL AND published_at IS NOT NULL",Integer.class,id));
    }

    private String financialState(long orderId) {
        return publishJdbc.queryForObject("""
                SELECT (SELECT
                  (SELECT i.* FROM dbo.Invoice i WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY i.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS invoices,
                  (SELECT l.* FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY l.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS lines,
                  (SELECT p.* FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY p.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS payments,
                  (SELECT a.* FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY a.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS allocations
                FOR JSON PATH,WITHOUT_ARRAY_WRAPPER)
                """,String.class,orderId,orderId,orderId,orderId);
    }
}
