package com.suncare.clinic.modules.scheduling;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.time.DayOfWeek;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("migrationtest")
class WorkScheduleIT {
    @Autowired private WebApplicationContext context;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private com.suncare.clinic.modules.clinical.service.ClinicalServiceManagementService catalogServices;
    @Autowired private org.springframework.transaction.PlatformTransactionManager catalogTransactions;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean private com.suncare.clinic.modules.scheduling.repository.WorkScheduleRepository scheduleRepository;
    private MockMvc mvc;
    private String prefix;
    private long headStaffId;
    private long headAccountId;
    private long doctorStaffId;
    private long doctorAccountId;
    private long outsideDoctorStaffId;
    private long outsideDoctorAccountId;
    private long labStaffId;
    private long labAccountId;
    private long departmentId;
    private long otherDepartmentId;
    private long specialtyId;
    private long roomId;
    private long otherRoomId;
    private long shiftId;
    private boolean createdShift;
    private String headToken;
    private String doctorToken;
    private long scheduleId;
    private LocalDate periodStart;
    private LocalDate periodEnd;

    @BeforeEach
    void setUp() throws Exception {
        org.mockito.Mockito.reset(scheduleRepository);
        org.junit.jupiter.api.Assertions.assertEquals("SuncareClinicMigrationTest",jdbc.queryForObject("SELECT DB_NAME()",String.class));
        mvc = MockMvcBuilders.webAppContextSetup(context).defaultRequest(get("/").with(SchedulingRequestDefaults.commands(jdbc))).apply(springSecurity()).build();
        prefix = "P13" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();
        headStaffId = insertStaff(prefix + "H", "P13 Head");
        headAccountId = jdbc.queryForObject("""
                INSERT INTO dbo.[Account] (login_name, password_hash, account_type, staff_id, status)
                OUTPUT INSERTED.id VALUES (?, ?, 'STAFF', ?, 'ACTIVE')
                """, Long.class, "p13." + prefix.toLowerCase(), new BCryptPasswordEncoder().encode("p13-test-password-123"), headStaffId);
        jdbc.update("""
                INSERT INTO dbo.AccountRole (account_id, role_id, granted_by, granted_at)
                SELECT ?, id, NULL, SYSUTCDATETIME() FROM dbo.[Role] WHERE code IN ('DEPARTMENT_HEAD', 'DOCTOR')
                """, headAccountId);
        doctorStaffId = insertStaff(prefix + "D", "P13 Doctor");
        doctorAccountId = jdbc.queryForObject("""
                INSERT INTO dbo.[Account] (login_name, password_hash, account_type, staff_id, status)
                OUTPUT INSERTED.id VALUES (?, ?, 'STAFF', ?, 'ACTIVE')
                """, Long.class, "p13.doctor." + prefix.toLowerCase(), new BCryptPasswordEncoder().encode("p13-test-password-123"), doctorStaffId);
        outsideDoctorStaffId = insertStaff(prefix + "X", "P13 Outside Doctor");
        outsideDoctorAccountId = jdbc.queryForObject("""
                INSERT INTO dbo.[Account] (login_name, password_hash, account_type, staff_id, status)
                OUTPUT INSERTED.id VALUES (?, ?, 'STAFF', ?, 'ACTIVE')
                """, Long.class, "p13.outside." + prefix.toLowerCase(), new BCryptPasswordEncoder().encode("p13-test-password-123"), outsideDoctorStaffId);
        labStaffId = insertStaff(prefix + "L", "P13 Lab staff");
        labAccountId = jdbc.queryForObject("""
                INSERT INTO dbo.[Account] (login_name, password_hash, account_type, staff_id, status)
                OUTPUT INSERTED.id VALUES (?, ?, 'STAFF', ?, 'ACTIVE')
                """, Long.class, "p13.lab." + prefix.toLowerCase(), new BCryptPasswordEncoder().encode("p13-test-password-123"), labStaffId);
        jdbc.update("""
                INSERT INTO dbo.AccountRole (account_id, role_id, granted_by, granted_at)
                SELECT ?, id, NULL, SYSUTCDATETIME() FROM dbo.[Role] WHERE code = 'LAB_STAFF'
                """, labAccountId);
        departmentId = jdbc.queryForObject("""
                INSERT INTO dbo.Department (code, name, department_type, is_active)
                OUTPUT INSERTED.id VALUES (?, 'P13 Khoa test', 'CLINICAL', 1)
                """, Long.class, prefix + "DEP");
        otherDepartmentId = jdbc.queryForObject("""
                INSERT INTO dbo.Department (code, name, department_type, is_active)
                OUTPUT INSERTED.id VALUES (?, 'P13 Khoa khac', 'CLINICAL', 1)
                """, Long.class, prefix + "DEP2");
        specialtyId = jdbc.queryForObject("""
                INSERT INTO dbo.Specialty (code, name, is_active)
                OUTPUT INSERTED.id VALUES (?, 'P13 Chuyên khoa test', 1)
                """, Long.class, prefix + "SPEC");
        jdbc.update("INSERT INTO dbo.DepartmentSpecialty (department_id, specialty_id) VALUES (?, ?)", departmentId, specialtyId);
        roomId = jdbc.queryForObject("""
                INSERT INTO dbo.Room (code, name, room_type, department_id, is_active)
                OUTPUT INSERTED.id VALUES (?, 'P13 Phòng test', 'CONSULTATION', ?, 1)
                """, Long.class, prefix + "ROOM", departmentId);
        otherRoomId = jdbc.queryForObject("""
                INSERT INTO dbo.Room (code, name, room_type, department_id, is_active)
                OUTPUT INSERTED.id VALUES (?, 'P13 Other Department Room', 'CONSULTATION', ?, 1)
                """, Long.class, prefix + "ROOM2", otherDepartmentId);
        LocalDate membershipStart = LocalDate.now().minusDays(10);
        LocalDateTime startUtc = membershipStart.atStartOfDay().minusHours(7);
        jdbc.update("INSERT INTO dbo.StaffDepartment (staff_id, department_id, valid_from, is_primary) VALUES (?, ?, ?, 1)", doctorStaffId, departmentId, startUtc);
        jdbc.update("INSERT INTO dbo.StaffDepartment (staff_id, department_id, valid_from, is_primary) VALUES (?, ?, ?, 1)", headStaffId, departmentId, startUtc);
        jdbc.update("INSERT INTO dbo.StaffDepartment (staff_id, department_id, valid_from, is_primary) VALUES (?, ?, ?, 1)", labStaffId, departmentId, startUtc);
        jdbc.update("INSERT INTO dbo.DepartmentHeadAssignment (staff_id, department_id, valid_from, assigned_by) VALUES (?, ?, ?, ?)", headStaffId, departmentId, startUtc, headAccountId);
        jdbc.update("INSERT INTO dbo.AccountRole (account_id, role_id, granted_by, granted_at) SELECT a.id, r.id, NULL, SYSUTCDATETIME() FROM dbo.[Account] a CROSS JOIN dbo.[Role] r WHERE a.staff_id = ? AND r.code = 'DOCTOR'", doctorStaffId);
        jdbc.update("INSERT INTO dbo.AccountRole (account_id, role_id, granted_by, granted_at) SELECT a.id, r.id, NULL, SYSUTCDATETIME() FROM dbo.[Account] a CROSS JOIN dbo.[Role] r WHERE a.staff_id = ? AND r.code = 'DOCTOR'", outsideDoctorStaffId);
        jdbc.update("INSERT INTO dbo.StaffSpecialty (staff_id, specialty_id, is_active) VALUES (?, ?, 1)", doctorStaffId, specialtyId);

        Integer existingShift = jdbc.queryForObject("SELECT TOP 1 id FROM dbo.ShiftDefinition WHERE code = 'MORNING' AND is_active = 1 ORDER BY id", Integer.class);
        if (existingShift == null) {
            shiftId = jdbc.queryForObject("INSERT INTO dbo.ShiftDefinition (code, name, local_start, local_end, is_active) OUTPUT INSERTED.id VALUES ('MORNING', 'P13 test shift', '08:00', '12:00', 1)", Long.class);
            createdShift = true;
        } else {
            shiftId = existingShift;
        }
        LocalDate nextMonday = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        periodStart = nextMonday;
        periodEnd = nextMonday.plusDays(6);

        String loginResponse = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginName\":\"p13." + prefix.toLowerCase() + "\",\"password\":\"p13-test-password-123\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        jdbc.update("UPDATE dbo.Room SET max_concurrent_staff=1 WHERE id IN (?,?)",roomId,otherRoomId);
        headToken = json.readTree(loginResponse).get("accessToken").asText();
        String doctorLoginResponse = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginName\":\"p13.doctor." + prefix.toLowerCase() + "\",\"password\":\"p13-test-password-123\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        doctorToken = json.readTree(doctorLoginResponse).get("accessToken").asText();
    }

    @AfterEach
    void cleanUp() {
        org.mockito.Mockito.reset(scheduleRepository);
        jdbc.update("DELETE dbo.CommandReceipt WHERE account_id IN (?,?,?,?)",headAccountId,doctorAccountId,outsideDoctorAccountId,labAccountId);
        jdbc.update("DELETE dbo.RoomService WHERE room_id=?",roomId);
        jdbc.update("DELETE dbo.Service WHERE code=?",prefix+"LABCLS");
        jdbc.update("DELETE FROM dbo.WorkAssignment WHERE schedule_id IN (SELECT id FROM dbo.WorkSchedule WHERE department_id = ?)", departmentId);
        jdbc.update("DELETE FROM dbo.WorkSchedule WHERE department_id = ?", departmentId);
        jdbc.update("DELETE FROM dbo.AuditEvent WHERE actor_id IN (?,?)", headAccountId,doctorAccountId);
        jdbc.update("DELETE FROM dbo.DepartmentHeadAssignment WHERE staff_id = ?", headStaffId);
        jdbc.update("DELETE FROM dbo.StaffSpecialty WHERE staff_id = ?", doctorStaffId);
        jdbc.update("DELETE FROM dbo.StaffDepartment WHERE staff_id IN (?, ?)", headStaffId, doctorStaffId);
        jdbc.update("DELETE FROM dbo.StaffDepartment WHERE staff_id = ?", outsideDoctorStaffId);
        jdbc.update("DELETE FROM dbo.StaffDepartment WHERE staff_id = ?", labStaffId);
        jdbc.update("DELETE FROM dbo.DepartmentSpecialty WHERE department_id = ?", departmentId);
        jdbc.update("DELETE FROM dbo.Room WHERE id = ? OR code = ?", roomId, prefix+"NEW");
        jdbc.update("DELETE FROM dbo.Room WHERE id = ?", otherRoomId);
        jdbc.update("DELETE FROM dbo.Specialty WHERE id = ?", specialtyId);
        jdbc.update("DELETE FROM dbo.Department WHERE id = ?", departmentId);
        jdbc.update("DELETE FROM dbo.Department WHERE id = ?", otherDepartmentId);
        jdbc.update("DELETE FROM dbo.AuthToken WHERE account_id = ?", headAccountId);
        jdbc.update("DELETE FROM dbo.AuthToken WHERE account_id = ?", doctorAccountId);
        jdbc.update("DELETE FROM dbo.AuthToken WHERE account_id = ?", outsideDoctorAccountId);
        jdbc.update("DELETE FROM dbo.AuthToken WHERE account_id = ?", labAccountId);
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id = ?", headAccountId);
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id = ?", doctorAccountId);
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id = ?", outsideDoctorAccountId);
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id = ?", labAccountId);
        jdbc.update("DELETE FROM dbo.[Account] WHERE id = ?", headAccountId);
        jdbc.update("DELETE FROM dbo.[Account] WHERE id = ?", doctorAccountId);
        jdbc.update("DELETE FROM dbo.[Account] WHERE id = ?", outsideDoctorAccountId);
        jdbc.update("DELETE FROM dbo.[Account] WHERE id = ?", labAccountId);
        jdbc.update("DELETE FROM dbo.[Account] WHERE staff_id = ?", doctorStaffId);
        jdbc.update("DELETE FROM dbo.[Account] WHERE staff_id = ?", labStaffId);
        jdbc.update("DELETE FROM dbo.Staff WHERE id IN (?, ?, ?, ?)", headStaffId, doctorStaffId, outsideDoctorStaffId, labStaffId);
        if (createdShift) jdbc.update("DELETE FROM dbo.ShiftDefinition WHERE id = ?", shiftId);
    }

    @Test
    void bulkAssignmentRollsBackWhenAnySelectedDateIsInvalid() throws Exception {
        String draft = mvc.perform(post("/api/head/schedules")
                        .header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentId\":" + departmentId + ",\"periodStart\":\"" + periodStart + "\",\"periodEnd\":\"" + periodEnd + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        scheduleId = json.readTree(draft).get("id").asLong();

        String assignment = "{\"staffId\":" + doctorStaffId + ",\"roomId\":" + roomId
                + ",\"specialtyId\":" + specialtyId + ",\"shiftId\":" + shiftId
                + ",\"workDates\":[\"" + periodStart + "\",\"" + periodEnd.plusDays(1) + "\"],\"capacity\":4}";
        mvc.perform(post("/api/head/schedules/" + scheduleId + "/assignments")
                        .header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DATE_OUTSIDE_SCHEDULE"));

        org.junit.jupiter.api.Assertions.assertEquals(0,
                jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id = ?", Integer.class, scheduleId));
        org.junit.jupiter.api.Assertions.assertEquals("DRAFT",
                jdbc.queryForObject("SELECT status FROM dbo.WorkSchedule WHERE id = ?", String.class, scheduleId));
    }

    @Test
    void headCanCreateDraftAndAssignDoctorInsideOwnDepartment() throws Exception {
        mvc.perform(get("/api/head/schedules")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/head/schedules").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/head/schedules/options?departmentId=" + departmentId)
                        .header("Authorization", "Bearer " + headToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.staff[0].id").isNumber())
                .andExpect(jsonPath("$.staff[0].roles[0]").value("DOCTOR"))
                .andExpect(jsonPath("$.staff[0].specialties[0].id").value(specialtyId))
                .andExpect(jsonPath("$.rooms[0].id").value(roomId))
                .andExpect(jsonPath("$.specialties[0].id").value(specialtyId))
                .andExpect(jsonPath("$.departments[0].validFrom").isNotEmpty());
        mvc.perform(get("/api/head/schedules/options?departmentId=" + otherDepartmentId)
                        .header("Authorization", "Bearer " + headToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEPARTMENT_SCOPE"));

        LocalDateTime shortenedTermEnd = periodStart.plusDays(2).atStartOfDay().minusHours(7);
        jdbc.update("UPDATE dbo.DepartmentHeadAssignment SET valid_to = ? WHERE staff_id = ? AND department_id = ?",
                shortenedTermEnd, headStaffId, departmentId);
        mvc.perform(post("/api/head/schedules")
                        .header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentId\":" + departmentId + ",\"periodStart\":\"" + periodStart + "\",\"periodEnd\":\"" + periodEnd + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("HEAD_TERM_OUTSIDE_PERIOD"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Nhiệm kỳ trưởng khoa hiện tại")));
        jdbc.update("UPDATE dbo.DepartmentHeadAssignment SET valid_to = NULL WHERE staff_id = ? AND department_id = ?",
                headStaffId, departmentId);

        String scheduleJson = mvc.perform(post("/api/head/schedules")
                        .header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentId\":" + departmentId + ",\"periodStart\":\"" + periodStart + "\",\"periodEnd\":\"" + periodEnd + "\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();
        scheduleId = json.readTree(scheduleJson).get("id").asLong();
        mvc.perform(get("/api/head/schedules").header("Authorization", "Bearer " + headToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(scheduleId));

        String assignment = "{\"staffId\":" + doctorStaffId + ",\"roomId\":" + roomId
                + ",\"specialtyId\":" + specialtyId + ",\"shiftId\":" + shiftId
                + ",\"workDate\":\"" + periodStart + "\",\"capacity\":4}";
        String assignmentPath = "/api/head/schedules/" + scheduleId + "/assignments";
        mvc.perform(post(assignmentPath).header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignment.replace("\"staffId\":" + doctorStaffId, "\"staffId\":" + labStaffId)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_STAFF_ROLE"));
        mvc.perform(post(assignmentPath).header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignment.replace("\"staffId\":" + doctorStaffId, "\"staffId\":" + outsideDoctorStaffId)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("STAFF_OUTSIDE_DEPARTMENT"));
        mvc.perform(post(assignmentPath).header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignment.replace("\"roomId\":" + roomId, "\"roomId\":" + otherRoomId)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ROOM"));
        mvc.perform(post(assignmentPath).header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignment.replace("\"specialtyId\":" + specialtyId, "\"specialtyId\":999999999")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SPECIALTY"));
        mvc.perform(post(assignmentPath).header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignment.replace("\"shiftId\":" + shiftId, "\"shiftId\":999999999")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SHIFT"));
        mvc.perform(post(assignmentPath).header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignment.replace(periodStart.toString(), periodEnd.plusDays(1).toString())))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("DATE_OUTSIDE_SCHEDULE"));
        mvc.perform(post(assignmentPath).header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignment.replace("\"capacity\":4", "\"capacity\":0")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/head/schedules/" + scheduleId + "/assignments")
                        .header("Authorization", "Bearer " + headToken).contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isCreated()).andExpect(jsonPath("$[0].id").isNumber())
                .andExpect(jsonPath("$[0].capacity").value(4));

        mvc.perform(post("/api/head/schedules/" + scheduleId + "/assignments")
                        .header("Authorization", "Bearer " + headToken).contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STAFF_TIME_CONFLICT"));

        mvc.perform(get("/api/head/schedules/" + scheduleId + "/assignments").header("Authorization", "Bearer " + headToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].workDate").value(periodStart.toString()));
        long assignmentId = jdbc.queryForObject("SELECT id FROM dbo.WorkAssignment WHERE schedule_id = ?", Long.class, scheduleId);
        mvc.perform(delete("/api/head/schedules/" + scheduleId + "/assignments/" + assignmentId)
                        .header("Authorization", "Bearer " + headToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());

        jdbc.update("UPDATE dbo.DepartmentHeadAssignment SET valid_from = ? WHERE staff_id = ? AND department_id = ?",
                periodStart.atStartOfDay().minusHours(7), headStaffId, departmentId);
        mvc.perform(post(assignmentPath).header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEPARTMENT_SCOPE"));
    }

    private long insertStaff(String code, String name) {
        return jdbc.queryForObject("INSERT INTO dbo.Staff (code, full_name, sex, is_active) OUTPUT INSERTED.id VALUES (?, ?, 'UNKNOWN', 1)", Long.class, code, name);
    }

    @Test
    void p14DraftCrudChecksHeadersVersionsReplayAndCancellationHistory() throws Exception {
        labFixture();
        String body=json.writeValueAsString(java.util.Map.of("departmentId",departmentId,"periodStart",periodStart,"periodEnd",periodEnd));
        mvc.perform(post("/api/head/schedules").header("Authorization","Bearer "+headToken).header("X-P14-Raw","true")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));
        String key=java.util.UUID.randomUUID().toString();
        String first=mvc.perform(p14Raw("POST","/api/head/schedules",body,key,null)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id=json.readTree(first).get("id").asLong();
        mvc.perform(p14Raw("POST","/api/head/schedules",body,key,null)).andExpect(status().isCreated())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Idempotency-Replayed","true"))
                .andExpect(jsonPath("$.id").value(id));
        String initial=p14Version(id);
        String assignment=p14LabBody(labStaffId,periodStart,false);
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignments",assignment,java.util.UUID.randomUUID().toString(),null))
                .andExpect(status().is(428));
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignments",assignment,java.util.UUID.randomUUID().toString(),initial)).andExpect(status().isCreated());
        org.junit.jupiter.api.Assertions.assertNotEquals(initial,p14Version(id));
        mvc.perform(p14Raw("PUT","/api/head/schedules/"+id,body,java.util.UUID.randomUUID().toString(),initial)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CHANGED"));
        long aid=jdbc.queryForObject("SELECT id FROM dbo.WorkAssignment WHERE schedule_id=? AND status='ACTIVE'",Long.class,id);
        String edit=json.writeValueAsString(java.util.Map.of("assignment",json.readTree(p14LabBody(labStaffId,periodStart.plusDays(1),false)),"reason","Move fixture"));
        mvc.perform(p14Raw("PUT","/api/head/schedules/"+id+"/assignments/"+aid,edit,java.util.UUID.randomUUID().toString(),p14Version(id)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(aid));
        org.junit.jupiter.api.Assertions.assertEquals(periodStart.plusDays(1),jdbc.queryForObject("SELECT work_date FROM dbo.WorkAssignment WHERE id=?",java.sql.Date.class,aid).toLocalDate());
        mvc.perform(p14Raw("DELETE","/api/head/schedules/"+id+"/assignments/"+aid,null,java.util.UUID.randomUUID().toString(),p14Version(id)).param("reason","Remove fixture"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        org.junit.jupiter.api.Assertions.assertEquals("CANCELLED",jdbc.queryForObject("SELECT status FROM dbo.WorkAssignment WHERE id=?",String.class,aid));
        mvc.perform(get("/api/head/schedules/"+id+"/assignments").param("includeCancelled","true").header("Authorization","Bearer "+headToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("CANCELLED")).andExpect(jsonPath("$[0].cancelReason").value("Remove fixture"));
        String cancelKey=java.util.UUID.randomUUID().toString(), cancelVersion=p14Version(id);
        mvc.perform(p14Raw("DELETE","/api/head/schedules/"+id,null,cancelKey,cancelVersion).param("cancelReason","Abandon fixture"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(p14Raw("DELETE","/api/head/schedules/"+id,null,cancelKey,cancelVersion).param("cancelReason","Abandon fixture"))
                .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Idempotency-Replayed","true"));
        mvc.perform(p14Raw("PUT","/api/head/schedules/"+id,body,java.util.UUID.randomUUID().toString(),p14Version(id)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_LOCKED"));
        org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE id=?",Integer.class,aid));
    }

    @Test
    void p14PastDraftAndPublicationWarnButDoNotBypassScopeOrRole() throws Exception {
        labFixture();
        LocalDate past=LocalDate.now(java.time.ZoneId.of("Asia/Saigon")).minusDays(1);
        String body=json.writeValueAsString(java.util.Map.of("departmentId",departmentId,"periodStart",past,"periodEnd",past));
        mvc.perform(p14Raw("POST","/api/head/schedules",body,java.util.UUID.randomUUID().toString(),null))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFIRMATION_REQUIRED"));
        String confirmed=json.writeValueAsString(java.util.Map.of("departmentId",departmentId,"periodStart",past,"periodEnd",past,"confirmNonFuture",true));
        long id=json.readTree(mvc.perform(p14Raw("POST","/api/head/schedules",confirmed,java.util.UUID.randomUUID().toString(),null))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignments",p14LabBody(labStaffId,past,false),java.util.UUID.randomUUID().toString(),p14Version(id)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.details.warnings[0].code").value("ASSIGNMENT_ENDED"));
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignments",p14LabBody(labStaffId,past,true),java.util.UUID.randomUUID().toString(),p14Version(id))).andExpect(status().isCreated());
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/publish",null,java.util.UUID.randomUUID().toString(),p14Version(id)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFIRMATION_REQUIRED"));
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/publish","{\"confirmNonFuture\":true}",java.util.UUID.randomUUID().toString(),p14Version(id)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
        org.junit.jupiter.api.Assertions.assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='WorkSchedule' AND entity_id=? AND action='SCHEDULE_COMMAND_COMMITTED' AND redacted_change LIKE '%\"confirmNonFuture\":true%'",Integer.class,id)>0);
        mvc.perform(p14Raw("POST","/api/head/schedules",confirmed,java.util.UUID.randomUUID().toString(),null).with(request->{request.removeHeader("Authorization");request.addHeader("Authorization","Bearer "+doctorToken);return request;})).andExpect(status().isForbidden());
    }

    @Test
    void p14BatchFailureAndReceiptFailureRollBackDataVersionsAndAudit() throws Exception {
        labFixture(); long id=labDraft(); String version=p14Version(id);
        String batch=json.writeValueAsString(java.util.Map.of("operations",java.util.List.of(
                java.util.Map.of("operation","ADD","clientRef","first","assignment",json.readTree(p14LabBody(labStaffId,periodStart,false))),
                java.util.Map.of("operation","ADD","clientRef","duplicate","assignment",json.readTree(p14LabBody(labStaffId,periodStart,false))))));
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignment-changes",batch,java.util.UUID.randomUUID().toString(),version))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STAFF_TIME_CONFLICT"));
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?",Integer.class,id));
        org.junit.jupiter.api.Assertions.assertEquals(version,p14Version(id));
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataIntegrityViolationException("fixture receipt failure"))
                .when(scheduleRepository).saveCommand(org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.nullable(String.class),org.mockito.ArgumentMatchers.anyString());
        String key=java.util.UUID.randomUUID().toString();
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignments",p14LabBody(labStaffId,periodStart,false),key,version)).andExpect(status().isInternalServerError());
        org.mockito.Mockito.reset(scheduleRepository);
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?",Integer.class,id));
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,key));
        org.junit.jupiter.api.Assertions.assertEquals(version,p14Version(id));
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignments",p14LabBody(labStaffId,periodStart,false),key,version)).andExpect(status().isCreated());
    }

    @Test
    void p14fPublishedBatchAndReceiptFailuresPreservePredecessorAndVersion() throws Exception {
        labFixture(); long id=labDraft();
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignments",p14LabBody(labStaffId,periodStart,false),java.util.UUID.randomUUID().toString(),p14Version(id))).andExpect(status().isCreated());
        jdbc.update("UPDATE dbo.Room SET max_concurrent_staff=2 WHERE id=?",roomId);
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/publish",null,java.util.UUID.randomUUID().toString(),p14Version(id))).andExpect(status().isOk());
        long old=jdbc.queryForObject("SELECT id FROM dbo.WorkAssignment WHERE schedule_id=?",Long.class,id);
        String version=p14Version(id),key=java.util.UUID.randomUUID().toString();
        var body=json.readTree(p14LabBody(labStaffId,periodStart,false));
        String edit=json.writeValueAsString(java.util.Map.of("assignment",body,"reason","P14f rollback"));
        String batch=json.writeValueAsString(java.util.Map.of("operations",java.util.List.of(
                java.util.Map.of("operation","UPDATE","clientRef","first","assignmentId",old,"assignment",body,"reason","Replace"),
                java.util.Map.of("operation","ADD","clientRef","duplicate","assignment",body,"reason","Add"))));
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignment-changes",batch,key,version)).andExpect(status().isConflict());
        org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?",Integer.class,id));
        org.junit.jupiter.api.Assertions.assertEquals("ACTIVE",jdbc.queryForObject("SELECT status FROM dbo.WorkAssignment WHERE id=?",String.class,old));
        org.junit.jupiter.api.Assertions.assertEquals(version,p14Version(id));
        int audit=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='WorkSchedule' AND entity_id=?",Integer.class,id);
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataIntegrityViolationException("P14f receipt rollback"))
                .when(scheduleRepository).saveCommand(org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.nullable(String.class),org.mockito.ArgumentMatchers.anyString());
        key=java.util.UUID.randomUUID().toString();
        mvc.perform(p14Raw("PUT","/api/head/schedules/"+id+"/assignments/"+old,edit,key,version)).andExpect(status().isInternalServerError());
        org.mockito.Mockito.reset(scheduleRepository);
        org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?",Integer.class,id));
        org.junit.jupiter.api.Assertions.assertEquals("ACTIVE",jdbc.queryForObject("SELECT status FROM dbo.WorkAssignment WHERE id=?",String.class,old));
        org.junit.jupiter.api.Assertions.assertEquals(version,p14Version(id));
        org.junit.jupiter.api.Assertions.assertEquals(audit,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='WorkSchedule' AND entity_id=?",Integer.class,id));
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,key));
        mvc.perform(p14Raw("PUT","/api/head/schedules/"+id+"/assignments/"+old,edit,key,version)).andExpect(status().isOk());
    }

    @Test
    void p14ConcurrentSameKeyAndStaleVersionDoNotDuplicateAssignments() throws Exception {
        labFixture(); long id=labDraft(); String version=p14Version(id),key=java.util.UUID.randomUUID().toString(),body=p14LabBody(labStaffId,periodStart,false);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2); var gate=new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.concurrent.Callable<Integer> command=()->{gate.await();return mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignments",body,key,version)).andReturn().getResponse().getStatus();};
            var a=pool.submit(command);var b=pool.submit(command);gate.countDown();
            org.junit.jupiter.api.Assertions.assertEquals(201,a.get(30,java.util.concurrent.TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertEquals(201,b.get(30,java.util.concurrent.TimeUnit.SECONDS));
        } finally {pool.shutdownNow();}
        org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?",Integer.class,id));
        org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,key));
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignments",p14LabBody(labStaffId,periodStart.plusDays(1),false),key,version))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignments",p14LabBody(labStaffId,periodStart.plusDays(1),false),java.util.UUID.randomUUID().toString(),version))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CHANGED"));
    }

    @Test
    void p14UnconfiguredRoomCanPublishAndCancelledAssignmentConsumersAreExcluded() throws Exception {
        labFixture(); jdbc.update("UPDATE dbo.Room SET max_concurrent_staff=NULL WHERE id=?",roomId);
        long id=labDraft();
        mvc.perform(labAssignment(id,labStaffId,labSlots())).andExpect(status().isCreated());
        mvc.perform(post("/api/head/schedules/"+id+"/publish").header("Authorization","Bearer "+headToken)).andExpect(status().isOk());
        // Cancel fixture directly to verify every runtime LAB consumer before replacement APIs are enabled.
        jdbc.update("UPDATE dbo.WorkAssignment SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancelled_by=?,cancel_reason='fixture' WHERE schedule_id=?",headAccountId,id);
        mvc.perform(get("/api/head/schedules/"+id+"/assignments").header("Authorization","Bearer "+headToken)).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        var labRepo=new com.suncare.clinic.modules.clinical.repository.LabWorkspaceRepository(jdbc, new com.suncare.clinic.modules.scheduling.repository.WorkScheduleRepository(jdbc));
        org.junit.jupiter.api.Assertions.assertTrue(labRepo.assignments(labStaffId,false).isEmpty());
    }

    @Test
    void p14RoomMetadataDoesNotRequireOrChangeLegacyLimit() throws Exception {
        labFixture();
        jdbc.update("INSERT dbo.AccountRole(account_id,role_id,granted_by,granted_at) SELECT ?,id,NULL,SYSUTCDATETIME() FROM dbo.Role WHERE code='SYSTEM_ADMIN'",headAccountId);
        String roomCode=jdbc.queryForObject("SELECT code FROM dbo.Room WHERE id=?",String.class,roomId);
        String version=jdbc.queryForObject("SELECT version FROM dbo.Room WHERE id=?",(rs,n)->java.util.Base64.getEncoder().encodeToString(rs.getBytes(1)),roomId);
        String body=json.writeValueAsString(java.util.Map.of("code",roomCode,"name","Fixture LAB","roomType","LAB","departmentId",departmentId,"isActive",true,"version",version,"maxConcurrentStaff",1));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/organization/rooms/"+roomId)
                .header("Authorization","Bearer "+headToken).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals(3,jdbc.queryForObject("SELECT max_concurrent_staff FROM dbo.Room WHERE id=?",Integer.class,roomId));
        mvc.perform(post("/api/admin/organization/rooms").header("Authorization","Bearer "+headToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("code",prefix+"NEW","name","Without limit","roomType","LAB","departmentId",departmentId,"isActive",true))))
                .andExpect(status().isCreated());
        org.junit.jupiter.api.Assertions.assertNull(jdbc.queryForObject("SELECT max_concurrent_staff FROM dbo.Room WHERE code=?",Integer.class,prefix+"NEW"));
    }

    @Test
    void p14TwoIndependentPublishersCanShareRoomForDifferentStaff() throws Exception {
        labFixture(); jdbc.update("UPDATE dbo.Room SET max_concurrent_staff=1 WHERE id=?",roomId);
        jdbc.update("INSERT dbo.AccountRole(account_id,role_id,granted_by,granted_at) SELECT ?,id,NULL,SYSUTCDATETIME() FROM dbo.Role WHERE code='LAB_STAFF'",doctorAccountId);
        long first=labDraft(),second=labDraft();
        mvc.perform(labAssignment(first,labStaffId,labSlots())).andExpect(status().isCreated());
        mvc.perform(labAssignment(second,doctorStaffId,labSlots())).andExpect(status().isCreated());
        String v1=p14Version(first),v2=p14Version(second);
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet(); var barrier=new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(call->{if(sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class))) barrier.await(15,java.util.concurrent.TimeUnit.SECONDS);return call.callRealMethod();}).when(scheduleRepository).lockMutation();
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->mvc.perform(p14Raw("POST","/api/head/schedules/"+first+"/publish",null,java.util.UUID.randomUUID().toString(),v1)).andReturn().getResponse().getStatus());
            var b=pool.submit(()->mvc.perform(p14Raw("POST","/api/head/schedules/"+second+"/publish",null,java.util.UUID.randomUUID().toString(),v2)).andReturn().getResponse().getStatus());
            var codes=new java.util.ArrayList<>(java.util.List.of(a.get(30,java.util.concurrent.TimeUnit.SECONDS),b.get(30,java.util.concurrent.TimeUnit.SECONDS)));codes.sort(Integer::compareTo);
            org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(200,200),codes);
            org.junit.jupiter.api.Assertions.assertEquals(2,sessions.size());
        } finally {pool.shutdownNow();org.mockito.Mockito.reset(scheduleRepository);}
        org.junit.jupiter.api.Assertions.assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkSchedule WHERE id IN (?,?) AND status='PUBLISHED'",Integer.class,first,second));
    }

    @Test
    void p14SharedLabRoomStillRejectsOverlappingAssignmentsForSameStaff() throws Exception {
        labFixture(); jdbc.update("UPDATE dbo.Room SET max_concurrent_staff=1 WHERE id=?",roomId);
        jdbc.update("INSERT dbo.AccountRole(account_id,role_id,granted_by,granted_at) SELECT ?,id,NULL,SYSUTCDATETIME() FROM dbo.Role WHERE code='LAB_STAFF'",doctorAccountId);
        long id=labDraft();
        mvc.perform(labAssignment(id,labStaffId,labSlots())).andExpect(status().isCreated());
        mvc.perform(labAssignment(id,doctorStaffId,labSlots())).andExpect(status().isCreated());
        mvc.perform(labAssignment(id,labStaffId,labSlots())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STAFF_TIME_CONFLICT"));
        mvc.perform(post("/api/head/schedules/"+id+"/publish").header("Authorization","Bearer "+headToken)).andExpect(status().isOk());
        org.junit.jupiter.api.Assertions.assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=? AND status='ACTIVE'",Integer.class,id));
    }

    @Test
    void p14BatchCanSwapDraftSlotsAndInvalidEditRollsBackOriginalVersion() throws Exception {
        labFixture();long id=labDraft();
        mvc.perform(labAssignment(id,labStaffId,java.util.List.of(java.util.Map.of("workDate",periodStart,"shiftId",shiftId),java.util.Map.of("workDate",periodStart.plusDays(1),"shiftId",shiftId)))).andExpect(status().isCreated());
        var ids=jdbc.queryForList("SELECT id FROM dbo.WorkAssignment WHERE schedule_id=? ORDER BY work_date",Long.class,id);
        String swap=json.writeValueAsString(java.util.Map.of("operations",java.util.List.of(
                java.util.Map.of("operation","UPDATE","clientRef","a","assignmentId",ids.get(0),"assignment",json.readTree(p14LabBody(labStaffId,periodStart.plusDays(1),false)),"reason","Swap fixture"),
                java.util.Map.of("operation","UPDATE","clientRef","b","assignmentId",ids.get(1),"assignment",json.readTree(p14LabBody(labStaffId,periodStart,false)),"reason","Swap fixture"))));
        mvc.perform(p14Raw("POST","/api/head/schedules/"+id+"/assignment-changes",swap,java.util.UUID.randomUUID().toString(),p14Version(id)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mapping[0].assignmentIds[0]").value(ids.get(0)));
        org.junit.jupiter.api.Assertions.assertEquals(periodStart.plusDays(1),jdbc.queryForObject("SELECT work_date FROM dbo.WorkAssignment WHERE id=?",java.sql.Date.class,ids.get(0)).toLocalDate());
        String scheduleVersion=p14Version(id);
        String assignmentVersion=jdbc.queryForObject("SELECT version FROM dbo.WorkAssignment WHERE id=?",(rs,n)->java.util.Base64.getEncoder().encodeToString(rs.getBytes(1)),ids.get(0));
        String invalid=json.writeValueAsString(java.util.Map.of("assignment",json.readTree(p14LabBody(doctorStaffId,periodStart.plusDays(2),false)),"reason","Invalid role fixture"));
        mvc.perform(p14Raw("PUT","/api/head/schedules/"+id+"/assignments/"+ids.get(0),invalid,java.util.UUID.randomUUID().toString(),scheduleVersion))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_STAFF_ROLE"));
        org.junit.jupiter.api.Assertions.assertEquals(scheduleVersion,p14Version(id));
        org.junit.jupiter.api.Assertions.assertEquals(assignmentVersion,jdbc.queryForObject("SELECT version FROM dbo.WorkAssignment WHERE id=?",(rs,n)->java.util.Base64.getEncoder().encodeToString(rs.getBytes(1)),ids.get(0)));
        org.junit.jupiter.api.Assertions.assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=? AND status='ACTIVE'",Integer.class,id));
    }

    @Test
    void p14CancellationStillRequiresTermAndInvalidVersionNeverBecomesServerError() throws Exception {
        labFixture();long id=labDraft();
        for(String version:java.util.List.of("","\"","*","\"AA==\""))
            mvc.perform(p14Raw("DELETE","/api/head/schedules/"+id,null,java.util.UUID.randomUUID().toString(),version).param("cancelReason","Fixture"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_VERSION"));
        jdbc.update("UPDATE dbo.DepartmentHeadAssignment SET valid_to=? WHERE staff_id=?",periodStart.atStartOfDay().minusHours(7),headStaffId);
        mvc.perform(p14Raw("DELETE","/api/head/schedules/"+id,null,java.util.UUID.randomUUID().toString(),p14Version(id)).param("cancelReason","Fixture"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("HEAD_TERM_OUTSIDE_PERIOD"));
        org.junit.jupiter.api.Assertions.assertEquals("DRAFT",jdbc.queryForObject("SELECT status FROM dbo.WorkSchedule WHERE id=?",String.class,id));
        jdbc.update("UPDATE dbo.Staff SET is_active=0 WHERE id=?",headStaffId);
        mvc.perform(get("/api/head/schedules/"+id).header("Authorization","Bearer "+headToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("STAFF_INACTIVE"));
    }

    private String p14Version(long id) {
        return jdbc.queryForObject("SELECT version FROM dbo.WorkSchedule WHERE id=?",(rs,n)->"\""+java.util.Base64.getEncoder().encodeToString(rs.getBytes(1))+"\"",id);
    }

    private String p14LabBody(long staff,LocalDate date,boolean confirmed) throws Exception {
        return json.writeValueAsString(java.util.Map.of("staffId",staff,"roomId",roomId,"mode","LAB","workDate",date,"shiftId",shiftId,"confirmNonFuture",confirmed));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder p14Raw(String method,String path,String body,String key,String version) {
        var request=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method),path)
                .header("Authorization","Bearer "+headToken).header("X-P14-Raw","true");
        if (key!=null) request.header("Idempotency-Key",key);
        if (version!=null) request.header("If-Match",version);
        if (body!=null) request.contentType(MediaType.APPLICATION_JSON).content(body);
        return request;
    }

    @Test
    void p14dLabRequiresAnActiveServiceButAllowsSupportedAlternativesAndPastHistory() throws Exception {
        labFixture();
        long id=labDraft();
        mvc.perform(labAssignment(id,labStaffId,labSlots())).andExpect(status().isCreated());
        mvc.perform(post("/api/head/schedules/"+id+"/publish").header("Authorization","Bearer "+headToken)).andExpect(status().isOk());
        long service=jdbc.queryForObject("SELECT service_id FROM dbo.RoomService WHERE room_id=?",Long.class,roomId);
        var actor=new com.suncare.clinic.modules.account.dto.CurrentAccountResponse(headAccountId,"fixture","STAFF",null,headStaffId,
                java.util.List.of("SYSTEM_ADMIN"),java.util.List.of("CATALOG_MANAGE"));
        var error=org.junit.jupiter.api.Assertions.assertThrows(com.suncare.clinic.common.exception.ApiException.class,
                () -> catalogServices.toggleRoom(actor,service,roomId,false));
        org.junit.jupiter.api.Assertions.assertEquals("CATALOG_BREAKS_PUBLISHED_SCHEDULE",error.getCode());
        org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT CAST(is_active AS int) FROM dbo.RoomService WHERE room_id=? AND service_id=?",Integer.class,roomId,service));
        var tx=new org.springframework.transaction.support.TransactionTemplate(catalogTransactions);
        tx.execute(status -> {
            long alternative=jdbc.queryForObject("INSERT dbo.Service(code,name,service_type,result_type,is_active) OUTPUT INSERTED.id VALUES (?,'P14 alternative','CLS','LAB',1)",Long.class,prefix+"ALT");
            jdbc.update("INSERT dbo.RoomService(room_id,service_id,is_active) VALUES (?,?,1)",roomId,alternative);
            catalogServices.toggleRoom(actor,service,roomId,false);
            status.setRollbackOnly();
            return null;
        });
        tx.execute(status -> {
            // Own fixture only: past-ended published history must not block catalog changes.
            jdbc.update("UPDATE dbo.WorkAssignment SET starts_at=DATEADD(day,-40,starts_at),ends_at=DATEADD(day,-40,ends_at),work_date=DATEADD(day,-40,work_date) WHERE schedule_id=?",id);
            catalogServices.toggleRoom(actor,service,roomId,false);
            status.setRollbackOnly();
            return null;
        });
    }

    @Test
    void p14eAvailabilityMasksForeignDepartmentAndRejectsForeignFilters() throws Exception {
        long own=labDraft();
        long foreign=jdbc.queryForObject("INSERT dbo.WorkSchedule(department_id,period_start,period_end,status,published_by,published_at) OUTPUT INSERTED.id VALUES (?,?,?,'PUBLISHED',?,SYSUTCDATETIME())",Long.class,otherDepartmentId,periodStart,periodEnd,headAccountId);
        try {
            var times=jdbc.queryForMap("SELECT local_start,local_end FROM dbo.ShiftDefinition WHERE id=?",shiftId);
            var from=periodStart.atTime(((java.sql.Time)times.get("local_start")).toLocalTime()).minusHours(7);
            var to=periodStart.atTime(((java.sql.Time)times.get("local_end")).toLocalTime()).minusHours(7);
            jdbc.update("INSERT dbo.WorkAssignment(schedule_id,staff_id,room_id,specialty_id,shift_id,work_date,starts_at,ends_at,mode,capacity) VALUES (?,?,?,?,?,?,?,?,'ONSITE',1)",foreign,doctorStaffId,otherRoomId,specialtyId,shiftId,periodStart,from,to);
            mvc.perform(get("/api/head/schedules/"+own+"/availability").param("from",periodStart.toString()).param("to",periodEnd.toString()).header("Authorization","Bearer "+headToken))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].staffId").value(doctorStaffId))
                    .andExpect(jsonPath("$[0].assignmentId").doesNotExist()).andExpect(jsonPath("$[0].scheduleId").doesNotExist())
                    .andExpect(jsonPath("$[0].roomId").doesNotExist()).andExpect(jsonPath("$[0].resourceCode").value("Bận ở khoa khác"));
            mvc.perform(get("/api/head/schedules/page").param("departmentId",String.valueOf(otherDepartmentId)).header("Authorization","Bearer "+headToken))
                    .andExpect(status().isForbidden());
        } finally {
            jdbc.update("DELETE dbo.WorkAssignment WHERE schedule_id=?",foreign);
            jdbc.update("DELETE dbo.WorkSchedule WHERE id=?",foreign);
        }
    }

    private void labFixture() {
        jdbc.update("UPDATE dbo.Department SET department_type='LAB' WHERE id=?",departmentId);
        jdbc.update("UPDATE dbo.Room SET room_type='LAB',max_concurrent_staff=3 WHERE id=?",roomId);
        long service=jdbc.queryForObject("INSERT dbo.Service(code,name,service_type,result_type,is_active) OUTPUT INSERTED.id VALUES (?,'P25 fictitious test','CLS','LAB',1)",Long.class,prefix+"LABCLS");
        jdbc.update("INSERT dbo.RoomService(room_id,service_id,is_active) VALUES (?,?,1)",roomId,service);
    }
    private long labDraft() throws Exception {
        return json.readTree(mvc.perform(post("/api/head/schedules").header("Authorization","Bearer "+headToken)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("departmentId",departmentId,"periodStart",periodStart,"periodEnd",periodEnd))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder labAssignment(long schedule,long staff,java.util.List<java.util.Map<String,Object>> slots) throws Exception {
        return post("/api/head/schedules/"+schedule+"/assignments").header("Authorization","Bearer "+headToken).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of("staffId",staff,"roomId",roomId,"mode","LAB","workSlots",slots)));
    }
    private java.util.List<java.util.Map<String,Object>> labSlots() {
        return java.util.List.of(java.util.Map.of("workDate",periodStart,"shiftId",shiftId));
    }
    @Test
    void onsiteWeekendCanBeAssignedAndPublished() throws Exception {
        long exam=jdbc.queryForObject("INSERT dbo.Service(code,name,service_type,specialty_id,is_active) OUTPUT INSERTED.id VALUES (?,N'Weekend test','EXAMINATION',?,1)",Long.class,prefix+"WEX",specialtyId);
        jdbc.update("INSERT dbo.ServicePrice(service_id,doctor_id,visit_mode,amount,valid_from,created_by) VALUES (?,?,'ONSITE',100000,DATEADD(day,-1,SYSUTCDATETIME()),?)",exam,doctorStaffId,headAccountId);
        try {
        String draft=mvc.perform(post("/api/head/schedules").header("Authorization","Bearer "+headToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"departmentId\":"+departmentId+",\"periodStart\":\""+periodStart+"\",\"periodEnd\":\""+periodEnd+"\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        scheduleId=json.readTree(draft).get("id").asLong();
        for(var date:java.util.List.of(periodEnd.minusDays(1),periodEnd)) {
            String body="{\"staffId\":"+doctorStaffId+",\"roomId\":"+roomId+",\"specialtyId\":"+specialtyId+",\"shiftId\":"+shiftId+",\"workDate\":\""+date+"\",\"capacity\":4}";
            mvc.perform(post("/api/head/schedules/"+scheduleId+"/assignments").header("Authorization","Bearer "+headToken)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        }
        mvc.perform(post("/api/head/schedules/"+scheduleId+"/publish").header("Authorization","Bearer "+headToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
        } finally {
            jdbc.update("DELETE dbo.ServicePrice WHERE service_id=?",exam);
            jdbc.update("DELETE dbo.Service WHERE id=?",exam);
        }
    }

    @Test void labSundayCanBeAssignedPublishedAndCannotOverlap() throws Exception {
        labFixture();scheduleId=labDraft();
        var sunday=java.util.List.<java.util.Map<String,Object>>of(java.util.Map.of("workDate",periodEnd,"shiftId",shiftId));
        mvc.perform(labAssignment(scheduleId,labStaffId,sunday)).andExpect(status().isCreated())
            .andExpect(jsonPath("$[0].workDate").value(periodEnd.toString()));
        mvc.perform(labAssignment(scheduleId,labStaffId,sunday)).andExpect(status().isConflict());
        mvc.perform(post("/api/head/schedules/"+scheduleId+"/publish").header("Authorization","Bearer "+headToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
    }

    @Test void labHeadAssignsPublishesAndMultipleStaffShareRoomWithoutPriceOrSpecialty() throws Exception {
        labFixture();scheduleId=labDraft();
        mvc.perform(get("/api/head/schedules/options?departmentId="+departmentId).header("Authorization","Bearer "+headToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$.departments[0].departmentType").value("LAB")).andExpect(jsonPath("$.rooms[0].roomType").value("LAB"));
        mvc.perform(labAssignment(scheduleId,labStaffId,labSlots())).andExpect(status().isCreated())
            .andExpect(jsonPath("$[0].mode").value("LAB")).andExpect(jsonPath("$[0].specialtyId").isEmpty()).andExpect(jsonPath("$[0].capacity").isEmpty());
        jdbc.update("INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ?,id,SYSUTCDATETIME() FROM dbo.Role WHERE code='LAB_STAFF'",doctorAccountId);
        mvc.perform(labAssignment(scheduleId,doctorStaffId,labSlots())).andExpect(status().isCreated()).andExpect(jsonPath("$.length()").value(2));
        for(int retry=0;retry<2;retry++) mvc.perform(post("/api/head/schedules/"+scheduleId+"/publish").header("Authorization","Bearer "+headToken)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.OnlineSlot WHERE assignment_id IN (SELECT id FROM dbo.WorkAssignment WHERE schedule_id=?)",Integer.class,scheduleId));
        org.junit.jupiter.api.Assertions.assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='WorkSchedule' AND entity_id=? AND action='WORK_SCHEDULE_PUBLISHED'",Integer.class,scheduleId));
        mvc.perform(labAssignment(scheduleId,labStaffId,labSlots())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CHANGE_REASON_REQUIRED"));
    }
    @Test void labAssignmentRejectsWrongRoleRoomUnsupportedServiceAndInvalidBatchAtomically() throws Exception {
        labFixture();scheduleId=labDraft();
        mvc.perform(labAssignment(scheduleId,doctorStaffId,labSlots())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_STAFF_ROLE"));
        jdbc.update("UPDATE dbo.RoomService SET is_active=0 WHERE room_id=?",roomId);
        mvc.perform(labAssignment(scheduleId,labStaffId,labSlots())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ROOM"));
        jdbc.update("UPDATE dbo.RoomService SET is_active=1 WHERE room_id=?",roomId);
        mvc.perform(labAssignment(scheduleId,labStaffId,labSlots()).content(json.writeValueAsString(java.util.Map.of("staffId",labStaffId,"roomId",otherRoomId,"mode","LAB","workSlots",labSlots())))).andExpect(status().isBadRequest());
        mvc.perform(labAssignment(scheduleId,labStaffId,java.util.List.of(java.util.Map.of("workDate",periodStart,"shiftId",shiftId),java.util.Map.of("workDate",periodStart.plusDays(1),"shiftId",Long.MAX_VALUE)))).andExpect(status().isBadRequest());
        mvc.perform(labAssignment(scheduleId,labStaffId,labSlots()).content(json.writeValueAsString(java.util.Map.of("staffId",labStaffId,"roomId",roomId,"mode","LAB","specialtyId",specialtyId,"workSlots",labSlots())))).andExpect(status().isBadRequest());
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?",Integer.class,scheduleId));
    }
    @Test void labPublishRevalidatesRoleMembershipShiftAndHeadTerm() throws Exception {
        labFixture();scheduleId=labDraft();
        mvc.perform(labAssignment(scheduleId,labStaffId,labSlots())).andExpect(status().isCreated());
        jdbc.update("DELETE dbo.AccountRole WHERE account_id=?",labAccountId);
        mvc.perform(post("/api/head/schedules/"+scheduleId+"/publish").header("Authorization","Bearer "+headToken)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STAFF"));
        jdbc.update("INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ?,id,SYSUTCDATETIME() FROM dbo.Role WHERE code='LAB_STAFF'",labAccountId);
        jdbc.update("UPDATE dbo.StaffDepartment SET valid_to=? WHERE staff_id=?",periodStart.atStartOfDay().minusHours(7),labStaffId);
        mvc.perform(post("/api/head/schedules/"+scheduleId+"/publish").header("Authorization","Bearer "+headToken)).andExpect(status().isConflict());
        jdbc.update("UPDATE dbo.StaffDepartment SET valid_to=NULL WHERE staff_id=?",labStaffId);
        jdbc.update("UPDATE dbo.WorkAssignment SET ends_at=DATEADD(minute,1,ends_at) WHERE schedule_id=?",scheduleId);
        mvc.perform(post("/api/head/schedules/"+scheduleId+"/publish").header("Authorization","Bearer "+headToken)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_SHIFT_TIME"));
        jdbc.update("UPDATE dbo.DepartmentHeadAssignment SET valid_to=? WHERE staff_id=?",periodStart.atStartOfDay().minusHours(7),headStaffId);
        mvc.perform(post("/api/head/schedules/"+scheduleId+"/publish").header("Authorization","Bearer "+headToken)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("HEAD_TERM_OUTSIDE_PERIOD"));
        org.junit.jupiter.api.Assertions.assertEquals("DRAFT",jdbc.queryForObject("SELECT status FROM dbo.WorkSchedule WHERE id=?",String.class,scheduleId));
    }

    @Test void labAuditFailureRollsBackAssignmentAndPublication() throws Exception {
        labFixture();scheduleId=labDraft();
        org.mockito.Mockito.doThrow(new IllegalStateException("P25 lab audit failure")).when(scheduleRepository).audit(
            org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.eq("WORK_ASSIGNMENT_ADDED"),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyString());
        org.junit.jupiter.api.Assertions.assertThrows(Exception.class,()->mvc.perform(labAssignment(scheduleId,labStaffId,labSlots())));
        org.junit.jupiter.api.Assertions.assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?",Integer.class,scheduleId));
        org.mockito.Mockito.reset(scheduleRepository);
        mvc.perform(labAssignment(scheduleId,labStaffId,labSlots())).andExpect(status().isCreated());
        org.mockito.Mockito.doThrow(new IllegalStateException("P25 publish audit failure")).when(scheduleRepository).audit(
            org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.eq("WORK_SCHEDULE_PUBLISHED"),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyLong(),org.mockito.ArgumentMatchers.anyString());
        org.junit.jupiter.api.Assertions.assertThrows(Exception.class,()->mvc.perform(post("/api/head/schedules/"+scheduleId+"/publish").header("Authorization","Bearer "+headToken)));
        org.junit.jupiter.api.Assertions.assertEquals("DRAFT",jdbc.queryForObject("SELECT status FROM dbo.WorkSchedule WHERE id=?",String.class,scheduleId));
        org.mockito.Mockito.reset(scheduleRepository);
    }
    @Test void labAdminCanGrantHeadTermButCannotPublishWithoutOwnTerm() throws Exception {
        labFixture();jdbc.update("DELETE dbo.DepartmentHeadAssignment WHERE staff_id=?",headStaffId);
        jdbc.update("INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ?,id,SYSUTCDATETIME() FROM dbo.Role WHERE code='SYSTEM_ADMIN'",doctorAccountId);
        mvc.perform(post("/api/admin/staff-assignments/heads").header("Authorization","Bearer "+doctorToken).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of("staffId",headStaffId,"departmentId",departmentId,"validFrom",LocalDateTime.now().minusDays(1)))))
            .andExpect(status().isOk());
        scheduleId=labDraft();
        mvc.perform(post("/api/head/schedules/"+scheduleId+"/publish").header("Authorization","Bearer "+doctorToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/head/schedules/options?departmentId="+otherDepartmentId).header("Authorization","Bearer "+headToken)).andExpect(status().isForbidden());
    }
    @Test void labConcurrentPublicationAcrossSchedulesAllowsOnlyOneStaffAssignment() throws Exception {
        labFixture();scheduleId=labDraft();long other=labDraft();
        mvc.perform(labAssignment(scheduleId,labStaffId,labSlots())).andExpect(status().isCreated());
        mvc.perform(labAssignment(other,labStaffId,labSlots())).andExpect(status().isCreated());
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();var barrier=new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(call->{if(sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class))) barrier.await(15,java.util.concurrent.TimeUnit.SECONDS);return call.callRealMethod();})
            .when(scheduleRepository).lockMutation();
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->mvc.perform(post("/api/head/schedules/"+scheduleId+"/publish").header("Authorization","Bearer "+headToken)).andReturn().getResponse().getStatus());
            var b=pool.submit(()->mvc.perform(post("/api/head/schedules/"+other+"/publish").header("Authorization","Bearer "+headToken)).andReturn().getResponse().getStatus());
            var codes=new java.util.ArrayList<>(java.util.List.of(a.get(30,java.util.concurrent.TimeUnit.SECONDS),b.get(30,java.util.concurrent.TimeUnit.SECONDS)));codes.sort(Integer::compareTo);
            org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(200,409),codes);org.junit.jupiter.api.Assertions.assertEquals(2,sessions.size());
        } finally {pool.shutdownNow();org.mockito.Mockito.reset(scheduleRepository);}
    }
}
