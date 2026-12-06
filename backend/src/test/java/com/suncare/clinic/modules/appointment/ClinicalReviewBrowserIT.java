package com.suncare.clinic.modules.appointment;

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
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfSystemProperty(named="suncare.browser",matches="true")
@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic","suncare.billing.facility-address=P20 fictional address"})
class ClinicalReviewBrowserIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate db;
    @Autowired private ObjectMapper mapper;

    private Object field(String name) throws Exception {
        var field=OnsiteAppointmentBookingIT.class.getDeclaredField(name);field.setAccessible(true);return field.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object... args) throws Exception {
        var method=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(this,args);
    }
    private String version(String table,long id) {
        return db.queryForObject("SELECT version FROM dbo."+table+" WHERE id=?",(rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),id);
    }
    @Test void reviewLabBrowser() throws Exception { runReview("LAB"); }
    @Test void reviewImagingBrowser() throws Exception { runReview("IMAGING"); }

    @SuppressWarnings("unchecked")
    private void runReview(String type) throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long orderId=(long)fixture("resultSetup",new Class<?>[0]);
        String moneyBefore=financialState(orderId);
        String deadlineBefore=db.queryForObject("SELECT (SELECT fully_paid_at,validity_days,expires_at FROM dbo.ClinicalOrder WHERE id=? FOR JSON PATH)",String.class,orderId);
        long roomId=(long)field("labRoom");String token=(String)field("doctorToken"),prefix=(String)field("prefix");
        MockMvc client=(MockMvc)field("mvc");
        if(type.equals("IMAGING")) db.update("UPDATE dbo.Service SET result_type='IMAGING' WHERE id=(SELECT service_id FROM dbo.ClinicalOrder WHERE id=?)",orderId);
        long numeric=(long)fixture("resultAnalyte",new Class<?>[]{long.class,String.class},orderId,"N");
        long text=(long)fixture("resultAnalyte",new Class<?>[]{long.class,String.class},orderId,"T");
        var values=type.equals("LAB")?List.of(Map.of("analyteId",numeric,"numericValue",new BigDecimal("999999999999.123456")),Map.of("analyteId",text,"textValue","Âm tính demo")):List.of();
        var body=(Map<String,Object>)fixture("resultBody",new Class<?>[]{long.class,String.class,List.class},orderId,null,values);
        body.put("description","Báo cáo demo P28.b");body.put("conclusion",type.equals("IMAGING")?"Kết luận demo P28.b":null);
        long resultId=((JsonNode)fixture("resultSave",new Class<?>[]{long.class,String.class,Object.class},orderId,"reviewBrowserDraft",body)).get("result").get("id").asLong();
        String labPath="/api/lab/orders/"+orderId+"/results/"+resultId;
        if(type.equals("IMAGING")) {
            var bytes=new ByteArrayOutputStream();var image=new BufferedImage(240,120,BufferedImage.TYPE_INT_RGB);
            var g=image.createGraphics();g.setColor(new java.awt.Color(244,185,66));g.fillRect(0,0,240,120);g.dispose();ImageIO.write(image,"png",bytes);
            client.perform(multipart(labPath+"/attachments").file(new MockMultipartFile("file","demo-review.png","image/png",bytes.toByteArray()))
                    .param("roomId",""+roomId).param("version",version("ResultVersion",resultId)).header("Authorization","Bearer "+token)
                    .header("Idempotency-Key",prefix+"reviewBrowserImage")).andExpect(status().isOk());
        }
        long encounterId=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,orderId);
        long actor=db.queryForObject("SELECT authored_by FROM dbo.ResultVersion WHERE id=?",Long.class,resultId);
        db.update("UPDATE dbo.Encounter SET status='WAITING_CLS' WHERE id=?",encounterId);
        String workDate=db.queryForObject("SELECT CONVERT(varchar(10),wa.work_date,23) FROM dbo.Appointment a JOIN dbo.WorkAssignment wa ON wa.id=a.onsite_assignment_id JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?",String.class,encounterId);
        String code=db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,encounterId);
        var config=new HashMap<String,Object>();
        config.put("token",token);config.put("otherToken",field("doctorTwoToken"));config.put("patientToken",field("patientOneToken"));
        config.put("orderId",orderId);config.put("resultId",resultId);config.put("encounterId",encounterId);config.put("actorId",actor);config.put("roomId",roomId);
        config.put("date",workDate);config.put("code",code);config.put("type",type);config.put("url","http://127.0.0.1:5178");config.put("output",Path.of("target").toAbsolutePath().toString());
        var process=new ProcessBuilder("node",Path.of("../frontend/tests/clinical-review.cjs").toAbsolutePath().toString());
        process.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        process.environment().put("REVIEW_FIXTURE",mapper.writeValueAsString(config));
        process.redirectErrorStream(true).redirectOutput(Path.of("target/p28b-browser-"+type+".log").toFile());
        var running=process.start();boolean done=running.waitFor(300,TimeUnit.SECONDS);if(!done)running.destroyForcibly();
        assertTrue(done,"Browser timed out");assertEquals(0,running.exitValue(),"See target/p28b-browser-"+type+".log");
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalReview WHERE encounter_id=? AND reviewed_by=?",Integer.class,encounterId,actor));
        assertEquals("WAITING_CLS",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounterId));
        assertEquals("BOOKED",db.queryForObject("SELECT a.status FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?",String.class,encounterId));
        assertEquals("COMPLETED",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,orderId));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=? AND status='DONE'",Integer.class,orderId));
        if(type.equals("LAB")) assertEquals(new BigDecimal("999999999999.123456"),db.queryForObject("SELECT numeric_value FROM dbo.ResultValue WHERE result_version_id=? AND analyte_id=?",BigDecimal.class,resultId,numeric));
        assertEquals(moneyBefore,financialState(orderId));
        assertEquals(deadlineBefore,db.queryForObject("SELECT (SELECT fully_paid_at,validity_days,expires_at FROM dbo.ClinicalOrder WHERE id=? FOR JSON PATH)",String.class,orderId));
    }

    private String financialState(long orderId) {
        return db.queryForObject("""
                SELECT (SELECT
                  (SELECT i.* FROM dbo.Invoice i WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY i.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS invoices,
                  (SELECT l.* FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY l.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS lines,
                  (SELECT p.* FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY p.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS payments,
                  (SELECT a.* FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=(SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?) ORDER BY a.id FOR JSON PATH,INCLUDE_NULL_VALUES) AS allocations
                FOR JSON PATH,WITHOUT_ARRAY_WRAPPER)
                """,String.class,orderId,orderId,orderId,orderId);
    }
}
