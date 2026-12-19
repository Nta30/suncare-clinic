package com.suncare.clinic.modules.appointment;

import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","spring.sql.init.mode=never","suncare.bootstrap.admin.enabled=false",
        "suncare.clinical.carryover-enabled=false","suncare.clinical.expiry-enabled=false"})
class PatientDashboardIT extends PatientEmrIT {
    private Object base(String name) throws Exception {
        var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name);f.setAccessible(true);return f.get(this);
    }
    private Object emr(String name) throws Exception {
        var f=PatientEmrIT.class.getDeclaredField(name);f.setAccessible(true);return f.get(this);
    }
    private long encounter(long patientId,String suffix,String status) throws Exception {
        var method=OnsiteAppointmentBookingIT.class.getDeclaredMethod("previousEncounter",long.class,long.class,String.class,String.class);
        method.setAccessible(true);return (long)method.invoke(this,patientId,base("doctorTwoId"),suffix,status);
    }
    private JsonNode dashboard(String token) throws Exception {
        return mapper.readTree(((MockMvc)base("mvc")).perform(get("/api/patient/dashboard")
                .header("Authorization","Bearer "+token)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    private void upcoming() throws Exception {
        long patient=(long)base("patientOneId");
        for(int n=0;n<4;n++)encounter(patient,"DASHNEXT"+n,"PLANNED");
        encounter(patient,"DASHCANCELLED","CANCELLED");
        long expired=encounter(patient,"DASHENDED","PLANNED");
        db.update("UPDATE dbo.Appointment SET onsite_assignment_id=? WHERE id=(SELECT appointment_id FROM dbo.Encounter WHERE id=?)",base("assignmentOneId"),expired);
        db.update("UPDATE dbo.WorkAssignment SET starts_at=DATEADD(hour,-2,SYSUTCDATETIME()),ends_at=SYSUTCDATETIME() WHERE id=?",base("assignmentOneId"));
    }
    @Test void sqlOwnedCountsPublicationsAndShiftEndAreEnforced() throws Exception {
        upcoming();String token=(String)base("patientOneToken");
        var data=dashboard(token);
        assertEquals(4,data.get("upcomingCount").asLong());assertEquals(3,data.get("upcoming").size());
        assertEquals(2,data.get("completedCount").asLong());assertEquals(2,data.get("publishedResultCount").asLong());
        assertEquals(1,data.get("issuedPrescriptionCount").asLong());assertEquals(2,data.get("recentRecords").size());
        assertEquals(db.queryForObject("SELECT code FROM dbo.Patient WHERE id=?",String.class,base("patientOneId")),data.get("patient").get("code").asText());
        assertFalse(data.toString().contains("PRIVATE_"));
        assertEquals(0,dashboard((String)base("patientTwoToken")).get("completedCount").asLong());
        assertEquals(0,dashboard((String)base("patientTwoToken")).get("upcomingCount").asLong());
        // Even a FINAL diagnosis or a published result inside an unfinished encounter stays private.
        long foreign=encounter((long)base("patientTwoId"),"DASHFOREIGN","COMPLETED");
        db.update("UPDATE dbo.Appointment SET status='COMPLETED' WHERE id=(SELECT appointment_id FROM dbo.Encounter WHERE id=?)",foreign);
        db.update("UPDATE dbo.Prescription SET encounter_id=? WHERE id=?",foreign,emr("rx"));
        assertEquals(0,dashboard(token).get("issuedPrescriptionCount").asLong());
        assertEquals(1,dashboard((String)base("patientTwoToken")).get("issuedPrescriptionCount").asLong());
        assertEquals(2,dashboard(token).get("completedCount").asLong());
        db.update("UPDATE dbo.ResultVersion SET status='PUBLISHED',published_at=SYSUTCDATETIME() WHERE id=?",emr("draft"));
        assertEquals(2,dashboard(token).get("publishedResultCount").asLong());
        db.update("UPDATE dbo.Encounter SET status='WAITING_CLS',completed_at=NULL WHERE id=?",emr("rich"));
        data=dashboard(token);
        assertEquals(1,data.get("completedCount").asLong());assertEquals(0,data.get("publishedResultCount").asLong());
        assertEquals(0,data.get("updates").size());
        db.update("UPDATE dbo.WorkAssignment SET starts_at=DATEADD(hour,-2,SYSUTCDATETIME()),ends_at=SYSUTCDATETIME() WHERE id=?",base("assignmentTwoId"));
        assertEquals(0,dashboard(token).get("upcomingCount").asLong());
        var mvc=(MockMvc)base("mvc");
        mvc.perform(get("/api/patient/dashboard")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/patient/dashboard").header("Authorization","Bearer "+base("doctorToken"))).andExpect(status().isForbidden());
        String injected=mvc.perform(get("/api/patient/dashboard").param("patientId",base("patientTwoId").toString())
                .header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(data.get("patient"),mapper.readTree(injected).get("patient"));
        db.update("UPDATE dbo.Account SET status='LOCKED' WHERE id=?",base("accountOneId"));
        mvc.perform(get("/api/patient/dashboard").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }

    @Test @EnabledIfSystemProperty(named="suncare.browser",matches="true")
    void browserPatientLandingExistingScreensPrivacyAndRecovery() throws Exception {
        upcoming();String prefix=((String)base("prefix")).toLowerCase();
        db.update("""
                INSERT dbo.AccountRole(account_id,role_id,granted_by,granted_at)
                SELECT a.id,r.id,NULL,SYSUTCDATETIME() FROM dbo.Account a CROSS JOIN dbo.Role r
                WHERE a.staff_id=? AND r.code='SYSTEM_ADMIN'
                """,base("doctorOneId"));
        var config=Map.of("url","http://127.0.0.1:5180","login","p16.patient.one."+prefix,
                "emptyLogin","p16.patient.two."+prefix,"password",base("PASSWORD"),
                "expected",dashboard((String)base("patientOneToken")),"rich",emr("rich"),
                "admin","p16.doctor.a."+prefix,"doctor","p16.doctor.b."+prefix);
        var builder=new ProcessBuilder("node",Path.of("../frontend/tests/patient-dashboard.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("PATIENT_DASHBOARD_FIXTURE",mapper.writeValueAsString(config));
        builder.redirectErrorStream(true).redirectOutput(Path.of("target/patient-dashboard-browser.log").toFile());
        var process=builder.start();boolean done=process.waitFor(180,java.util.concurrent.TimeUnit.SECONDS);
        if(!done)process.destroyForcibly();assertTrue(done,"Browser timeout");assertEquals(0,process.exitValue(),"See target/patient-dashboard-browser.log");
    }
}
