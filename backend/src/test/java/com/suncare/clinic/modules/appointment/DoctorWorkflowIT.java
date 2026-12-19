package com.suncare.clinic.modules.appointment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT, properties={
        "server.port=8081", "spring.flyway.enabled=false", "suncare.clinical.carryover-enabled=false",
        "suncare.clinical.expiry-enabled=false", "suncare.billing.facility-name=Workflow Test Clinic",
        "suncare.billing.facility-address=Fictional test address"})
class DoctorWorkflowIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    private MockMvc client;
    private String cashier;
    @Autowired ObjectMapper mapper;
    @org.junit.jupiter.api.BeforeEach void useFixtureClient() throws Exception { client=(MockMvc)field("mvc"); }

    private Object field(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name); f.setAccessible(true); return f.get(this);
    }
    private Object fixture(String name, Class<?>[] types, Object...args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types); m.setAccessible(true); return m.invoke(this,args);
    }
    private String token() throws Exception { return (String)field("doctorToken"); }
    private MockHttpServletRequestBuilder command(long encounter,String suffix,Object body) throws Exception {
        return post("/api/doctor/encounters/"+encounter+suffix).header("Authorization","Bearer "+token())
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body));
    }
    private void pay(long invoice,int amount,String key) throws Exception {
        if (cashier == null) cashier=(String)fixture("cashierToken",new Class<?>[0]);
        client.perform((MockHttpServletRequestBuilder)fixture("cashRequest",new Class<?>[]{long.class,String.class,String.class,String.class},
                invoice,cashier,field("prefix")+key,"{\"amount\":"+amount+"}"))
                .andExpect(status().isOk());
    }
    private String state(long id) { return db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,id); }
    @org.junit.jupiter.api.AfterEach void cleanupResumeAudit() throws Exception {
        db.update("DELETE dbo.AuditEvent WHERE action='ENCOUNTER_RESUMED' AND actor_id=?",
                fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId")));
    }
    private Map<String,Object> diagnosis() throws Exception {
        return Map.of("diagnosisConceptId",field("diagnosisConceptId"),"description","Workflow DEMO",
                "diagnosisType","FINAL","isPrimary",true);
    }
    private long publishFixture(long order) throws Exception {
        // Only the result fixture is synthetic; payment, review, resume and completion use real APIs.
        long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        db.update("UPDATE dbo.ClinicalOrder SET status='COMPLETED',started_at=SYSUTCDATETIME(),completed_at=SYSUTCDATETIME() WHERE id=?",order);
        return db.queryForObject("""
                INSERT dbo.ResultVersion(order_id,version_no,status,description,authored_by,confirmed_by,confirmed_at,published_by,published_at)
                OUTPUT INSERTED.id VALUES (?,1,'PUBLISHED',N'Workflow fictional result',?,?,SYSUTCDATETIME(),?,SYSUTCDATETIME())
                """,Long.class,order,actor,actor,actor);
    }
    private void review(long encounter,long result) throws Exception {
        String version=db.queryForObject("SELECT version FROM dbo.ResultVersion WHERE id=?",(rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),result);
        client.perform(command(encounter,"/clinical-results/"+result+"/review",Map.of("version",version,"assessment","Reviewed DEMO")))
                .andExpect(status().isOk());
    }

    @Test void paymentReviewAndResumeGatesPreserveExistingInvoices() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long[] orders=(long[])fixture("labSetup",new Class<?>[]{boolean.class},false);
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,orders[0]);
        long cls=db.queryForObject("SELECT invoice_id FROM dbo.InvoiceLine WHERE order_id=?",Long.class,orders[0]);
        long exam=db.queryForObject("SELECT id FROM dbo.Invoice WHERE encounter_id=? AND id<>?",Long.class,encounter,cls);
        client.perform(command(encounter,"/clinical/diagnoses",diagnosis())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLINICAL_TREATMENT_NOT_READY"));
        pay(cls,450000,"cls-paid");
        assertEquals("IN_PROGRESS",state(encounter));
        client.perform((MockHttpServletRequestBuilder)fixture("labRequest",new Class<?>[]{long.class,String.class,String.class,String.class,String.class},
                orders[0],"accept",token(),field("prefix")+"blocked",fixture("labBody",new Class<?>[]{long.class,boolean.class},orders[0],true)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ENCOUNTER_OUTSTANDING"));
        client.perform((MockHttpServletRequestBuilder)fixture("cashRequest",new Class<?>[]{long.class,String.class,String.class,String.class},
                exam,cashier,field("prefix")+"exam-part","{\"amount\":200000}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FULL_PAYMENT_REQUIRED"));
        assertEquals("IN_PROGRESS",state(encounter));
        pay(exam,500000,"exam-paid"); assertEquals("WAITING_CLS",state(encounter));
        pay(exam,500000,"exam-paid"); // Same receipt must not create a payment or transition twice.
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='WAITING_CLS'",Integer.class,encounter));
        client.perform(command(encounter,"/start",Map.of("presenceConfirmed",true))).andExpect(status().isConflict());
        long first=publishFixture(orders[0]); review(encounter,first);
        client.perform(command(encounter,"/start",Map.of("presenceConfirmed",true))).andExpect(status().isConflict());
        long second=publishFixture(orders[1]); review(encounter,second);
        client.perform(command(encounter,"/start",Map.of("presenceConfirmed",true))).andExpect(status().isOk());
        client.perform(command(encounter,"/clinical/diagnoses",diagnosis())).andExpect(status().isOk());
        client.perform(command(encounter,"/complete",Map.of("completionConfirmed",true))).andExpect(status().isOk());
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=?",Integer.class,encounter));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=? AND l.line_type='EXAMINATION'",Integer.class,encounter));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=?",Integer.class,encounter));
    }

    @Test void noClinicalOrdersStillAllowsDiagnosisBeforePaymentAndOptionalPrescription() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long encounter=(long)fixture("startedEncounter",new Class<?>[]{String.class},"workflow-no-cls");
        client.perform(command(encounter,"/clinical/diagnoses",diagnosis())).andExpect(status().isOk());
        client.perform(command(encounter,"/complete",Map.of("completionConfirmed",true))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ENCOUNTER_OUTSTANDING"));
    }

    @Test void realLabLifecycleKeepsEncounterWaitingUntilEveryResultIsReviewed() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        // The existing isolated fixture seeds a currently active LAB duty, with automatic cleanup.
        // Every business transition below uses the real API, not status updates or mocked results.
        long[] orders=(long[])fixture("labSetup",new Class<?>[]{boolean.class},true);
        long room=(long)field("labRoom");
        long encounter=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,orders[0]);
        String financialBefore=financialSnapshot(encounter);
        assertEquals("WAITING_CLS",state(encounter));
        client.perform(get("/api/lab/orders").param("roomId",Long.toString(room)).header("Authorization","Bearer "+token()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        System.out.println("LAB_FLOW READY: orders=2, Encounter=WAITING_CLS");
        for(long order:orders) {
            for(String action:List.of("accept","start")) {
                String body=(String)fixture("labBody",new Class<?>[]{long.class,boolean.class},order,action.equals("accept"));
                String key=field("prefix")+action+order;
                for(int retry=0;retry<2;retry++) client.perform((MockHttpServletRequestBuilder)fixture("labRequest",
                        new Class<?>[]{long.class,String.class,String.class,String.class,String.class},order,action,token(),key,body))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value(action.equals("accept")?"ACCEPTED":"IN_PROGRESS"));
                assertEquals("WAITING_CLS",state(encounter));
                System.out.println("LAB_FLOW "+action+": Encounter=WAITING_CLS");
            }
            Object body=fixture("resultBody",new Class<?>[]{long.class,String.class,List.class},order,null,List.of());
            var saved=(tools.jackson.databind.JsonNode)fixture("resultSave",new Class<?>[]{long.class,String.class,Object.class},
                    order,"flow-save-"+order,body);
            long result=saved.get("result").get("id").asLong();
            for(String action:List.of("confirm","publish")) {
                String version=db.queryForObject("SELECT version FROM dbo.ResultVersion WHERE id=?",(rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),result);
                String orderVersion=db.queryForObject("SELECT version FROM dbo.ClinicalOrder WHERE id=?",(rs,n)->Base64.getEncoder().encodeToString(rs.getBytes(1)),order);
                var transition=post("/api/lab/orders/"+order+"/results/"+result+"/"+action)
                        .header("Authorization","Bearer "+token()).header("Idempotency-Key",field("prefix")+action+result)
                        .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(Map.of(
                                "roomId",room,"version",version,"orderVersion",orderVersion)));
                client.perform(transition).andExpect(status().isOk());
                client.perform(transition).andExpect(status().isOk());
                assertEquals("WAITING_CLS",state(encounter));
            }
            assertEquals("COMPLETED",db.queryForObject("SELECT status FROM dbo.ClinicalOrder WHERE id=?",String.class,order));
            assertEquals("DONE",db.queryForObject("SELECT status FROM dbo.ClinicalQueueEntry WHERE order_id=?",String.class,order));
            client.perform(command(encounter,"/start",Map.of("presenceConfirmed",true))).andExpect(status().isConflict());
            review(encounter,result);
            assertEquals("WAITING_CLS",state(encounter));
            if(order==orders[0]) client.perform(command(encounter,"/start",Map.of("presenceConfirmed",true)))
                    .andExpect(status().isConflict());
            System.out.println("LAB_FLOW published/reviewed: Encounter=WAITING_CLS");
        }
        client.perform(command(encounter,"/start",Map.of("presenceConfirmed",true))).andExpect(status().isOk());
        assertEquals("IN_PROGRESS",state(encounter));
        System.out.println("LAB_FLOW doctor resumed after all reviews: Encounter=IN_PROGRESS");
        client.perform(command(encounter,"/complete",Map.of("completionConfirmed",true)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FINAL_DIAGNOSIS_REQUIRED"));
        client.perform(command(encounter,"/clinical/diagnoses",diagnosis())).andExpect(status().isOk());
        client.perform(command(encounter,"/complete",Map.of("completionConfirmed",true))).andExpect(status().isOk());
        assertEquals("COMPLETED",state(encounter));
        assertEquals(financialBefore,financialSnapshot(encounter));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.ResultVersion WHERE order_id IN (?,?)",Integer.class,orders[0],orders[1]));
        assertEquals(2,db.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id IN (?,?)",Integer.class,orders[0],orders[1]));
        System.out.println("LAB_FLOW COMPLETE: Encounter=COMPLETED; invoices/payments/allocations unchanged; no duplicate results/queues");
    }

    private String financialSnapshot(long encounter) {
        return db.queryForObject("""
                SELECT (SELECT (SELECT i.* FROM dbo.Invoice i WHERE i.encounter_id=? ORDER BY i.id FOR JSON PATH) invoices,
                    (SELECT l.* FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=? ORDER BY l.id FOR JSON PATH) lines,
                    (SELECT p.* FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=? ORDER BY p.id FOR JSON PATH) payments,
                    (SELECT a.* FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id WHERE i.encounter_id=? ORDER BY a.id FOR JSON PATH) allocations
                FOR JSON PATH,WITHOUT_ARRAY_WRAPPER)
                """,String.class,encounter,encounter,encounter,encounter);
    }

    @Test @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="suncare.browser",matches="true")
    void bothBranchesInBrowserAndReload() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long none=(long)fixture("startedEncounter",new Class<?>[]{String.class},"workflow-browser-none");
        long[] orders=(long[])fixture("labSetup",new Class<?>[]{boolean.class},true);
        long cls=db.queryForObject("SELECT encounter_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,orders[0]);
        var results=new ArrayList<Long>(); for(long order:orders) results.add(publishFixture(order));
        var config=new HashMap<String,Object>();
        config.put("token",token()); config.put("none",none); config.put("cls",cls); config.put("results",results);
        config.put("loginName","p16.doctor.a."+field("prefix").toString().toLowerCase()); config.put("password",field("PASSWORD"));
        config.put("diagnosisConceptId",field("diagnosisConceptId")); config.put("cashierToken",field("doctorTwoToken"));
        config.put("date",field("workDate").toString()); config.put("url","http://127.0.0.1:5178");
        config.put("noneCode",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,none));
        config.put("clsCode",db.queryForObject("SELECT code FROM dbo.Encounter WHERE id=?",String.class,cls));
        var builder=new ProcessBuilder("node",java.nio.file.Path.of("../frontend/tests/doctor-workflow.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",java.nio.file.Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("WORKFLOW_FIXTURE",mapper.writeValueAsString(config));
        builder.redirectErrorStream(true).redirectOutput(java.nio.file.Path.of("target/doctor-workflow-browser.log").toFile());
        var process=builder.start(); boolean done=process.waitFor(180,java.util.concurrent.TimeUnit.SECONDS);
        if(!done) process.destroyForcibly(); assertTrue(done,"Browser timeout"); assertEquals(0,process.exitValue(),"See target/doctor-workflow-browser.log");
    }
}
