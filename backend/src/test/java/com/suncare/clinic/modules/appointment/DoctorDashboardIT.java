package com.suncare.clinic.modules.appointment;

import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","spring.sql.init.mode=never","suncare.bootstrap.admin.enabled=false",
        "suncare.clinical.carryover-enabled=false","suncare.clinical.expiry-enabled=false"})
class DoctorDashboardIT extends PatientEmrIT {
    private Object field(Class<?> owner,String name) throws Exception {
        var f=owner.getDeclaredField(name);f.setAccessible(true);return f.get(this);
    }
    private Object base(String name) throws Exception { return field(OnsiteAppointmentBookingIT.class,name); }
    private long rich() throws Exception { return (long)field(PatientEmrIT.class,"rich"); }
    private MockMvc client() throws Exception { return (MockMvc)base("mvc"); }
    private JsonNode dashboard(String token) throws Exception {
        return mapper.readTree(client().perform(get("/api/doctor/dashboard").header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andReturn().getResponse().getContentAsString());
    }
    private void prepare() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        db.update("UPDATE dbo.Encounter SET status='WAITING_CLS',completed_at=NULL WHERE id=?",rich());
        db.update("UPDATE dbo.Appointment SET status='BOOKED' WHERE id=(SELECT appointment_id FROM dbo.Encounter WHERE id=?)",rich());
        db.update("UPDATE dbo.WorkAssignment SET work_date=? WHERE id=?",LocalDate.now(ZoneId.of("Asia/Saigon")),base("assignmentTwoId"));
        var method=OnsiteAppointmentBookingIT.class.getDeclaredMethod("previousEncounter",long.class,long.class,String.class,String.class);
        method.setAccessible(true);
        method.invoke(this,base("patientOneId"),base("doctorOneId"),"DASHPLANNED","PLANNED");
        method.invoke(this,base("patientTwoId"),base("doctorTwoId"),"DASHFOREIGN","IN_PROGRESS");
    }
    @Test void countsOwnershipCurrentPublishedVersionsAndRevocation() throws Exception {
        prepare();String token=(String)base("doctorToken");var data=dashboard(token);
        assertEquals(4,data.get("assignedCount").asLong());assertEquals(4,data.get("todayCount").asLong());
        assertEquals(1,data.get("waitingCount").asLong());assertEquals(1,data.get("inProgressCount").asLong());
        assertEquals(1,data.get("waitingClsCount").asLong());assertEquals(2,data.get("reviewCount").asLong());
        assertEquals(2,data.get("unfinishedCount").asLong());assertEquals(2,data.get("pendingVisits").size());
        assertFalse(data.toString().contains("PRIVATE_"));assertFalse(data.toString().contains("DASHFOREIGN"));
        assertEquals(1,dashboard((String)base("doctorTwoToken")).get("assignedCount").asLong());
        assertEquals(0,dashboard((String)base("doctorTwoToken")).get("reviewCount").asLong());
        db.update("UPDATE dbo.Staff SET is_active=0 WHERE id=?",base("doctorTwoId"));
        client().perform(get("/api/doctor/dashboard").header("Authorization","Bearer "+base("doctorTwoToken"))).andExpect(status().isForbidden());
        db.update("UPDATE dbo.Staff SET is_active=1 WHERE id=?",base("doctorTwoId"));
        // Publishing a successor still counts one result per order; a review of the old version cannot hide it.
        long published=(long)field(PatientEmrIT.class,"published"),draft=(long)field(PatientEmrIT.class,"draft");
        long actor=(long)field(PatientEmrIT.class,"actor");
        db.update("INSERT dbo.ClinicalReview(encounter_id,result_version_id,reviewed_by,reviewed_at,assessment) VALUES (?,?,?,SYSUTCDATETIME(),N'Dashboard test review')",rich(),published,actor);
        assertEquals(1,dashboard(token).get("reviewCount").asLong());
        db.update("UPDATE dbo.ResultVersion SET status='PUBLISHED',published_at=SYSUTCDATETIME() WHERE id=?",draft);
        assertEquals(2,dashboard(token).get("reviewCount").asLong());
        var ignored=mapper.readTree(client().perform(get("/api/doctor/dashboard").param("doctorId",base("doctorTwoId").toString())
                .header("Authorization","Bearer "+token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(4,ignored.get("assignedCount").asLong());
        assertEquals(1,data.get("upcomingShifts").size());
        db.update("UPDATE dbo.WorkAssignment SET starts_at=DATEADD(hour,-2,SYSUTCDATETIME()),ends_at=SYSUTCDATETIME() WHERE id=?",base("assignmentOneId"));
        assertEquals(0,dashboard(token).get("upcomingShifts").size());
        // Changing appointment ownership changes both counters and previews immediately.
        db.update("UPDATE dbo.Appointment SET doctor_id=? WHERE doctor_id=? AND code LIKE ?",base("doctorTwoId"),base("doctorOneId"),base("prefix")+"%");
        var empty=dashboard(token);assertEquals(0,empty.get("assignedCount").asLong());
        assertEquals(0,empty.get("todayVisits").size());assertEquals(0,empty.get("reviewCount").asLong());
        client().perform(get("/api/doctor/dashboard")).andExpect(status().isUnauthorized());
        client().perform(get("/api/doctor/dashboard").header("Authorization","Bearer "+base("patientOneToken"))).andExpect(status().isForbidden());
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Account a ON a.id=ar.account_id JOIN dbo.Role r ON r.id=ar.role_id WHERE a.staff_id=? AND r.code='DOCTOR'",base("doctorOneId"));
        client().perform(get("/api/doctor/dashboard").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        db.update("UPDATE dbo.Account SET status='LOCKED' WHERE staff_id=?",base("doctorTwoId"));
        client().perform(get("/api/doctor/dashboard").header("Authorization","Bearer "+base("doctorTwoToken"))).andExpect(status().isUnauthorized());
    }
    @Test @EnabledIfSystemProperty(named="suncare.browser",matches="true")
    void browserLandingNavigationResponsiveAndRecovery() throws Exception {
        prepare();String prefix=((String)base("prefix")).toLowerCase();
        db.update("DELETE dbo.Encounter WHERE code=?",base("prefix")+"EDASHFOREIGN");
        db.update("DELETE dbo.Appointment WHERE code=?",base("prefix")+"DASHFOREIGN");
        var config=Map.of("url","http://127.0.0.1:5182","login","p16.doctor.a."+prefix,
                "emptyLogin","p16.doctor.b."+prefix,"password",base("PASSWORD"),
                "expected",dashboard((String)base("doctorToken")),"rich",rich());
        var builder=new ProcessBuilder("node",Path.of("../frontend/tests/doctor-dashboard.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("DOCTOR_DASHBOARD_FIXTURE",mapper.writeValueAsString(config));
        builder.redirectErrorStream(true).redirectOutput(Path.of("target/doctor-dashboard-browser.log").toFile());
        var process=builder.start();boolean done=process.waitFor(180,java.util.concurrent.TimeUnit.SECONDS);
        if(!done)process.destroyForcibly();assertTrue(done,"Browser timeout");assertEquals(0,process.exitValue(),"See target/doctor-dashboard-browser.log");
    }
}
