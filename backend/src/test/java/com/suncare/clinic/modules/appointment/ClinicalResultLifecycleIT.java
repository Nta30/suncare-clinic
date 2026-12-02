package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.clinical.repository.ClinicalResultLifecycleRepository;
import com.suncare.clinic.modules.clinical.repository.LabWorkspaceRepository;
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
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic","suncare.billing.facility-address=P20 fictional address"})
class ClinicalResultLifecycleIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate db;
    @Autowired private ObjectMapper mapper;
    @MockitoSpyBean private ClinicalResultLifecycleRepository lifecycle;
    private MockMvc client;
    private String token,keyPrefix;
    private long orderId,resultId,roomId,analyteId;

    private Object field(String name) throws Exception {
        var field=OnsiteAppointmentBookingIT.class.getDeclaredField(name);field.setAccessible(true);return field.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object... args) throws Exception {
        var method=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types);method.setAccessible(true);return method.invoke(this,args);
    }
    private void setupResult() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        client=(MockMvc)field("mvc");token=(String)field("doctorToken");keyPrefix=(String)field("prefix");
        orderId=(long)fixture("resultSetup",new Class<?>[0]);roomId=(long)field("labRoom");
        analyteId=(long)fixture("resultAnalyte",new Class<?>[]{long.class,String.class},orderId,"N");
        var body=fixture("resultBody",new Class<?>[]{long.class,String.class,List.class},orderId,null,
                List.of(Map.of("analyteId",analyteId,"numericValue",12.5)));
        resultId=((JsonNode)fixture("resultSave",new Class<?>[]{long.class,String.class,Object.class},orderId,"lifecycleDraft",body)).get("result").get("id").asLong();
    }
    private String path() { return "/api/lab/orders/"+orderId+"/results/"+resultId; }
    private String version(String table,long id) {
        return db.queryForObject("SELECT version FROM dbo."+table+" WHERE id=?",(rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),id);
    }
    private Map<String,Object> body() { return new HashMap<>(Map.of("roomId",roomId,"orderVersion",version("ClinicalOrder",orderId),"version",version("ResultVersion",resultId))); }
    private MockHttpServletRequestBuilder request(String action,String key,Object body,String actor) throws Exception {
        return post(path()+"/"+action).header("Authorization","Bearer "+actor).header("Idempotency-Key",keyPrefix+key)
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body));
    }
    private JsonNode transition(String action,String key) throws Exception {
        return mapper.readTree(client.perform(request(action,key,body(),token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    private String state(String table,long id) { return db.queryForObject("SELECT status FROM dbo."+table+" WHERE id=?",String.class,id); }
    private MockMultipartFile image() throws Exception {
        var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_RGB),"png",out);
        return new MockMultipartFile("file","demo.png","image/png",out.toByteArray());
    }
    private org.springframework.test.web.servlet.RequestBuilder upload(String key,String version) throws Exception {
        return multipart(path()+"/attachments").file(image()).param("roomId",""+roomId).param("version",version)
                .header("Authorization","Bearer "+token).header("Idempotency-Key",keyPrefix+key);
    }
    private long addImage() throws Exception {
        var response=client.perform(upload("image",version("ResultVersion",resultId))).andExpect(status().isOk()).andReturn().getResponse();
        return mapper.readTree(response.getContentAsString()).get("files").get(0).get("id").asLong();
    }

    @Test void labConfirmPublishPreservesSnapshotsImagesAndWaitingEncounter() throws Exception {
        setupResult();long fileId=addImage();
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,orderId);
        db.update("UPDATE dbo.Encounter SET status='WAITING_CLS' WHERE id=?",encounter);
        String snapshots=db.queryForObject("SELECT (SELECT * FROM dbo.ResultValue WHERE result_version_id=? FOR JSON PATH)",String.class,resultId);
        byte[] image=db.queryForObject("SELECT binary_data FROM dbo.FileObject WHERE id=?",byte[].class,fileId);
        var confirmation=body();var confirmed=transition("confirm","confirm").get("result");
        assertEquals("CONFIRMED",confirmed.get("status").asText());assertFalse(confirmed.get("confirmedBy").isNull());assertTrue(confirmed.get("confirmedAt").asText().endsWith("Z"));
        assertEquals("IN_PROGRESS",state("ClinicalOrder",orderId));
        assertEquals("STARTED",db.queryForObject("SELECT status FROM dbo.ClinicalQueueEntry WHERE order_id=?",String.class,orderId));
        var publication=body();var published=transition("publish","publish");
        assertEquals("PUBLISHED",published.get("result").get("status").asText());assertFalse(published.get("result").get("publishedBy").isNull());
        assertEquals("COMPLETED",state("ClinicalOrder",orderId));assertEquals("WAITING_CLS",state("Encounter",encounter));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=? AND status='DONE' AND closed_at IS NOT NULL",Integer.class,orderId));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id=? AND to_status='COMPLETED'",Integer.class,orderId));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=? AND a.status='BOOKED'",Integer.class,encounter));
        assertEquals(snapshots,db.queryForObject("SELECT (SELECT * FROM dbo.ResultValue WHERE result_version_id=? FOR JSON PATH)",String.class,resultId));
        assertArrayEquals(image,db.queryForObject("SELECT binary_data FROM dbo.FileObject WHERE id=?",byte[].class,fileId));
        String finalVersion=version("ResultVersion",resultId);
        db.update("UPDATE dbo.WorkAssignment SET ends_at=DATEADD(second,-1,SYSUTCDATETIME()) WHERE room_id=?",roomId);
        client.perform(request("publish","publish",publication,token)).andExpect(status().isOk());
        client.perform(request("confirm","confirm",confirmation,token)).andExpect(status().isOk());
        assertEquals(finalVersion,version("ResultVersion",resultId));
        client.perform(get(path()+"/attachments/"+fileId+"/content").param("roomId",""+roomId).header("Authorization","Bearer "+token)).andExpect(status().isOk());
    }

    @Test void imagingNeedsConclusionAndCannotPublishDraft() throws Exception {
        setupResult();
        db.update("DELETE dbo.ResultValue WHERE result_version_id=?",resultId);
        db.update("UPDATE dbo.Service SET result_type='IMAGING' WHERE id=(SELECT service_id FROM dbo.ClinicalOrder WHERE id=?)",orderId);
        client.perform(request("publish","early",body(),token)).andExpect(status().isConflict());
        client.perform(request("confirm","empty",body(),token)).andExpect(status().isBadRequest());
        db.update("UPDATE dbo.ResultVersion SET description=NULL,conclusion=N'Kết luận demo' WHERE id=?",resultId);
        transition("confirm","ok");transition("publish","ok");
        assertEquals("COMPLETED",state("ClinicalOrder",orderId));
    }

    @Test void confirmedSnapshotsSurviveCatalogChangesAndRemainImmutable() throws Exception {
        setupResult();long file=addImage();transition("confirm","confirm");
        String snapshot=db.queryForObject("SELECT (SELECT * FROM dbo.ResultValue WHERE result_version_id=? FOR JSON PATH)",String.class,resultId);
        db.update("UPDATE dbo.ServiceAnalyte SET is_active=0,value_type='TEXT',name=N'Changed',default_unit='changed',reference_text='changed' WHERE id=?",analyteId);
        client.perform(upload("lockedConfirm",version("ResultVersion",resultId))).andExpect(status().isConflict());
        client.perform(delete(path()+"/attachments/"+file).header("Authorization","Bearer "+token).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("roomId",roomId,"version",version("ResultVersion",resultId))))).andExpect(status().isConflict());
        var draft=fixture("resultBody",new Class<?>[]{long.class,String.class,List.class},orderId,version("ResultVersion",resultId),List.of());
        client.perform((MockHttpServletRequestBuilder)fixture("resultRequest",new Class<?>[]{long.class,String.class,String.class,Object.class},orderId,token,keyPrefix+"lockedDraft",draft)).andExpect(status().isConflict());
        transition("publish","publish");
        assertEquals(snapshot,db.queryForObject("SELECT (SELECT * FROM dbo.ResultValue WHERE result_version_id=? FOR JSON PATH)",String.class,resultId));
    }

    @Test void labNeedsValueOrReportAndRejectsInvalidConfiguredValues() throws Exception {
        setupResult();
        db.update("UPDATE dbo.ServiceAnalyte SET is_active=0 WHERE id=?",analyteId);
        client.perform(request("confirm","inactive",body(),token)).andExpect(status().isBadRequest());
        db.update("UPDATE dbo.ServiceAnalyte SET is_active=1,value_type='TEXT' WHERE id=?",analyteId);
        client.perform(request("confirm","wrongType",body(),token)).andExpect(status().isBadRequest());
        db.update("DELETE dbo.ResultValue WHERE result_version_id=?",resultId);
        db.update("UPDATE dbo.ResultVersion SET description=N'   ',conclusion=N'Conclusion only' WHERE id=?",resultId);
        addImage();client.perform(request("confirm","imageOnly",body(),token)).andExpect(status().isBadRequest());
        db.update("UPDATE dbo.ResultVersion SET description=N'Báo cáo văn bản' WHERE id=?",resultId);
        transition("confirm","report");transition("publish","report");
    }

    @Test void validatesOwnershipPermissionVersionsRoomDutyAndStartedDeadline() throws Exception {
        setupResult();var valid=body();
        client.perform(request("confirm","patient",valid,(String)field("patientOneToken"))).andExpect(status().isForbidden());
        client.perform(request("confirm","other",valid,(String)field("doctorTwoToken"))).andExpect(status().isNotFound());
        var wrongRoom=body();wrongRoom.put("roomId",9999999);
        client.perform(request("confirm","room",wrongRoom,token)).andExpect(status().isNotFound());
        var invalid=body();invalid.put("version","bad");client.perform(request("confirm","invalid",invalid,token)).andExpect(status().isBadRequest());
        db.update("UPDATE dbo.ResultVersion SET updated_at=SYSUTCDATETIME() WHERE id=?",resultId);
        client.perform(request("confirm","stale",valid,token)).andExpect(status().isConflict());
        db.update("UPDATE dbo.WorkAssignment SET ends_at=DATEADD(second,-1,SYSUTCDATETIME()) WHERE room_id=?",roomId);
        client.perform(request("confirm","duty",body(),token)).andExpect(status().isConflict());
        db.update("UPDATE dbo.WorkAssignment SET ends_at=DATEADD(hour,1,SYSUTCDATETIME()) WHERE room_id=?",roomId);
        db.update("UPDATE dbo.ClinicalOrder SET fully_paid_at=DATEADD(day,-11,SYSUTCDATETIME()),started_at=DATEADD(day,-2,SYSUTCDATETIME()),expires_at=DATEADD(day,-1,SYSUTCDATETIME()) WHERE id=?",orderId);
        transition("confirm","expiredButStarted");transition("publish","expiredButStarted");
        client.perform(upload("immutable",version("ResultVersion",resultId))).andExpect(status().isConflict());
        client.perform(request("publish","second",body(),token)).andExpect(status().isConflict());
        var changed=body();client.perform(request("publish","expiredButStarted",changed,token)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test void rollbackConfirmationAndPublicationKeepsAllRowsAndVersions() throws Exception {
        setupResult();long file=addImage();String before=version("ResultVersion",resultId);
        doThrow(new IllegalStateException("Confirmation audit fault")).when(lifecycle).record(anyLong(),anyLong(),anyString(),anyString(),anyString(),any());
        try { assertThrows(Exception.class,()->client.perform(request("confirm","failConfirm",body(),token))); }
        finally { reset(lifecycle); }
        assertEquals("DRAFT",state("ResultVersion",resultId));assertEquals(before,version("ResultVersion",resultId));
        transition("confirm","confirm");before=version("ResultVersion",resultId);String orderBefore=version("ClinicalOrder",orderId);
        doReturn(0).when(lifecycle).closeQueue(anyLong(),anyLong(),any());
        try { client.perform(request("publish","queueConflict",body(),token)).andExpect(status().isConflict()); }
        finally { reset(lifecycle); }
        assertEquals("CONFIRMED",state("ResultVersion",resultId));assertEquals(orderBefore,version("ClinicalOrder",orderId));
        doThrow(new IllegalStateException("Publication audit fault")).when(lifecycle).record(anyLong(),anyLong(),anyString(),anyString(),anyString(),any());
        try { assertThrows(Exception.class,()->client.perform(request("publish","failPublish",body(),token))); }
        finally { reset(lifecycle); }
        assertEquals("CONFIRMED",state("ResultVersion",resultId));assertEquals(before,version("ResultVersion",resultId));
        assertEquals("IN_PROGRESS",state("ClinicalOrder",orderId));assertEquals(orderBefore,version("ClinicalOrder",orderId));
        assertEquals("STARTED",db.queryForObject("SELECT status FROM dbo.ClinicalQueueEntry WHERE order_id=?",String.class,orderId));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id=? AND to_status='COMPLETED'",Integer.class,orderId));
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key IN (?,?)",Integer.class,keyPrefix+"failConfirm",keyPrefix+"failPublish"));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ResultAttachment WHERE result_version_id=? AND file_id=?",Integer.class,resultId,file));
        transition("publish","retry");
    }

    @Test void rejectsInvalidOrderQueuePaymentRoomAndRevokedRole() throws Exception {
        setupResult();
        client.perform(post(path()+"/confirm").contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body()))).andExpect(status().isUnauthorized());
        client.perform(request("confirm","bad key",body(),token)).andExpect(status().isBadRequest());
        db.update("UPDATE dbo.ClinicalOrder SET status='ACCEPTED' WHERE id=?",orderId);
        client.perform(request("confirm","notStarted",body(),token)).andExpect(status().isConflict());
        db.update("UPDATE dbo.ClinicalOrder SET status='IN_PROGRESS' WHERE id=?",orderId);
        db.update("UPDATE dbo.ClinicalQueueEntry SET status='ACCEPTED' WHERE order_id=?",orderId);
        client.perform(request("confirm","queue",body(),token)).andExpect(status().isConflict());
        db.update("UPDATE dbo.ClinicalQueueEntry SET status='STARTED' WHERE order_id=?",orderId);
        var paid=db.queryForMap("SELECT fully_paid_at,expires_at FROM dbo.ClinicalOrder WHERE id=?",orderId);
        db.update("UPDATE dbo.ClinicalOrder SET fully_paid_at=NULL,expires_at=NULL WHERE id=?",orderId);
        client.perform(request("confirm","unpaid",body(),token)).andExpect(status().isConflict());
        db.update("UPDATE dbo.ClinicalOrder SET fully_paid_at=?,expires_at=? WHERE id=?",paid.get("fully_paid_at"),paid.get("expires_at"),orderId);
        db.update("UPDATE dbo.RoomService SET is_active=0 WHERE room_id=?",roomId);
        client.perform(request("confirm","unsupported",body(),token)).andExpect(status().isConflict());
        db.update("UPDATE dbo.RoomService SET is_active=1 WHERE room_id=?",roomId);
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Role r ON r.id=ar.role_id WHERE r.code='LAB_STAFF' AND ar.account_id=(SELECT authored_by FROM dbo.ResultVersion WHERE id=?)",resultId);
        client.perform(request("confirm","revoked",body(),token)).andExpect(status().isForbidden());
        assertEquals("DRAFT",state("ResultVersion",resultId));
    }

    @Test void confirmationRacesUploadOnIndependentSqlConnections() throws Exception { raceImage(false); }
    @Test void confirmationRacesDeleteOnIndependentSqlConnections() throws Exception { raceImage(true); }
    private void raceImage(boolean deleting) throws Exception {
        setupResult();long file=addImage();String old=version("ResultVersion",resultId);var confirmation=body();
        var lab=(LabWorkspaceRepository)field("labRepository");var barrier=new CyclicBarrier(2);var sessions=ConcurrentHashMap.<Integer>newKeySet();
        doAnswer(call->{sessions.add(db.queryForObject("SELECT @@SPID",Integer.class));barrier.await(15,TimeUnit.SECONDS);return call.callRealMethod();}).when(lab).encounterId(orderId);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->client.perform(request("confirm","race",confirmation,token)).andReturn().getResponse().getStatus());
            var b=pool.submit(()->client.perform(deleting?delete(path()+"/attachments/"+file).header("Authorization","Bearer "+token).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of("roomId",roomId,"version",old))):upload("raceUpload",old)).andReturn().getResponse().getStatus());
            var statuses=new ArrayList<>(List.of(a.get(25,TimeUnit.SECONDS),b.get(25,TimeUnit.SECONDS)));Collections.sort(statuses);
            assertEquals(List.of(200,409),statuses);assertEquals(2,sessions.size());
            int files=db.queryForObject("SELECT COUNT(*) FROM dbo.ResultAttachment WHERE result_version_id=?",Integer.class,resultId);
            assertEquals("CONFIRMED".equals(state("ResultVersion",resultId))?1:(deleting?0:2),files);
            assertEquals("IN_PROGRESS",state("ClinicalOrder",orderId));
        } finally { pool.shutdownNow();reset(lab); }
    }

    @Test void concurrentPublicationCompletesQueueAndOrderOnlyOnce() throws Exception {
        setupResult();transition("confirm","confirm");var publication=body();
        var lab=(LabWorkspaceRepository)field("labRepository");var barrier=new CyclicBarrier(2);var sessions=ConcurrentHashMap.<Integer>newKeySet();
        doAnswer(call->{sessions.add(db.queryForObject("SELECT @@SPID",Integer.class));barrier.await(15,TimeUnit.SECONDS);return call.callRealMethod();}).when(lab).encounterId(orderId);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->client.perform(request("publish","raceA",publication,token)).andReturn().getResponse().getStatus());
            var b=pool.submit(()->client.perform(request("publish","raceB",publication,token)).andReturn().getResponse().getStatus());
            var statuses=new ArrayList<>(List.of(a.get(25,TimeUnit.SECONDS),b.get(25,TimeUnit.SECONDS)));Collections.sort(statuses);
            assertEquals(List.of(200,409),statuses);assertEquals(2,sessions.size());assertEquals("COMPLETED",state("ClinicalOrder",orderId));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id=? AND to_status='COMPLETED'",Integer.class,orderId));
        } finally { pool.shutdownNow();reset(lab); }
    }
}
