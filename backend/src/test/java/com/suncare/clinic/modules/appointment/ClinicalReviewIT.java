package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.clinical.repository.ClinicalReviewRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic","suncare.billing.facility-address=P20 fictional address"})
class ClinicalReviewIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate db;
    @Autowired private ObjectMapper mapper;
    @MockitoSpyBean private ClinicalReviewRepository reviews;
    private MockMvc client;
    private String token,prefix;
    private long orderId,resultId,encounterId,roomId,actorId;

    private Object field(String name) throws Exception {
        var field=OnsiteAppointmentBookingIT.class.getDeclaredField(name);field.setAccessible(true);return field.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object... args) throws Exception {
        var method=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(this,args);
    }
    @AfterEach void resetReviewSpy() { reset(reviews); }

    private void draft() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        client=(MockMvc)field("mvc");token=(String)field("doctorToken");prefix=(String)field("prefix");
        orderId=(long)fixture("resultSetup",new Class<?>[0]);roomId=(long)field("labRoom");
        encounterId=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,orderId);
        long analyte=(long)fixture("resultAnalyte",new Class<?>[]{long.class,String.class},orderId,"N");
        var body=fixture("resultBody",new Class<?>[]{long.class,String.class,List.class},orderId,null,
                List.of(Map.of("analyteId",analyte,"numericValue",12.5)));
        resultId=((JsonNode)fixture("resultSave",new Class<?>[]{long.class,String.class,Object.class},orderId,"reviewDraft",body)).get("result").get("id").asLong();
        actorId=db.queryForObject("SELECT authored_by FROM dbo.ResultVersion WHERE id=?",Long.class,resultId);
    }
    private void transition(String action) throws Exception {
        client.perform(post("/api/lab/orders/"+orderId+"/results/"+resultId+"/"+action)
                .header("Authorization","Bearer "+token).header("Idempotency-Key",prefix+action)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("roomId",roomId,
                    "version",version(resultId),"orderVersion",db.queryForObject("SELECT version FROM dbo.ClinicalOrder WHERE id=?",(rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),orderId)))))
                .andExpect(status().isOk());
    }
    private void published() throws Exception { draft();transition("confirm");transition("publish"); }
    private String path() { return "/api/doctor/encounters/"+encounterId+"/clinical-results"; }
    private String version(long id) {
        return db.queryForObject("SELECT version FROM dbo.ResultVersion WHERE id=?",(rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),id);
    }
    private Map<String,Object> body(String assessment) { return Map.of("version",version(resultId),"assessment",assessment); }
    private MockHttpServletRequestBuilder request(String key,Object body) throws Exception {
        return post(path()+"/"+resultId+"/review").header("Authorization","Bearer "+token)
                .header("Idempotency-Key",prefix+key).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body));
    }
    private JsonNode review(String key,String assessment) throws Exception {
        return mapper.readTree(client.perform(request(key,body(assessment))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private JsonNode list() throws Exception {
        return mapper.readTree(client.perform(get(path()).header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private int count(String table) { return db.queryForObject("SELECT COUNT(*) FROM dbo."+table,Integer.class); }
    private String snapshot() {
        return db.queryForObject("SELECT (SELECT * FROM dbo.ResultValue WHERE result_version_id=? FOR JSON PATH)",String.class,resultId);
    }

    @Test void reviewPublishedLabPreservesSnapshotAndWaitingEncounterAndRetries() throws Exception {
        published();db.update("UPDATE dbo.Encounter SET status='WAITING_CLS' WHERE id=?",encounterId);
        String before=version(resultId),values=snapshot();
        assertTrue(list().get(0).get("review").isNull());
        client.perform(get(path()+"/"+resultId).header("Authorization","Bearer "+token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.values[0].numericValue").value(12.5)).andExpect(jsonPath("$.result.values[0].unit").value("test-unit"));
        var result=review("first","  Đã đối chiếu kết quả demo  ");
        assertEquals(encounterId,result.get("encounterId").asLong());assertEquals(resultId,result.get("resultVersionId").asLong());
        assertEquals(actorId,result.get("reviewedBy").asLong());assertTrue(result.get("reviewedAt").asText().endsWith("Z"));
        assertEquals("Đã đối chiếu kết quả demo",result.get("assessment").asText());
        assertEquals(result,review("first","Đã đối chiếu kết quả demo"));assertEquals(result,review("differentKey","Đã đối chiếu kết quả demo"));
        client.perform(request("changed",body("Không được ghi đè"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_ALREADY_RECORDED"));
        client.perform(request("first",body("Khác nội dung"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertEquals(1,count("ClinicalReview"));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='ClinicalReview' AND actor_id=?",Integer.class,actorId));
        assertEquals(before,version(resultId));assertEquals(values,snapshot());
        assertEquals("WAITING_CLS",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounterId));
        assertEquals("BOOKED",db.queryForObject("SELECT a.status FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?",String.class,encounterId));
        assertEquals(result.get("id").asLong(),list().get(0).get("review").get("id").asLong());
        client.perform(post("/api/doctor/encounters/"+encounterId+"/complete").header("Authorization","Bearer "+token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"completionConfirmed\":true}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ENCOUNTER_NOT_IN_PROGRESS"));
    }

    @Test void reviewDraftConfirmedAndCrossEncounterOrOwnerCannotLeakResults() throws Exception {
        draft();assertTrue(list().isEmpty());
        for(int stage=0;stage<2;stage++) {
            client.perform(get(path()+"/"+resultId).header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
            client.perform(request("hidden"+stage,body("Không được đọc"))).andExpect(status().isNotFound());
            if(stage==0) transition("confirm");
        }
        transition("publish");
        String other=(String)field("doctorTwoToken");
        for(String suffix:List.of("","/"+resultId,"/"+resultId+"/attachments/1/content"))
            client.perform(get(path()+suffix).header("Authorization","Bearer "+other)).andExpect(status().isNotFound());
        client.perform(post(path()+"/"+resultId+"/review").header("Authorization","Bearer "+other)
                .header("Idempotency-Key",prefix+"wrongOwner").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body("Khác bác sĩ")))).andExpect(status().isNotFound());
        long otherEncounter=(long)fixture("startedEncounter",new Class<?>[]{String.class},"reviewOther");
        client.perform(post("/api/doctor/encounters/"+otherEncounter+"/clinical-results/"+resultId+"/review")
                .header("Authorization","Bearer "+token).header("Idempotency-Key",prefix+"cross")
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body("Sai Encounter"))))
                .andExpect(status().isNotFound());
        client.perform(get("/api/doctor/encounters/"+otherEncounter+"/clinical-results/"+resultId).header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        client.perform(get(path())).andExpect(status().isUnauthorized());
        client.perform(get(path()).header("Authorization","Bearer "+field("patientOneToken"))).andExpect(status().isForbidden());
        assertEquals(0,count("ClinicalReview"));
    }

    @Test void reviewValidatesVersionBodyKeyAndCannotReviewBeforeCompletion() throws Exception {
        published();
        for(String assessment:List.of("","   ","x".repeat(2001))) client.perform(request("invalid",body(assessment))).andExpect(status().isBadRequest());
        client.perform(request("invalidVersion",Map.of("version","wrong","assessment","Demo"))).andExpect(status().isBadRequest());
        client.perform(request("stale",Map.of("version","AAAAAAAAAAA=","assessment","Demo"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESULT_VERSION_CONFLICT"));
        client.perform(request("bad key",body("Demo"))).andExpect(status().isBadRequest());
        client.perform(post(path()+"/"+resultId+"/review").header("Authorization","Bearer "+token).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body("Demo")))).andExpect(status().isBadRequest());
        var unknown=new HashMap<>(body("Demo"));unknown.put("reviewedBy",999);
        client.perform(request("injectedActor",unknown)).andExpect(status().isBadRequest());
        db.update("UPDATE dbo.ClinicalOrder SET status='IN_PROGRESS' WHERE id=?",orderId);
        client.perform(request("notComplete",body("Demo"))).andExpect(status().isConflict());
        assertEquals(0,count("ClinicalReview"));
    }

    @Test void reviewCurrentPublishedVersionNeedsItsOwnReviewAndDraftSuccessorIsHidden() throws Exception {
        published();var first=review("v1","Review bản đầu");
        long second=db.queryForObject("""
                INSERT dbo.ResultVersion(order_id,version_no,replaces_version_id,status,description,correction_reason,authored_by)
                OUTPUT INSERTED.id VALUES (?,2,?,'DRAFT',N'Fixture successor only',N'Fixture correction',?)
                """,Long.class,orderId,resultId,actorId);
        assertEquals(1,list().size());assertTrue(list().get(0).get("current").asBoolean());
        client.perform(get(path()+"/"+second).header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        // Fixture only: no correction command or successor workflow is implemented in P28.a.
        db.update("UPDATE dbo.ResultVersion SET status='PUBLISHED',confirmed_by=?,confirmed_at=SYSUTCDATETIME(),published_by=?,published_at=SYSUTCDATETIME() WHERE id=?",actorId,actorId,second);
        var list=list();assertEquals(2,list.size());assertEquals(second,list.get(0).get("resultId").asLong());
        assertTrue(list.get(0).get("review").isNull());assertFalse(list.get(1).get("current").asBoolean());
        client.perform(request("oldNewKey",body("Review bản đầu"))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESULT_NOT_CURRENT"));
        assertEquals(first,review("v1","Review bản đầu"));
        client.perform(get(path()+"/"+resultId).header("Authorization","Bearer "+token)).andExpect(status().isOk()).andExpect(jsonPath("$.current").value(false));
        resultId=second;var latest=review("v2","Review bản mới");assertNotEquals(first.get("id").asLong(),latest.get("id").asLong());
        assertEquals(2,count("ClinicalReview"));
    }

    @Test void reviewRequiresActiveDoctorAndOwnerEvenForReplayButNotLabDuty() throws Exception {
        published();
        db.update("UPDATE dbo.WorkAssignment SET ends_at=DATEADD(second,-1,SYSUTCDATETIME()) WHERE room_id=?",roomId);
        review("outsideLabDuty","Bác sĩ review không phụ thuộc ca Lab");
        long staff=(long)field("doctorOneId");
        db.update("UPDATE dbo.Staff SET is_active=0 WHERE id=?",staff);
        client.perform(request("outsideLabDuty",body("Bác sĩ review không phụ thuộc ca Lab"))).andExpect(status().isForbidden());
        db.update("UPDATE dbo.Staff SET is_active=1 WHERE id=?",staff);
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Role r ON r.id=ar.role_id WHERE ar.account_id=? AND r.code='DOCTOR'",actorId);
        db.update("INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ?,id,SYSUTCDATETIME() FROM dbo.Role WHERE code='SYSTEM_ADMIN'",actorId);
        client.perform(get(path())).andExpect(status().isUnauthorized());
        client.perform(request("outsideLabDuty",body("Bác sĩ review không phụ thuộc ca Lab"))).andExpect(status().isForbidden());
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Role r ON r.id=ar.role_id WHERE ar.account_id=? AND r.code='SYSTEM_ADMIN'",actorId);
        db.update("INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ?,id,SYSUTCDATETIME() FROM dbo.Role WHERE code='DOCTOR'",actorId);
        db.update("UPDATE dbo.Account SET status='LOCKED' WHERE id=?",actorId);
        client.perform(request("outsideLabDuty",body("Bác sĩ review không phụ thuộc ca Lab"))).andExpect(status().isUnauthorized());
        assertEquals(1,count("ClinicalReview"));
    }

    @Test void reviewDoesNotCompleteOrReopenEncounterAndReplayAfterCompletionWorks() throws Exception {
        published();db.update("UPDATE dbo.Encounter SET status='COMPLETED',completed_at=SYSUTCDATETIME() WHERE id=?",encounterId);
        client.perform(request("closed",body("Đã đóng"))).andExpect(status().isConflict());
        db.update("UPDATE dbo.Encounter SET status='IN_PROGRESS',completed_at=NULL WHERE id=?",encounterId);
        var first=review("beforeClose","Review trước khi đóng");
        db.update("UPDATE dbo.Encounter SET status='COMPLETED',completed_at=SYSUTCDATETIME() WHERE id=?",encounterId);
        db.update("UPDATE dbo.Appointment SET status='COMPLETED' WHERE id=(SELECT appointment_id FROM dbo.Encounter WHERE id=?)",encounterId);
        assertEquals(first,review("beforeClose","Review trước khi đóng"));
        client.perform(get(path()+"/"+resultId).header("Authorization","Bearer "+token)).andExpect(status().isOk());
        client.perform(request("newOnClosed",body("Review trước khi đóng"))).andExpect(status().isConflict());
        assertEquals("COMPLETED",db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounterId));
        assertEquals(1,count("ClinicalReview"));
    }

    @Test void reviewAuditAndReceiptFailuresRollBackAllWrites() throws Exception {
        published();String before=version(resultId),snapshot=snapshot();
        doThrow(new IllegalStateException("Fixture audit fault")).when(reviews).audit(anyLong(),anyLong());
        assertThrows(Exception.class,()->client.perform(request("rollback",body("Demo"))));
        assertEquals(0,count("ClinicalReview"));reset(reviews);
        doThrow(new IllegalStateException("Fixture receipt fault")).when(reviews).receipt(anyLong(),anyLong(),anyString(),anyString());
        assertThrows(Exception.class,()->client.perform(request("rollback",body("Demo"))));
        assertEquals(0,count("ClinicalReview"));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='ClinicalReview' AND actor_id=?",Integer.class,actorId));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE command_type='CLINICAL_RESULT_REVIEW' AND account_id=?",Integer.class,actorId));
        reset(reviews);review("rollback","Demo");assertEquals(before,version(resultId));assertEquals(snapshot,snapshot());
    }

    @Test void reviewConcurrentSameVersionCreatesOneReviewOnTwoSqlConnections() throws Exception {
        concurrent(false,false);
    }
    @Test void reviewConcurrentDifferentAssessmentCannotOverwriteWinner() throws Exception {
        concurrent(true,false);
    }
    @Test void reviewConcurrentSameCommandCreatesOneReceiptAndReview() throws Exception {
        concurrent(false,true);
    }
    private void concurrent(boolean different,boolean sameKey) throws Exception {
        published();var barrier=new CyclicBarrier(2);Set<Integer> spids=ConcurrentHashMap.newKeySet();
        doAnswer(call->{spids.add(db.queryForObject("SELECT @@SPID",Integer.class));barrier.await(20,TimeUnit.SECONDS);return call.callRealMethod();})
                .when(reviews).actorActive(anyLong(),anyLong());
        var one=request("race1",body("Demo A"));var two=request(sameKey?"race1":"race2",body(different?"Demo B":"Demo A"));
        var pool=Executors.newFixedThreadPool(2);
        try {
            var first=pool.submit(()->client.perform(one).andReturn().getResponse());
            var second=pool.submit(()->client.perform(two).andReturn().getResponse());
            var responses=List.of(first.get(40,TimeUnit.SECONDS),second.get(40,TimeUnit.SECONDS));
            var statuses=responses.stream().map(response->response.getStatus()).sorted().toList();
            assertEquals(different?List.of(200,409):List.of(200,200),statuses);
            assertEquals(2,spids.size());assertEquals(1,count("ClinicalReview"));
            assertEquals(sameKey||different?1:2,db.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE command_type='CLINICAL_RESULT_REVIEW' AND account_id=?",Integer.class,actorId));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='ClinicalReview' AND actor_id=?",Integer.class,actorId));
            if(!different) assertEquals(responses.get(0).getContentAsString(),responses.get(1).getContentAsString());
        } finally { reset(reviews);pool.shutdownNow(); }
    }

    @Test void reviewPublishedImagingAttachmentsArePrivateAndReadOnlyForOwner() throws Exception {
        draft();db.update("DELETE dbo.ResultValue WHERE result_version_id=?",resultId);
        db.update("UPDATE dbo.Service SET result_type='IMAGING' WHERE id=(SELECT service_id FROM dbo.ClinicalOrder WHERE id=?)",orderId);
        db.update("UPDATE dbo.ResultVersion SET description=N'Mô tả demo',conclusion=N'Kết luận demo' WHERE id=?",resultId);
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(4,4,BufferedImage.TYPE_INT_RGB),"png",bytes);
        var response=client.perform(multipart("/api/lab/orders/"+orderId+"/results/"+resultId+"/attachments")
                .file(new MockMultipartFile("file","demo.png","image/png",bytes.toByteArray())).param("roomId",""+roomId).param("version",version(resultId))
                .header("Authorization","Bearer "+token).header("Idempotency-Key",prefix+"image")).andExpect(status().isOk()).andReturn().getResponse();
        long file=mapper.readTree(response.getContentAsString()).get("files").get(0).get("id").asLong();
        String contentPath=path()+"/"+resultId+"/attachments/"+file+"/content";
        client.perform(get(contentPath).header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        transition("confirm");transition("publish");
        client.perform(get(path()+"/"+resultId).header("Authorization","Bearer "+token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.description").value("Mô tả demo")).andExpect(jsonPath("$.result.conclusion").value("Kết luận demo"))
                .andExpect(jsonPath("$.attachments[0].id").value(file)).andExpect(jsonPath("$.attachments[0].url").doesNotExist())
                .andExpect(jsonPath("$.attachments[0].binaryData").doesNotExist());
        byte[] stored=db.queryForObject("SELECT binary_data FROM dbo.FileObject WHERE id=?",byte[].class,file);
        var image=client.perform(get(contentPath).header("Authorization","Bearer "+token)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("X-Content-Type-Options","nosniff"))
                .andExpect(content().contentType("image/png")).andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(stored,image);
        client.perform(get(contentPath).header("Authorization","Bearer "+field("doctorTwoToken"))).andExpect(status().isNotFound());
        client.perform(get(contentPath)).andExpect(status().isUnauthorized());
        client.perform(get(contentPath).header("Authorization","Bearer "+field("patientOneToken"))).andExpect(status().isForbidden());
        client.perform(delete(contentPath).header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        review("imaging","Đã đọc mô tả và ảnh demo");assertArrayEquals(stored,db.queryForObject("SELECT binary_data FROM dbo.FileObject WHERE id=?",byte[].class,file));
        String patientPath="/api/patient/medical-records/"+encounterId+"/results/"+resultId+"/attachments";
        String patientToken=(String)field("patientOneToken");
        client.perform(get(patientPath).header("Authorization","Bearer "+patientToken)).andExpect(status().isNotFound());
        db.update("UPDATE dbo.Encounter SET status='COMPLETED',completed_at=SYSUTCDATETIME() WHERE id=?",encounterId);
        db.update("UPDATE dbo.Appointment SET status='COMPLETED' WHERE id=(SELECT appointment_id FROM dbo.Encounter WHERE id=?)",encounterId);
        client.perform(get(patientPath).header("Authorization","Bearer "+patientToken)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$[0].id").value(file)).andExpect(jsonPath("$[0].url").doesNotExist())
                .andExpect(jsonPath("$[0].binaryData").doesNotExist());
        String patientContent=patientPath+"/"+file+"/content";
        byte[] patientBytes=client.perform(get(patientContent).header("Authorization","Bearer "+patientToken))
                .andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("X-Content-Type-Options","nosniff"))
                .andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(stored,patientBytes);
        client.perform(get(patientContent).header("Authorization","Bearer "+field("patientTwoToken"))).andExpect(status().isNotFound());
        client.perform(get(patientContent).header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        client.perform(get(patientContent)).andExpect(status().isUnauthorized());
        client.perform(get(patientPath+"/99999999/content").header("Authorization","Bearer "+patientToken)).andExpect(status().isNotFound());
        db.update("UPDATE dbo.ResultVersion SET status='DRAFT' WHERE id=?",resultId);
        client.perform(get(patientPath).header("Authorization","Bearer "+patientToken)).andExpect(status().isNotFound());
        client.perform(get(patientContent).header("Authorization","Bearer "+patientToken)).andExpect(status().isNotFound());
        db.update("UPDATE dbo.ResultVersion SET status='PUBLISHED' WHERE id=?",resultId);
        client.perform(get("/api/patient/medical-records/"+encounterId+"/results/99999999/attachments/"+file+"/content")
                .header("Authorization","Bearer "+patientToken)).andExpect(status().isNotFound());
        db.update("UPDATE dbo.ResultVersion SET status='CONFIRMED' WHERE id=?",resultId);
        client.perform(get(patientContent).header("Authorization","Bearer "+patientToken)).andExpect(status().isNotFound());
        db.update("UPDATE dbo.ResultVersion SET status='PUBLISHED' WHERE id=?",resultId);
    }
}
