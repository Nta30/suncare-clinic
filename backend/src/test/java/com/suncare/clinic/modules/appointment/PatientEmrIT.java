package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import java.util.*;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","spring.sql.init.mode=never","suncare.bootstrap.admin.enabled=false",
        "suncare.clinical.carryover-enabled=false","suncare.clinical.expiry-enabled=false"})
class PatientEmrIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    private MockMvc client;
    private String prefix,token;
    private long rich,none,hidden,service,imageService,actor,published,draft,imageResult,file,rx;
    private byte[] png;
    private Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    private Object fixture(String name,Class<?>[] types,Object... args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(this,args);
    }
    @BeforeEach void setupReadFixture() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        client=(MockMvc)field("mvc");prefix=(String)field("prefix");token=(String)field("patientOneToken");
        actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        rich=encounter("EMR_RICH","COMPLETED"); none=encounter("EMR_NONE","COMPLETED"); hidden=encounter("EMR_PRIVATE","IN_PROGRESS");
        db.update("UPDATE dbo.Encounter SET chief_complaint=N'EMR DEMO complaint',treatment_plan=N'EMR DEMO treatment',followup_note=N'EMR DEMO advice' WHERE id=?",rich);
        for(String type:List.of("FINAL","PRELIMINARY")) db.update("""
                INSERT dbo.Diagnosis(encounter_id,diagnosis_concept_id,diagnosis_code,description,diagnosis_type,is_primary,recorded_by)
                VALUES (?,?,?, ?,?,1,?)
                """,rich,field("diagnosisConceptId"),prefix,type.equals("FINAL")?"EMR DEMO FINAL":"PRIVATE_PRELIMINARY",type,actor);
        service=(long)fixture("clinicalOrderService",new Class<?>[0]);
        imageService=db.queryForObject("""
                INSERT dbo.Service(code,name,service_type,result_type,is_active) OUTPUT INSERTED.id
                VALUES (?,N'EMR DEMO imaging','CLS','IMAGING',1)
                """,Long.class,prefix+"EMRIMG");
        long order=order(service,"NUMERIC"),imaging=order(imageService,"IMAGE");
        published=result(order,1,"PUBLISHED",null,"EMR DEMO LAB report");
        draft=result(order,2,"DRAFT",published,"PRIVATE_RESULT_DRAFT");
        imageResult=result(imaging,1,"PUBLISHED",null,"EMR DEMO imaging report");
        db.update("UPDATE dbo.ResultVersion SET conclusion=N'EMR DEMO imaging conclusion' WHERE id=?",imageResult);
        db.update("""
                INSERT dbo.ResultValue(result_version_id,line_no,analyte_name,numeric_value,unit,reference_text,abnormal_flag,sort_order)
                VALUES (?,1,N'EMR DEMO numeric',123456789012.123456,N'U/L',N'EMR DEMO reference','HIGH',1)
                """,published);
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(60,40,BufferedImage.TYPE_INT_RGB),"png",bytes);png=bytes.toByteArray();
        file=db.queryForObject("""
                INSERT dbo.FileObject(cloudinary_public_id,url,resource_type,delivery_type,original_name,media_type,byte_size,uploaded_by,access_class,status,binary_data)
                OUTPUT INSERTED.id VALUES (NULL,NULL,'IMAGE','database','emr-demo.png','image/png',?,?,'MEDICAL','ACTIVE',?)
                """,Long.class,png.length,actor,png);
        db.update("INSERT dbo.ResultAttachment(result_version_id,file_id) VALUES (?,?)",imageResult,file);
        long drug=(long)fixture("prescriptionDrug",new Class<?>[]{String.class,boolean.class},"EMR",true);
        rx=db.queryForObject("INSERT dbo.Prescription(code,encounter_id,status,prescribed_by,issued_at,instruction) OUTPUT INSERTED.id VALUES (?,?,'ISSUED',?,SYSUTCDATETIME(),N'EMR DEMO prescription advice')",Long.class,prefix+"RXISSUED",rich,actor);
        db.update("INSERT dbo.Prescription(code,encounter_id,status,prescribed_by,instruction) VALUES (?,?,'DRAFT',?,N'PRIVATE_RX_DRAFT')",prefix+"RXDRAFT",rich,actor);
        db.update("""
                INSERT dbo.PrescriptionItem(prescription_id,line_no,drug_id,drug_name,strength,unit,dose,dose_unit,route,frequency,duration_days,quantity,dispensing_unit,instruction)
                VALUES (?,1,?,N'EMR DEMO medicine',N'500 mg',N'box',N'1',N'tablet',N'oral',N'twice daily',5,10,N'tablets',N'EMR DEMO after meals')
                """,rx,drug);
    }
    private long encounter(String suffix,String state) throws Exception {
        long id=(long)fixture("previousEncounter",new Class<?>[]{long.class,long.class,String.class,String.class},field("patientOneId"),field("doctorOneId"),suffix,state);
        if(state.equals("COMPLETED")) db.update("UPDATE dbo.Appointment SET status='COMPLETED' WHERE id=(SELECT appointment_id FROM dbo.Encounter WHERE id=?)",id);
        return id;
    }
    private long order(long serviceId,String suffix) throws Exception {
        return db.queryForObject("""
                INSERT dbo.ClinicalOrder(code,encounter_id,service_id,performing_department_id,ordered_by,indication,status,started_at,completed_at)
                OUTPUT INSERTED.id VALUES (?,?,?,?,?,N'PRIVATE_INDICATION','COMPLETED',SYSUTCDATETIME(),SYSUTCDATETIME())
                """,Long.class,prefix+suffix,rich,serviceId,field("labDepartmentId"),actor);
    }
    private long result(long order,int version,String status,Long replaces,String description) {
        return db.queryForObject("""
                INSERT dbo.ResultVersion(order_id,version_no,status,description,authored_by,confirmed_by,confirmed_at,published_by,published_at,replaces_version_id,correction_reason)
                OUTPUT INSERTED.id VALUES (?,?,?,?,?,?,SYSUTCDATETIME(),?,CASE WHEN ?='PUBLISHED' THEN SYSUTCDATETIME() ELSE NULL END,?,N'DEMO successor fixture')
                """,Long.class,order,version,status,description,actor,actor,actor,status,replaces);
    }
    @AfterEach void cleanupExtraImageService() {
        // Put only this test's imaging order under the existing fixture cleanup scope.
        if(imageService!=0) { db.update("UPDATE dbo.ClinicalOrder SET service_id=? WHERE service_id=?",service,imageService);db.update("DELETE dbo.Service WHERE id=?",imageService); }
    }
    private JsonNode read(String path,String actorToken) throws Exception {
        return mapper.readTree(client.perform(get(path).header("Authorization","Bearer "+actorToken)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }
    @Test void filtersSearchAndPublicDetailMatchSqlWithoutLeakingInternalOrDraftData() throws Exception {
        String root="/api/patient/medical-records";
        assertEquals(2,read(root,token).get("totalElements").asInt());
        assertEquals(1,read(root+"?filter=WITH_CLS",token).get("totalElements").asInt());
        assertEquals(1,read(root+"?filter=WITHOUT_CLS",token).get("totalElements").asInt());
        assertEquals(1,read(root+"?filter=WITH_PRESCRIPTION",token).get("totalElements").asInt());
        String code=db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,rich);
        assertEquals(1,read(root+"?search="+code,token).get("totalElements").asInt());
        assertEquals(0,read(root+"?search=%25",token).get("totalElements").asInt());
        for(String query:List.of("filter=INVALID","page=0","search="+"a".repeat(101))) client.perform(get(root+"?"+query).header("Authorization","Bearer "+token)).andExpect(status().isBadRequest());
        var detail=read(root+"/"+rich,token);
        assertEquals(2,detail.get("orders").size());assertEquals(2,detail.get("results").size());assertEquals(1,detail.get("prescriptions").size());
        assertEquals(1,detail.get("clinical").get("diagnoses").size());
        String raw=client.perform(get(root+"/"+rich).header("Authorization","Bearer "+token)).andReturn().getResponse().getContentAsString();
        assertTrue(raw.contains(db.queryForObject("SELECT numeric_value FROM dbo.ResultValue WHERE result_version_id=?",java.math.BigDecimal.class,published).toPlainString()));
        assertFalse(detail.toString().contains("PRIVATE_"));
        assertEquals("tablet",detail.get("prescriptions").get(0).get("items").get(0).get("doseUnit").asText());
        assertEquals(0,read(root+"/"+none,token).get("orders").size());
        assertEquals(0,read(root,(String)field("patientTwoToken")).get("totalElements").asInt());
        assertEquals(2,read(root+"?patientId="+field("patientTwoId"),token).get("totalElements").asInt());
    }
    @Test void ownershipPublicationImagesAndCurrentAccountAreRechecked() throws Exception {
        String path="/api/patient/medical-records/"+rich;
        String image=path+"/results/"+imageResult+"/attachments/"+file+"/content";
        assertArrayEquals(png,client.perform(get(image).header("Authorization","Bearer "+token)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsByteArray());
        for(String url:List.of(path,image,path+"/results/"+imageResult+"/attachments")) {
            client.perform(get(url).header("Authorization","Bearer "+field("patientTwoToken"))).andExpect(status().isNotFound());
            client.perform(get(url).header("Authorization","Bearer "+field("doctorToken"))).andExpect(status().isForbidden());
            client.perform(get(url)).andExpect(status().isUnauthorized());
        }
        client.perform(get("/api/patient/medical-records/"+hidden).header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        client.perform(get(path+"/results/"+draft+"/attachments").header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        db.update("UPDATE dbo.ResultVersion SET status='CONFIRMED' WHERE id=?",imageResult);
        client.perform(get(image).header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        db.update("UPDATE dbo.Encounter SET status='IN_PROGRESS' WHERE id=?",rich);
        client.perform(get(path).header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        db.update("UPDATE dbo.Account SET status='LOCKED' WHERE id=?",field("accountOneId"));
        client.perform(get("/api/patient/medical-records").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }
    @Test @EnabledIfSystemProperty(named="suncare.browser",matches="true")
    void patientEmrOnRealBrowserAndSqlServer() throws Exception {
        for(int i=0;i<10;i++) encounter("EXTRA"+i,"COMPLETED");
        var config=new HashMap<String,Object>();
        config.put("rich",rich);config.put("none",none);config.put("imageResult",imageResult);config.put("file",file);config.put("draft",draft);
        config.put("code",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,rich));
        config.put("noneCode",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,none));
        config.put("login","p16.patient.one."+prefix.toLowerCase());config.put("emptyLogin","p16.patient.two."+prefix.toLowerCase());
        config.put("password",field("PASSWORD"));config.put("url","http://127.0.0.1:5178");
        config.put("expected",read("/api/patient/medical-records/"+rich,token));
        config.put("numericSql",db.queryForObject("SELECT numeric_value FROM dbo.ResultValue WHERE result_version_id=?",java.math.BigDecimal.class,published).toPlainString());
        var builder=new ProcessBuilder("node",Path.of("../frontend/tests/patient-emr.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("PATIENT_EMR_FIXTURE",mapper.writeValueAsString(config));
        builder.redirectErrorStream(true).redirectOutput(Path.of("target/patient-emr-browser.log").toFile());
        var process=builder.start();boolean done=process.waitFor(240,java.util.concurrent.TimeUnit.SECONDS);
        if(!done) process.destroyForcibly();assertTrue(done,"Browser timeout");assertEquals(0,process.exitValue(),"See target/patient-emr-browser.log");
    }
}
