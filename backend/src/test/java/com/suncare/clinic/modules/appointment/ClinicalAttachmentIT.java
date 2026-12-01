package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.clinical.repository.ClinicalAttachmentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.flyway.enabled=false","suncare.clinical.carryover-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic","suncare.billing.facility-address=P20 fictional address"})
class ClinicalAttachmentIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate imageJdbc;
    @Autowired private ObjectMapper imageJson;
    @MockitoSpyBean private ClinicalAttachmentRepository images;
    private MockMvc client;
    private long orderId,resultId,roomId;
    private String token,keyPrefix;
    private Object field(String name) throws Exception {
        var field=OnsiteAppointmentBookingIT.class.getDeclaredField(name); field.setAccessible(true); return field.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object... args) throws Exception {
        var method=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types); method.setAccessible(true); return method.invoke(this,args);
    }
    private void setupImages() throws Exception {
        client=(MockMvc)field("mvc");token=(String)field("doctorToken");keyPrefix=(String)field("prefix");
        orderId=(long)fixture("resultSetup",new Class<?>[0]);roomId=(long)field("labRoom");
        var body=fixture("resultBody",new Class<?>[]{long.class,String.class,List.class},orderId,null,List.of());
        var current=(JsonNode)fixture("resultSave",new Class<?>[]{long.class,String.class,Object.class},orderId,"image-draft",body);
        resultId=current.get("result").get("id").asLong();
    }
    private String path() { return "/api/lab/orders/"+orderId+"/results/"+resultId+"/attachments"; }
    private String version() { return imageJdbc.queryForObject("SELECT version FROM dbo.ResultVersion WHERE id=?",(rs,n)->java.util.Base64.getEncoder().encodeToString(rs.getBytes(1)),resultId); }
    private MockMultipartFile image(String format) throws Exception {
        var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(12,9,BufferedImage.TYPE_INT_RGB),format,out);
        return new MockMultipartFile("file","demo."+format,format.equals("png")?"image/png":"image/jpeg",out.toByteArray());
    }
    private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder upload(String key,String version,String actor,MockMultipartFile file) {
        return multipart(path()).file(file).param("roomId",""+roomId).param("version",version).header("Idempotency-Key",keyPrefix+key).header("Authorization","Bearer "+actor);
    }
    private JsonNode add(String key,String format) throws Exception {
        return imageJson.readTree(client.perform(upload(key,version(),token,image(format))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test void binaryRoundTripMetadataOnlyRetryDeleteAndReplayAfterDelete() throws Exception {
        setupImages(); String old=version(); var file=image("png");
        var first=imageJson.readTree(client.perform(upload("one",old,token,file)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long id=first.get("files").get(0).get("id").asLong();
        client.perform(upload("one",old,token,file)).andExpect(status().isOk()).andExpect(jsonPath("$.files.length()").value(1));
        assertEquals(1,imageJdbc.queryForObject("SELECT COUNT(*) FROM dbo.FileObject WHERE delivery_type='database'",Integer.class));
        assertEquals(1,imageJdbc.queryForObject("SELECT COUNT(*) FROM dbo.FileObject WHERE id=? AND cloudinary_public_id IS NULL AND url IS NULL AND DATALENGTH(binary_data)=byte_size",Integer.class,id));
        String list=client.perform(get(path()).param("roomId",""+roomId).header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(list.contains("binary"));assertFalse(list.contains("base64"));assertFalse(list.contains("url"));
        var response=client.perform(get(path()+"/"+id+"/content").param("roomId",""+roomId).header("Authorization","Bearer "+token)).andExpect(status().isOk()).andExpect(content().contentType("image/png")).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
        assertArrayEquals(imageJdbc.queryForObject("SELECT binary_data FROM dbo.FileObject WHERE id=?",byte[].class,id),response.getContentAsByteArray());
        client.perform(delete(path()+"/"+id).header("Authorization","Bearer "+token).contentType(MediaType.APPLICATION_JSON).content(imageJson.writeValueAsString(Map.of("roomId",roomId,"version",version())))).andExpect(status().isOk()).andExpect(jsonPath("$.files").isEmpty());
        client.perform(upload("one",old,token,file)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IMAGE_ALREADY_REMOVED"));
        assertEquals(0,imageJdbc.queryForObject("SELECT COUNT(*) FROM dbo.FileObject WHERE id=?",Integer.class,id));
    }
    @Test void validatesImagesScopeVersionAndFiveFileLimit() throws Exception {
        setupImages();var file=image("jpg");
        client.perform(upload("patient",version(),(String)field("patientOneToken"),file)).andExpect(status().isForbidden());
        client.perform(upload("other",version(),(String)field("doctorTwoToken"),file)).andExpect(status().isNotFound());
        client.perform(upload("fake",version(),token,new MockMultipartFile("file","fake.png","image/png","<html/>".getBytes()))).andExpect(status().isBadRequest());
        client.perform(upload("large",version(),token,new MockMultipartFile("file","large.png","image/png",new byte[5242881]))).andExpect(status().isBadRequest());
        String stale=version();var added=add("first","jpg");long id=added.get("files").get(0).get("id").asLong();
        client.perform(upload("stale",stale,token,file)).andExpect(status().isConflict());
        client.perform(get(path()+"/"+id+"/content").param("roomId",""+roomId)).andExpect(status().isUnauthorized());
        client.perform(get(path()+"/"+id+"/content").param("roomId",""+roomId).header("Authorization","Bearer "+field("doctorTwoToken"))).andExpect(status().isNotFound());
        client.perform(get(path()+"/"+id+"/content").param("roomId","99999999").header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        for(int n=2;n<=5;n++) add("image"+n,n%2==0?"png":"jpg");
        client.perform(upload("sixth",version(),token,file)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESULT_IMAGE_LIMIT"));
        assertEquals(5,images.list(resultId).size());
    }
    @Test void confirmedAndPublishedImagesAreLockedButOwnerCanRead() throws Exception {
        setupImages();long id=add("one","png").get("files").get(0).get("id").asLong();
        long account=imageJdbc.queryForObject("SELECT authored_by FROM dbo.ResultVersion WHERE id=?",Long.class,resultId);
        for(String state:List.of("CONFIRMED","PUBLISHED")) {
            imageJdbc.update("UPDATE dbo.ResultVersion SET status=?,confirmed_by=?,confirmed_at=SYSUTCDATETIME(),published_by=?,published_at=SYSUTCDATETIME() WHERE id=?",state,account,account,resultId);
            client.perform(upload("locked"+state,version(),token,image("png"))).andExpect(status().isConflict());
            client.perform(delete(path()+"/"+id).header("Authorization","Bearer "+token).contentType(MediaType.APPLICATION_JSON).content(imageJson.writeValueAsString(Map.of("roomId",roomId,"version",version())))).andExpect(status().isConflict());
            client.perform(get(path()+"/"+id+"/content").param("roomId",""+roomId).header("Authorization","Bearer "+token)).andExpect(status().isOk());
        }
    }
    @Test void auditFailureRollsBackBinaryLinkReceiptAndVersion() throws Exception {
        setupImages();String before=version();
        doThrow(new IllegalStateException("P40 audit fault")).when(images).audit(anyLong(),anyLong(),anyString());
        try { assertThrows(Exception.class,()->client.perform(upload("rollback",before,token,image("png")))); }
        finally { reset(images); }
        assertEquals(before,version());assertTrue(images.list(resultId).isEmpty());
        assertEquals(0,imageJdbc.queryForObject("SELECT COUNT(*) FROM dbo.FileObject WHERE delivery_type='database'",Integer.class));
        assertNull(images.receipt(keyPrefix+"rollback"));
    }
    @Test void concurrentFifthImageUsesTwoSqlConnectionsAndCannotExceedLimit() throws Exception {
        setupImages();for(int n=0;n<4;n++) add("initial"+n,"png");
        String old=version();var barrier=new java.util.concurrent.CyclicBarrier(2);
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var lab=(com.suncare.clinic.modules.clinical.repository.LabWorkspaceRepository)field("labRepository");
        doAnswer(invocation->{sessions.add(imageJdbc.queryForObject("SELECT @@SPID",Integer.class));barrier.await(15,java.util.concurrent.TimeUnit.SECONDS);return invocation.callRealMethod();}).when(lab).encounterId(orderId);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->client.perform(upload("raceA",old,token,image("png"))).andReturn().getResponse().getStatus());
            var b=pool.submit(()->client.perform(upload("raceB",old,token,image("jpg"))).andReturn().getResponse().getStatus());
            var statuses=new java.util.ArrayList<>(List.of(a.get(25,java.util.concurrent.TimeUnit.SECONDS),b.get(25,java.util.concurrent.TimeUnit.SECONDS)));java.util.Collections.sort(statuses);
            assertEquals(List.of(200,409),statuses);assertEquals(2,sessions.size());assertEquals(5,images.list(resultId).size());
        } finally { pool.shutdownNow();reset(lab); }
    }
    @Test void deleteAuditFailurePreservesBinaryAndLink() throws Exception {
        setupImages();long id=add("one","png").get("files").get(0).get("id").asLong();String before=version();
        doThrow(new IllegalStateException("Delete audit fault")).when(images).audit(anyLong(),anyLong(),anyString());
        try { assertThrows(Exception.class,()->client.perform(delete(path()+"/"+id).header("Authorization","Bearer "+token).contentType(MediaType.APPLICATION_JSON).content(imageJson.writeValueAsString(Map.of("roomId",roomId,"version",before))))); }
        finally { reset(images); }
        assertEquals(before,version());assertTrue(images.attached(resultId,id));assertNotNull(images.content(resultId,id));
    }
    @Test void imageWriteChecksDutyQueueAndAllowsStartedOrderAfterDeadline() throws Exception {
        setupImages();
        imageJdbc.update("UPDATE dbo.ClinicalOrder SET fully_paid_at=DATEADD(day,-11,SYSUTCDATETIME()),started_at=DATEADD(day,-2,SYSUTCDATETIME()),expires_at=DATEADD(day,-1,SYSUTCDATETIME()) WHERE id=?",orderId);
        add("afterDeadline","png");
        long staff=(long)field("doctorOneId");
        imageJdbc.update("UPDATE dbo.WorkAssignment SET ends_at=DATEADD(second,-1,SYSUTCDATETIME()) WHERE staff_id=? AND room_id=?",staff,roomId);
        client.perform(upload("outsideShift",version(),token,image("png"))).andExpect(status().isConflict());
        imageJdbc.update("UPDATE dbo.WorkAssignment SET ends_at=DATEADD(hour,1,SYSUTCDATETIME()) WHERE staff_id=? AND room_id=?",staff,roomId);
        imageJdbc.update("UPDATE dbo.ClinicalQueueEntry SET status='DONE',closed_at=SYSUTCDATETIME() WHERE order_id=?",orderId);
        client.perform(upload("doneQueue",version(),token,image("png"))).andExpect(status().isConflict());
    }
}
