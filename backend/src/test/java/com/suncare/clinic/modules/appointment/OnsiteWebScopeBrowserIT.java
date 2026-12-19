package com.suncare.clinic.modules.appointment;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="suncare.browser", matches="true")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT, properties={
        "server.port=8081", "spring.flyway.enabled=false", "spring.sql.init.mode=never",
        "suncare.bootstrap.admin.enabled=false", "suncare.clinical.carryover-enabled=false",
        "suncare.clinical.expiry-enabled=false"})
class OnsiteWebScopeBrowserIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;

    private Object field(String name) throws Exception {
        var value=OnsiteAppointmentBookingIT.class.getDeclaredField(name);
        value.setAccessible(true); return value.get(this);
    }
    private Object fixture(String name, Class<?>[] types, Object... args) throws Exception {
        var method=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name, types);
        method.setAccessible(true); return method.invoke(this,args);
    }

    @Test void patientBooksAndAssignedDoctorStartsFromWeb() throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        var payload = new java.util.HashMap<String, Object>();
        payload.put("patientToken", field("patientOneToken"));
        payload.put("otherPatientToken", field("patientTwoToken"));
        payload.put("doctorToken", field("doctorToken"));
        payload.put("otherDoctorToken", field("doctorTwoToken"));
        payload.put("doctorName", db.queryForObject("SELECT full_name FROM dbo.Staff WHERE id=?", String.class, field("doctorOneId")));
        payload.put("specialtyId", field("specialtyId"));
        payload.put("date", field("workDate").toString());
        payload.put("symptoms", field("prefix") + " - Ho va dau hong tu hai ngay, thong tin tu khai");
        payload.put("url", "http://127.0.0.1:5178");
        payload.put("output", Path.of("target").toAbsolutePath().toString());
        var builder = new ProcessBuilder("node", Path.of("../frontend/tests/onsite-booking-handoff.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST", Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("ONSITE_HANDOFF_FIXTURE", new tools.jackson.databind.ObjectMapper().writeValueAsString(payload));
        builder.redirectErrorStream(true).redirectOutput(Path.of("target/r08weba-browser.log").toFile());
        var process = builder.start();
        boolean done = process.waitFor(240, TimeUnit.SECONDS);
        if (!done) process.destroyForcibly();
        assertTrue(done, "Browser timed out");
        assertEquals(0, process.exitValue(), "See target/r08weba-browser.log");
        long appointment = db.queryForObject("SELECT id FROM dbo.Appointment WHERE patient_id=?", Long.class, field("patientOneId"));
        assertEquals(field("doctorOneId"), db.queryForObject("SELECT doctor_id FROM dbo.Appointment WHERE id=?", Long.class, appointment));
        assertEquals("BOOKED", db.queryForObject("SELECT status FROM dbo.Appointment WHERE id=?", String.class, appointment));
        assertEquals(payload.get("symptoms"), db.queryForObject("SELECT symptoms FROM dbo.PrevisitResponse WHERE appointment_id=?", String.class, appointment));
        long encounter = db.queryForObject("SELECT id FROM dbo.Encounter WHERE appointment_id=? AND status='IN_PROGRESS'", Long.class, appointment);
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.EncounterHistorySnapshot WHERE encounter_id=?", Integer.class, encounter));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=?", Integer.class, encounter));
    }

    @Test void onsiteWebRoutesAndCatalogsUseRealApiWithoutOnlineOrRefund() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long staff=(long)field("doctorOneId");
        long account=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},staff);
        fixture("grantRole",new Class<?>[]{long.class,String.class},account,"SYSTEM_ADMIN");
        fixture("grantRole",new Class<?>[]{long.class,String.class},account,"DEPARTMENT_HEAD");
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Role r ON r.id=ar.role_id WHERE ar.account_id=? AND r.code='LAB_STAFF'",account);
        long term=db.queryForObject("""
                INSERT dbo.DepartmentHeadAssignment(staff_id,department_id,valid_from,assigned_by)
                OUTPUT INSERTED.id VALUES (?,?,?,?)
                """,Long.class,staff,field("departmentId"),LocalDateTime.now().minusDays(1),account);
        try {
            fixture("bookEncounterForStart",new Class<?>[]{String.class},"web-scope");
            var payload=Map.of("token",field("doctorToken"),"patientToken",field("patientOneToken"),
                    "emptyPatientToken",field("patientTwoToken"),"date",field("workDate").toString(),
                    "url","http://127.0.0.1:5178","output",Path.of("target").toAbsolutePath().toString());
            var builder=new ProcessBuilder("node",Path.of("../frontend/tests/onsite-web-scope.cjs").toAbsolutePath().toString());
            builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
            builder.environment().put("ONSITE_SCOPE_FIXTURE",new tools.jackson.databind.ObjectMapper().writeValueAsString(payload));
            builder.redirectErrorStream(true).redirectOutput(Path.of("target/r06a-browser.log").toFile());
            var process=builder.start(); boolean done=process.waitFor(180,TimeUnit.SECONDS);
            if(!done) process.destroyForcibly();
            assertTrue(done,"Browser timed out"); assertEquals(0,process.exitValue(),"See target/r06a-browser.log");
        } finally { db.update("DELETE dbo.DepartmentHeadAssignment WHERE id=?",term); }
    }
}
