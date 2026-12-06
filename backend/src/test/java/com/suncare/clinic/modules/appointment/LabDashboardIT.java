package com.suncare.clinic.modules.appointment;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","spring.sql.init.mode=never","suncare.bootstrap.admin.enabled=false",
        "suncare.clinical.carryover-enabled=false","suncare.clinical.expiry-enabled=false"})
class LabDashboardIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    private Object field(String name) throws Exception { var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name);f.setAccessible(true);return f.get(this); }
    private Object fixture(String name,Class<?>[] types,Object... args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(this,args);
    }
    private MockMvc client() throws Exception { return (MockMvc)field("mvc"); }
    private String token() throws Exception { return (String)field("doctorToken"); }
    private JsonNode read(String token) throws Exception {
        return mapper.readTree(client().perform(get("/api/lab/dashboard").header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    private long setup() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        return (long)fixture("resultSetup",new Class<?>[0]);
    }
    private String version(String table,long id) { return db.queryForObject("SELECT version FROM dbo."+table+" WHERE id=?",(rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),id); }
    private JsonNode draft(long id) throws Exception {
        long analyte=(long)fixture("resultAnalyte",new Class<?>[]{long.class,String.class},id,"N");
        var body=fixture("resultBody",new Class<?>[]{long.class,String.class,List.class},id,null,List.of(Map.of("analyteId",analyte,"numericValue",12.5)));
        return ((JsonNode)fixture("resultSave",new Class<?>[]{long.class,String.class,Object.class},id,"dashDraft",body)).get("result");
    }
    private void transition(long order,long result,String action) throws Exception {
        client().perform(post("/api/lab/orders/"+order+"/results/"+result+"/"+action).header("Authorization","Bearer "+token())
                .header("Idempotency-Key",field("prefix")+action).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("roomId",field("labRoom"),"orderVersion",version("ClinicalOrder",order),"version",version("ResultVersion",result)))))
                .andExpect(status().isOk());
    }
    @Test void realLifecycleAndSqlCountsRemainDistinctAndOwned() throws Exception {
        long order=setup();var data=read(token());
        assertEquals(1,data.get("readyCount").asLong());assertEquals(1,data.get("inProgressCount").asLong());
        assertEquals(1,data.get("pendingResultCount").asLong());assertEquals(1,data.get("acceptedPatientsToday").asLong());
        assertEquals(0,data.get("completedToday").asLong());assertEquals(1,data.get("shifts").size());
        long other=data.get("ready").get(0).get("id").asLong();
        client().perform(post("/api/lab/orders/"+other+"/accept").header("Authorization","Bearer "+token())
                .header("Idempotency-Key",field("prefix")+"dashAccept").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("roomId",field("labRoom"),"version",version("ClinicalOrder",other),"patientPresent",true))))
                .andExpect(status().isOk());
        data=read(token());assertEquals(0,data.get("readyCount").asLong());assertEquals(1,data.get("acceptedCount").asLong());
        assertEquals(1,data.get("acceptedPatientsToday").asLong());
        long actor=(long)field("doctorOneId");
        assertEquals(db.queryForObject("SELECT COUNT(DISTINCT ap.patient_id) FROM dbo.ClinicalQueueEntry q JOIN dbo.ClinicalOrder o ON o.id=q.order_id JOIN dbo.Encounter e ON e.id=o.encounter_id JOIN dbo.Appointment ap ON ap.id=e.appointment_id WHERE q.accepted_by=?",Long.class,actor),data.get("acceptedPatientsToday").asLong());
        long result=draft(order).get("id").asLong();assertEquals("DRAFT",read(token()).get("work").get(0).get("resultStatus").asText());
        transition(order,result,"confirm");data=read(token());assertEquals(1,data.get("pendingResultCount").asLong());assertEquals(0,data.get("completedToday").asLong());
        transition(order,result,"publish");data=read(token());assertEquals(0,data.get("pendingResultCount").asLong());assertEquals(1,data.get("completedToday").asLong());
        assertEquals(db.queryForObject("SELECT COUNT(*) FROM dbo.ResultVersion rv JOIN dbo.ClinicalOrder o ON o.id=rv.order_id JOIN dbo.ClinicalQueueEntry q ON q.order_id=o.id WHERE q.accepted_by=? AND q.status='DONE' AND o.status='COMPLETED' AND rv.status='PUBLISHED'",Long.class,actor),data.get("completedToday").asLong());
        var peer=read((String)field("doctorTwoToken"));assertEquals(0,peer.get("completedToday").asLong());assertEquals(0,peer.get("acceptedCount").asLong());
        assertFalse(data.toString().contains("Draft report"));
    }
    @Test void readyEligibilityRoomDutyPaymentsDeadlinesAndAccessAreRechecked() throws Exception {
        setup();var data=read(token());long ready=data.get("ready").get(0).get("id").asLong();
        long allocation=db.queryForObject("SELECT TOP 1 pa.id FROM dbo.PaymentAllocation pa JOIN dbo.InvoiceLine il ON il.id=pa.invoice_line_id WHERE il.order_id=?",Long.class,ready);
        db.update("UPDATE dbo.PaymentAllocation SET amount=amount-1 WHERE id=?",allocation);
        assertEquals(0,read(token()).get("readyCount").asLong());
        db.update("UPDATE dbo.PaymentAllocation SET amount=amount+1 WHERE id=?",allocation);
        long examAllocation=db.queryForObject("SELECT TOP 1 pa.id FROM dbo.PaymentAllocation pa JOIN dbo.InvoiceLine il ON il.id=pa.invoice_line_id JOIN dbo.Invoice inv ON inv.id=il.invoice_id WHERE inv.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) AND il.line_type='EXAMINATION'",Long.class,ready);
        db.update("UPDATE dbo.PaymentAllocation SET amount=amount-1 WHERE id=?",examAllocation);
        assertEquals(0,read(token()).get("readyCount").asLong());
        db.update("UPDATE dbo.PaymentAllocation SET amount=amount+1 WHERE id=?",examAllocation);
        db.update("UPDATE dbo.ClinicalOrder SET status='CANCELLED',cancel_reason='EXPIRED',cancelled_at=SYSUTCDATETIME() WHERE id=?",ready);
        assertEquals(0,read(token()).get("readyCount").asLong());
        db.update("UPDATE dbo.ClinicalOrder SET status='READY',cancel_reason=NULL,cancelled_at=NULL WHERE id=?",ready);
        db.update("UPDATE dbo.ClinicalOrder SET expires_at=SYSUTCDATETIME() WHERE id=?",ready);
        assertEquals(0,read(token()).get("readyCount").asLong());
        db.update("UPDATE dbo.ClinicalOrder SET expires_at=DATEADD(day,10,fully_paid_at) WHERE id=?",ready);
        db.update("UPDATE dbo.RoomService SET is_active=0 WHERE room_id=?",field("labRoom"));
        assertEquals(0,read(token()).get("readyCount").asLong());
        db.update("UPDATE dbo.RoomService SET is_active=1 WHERE room_id=?",field("labRoom"));
        db.update("UPDATE dbo.WorkAssignment SET ends_at=SYSUTCDATETIME() WHERE staff_id=? AND mode='LAB'",field("doctorOneId"));
        assertEquals(0,read(token()).get("readyCount").asLong());
        assertEquals(1,read(token()).get("inProgressCount").asLong());
        client().perform(get("/api/lab/dashboard")).andExpect(status().isUnauthorized());
        client().perform(get("/api/lab/dashboard").header("Authorization","Bearer "+field("patientOneToken"))).andExpect(status().isForbidden());
        db.update("UPDATE dbo.Staff SET is_active=0 WHERE id=?",field("doctorOneId"));
        client().perform(get("/api/lab/dashboard").header("Authorization","Bearer "+token())).andExpect(status().isForbidden());
        db.update("UPDATE dbo.Account SET status='LOCKED' WHERE staff_id=?",field("doctorTwoId"));
        client().perform(get("/api/lab/dashboard").header("Authorization","Bearer "+field("doctorTwoToken"))).andExpect(status().isUnauthorized());
        db.update("UPDATE dbo.Staff SET is_active=1 WHERE id=?",field("doctorOneId"));
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Account a ON a.id=ar.account_id JOIN dbo.Role r ON r.id=ar.role_id WHERE a.staff_id=? AND r.code='LAB_STAFF'",field("doctorOneId"));
        client().perform(get("/api/lab/dashboard").header("Authorization","Bearer "+token())).andExpect(status().isForbidden());
    }
    @Test @EnabledIfSystemProperty(named="suncare.browser",matches="true")
    void browserDefaultShortcutsPrivacyAndRecovery() throws Exception {
        long order=setup();draft(order);
        db.update("DELETE dbo.WorkAssignment WHERE staff_id=? AND mode='LAB'",field("doctorTwoId"));
        var builder=new ProcessBuilder("node",Path.of("../frontend/tests/lab-dashboard.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("LAB_DASHBOARD_FIXTURE",mapper.writeValueAsString(Map.of("url","http://127.0.0.1:5183",
                "login","p16.doctor.a."+field("prefix").toString().toLowerCase(),"emptyLogin","p16.doctor.b."+field("prefix").toString().toLowerCase(),"password",field("PASSWORD"),"expected",read(token()))));
        builder.redirectErrorStream(true).redirectOutput(Path.of("target/lab-dashboard-browser.log").toFile());
        var process=builder.start();boolean done=process.waitFor(180,java.util.concurrent.TimeUnit.SECONDS);
        if(!done)process.destroyForcibly();assertTrue(done,"Browser timeout");assertEquals(0,process.exitValue(),"See target/lab-dashboard-browser.log");
    }
}
