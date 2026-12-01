package com.suncare.clinic.modules.appointment;

import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfSystemProperty(named="suncare.browser",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false","suncare.clinical.expiry-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic","suncare.billing.facility-address=P20 fictional address"})
class CashRefundBrowserIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    private long encounter,actor;
    private Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object...args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types); m.setAccessible(true); return m.invoke(this,args);
    }
    @AfterEach void cleanupRefund() {
        if(encounter==0) return;
        db.update("DELETE dbo.CommandReceipt WHERE command_type IN ('CASH_REFUND_START','CASH_REFUND_RECORD') AND account_id=?",actor);
        db.update("DELETE dbo.AuditEvent WHERE entity_type IN ('Refund','RefundRequest') AND actor_id=?",actor);
        db.update("DELETE f FROM dbo.Refund f JOIN dbo.RefundRequest rr ON rr.id=f.request_id JOIN dbo.Payment p ON p.id=rr.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=?",encounter);
        db.update("DELETE rr FROM dbo.RefundRequest rr JOIN dbo.Payment p ON p.id=rr.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=?",encounter);
    }
    @Test void refundCashBrowser() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long[] orders=(long[])fixture("labSetup",new Class<?>[]{boolean.class},true);
        long order=orders[0];
        encounter=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,order);
        actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorTwoId"));
        String version=db.queryForObject("SELECT version FROM dbo.ClinicalOrder WHERE id=?",(rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),order);
        ((MockMvc)field("mvc")).perform(post("/api/doctor/encounters/"+encounter+"/clinical-orders/"+order+"/cancel")
                .header("Authorization","Bearer "+field("doctorToken")).header("Idempotency-Key",field("prefix")+"-browser-cancel")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("version",version,
                        "reason","CLINICAL_DECISION","note","P30 fictional browser cancellation")))).andExpect(status().isOk());
        long request=db.queryForObject("SELECT rr.id FROM dbo.RefundRequest rr JOIN dbo.PaymentAllocation a ON a.id=rr.allocation_id JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id WHERE l.order_id=?",Long.class,order);
        var config=new HashMap<String,Object>();
        config.put("requestId",request); config.put("actorId",actor); config.put("token",field("doctorTwoToken"));
        config.put("code",db.queryForObject("SELECT code FROM dbo.RefundRequest WHERE id=?",String.class,request));
        config.put("url","http://127.0.0.1:5178"); config.put("output",Path.of("target").toAbsolutePath().toString());
        var process=new ProcessBuilder("node",Path.of("../frontend/tests/cash-refund.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("REFUND_FIXTURE",json.writeValueAsString(config));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/p30c-browser-node.log").toFile());
        var running=process.start(); boolean done=running.waitFor(300,TimeUnit.SECONDS); if(!done) running.destroyForcibly();
        assertTrue(done,"Browser timed out"); assertEquals(0,running.exitValue(),"See target/p30c-browser-node.log");
        assertEquals("COMPLETED",db.queryForObject("SELECT status FROM dbo.RefundRequest WHERE id=?",String.class,request));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.Refund WHERE request_id=?",Integer.class,request));
        assertEquals(150000,db.queryForObject("SELECT SUM(amount) FROM dbo.Refund WHERE request_id=?",Integer.class,request));
        assertEquals("IN_PROGRESS",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
        assertEquals("CANCELLED",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
    }
}
