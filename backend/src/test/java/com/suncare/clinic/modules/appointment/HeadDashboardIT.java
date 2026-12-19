package com.suncare.clinic.modules.appointment;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.annotation.DirtiesContext(classMode=org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={"server.port=8081",
        "spring.flyway.enabled=false","spring.sql.init.mode=never","suncare.bootstrap.admin.enabled=false",
        "suncare.clinical.carryover-enabled=false","suncare.clinical.expiry-enabled=false"})
class HeadDashboardIT extends OnsiteAppointmentBookingIT {
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    private final List<Long> terms=new ArrayList<>();
    private Object field(String name) throws Exception { var f=OnsiteAppointmentBookingIT.class.getDeclaredField(name);f.setAccessible(true);return f.get(this); }
    private Object fixture(String name,Class<?>[] types,Object... args) throws Exception {
        var m=OnsiteAppointmentBookingIT.class.getDeclaredMethod(name,types);m.setAccessible(true);return m.invoke(this,args);
    }
    @AfterEach void cleanHeadTerms() { for(long id:terms) db.update("DELETE dbo.DepartmentHeadAssignment WHERE id=?",id);terms.clear(); }
    private MockMvc client() throws Exception { return (MockMvc)field("mvc"); }
    private String token() throws Exception { return (String)field("doctorToken"); }
    private JsonNode read(Long department) throws Exception {
        return mapper.readTree(client().perform(get("/api/head/dashboard"+(department==null?"":"?departmentId="+department)).header("Authorization","Bearer "+token()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString());
    }
    private void setupHead() throws Exception {
        assertEquals("SuncareClinicMigrationTest",db.queryForObject("SELECT DB_NAME()",String.class));
        long actor=(long)fixture("accountIdForStaff",new Class<?>[]{long.class},field("doctorOneId"));
        fixture("grantRole",new Class<?>[]{long.class,String.class},actor,"DEPARTMENT_HEAD");
        for(String field:List.of("departmentId","labDepartmentId")) {
            if(field.equals("labDepartmentId")) fixture("clinicalOrderService",new Class<?>[0]);
            terms.add(db.queryForObject("INSERT dbo.DepartmentHeadAssignment(staff_id,department_id,valid_from,valid_to,assigned_by) OUTPUT INSERTED.id VALUES (?,?,DATEADD(day,-1,SYSUTCDATETIME()),DATEADD(day,25,SYSUTCDATETIME()),?)",Long.class,field("doctorOneId"),field(field),actor));
            db.update("INSERT dbo.StaffDepartment(staff_id,department_id,valid_from,valid_to,is_primary) VALUES (?,?,DATEADD(day,-2,SYSUTCDATETIME()),DATEADD(day,60,SYSUTCDATETIME()),0)",field("doctorOneId"),field(field));
        }
        var today=LocalDate.now(ZoneId.of("Asia/Saigon"));
        db.update("UPDATE dbo.WorkAssignment SET starts_at=DATEADD(day,DATEDIFF(day,work_date,?),starts_at),ends_at=DATEADD(day,DATEDIFF(day,work_date,?),ends_at),work_date=? WHERE id IN (?,?)",today,today,today,field("assignmentOneId"),field("assignmentTwoId"));
        db.update("UPDATE dbo.WorkSchedule SET period_start=?,period_end=? WHERE department_id=?",today,today.plusDays(6),field("departmentId"));
        fixture("previousEncounter",new Class<?>[]{long.class,long.class,String.class,String.class},field("patientOneId"),field("doctorOneId"),"HEADWAIT","PLANNED");
        fixture("previousEncounter",new Class<?>[]{long.class,long.class,String.class,String.class},field("patientTwoId"),field("doctorTwoId"),"HEADWORK","IN_PROGRESS");
        long service=db.queryForObject("SELECT TOP 1 id FROM dbo.Service WHERE code LIKE ? AND service_type='CLS'",Long.class,field("prefix")+"%");
        db.update("""
                INSERT dbo.ClinicalOrder(code,encounter_id,service_id,performing_department_id,ordered_by,indication,status)
                SELECT ?,id,?,?,?,N'Private fixture indication','PENDING_PAYMENT' FROM dbo.Encounter WHERE code=?
                """,field("prefix")+"HEADCLS",service,field("labDepartmentId"),actor,field("prefix")+"EHEADWAIT");
        db.update("INSERT dbo.WorkSchedule(department_id,period_start,period_end,status) VALUES (?,?,?,'DRAFT')",field("departmentId"),today,today.plusDays(6));
        db.update("INSERT dbo.StaffDepartment(staff_id,department_id,valid_from,valid_to,is_primary) VALUES (?,?,DATEADD(day,-1,SYSUTCDATETIME()),DATEADD(day,7,SYSUTCDATETIME()),0)",field("doctorTwoId"),field("departmentId"));
    }
    @Test void departmentTotalsTenuresPrivacyAndWarningsUseRealSql() throws Exception {
        setupHead();long department=(long)field("departmentId");var data=read(department);
        assertEquals(2,data.get("departments").size());assertEquals(2,data.get("doctorsToday").asLong());assertEquals(2,data.get("staffToday").asLong());
        assertEquals(2,data.get("totalVisits").asLong());assertEquals(2,data.get("visitsToday").asLong());assertEquals(1,data.get("waitingToday").asLong());assertEquals(1,data.get("processingToday").asLong());
        assertEquals(0,read((long)field("labDepartmentId")).get("totalVisits").asLong());
        assertEquals(1,data.get("draftCount").asLong());assertEquals(1,data.get("publishedCount").asLong());
        assertEquals(1,data.get("expiringMemberships").asLong());
        assertEquals("PENDING_PAYMENT",data.get("clinical").get(0).get("status").asText());
        assertEquals(1,read((long)field("labDepartmentId")).get("clinical").get(0).get("count").asLong());
        assertEquals(db.queryForObject("SELECT COUNT(*) FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.department_id=? AND a.visit_mode='ONSITE'",Long.class,department),data.get("totalVisits").asLong());
        assertFalse(data.toString().contains("P16 Patient"));assertFalse(data.toString().contains("chiefComplaint"));
        assertEquals(0,data.get("conflicts").asLong());
        db.update("UPDATE dbo.WorkAssignment SET staff_id=? WHERE id=?",field("doctorOneId"),field("assignmentTwoId"));
        assertEquals(2,read(department).get("conflicts").asLong());
        client().perform(get("/api/head/dashboard?departmentId=9223372036854775807").header("Authorization","Bearer "+token())).andExpect(status().isForbidden());
        client().perform(get("/api/head/dashboard")).andExpect(status().isUnauthorized());
        client().perform(get("/api/head/dashboard").header("Authorization","Bearer "+field("patientOneToken"))).andExpect(status().isForbidden());
        client().perform(get("/api/head/dashboard").header("Authorization","Bearer "+field("doctorTwoToken"))).andExpect(status().isForbidden());
        db.update("UPDATE dbo.DepartmentHeadAssignment SET valid_to=DATEADD(second,-1,SYSUTCDATETIME()) WHERE id=?",terms.getFirst());
        client().perform(get("/api/head/dashboard?departmentId="+department).header("Authorization","Bearer "+token())).andExpect(status().isForbidden());
        db.update("UPDATE dbo.DepartmentHeadAssignment SET valid_to=DATEADD(second,-1,SYSUTCDATETIME()) WHERE id=?",terms.get(1));
        assertTrue(read(null).get("departmentId").isNull());
        db.update("UPDATE dbo.Staff SET is_active=0 WHERE id=?",field("doctorOneId"));
        client().perform(get("/api/head/dashboard").header("Authorization","Bearer "+token())).andExpect(status().isForbidden());
        db.update("UPDATE dbo.Staff SET is_active=1 WHERE id=?",field("doctorOneId"));
        db.update("DELETE ar FROM dbo.AccountRole ar JOIN dbo.Account a ON a.id=ar.account_id JOIN dbo.Role r ON r.id=ar.role_id WHERE a.staff_id=? AND r.code='DEPARTMENT_HEAD'",field("doctorOneId"));
        client().perform(get("/api/head/dashboard").header("Authorization","Bearer "+token())).andExpect(status().isForbidden());
        db.update("UPDATE dbo.Account SET status='LOCKED' WHERE staff_id=?",field("doctorOneId"));
        client().perform(get("/api/head/dashboard").header("Authorization","Bearer "+token())).andExpect(status().isUnauthorized());
    }
    @Test @EnabledIfSystemProperty(named="suncare.browser",matches="true")
    void browserPortalsDepartmentsShortcutsAndRecovery() throws Exception {
        setupHead();var builder=new ProcessBuilder("node",Path.of("../frontend/tests/head-dashboard.cjs").toAbsolutePath().toString());
        builder.environment().put("SUNCARE_PLAYWRIGHT_TEST",Path.of("target/browser-check/node_modules/playwright/test").toAbsolutePath().toString());
        builder.environment().put("HEAD_DASHBOARD_FIXTURE",mapper.writeValueAsString(Map.of("url","http://127.0.0.1:5185","login","p16.doctor.a."+field("prefix").toString().toLowerCase(),"password",field("PASSWORD"),"department",field("departmentId"),"lab",field("labDepartmentId"),"expected",read((long)field("departmentId")))));
        builder.redirectErrorStream(true).redirectOutput(Path.of("target/head-dashboard-browser.log").toFile());
        var process=builder.start();boolean done=process.waitFor(180,java.util.concurrent.TimeUnit.SECONDS);
        if(!done)process.destroyForcibly();assertTrue(done,"Browser timeout");assertEquals(0,process.exitValue(),"See target/head-dashboard-browser.log");
    }
}
