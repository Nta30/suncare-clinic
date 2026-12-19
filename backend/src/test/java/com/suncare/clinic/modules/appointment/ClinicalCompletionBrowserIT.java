package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfSystemProperty(named="suncare.browser", matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT, properties={"server.port=8081",
        "spring.flyway.enabled=false", "suncare.clinical.carryover-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic", "suncare.billing.facility-address=P20 fictional address"})
class ClinicalCompletionBrowserIT extends OnsiteAppointmentBookingIT {
    @Autowired private com.suncare.clinic.modules.clinical.service.ClinicalOrderExpiryService expiry;
    @Autowired private JdbcTemplate db;
    @Autowired private ObjectMapper mapper;
    private long encounter, actor;

    private Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    private Object fixture(String name, Class<?>[] types, Object... args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types); m.setAccessible(true); return m.invoke(this,args);
    }
    private String version(String table,long id) {
        return db.queryForObject("SELECT version FROM dbo."+table+" WHERE id=?",
                (rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),id);
    }
    @AfterEach void cleanupCompletionFixtures() {
        if(encounter!=0) db.update("""
                DELETE dbo.RefundRequest WHERE allocation_id IN (SELECT pa.id FROM dbo.PaymentAllocation pa
                JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?)
                """,encounter);
        if(actor!=0) db.update("DELETE dbo.AuditEvent WHERE actor_id=? AND action='ENCOUNTER_RESUMED'",actor);
    }

    @Test void completeLabBrowser() throws Exception { runBrowser("LAB"); }
    @Test void completeImagingBrowser() throws Exception { runBrowser("IMAGING"); }
    @Test void completeWithoutClsBrowser() throws Exception { runBrowser("NONE"); }

    @SuppressWarnings("unchecked")
    private void runBrowser(String type) throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        String token=(String)field("doctorToken"),prefix=(String)field("prefix");
        MockMvc client=(MockMvc)field("mvc");
        long order=0,result=0,otherOrder=0;
        if(type.equals("NONE")) encounter=(long)fixture("completionReady",new Class<?>[0]);
        else {
            order=(long)fixture("resultSetup",new Class<?>[0]);
            long room=(long)field("labRoom");
            encounter=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,order);
            if(type.equals("IMAGING")) db.update("UPDATE dbo.Service SET result_type='IMAGING' WHERE id=(SELECT service_id FROM dbo.ClinicalOrder WHERE id=?)",order);
            long analyte=(long)fixture("resultAnalyte",new Class<?>[]{long.class,String.class},order,"N");
            var values=type.equals("LAB")?List.of(Map.of("analyteId",analyte,"numericValue",12.5)):List.of();
            var body=(Map<String,Object>)fixture("resultBody",new Class<?>[]{long.class,String.class,List.class},order,null,values);
            body.put("description","Báo cáo demo P28.d"); body.put("conclusion",type.equals("IMAGING")?"Kết luận demo P28.d":null);
            result=((JsonNode)fixture("resultSave",new Class<?>[]{long.class,String.class,Object.class},order,"completeBrowserDraft",body)).get("result").get("id").asLong();
            if(type.equals("IMAGING")) {
                var bytes=new ByteArrayOutputStream(); ImageIO.write(new BufferedImage(120,80,BufferedImage.TYPE_INT_RGB),"png",bytes);
                client.perform(multipart("/api/lab/orders/"+order+"/results/"+result+"/attachments")
                        .file(new MockMultipartFile("file","demo-complete.png","image/png",bytes.toByteArray()))
                        .param("roomId",""+room).param("version",version("ResultVersion",result))
                        .header("Authorization","Bearer "+token).header("Idempotency-Key",prefix+"completeImage")).andExpect(status().isOk());
            }
            for(String action:List.of("confirm","publish")) client.perform(post("/api/lab/orders/"+order+"/results/"+result+"/"+action)
                    .header("Authorization","Bearer "+token).header("Idempotency-Key",prefix+action)
                    .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("roomId",room,
                        "version",version("ResultVersion",result),"orderVersion",version("ClinicalOrder",order)))))
                    .andExpect(status().isOk());
            otherOrder=db.queryForObject("SELECT id FROM dbo.ClinicalOrder WHERE encounter_id=? AND id<>?",Long.class,encounter,order);
            db.update("UPDATE dbo.ClinicalOrder SET fully_paid_at=DATEADD(day,-11,SYSUTCDATETIME()),validity_days=10,expires_at=DATEADD(day,-1,SYSUTCDATETIME()) WHERE id=?",otherOrder);
            assertTrue(expiry.expireOne(otherOrder));
            db.update("UPDATE dbo.Encounter SET status='WAITING_CLS' WHERE id=?",encounter);
        }
        actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        String snapshot=db.queryForObject("SELECT (SELECT * FROM dbo.EncounterHistorySnapshot WHERE encounter_id=? FOR JSON PATH)",String.class,encounter);
        String workDate=db.queryForObject("SELECT CONVERT(varchar(10),wa.work_date,23) FROM dbo.Appointment a JOIN dbo.WorkAssignment wa ON wa.id=a.onsite_assignment_id JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?",String.class,encounter);
        String code=db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,encounter);
        var config=new HashMap<String,Object>();
        config.put("token",token); config.put("cashierToken",field("doctorTwoToken")); config.put("otherToken",field("doctorTwoToken"));
        config.put("encounterId",encounter); config.put("actorId",actor); config.put("orderId",order); config.put("resultId",result); config.put("otherOrderId",otherOrder);
        config.put("diagnosisConceptId",field("diagnosisConceptId"));
        if(!type.equals("NONE")) {
            long drug=(long)fixture("prescriptionDrug",new Class<?>[]{String.class,boolean.class},"P28UI",true);
            config.put("prescriptionBody",mapper.readTree((String)fixture("prescriptionCreateBody",new Class<?>[]{long.class},drug)));
        }
        config.put("feeInvoice",db.queryForObject("SELECT i.id FROM dbo.Invoice i JOIN dbo.InvoiceLine l ON l.invoice_id=i.id WHERE i.encounter_id=? AND l.line_type='EXAMINATION'",Long.class,encounter));
        config.put("date",workDate); config.put("code",code); config.put("type",type); config.put("url","http://127.0.0.1:5178");
        config.put("output",Path.of("target").toAbsolutePath().toString());
        var process=new ProcessBuilder("node",Path.of("../frontend/tests/clinical-completion.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("COMPLETION_FIXTURE",mapper.writeValueAsString(config));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/p28d-browser-"+type+".log").toFile());
        var running=process.start(); boolean done=running.waitFor(360,TimeUnit.SECONDS); if(!done)running.destroyForcibly();
        assertTrue(done,"Browser timed out"); assertEquals(0,running.exitValue(),"See target/p28d-browser-"+type+".log");
        assertEquals("COMPLETED",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
        assertEquals("COMPLETED",db.queryForObject("SELECT a.status FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?",String.class,encounter));
        assertEquals(snapshot,db.queryForObject("SELECT (SELECT * FROM dbo.EncounterHistorySnapshot WHERE encounter_id=? FOR JSON PATH)",String.class,encounter));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='COMPLETED'",Integer.class,encounter));
        assertEquals(type.equals("NONE")?0:1,db.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND from_status='WAITING_CLS' AND to_status='IN_PROGRESS'",Integer.class,encounter));
        if(!type.equals("NONE")) {
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=? AND status='DONE'",Integer.class,order));
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.RefundRequest WHERE allocation_id IN (SELECT a.id FROM dbo.PaymentAllocation a JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id WHERE l.order_id=?)",Integer.class,otherOrder));
            assertEquals("ACTIVE",db.queryForObject("SELECT status FROM dbo.InvoiceLine WHERE order_id=?",String.class,otherOrder));
        }
    }
}
