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

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("migrationtest")
class WorkSchedulePublishIT {
    @Autowired private WebApplicationContext context;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;

    @Autowired private com.suncare.clinic.modules.organization.service.OrganizationCatalogService catalogs;
    @Autowired private com.suncare.clinic.modules.organization.service.StaffAssignmentService memberships;
    @Autowired private com.suncare.clinic.modules.scheduling.service.ShiftDefinitionService shifts;
    @Autowired private com.suncare.clinic.modules.clinical.service.ClinicalServiceManagementService services;
    @Autowired private org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired private com.suncare.clinic.modules.scheduling.repository.WorkScheduleRepository scheduleLocks;

    private MockMvc mvc;
    private String prefix;
    private long headStaffId;
    private long headAccountId;
    private long doctorOneId;
    private long doctorOneAccountId;
    private long doctorTwoId;
    private long doctorTwoAccountId;
    private long departmentId;
    private long specialtyId;
    private long consultationRoomId;
    private long onlineRoomId;
    private long secondRoomId;
    private long shiftId;
    private boolean createdShift;
    private long afternoonShiftId;
    private boolean createdAfternoonShift;
    private long serviceId;
    private long unrelatedSpecialtyId;
    private String headToken;
    private String doctorToken;
    private LocalDate periodStart;
    private LocalDate periodEnd;
    private LocalTime shiftStart;
    private LocalTime shiftEnd;
    private LocalTime afternoonStart;
    private LocalTime afternoonEnd;

    @BeforeEach
    void setUp() throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).defaultRequest(get("/").with(SchedulingRequestDefaults.commands(jdbc))).apply(springSecurity()).build();
        prefix = "P14" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase();

        headStaffId = insertStaff(prefix + "H", "P14 Head");
        headAccountId = insertAccount("p14.head." + prefix.toLowerCase(), headStaffId);
        jdbc.update("""
                INSERT INTO dbo.AccountRole (account_id, role_id, granted_by, granted_at)
                SELECT ?, id, NULL, SYSUTCDATETIME() FROM dbo.[Role]
                WHERE code IN ('DOCTOR', 'DEPARTMENT_HEAD')
                """, headAccountId);

        doctorOneId = insertStaff(prefix + "D1", "P14 Doctor One");
        doctorOneAccountId = insertAccount("p14.doctor1." + prefix.toLowerCase(), doctorOneId);
        grantRole(doctorOneAccountId, "DOCTOR");
        doctorTwoId = insertStaff(prefix + "D2", "P14 Doctor Two");
        doctorTwoAccountId = insertAccount("p14.doctor2." + prefix.toLowerCase(), doctorTwoId);
        grantRole(doctorTwoAccountId, "DOCTOR");

        departmentId = jdbc.queryForObject("""
                INSERT INTO dbo.Department (code, name, department_type, is_active)
                OUTPUT INSERTED.id VALUES (?, 'P14 khoa kiem thu', 'CLINICAL', 1)
                """, Long.class, prefix + "DEP");
        specialtyId = jdbc.queryForObject("""
                INSERT INTO dbo.Specialty (code, name, is_active)
                OUTPUT INSERTED.id VALUES (?, 'P14 chuyen khoa kiem thu', 1)
                """, Long.class, prefix + "SPEC");
        jdbc.update("INSERT INTO dbo.DepartmentSpecialty (department_id, specialty_id) VALUES (?, ?)", departmentId, specialtyId);
        consultationRoomId = insertRoom("CONSULTATION", "ONSITE");
        onlineRoomId = insertRoom("ONLINE", "ONLINE");
        secondRoomId = insertRoom("CONSULTATION", "ONSITE2");

        LocalDate membershipDate = LocalDate.now().minusDays(2);
        LocalDateTime membershipStart = membershipDate.atStartOfDay().minusHours(7);
        jdbc.update("INSERT INTO dbo.StaffDepartment (staff_id, department_id, valid_from, is_primary) VALUES (?, ?, ?, 1)", headStaffId, departmentId, membershipStart);
        jdbc.update("INSERT INTO dbo.StaffDepartment (staff_id, department_id, valid_from, is_primary) VALUES (?, ?, ?, 1)", doctorOneId, departmentId, membershipStart);
        jdbc.update("INSERT INTO dbo.StaffDepartment (staff_id, department_id, valid_from, is_primary) VALUES (?, ?, ?, 1)", doctorTwoId, departmentId, membershipStart);
        jdbc.update("INSERT INTO dbo.DepartmentHeadAssignment (staff_id, department_id, valid_from, assigned_by) VALUES (?, ?, ?, ?)", headStaffId, departmentId, membershipStart, headAccountId);
        jdbc.update("INSERT INTO dbo.StaffSpecialty (staff_id, specialty_id, is_active) VALUES (?, ?, 1)", doctorOneId, specialtyId);
        jdbc.update("INSERT INTO dbo.StaffSpecialty (staff_id, specialty_id, is_active) VALUES (?, ?, 1)", doctorTwoId, specialtyId);

        shiftId = getMorningShift();
        afternoonShiftId = getAfternoonShift();
        periodStart = LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        periodEnd = periodStart.plusDays(1);
        serviceId = jdbc.queryForObject("""
                INSERT INTO dbo.[Service] (code, name, service_type, result_type, specialty_id, is_active)
                OUTPUT INSERTED.id VALUES (?, 'P14 dich vu kham', 'EXAMINATION', NULL, ?, 1)
                """, Long.class, prefix + "EXAM", specialtyId);
        addPrice(doctorOneId, "ONSITE");
        addPrice(doctorOneId, "ONLINE");
        addPrice(doctorTwoId, "ONSITE");
        addPrice(doctorTwoId, "ONLINE");

        jdbc.update("UPDATE dbo.Room SET max_concurrent_staff=1 WHERE id IN (?,?)",consultationRoomId,secondRoomId);
        headToken = login("p14.head." + prefix.toLowerCase());
        doctorToken = login("p14.doctor1." + prefix.toLowerCase());
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE dbo.CommandReceipt WHERE account_id IN (?,?,?)",headAccountId,doctorOneAccountId,doctorTwoAccountId);
        jdbc.update("DELETE dbo.RoomService WHERE room_id IN (?,?)",consultationRoomId,secondRoomId);
        jdbc.update("DELETE FROM dbo.OnlineSlot WHERE assignment_id IN (SELECT wa.id FROM dbo.WorkAssignment wa JOIN dbo.WorkSchedule ws ON ws.id = wa.schedule_id WHERE ws.department_id = ?)", departmentId);
        jdbc.update("DELETE FROM dbo.WorkAssignment WHERE schedule_id IN (SELECT id FROM dbo.WorkSchedule WHERE department_id = ?)", departmentId);
        jdbc.update("DELETE FROM dbo.WorkSchedule WHERE department_id = ?", departmentId);
        jdbc.update("DELETE FROM dbo.AuditEvent WHERE actor_id = ?", headAccountId);
        jdbc.update("DELETE FROM dbo.DepartmentHeadAssignment WHERE staff_id = ?", headStaffId);
        jdbc.update("DELETE FROM dbo.StaffSpecialty WHERE staff_id IN (?, ?)", doctorOneId, doctorTwoId);
        jdbc.update("DELETE FROM dbo.StaffDepartment WHERE staff_id IN (?, ?, ?)", headStaffId, doctorOneId, doctorTwoId);
        jdbc.update("DELETE FROM dbo.DepartmentSpecialty WHERE department_id = ?", departmentId);
        jdbc.update("DELETE FROM dbo.Room WHERE id IN (?, ?, ?)", consultationRoomId, onlineRoomId, secondRoomId);
        jdbc.update("DELETE FROM dbo.ServicePrice WHERE service_id = ?", serviceId);
        jdbc.update("DELETE FROM dbo.[Service] WHERE id = ?", serviceId);
        if (unrelatedSpecialtyId > 0) jdbc.update("DELETE FROM dbo.Specialty WHERE id = ?", unrelatedSpecialtyId);
        jdbc.update("DELETE FROM dbo.Specialty WHERE id = ?", specialtyId);
        jdbc.update("DELETE FROM dbo.Department WHERE id = ?", departmentId);
        jdbc.update("DELETE FROM dbo.AuthToken WHERE account_id IN (?, ?, ?)", headAccountId, doctorOneAccountId, doctorTwoAccountId);
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id IN (?, ?, ?)", headAccountId, doctorOneAccountId, doctorTwoAccountId);
        jdbc.update("DELETE FROM dbo.[Account] WHERE id IN (?, ?, ?)", headAccountId, doctorOneAccountId, doctorTwoAccountId);
        jdbc.update("DELETE FROM dbo.Staff WHERE id IN (?, ?, ?)", headStaffId, doctorOneId, doctorTwoId);
        if (createdShift) jdbc.update("DELETE FROM dbo.ShiftDefinition WHERE id = ?", shiftId);
        if (createdAfternoonShift) jdbc.update("DELETE FROM dbo.ShiftDefinition WHERE id = ?", afternoonShiftId);
    }

    @Test
    void publishesOnsiteBatchIdempotentlyWithoutCreatingOnlineSlots() throws Exception {
        long scheduleId = createDraft();
        addOnsite(scheduleId, doctorOneId, periodStart);
        addBatchOnsite(scheduleId, doctorTwoId, List.of(periodStart, periodStart.plusDays(1)),
                List.of(shiftId, afternoonShiftId), secondRoomId);

        mvc.perform(get("/api/head/schedules/options?departmentId=" + departmentId)
                        .header("Authorization", "Bearer " + headToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms[0].roomType").value("CONSULTATION"))
                .andExpect(jsonPath("$.rooms.length()").value(2))
                .andExpect(jsonPath("$.rooms[1].roomType").value("CONSULTATION"));
        mvc.perform(post("/api/head/schedules/" + scheduleId + "/publish"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/head/schedules/" + scheduleId + "/publish")
                        .header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/head/schedules/" + scheduleId + "/publish")
                        .header("Authorization", "Bearer " + headToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));

        Integer slots = jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.OnlineSlot slot
                JOIN dbo.WorkAssignment assignment ON assignment.id = slot.assignment_id
                WHERE assignment.schedule_id = ? AND slot.is_open = 1
                  AND slot.ends_at = DATEADD(MINUTE, 20, slot.starts_at)
                """, Integer.class, scheduleId);
        org.junit.jupiter.api.Assertions.assertEquals(0, slots);
        org.junit.jupiter.api.Assertions.assertEquals(5, jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id = ?", Integer.class, scheduleId));
        org.junit.jupiter.api.Assertions.assertEquals(5, jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id = ? AND mode = 'ONSITE'", Integer.class, scheduleId));
        org.junit.jupiter.api.Assertions.assertEquals(2, jdbc.queryForObject(
                "SELECT COUNT(DISTINCT work_date) FROM dbo.WorkAssignment WHERE schedule_id = ? AND mode = 'ONSITE'", Integer.class, scheduleId));
        mvc.perform(post("/api/head/schedules/" + scheduleId + "/publish")
                        .header("Authorization", "Bearer " + headToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.OnlineSlot slot JOIN dbo.WorkAssignment assignment ON assignment.id = slot.assignment_id WHERE assignment.schedule_id = ?", Integer.class, scheduleId));
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE actor_id = ? AND entity_type = 'WorkSchedule' AND entity_id = ? AND action = 'WORK_SCHEDULE_PUBLISHED'", Integer.class, headAccountId, scheduleId));
        org.junit.jupiter.api.Assertions.assertEquals(headAccountId, jdbc.queryForObject("SELECT published_by FROM dbo.WorkSchedule WHERE id = ?", Long.class, scheduleId));
        long assignmentId = jdbc.queryForObject("SELECT TOP 1 id FROM dbo.WorkAssignment WHERE schedule_id = ? ORDER BY id", Long.class, scheduleId);
        mvc.perform(delete("/api/head/schedules/" + scheduleId + "/assignments/" + assignmentId)
                        .header("Authorization", "Bearer " + headToken))
                .andExpect(status().isOk());
        assertEquals("CANCELLED",jdbc.queryForObject("SELECT status FROM dbo.WorkAssignment WHERE id=?",String.class,assignmentId));
    }

    @Test
    void blocksOverlappingDoctorAssignmentsAgainstPublishedSchedules() throws Exception {
        long onsiteSchedule = createDraft();
        long competingSchedule = createDraft();
        addOnsite(onsiteSchedule, doctorOneId, periodStart);
        addBatchOnsite(competingSchedule, doctorOneId, List.of(periodStart), List.of(shiftId), secondRoomId);
        publish(onsiteSchedule).andExpect(status().isOk());
        publish(competingSchedule).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_TIME_CONFLICT"));
        assertDraftHasNoSlots(competingSchedule);
    }

    @Test
    void p14CancelledOnsiteAssignmentsAreExcludedFromAllOperationalReaders() throws Exception {
        long id=createDraft(); addOnsite(id,doctorOneId,periodStart); publish(id).andExpect(status().isOk());
        var booking=new com.suncare.clinic.modules.appointment.repository.OnsiteAppointmentBookingRepository(jdbc);
        var search=new com.suncare.clinic.modules.appointment.repository.OnsiteAppointmentSearchRepository(jdbc);
        var calendar=new com.suncare.clinic.modules.appointment.repository.AppointmentScheduleRepository(jdbc);
        assertEquals(1,booking.findAvailableCandidates(specialtyId,periodStart,shiftId,doctorOneId).size());
        assertEquals(1,search.availability(specialtyId,periodStart,periodStart,shiftId,null,periodStart).size());
        assertEquals(1,calendar.findDoctorShifts(doctorOneId,periodStart,periodStart).size());
        jdbc.update("UPDATE dbo.WorkAssignment SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancelled_by=?,cancel_reason='P14 negative consumer fixture' WHERE schedule_id=?",headAccountId,id);
        assertTrue(booking.findAvailableCandidates(specialtyId,periodStart,shiftId,doctorOneId).isEmpty());
        assertTrue(search.availability(specialtyId,periodStart,periodStart,shiftId,null,periodStart).isEmpty());
        assertTrue(calendar.findDoctorShifts(doctorOneId,periodStart,periodStart).isEmpty());
    }

    @Test
    void allowsDifferentDoctorsToShareConsultationRoomAcrossPublishedSchedules() throws Exception {
        long firstSchedule = createDraft();
        long secondSchedule = createDraft();
        addBatchOnsite(firstSchedule, doctorOneId, List.of(periodStart), List.of(shiftId), consultationRoomId);
        addBatchOnsite(secondSchedule, doctorTwoId, List.of(periodStart), List.of(shiftId), consultationRoomId);
        publish(firstSchedule).andExpect(status().isOk());
        publish(secondSchedule).andExpect(status().isOk());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id IN (?,?) AND status='ACTIVE'", Integer.class, firstSchedule, secondSchedule));
    }

    @Test
    void allowsDifferentDoctorsToShareOneDraftRoomWithoutConfiguredLimit() throws Exception {
        jdbc.update("UPDATE dbo.Room SET max_concurrent_staff=NULL WHERE id=?", consultationRoomId);
        long schedule = createDraft();
        addBatchOnsite(schedule, doctorOneId, List.of(periodStart), List.of(shiftId), consultationRoomId);
        addBatchOnsite(schedule, doctorTwoId, List.of(periodStart), List.of(shiftId), consultationRoomId);
        publish(schedule).andExpect(status().isOk());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=? AND status='ACTIVE'", Integer.class, schedule));
        var search = new com.suncare.clinic.modules.appointment.repository.OnsiteAppointmentSearchRepository(jdbc);
        assertEquals(2, search.availability(specialtyId,periodStart,periodStart,shiftId,null,periodStart).size());
    }

    @Test
    void leavesDraftUnchangedWhenExaminationPriceIsNotEffective() throws Exception {
        long scheduleId = createDraft();
        addBatchOnsite(scheduleId, doctorOneId, List.of(periodStart), List.of(shiftId), consultationRoomId);
        jdbc.update("DELETE FROM dbo.ServicePrice WHERE doctor_id = ? AND visit_mode = 'ONSITE' AND service_id = ?", doctorOneId, serviceId);
        publish(scheduleId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXAMINATION_PRICE_UNAVAILABLE"));
        assertDraftHasNoSlots(scheduleId);
    }

    @Test
    void rejectsExaminationPriceForAnUnrelatedSpecialty() throws Exception {
        long scheduleId = createDraft();
        addBatchOnsite(scheduleId, doctorOneId, List.of(periodStart), List.of(shiftId), consultationRoomId);
        unrelatedSpecialtyId = jdbc.queryForObject("""
                INSERT INTO dbo.Specialty (code, name, is_active)
                OUTPUT INSERTED.id VALUES (?, 'P14 chuyen khoa khong lien quan', 1)
                """, Long.class, prefix + "OTHER");
        jdbc.update("UPDATE dbo.[Service] SET specialty_id = ? WHERE id = ?", unrelatedSpecialtyId, serviceId);

        publish(scheduleId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXAMINATION_PRICE_UNAVAILABLE"));
        assertDraftHasNoSlots(scheduleId);
    }

    @Test
    void rejectsNewOnlineAssignmentsAndLegacyOnlineDraftPublication() throws Exception {
        long scheduleId = createDraft();
        String body = json.writeValueAsString(java.util.Map.of("staffId", doctorOneId, "roomId", onlineRoomId,
                "specialtyId", specialtyId, "shiftId", shiftId, "workDate", periodStart.toString(), "mode", "ONLINE"));
        mvc.perform(post("/api/head/schedules/" + scheduleId + "/assignments")
                .header("Authorization", "Bearer " + headToken).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ASSIGNMENT_MODE"));
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?", Integer.class, scheduleId));
        addOnsite(scheduleId, doctorOneId, periodStart);
        jdbc.update("UPDATE dbo.WorkAssignment SET mode='ONLINE',capacity=NULL,room_id=? WHERE schedule_id=?", onlineRoomId, scheduleId);
        var before = jdbc.queryForMap("SELECT status,version FROM dbo.WorkSchedule WHERE id=?", scheduleId);
        publish(scheduleId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_ASSIGNMENT"));
        var after = jdbc.queryForMap("SELECT status,version FROM dbo.WorkSchedule WHERE id=?", scheduleId);
        org.junit.jupiter.api.Assertions.assertArrayEquals((byte[])before.get("version"), (byte[])after.get("version"));
        assertDraftHasNoSlots(scheduleId);
    }

    private com.suncare.clinic.modules.account.dto.CurrentAccountResponse catalogActor() {
        return new com.suncare.clinic.modules.account.dto.CurrentAccountResponse(headAccountId,
                "fixture", "STAFF", null, headStaffId, List.of("SYSTEM_ADMIN"),
                List.of("CATALOG_MANAGE", "ACCOUNT_MANAGE"));
    }

    private String catalogVersion(String table, long id) {
        return java.util.Base64.getEncoder().encodeToString(jdbc.queryForObject(
                "SELECT version FROM dbo." + table + " WHERE id=?", byte[].class, id));
    }

    private void catalogConflict(Runnable action) {
        var error = org.junit.jupiter.api.Assertions.assertThrows(
                com.suncare.clinic.common.exception.ApiException.class, action::run);
        assertEquals("CATALOG_BREAKS_PUBLISHED_SCHEDULE", error.getCode());
        assertTrue(error.getMessage().contains("#"));
        assertTrue(error.getDetails().containsKey("conflicts"));
    }

    @Test
    void p14dProtectsPublishedCatalogAndRollsBackVersionsAndAudit() throws Exception {
        long schedule = createDraft();
        addOnsite(schedule, doctorOneId, periodStart);
        publish(schedule).andExpect(status().isOk());
        String version = catalogVersion("ShiftDefinition", shiftId);
        int audits = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE actor_id=?", Integer.class, headAccountId);
        catalogConflict(() -> shifts.updateShift(catalogActor(), shiftId,
                new com.suncare.clinic.modules.scheduling.dto.ShiftDefinitionUpdateRequest(
                        "fixture", shiftStart, shiftEnd, false, version)));
        assertEquals(version, catalogVersion("ShiftDefinition", shiftId));
        catalogConflict(() -> shifts.updateShift(catalogActor(), shiftId,
                new com.suncare.clinic.modules.scheduling.dto.ShiftDefinitionUpdateRequest(
                        "fixture", shiftStart.plusMinutes(1), shiftEnd, true, version)));
        catalogConflict(() -> catalogs.setLink(catalogActor(), departmentId, specialtyId, false));
        catalogConflict(() -> memberships.specialty(catalogActor(),
                new com.suncare.clinic.modules.organization.dto.StaffSpecialtyRequest(doctorOneId, specialtyId, false)));
        catalogConflict(() -> catalogs.updateSpecialty(catalogActor(), specialtyId,
                new com.suncare.clinic.modules.organization.dto.SpecialtyRequest(prefix+"SPEC", "fixture", false,
                        catalogVersion("Specialty", specialtyId))));
        catalogConflict(() -> catalogs.updateDepartment(catalogActor(), departmentId,
                new com.suncare.clinic.modules.organization.dto.DepartmentRequest(prefix+"DEP", "fixture", "CLINICAL", false,
                        catalogVersion("Department", departmentId))));
        long membership = jdbc.queryForObject("SELECT id FROM dbo.StaffDepartment WHERE staff_id=? AND department_id=?",
                Long.class, doctorOneId, departmentId);
        catalogConflict(() -> memberships.endDepartment(catalogActor(), membership,
                periodStart.atStartOfDay().minusHours(7).plusHours(1)));
        catalogConflict(() -> services.updateService(catalogActor(), serviceId,
                new com.suncare.clinic.modules.clinical.dto.ClinicalServiceUpdateRequest(
                        "fixture", null, specialtyId, false, catalogVersion("Service", serviceId))));
        long price = jdbc.queryForObject("SELECT id FROM dbo.ServicePrice WHERE service_id=? AND doctor_id=? AND visit_mode='ONSITE'",
                Long.class, serviceId, doctorOneId);
        catalogConflict(() -> services.endConsultationPrice(catalogActor(), serviceId, price,
                new com.suncare.clinic.modules.clinical.dto.PriceEndRequest(
                        periodStart.atTime(shiftStart).minusHours(7).plusMinutes(1), catalogVersion("ServicePrice", price))));
        assertEquals(audits, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE actor_id=?", Integer.class, headAccountId));
        // Metadata update succeeds, then rolls back so the shared shift and its rowversion stay unchanged.
        new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status -> {
            shifts.updateShift(catalogActor(), shiftId,
                    new com.suncare.clinic.modules.scheduling.dto.ShiftDefinitionUpdateRequest(
                            "P14 metadata", shiftStart, shiftEnd, true, version));
            status.setRollbackOnly();
            return null;
        });
        assertEquals(version, catalogVersion("ShiftDefinition", shiftId));
        new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status -> {
            long alternative=jdbc.queryForObject("INSERT dbo.Service(code,name,service_type,specialty_id,is_active) OUTPUT INSERTED.id VALUES (?,'P14 alternative','EXAMINATION',?,1)",Long.class,prefix+"ALT",specialtyId);
            jdbc.update("INSERT dbo.ServicePrice(service_id,doctor_id,visit_mode,amount,valid_from,created_by) SELECT ?,doctor_id,visit_mode,amount,valid_from,created_by FROM dbo.ServicePrice WHERE service_id=? AND doctor_id=? AND visit_mode='ONSITE'",alternative,serviceId,doctorOneId);
            services.updateService(catalogActor(),serviceId,
                    new com.suncare.clinic.modules.clinical.dto.ClinicalServiceUpdateRequest(
                            "fixture",null,specialtyId,false,catalogVersion("Service",serviceId)));
            status.setRollbackOnly();
            return null;
        });
    }

    @Test
    void p14dPublishCatalogRaceBothCommitOrdersUseDifferentSqlSessions() throws Exception {
        runCatalogRace(false);
    }

    @Test
    void p14dCatalogPublishRaceBothCommitOrdersUseDifferentSqlSessions() throws Exception {
        runCatalogRace(true);
    }

    private void runCatalogRace(boolean catalogFirst) throws Exception {
        long schedule = createDraft();
        addOnsite(schedule, doctorOneId, periodStart);
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        var firstChanged = new java.util.concurrent.CountDownLatch(1);
        var secondStarted = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var sessions = java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var tx = new org.springframework.transaction.support.TransactionTemplate(transactions);
        try {
            var first = executor.submit(() -> tx.execute(status -> {
                sessions.add(jdbc.queryForObject("SELECT @@SPID", Integer.class));
                scheduleLocks.lockMutation();
                try {
                    if (catalogFirst) catalogs.setLink(catalogActor(), departmentId, specialtyId, false);
                    else publish(schedule).andExpect(status().isOk());
                    firstChanged.countDown();
                    if (!release.await(15, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("release timeout");
                    return true;
                } catch (Exception e) { throw new RuntimeException(e); }
            }));
            assertTrue(firstChanged.await(15, java.util.concurrent.TimeUnit.SECONDS));
            var second = executor.submit(() -> tx.execute(status -> {
                sessions.add(jdbc.queryForObject("SELECT @@SPID", Integer.class));
                secondStarted.countDown();
                if (catalogFirst) {
                    try { publish(schedule).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_SPECIALTY")); }
                    catch (Exception e) { throw new RuntimeException(e); }
                } else {
                    catalogConflict(() -> catalogs.setLink(catalogActor(), departmentId, specialtyId, false));
                    status.setRollbackOnly();
                }
                status.setRollbackOnly();
                return true;
            }));
            assertTrue(secondStarted.await(15, java.util.concurrent.TimeUnit.SECONDS));
            org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.TimeoutException.class,
                    () -> second.get(200, java.util.concurrent.TimeUnit.MILLISECONDS));
            release.countDown();
            assertTrue(first.get(20, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(second.get(20, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2, sessions.size());
            assertEquals(catalogFirst ? "DRAFT" : "PUBLISHED", jdbc.queryForObject(
                    "SELECT status FROM dbo.WorkSchedule WHERE id=?", String.class, schedule));
            assertEquals(catalogFirst ? 0 : 1, jdbc.queryForObject(
                    "SELECT CAST(is_active AS int) FROM dbo.DepartmentSpecialty WHERE department_id=? AND specialty_id=?",
                    Integer.class, departmentId, specialtyId));
        } finally {
            release.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(25, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test
    void p14eWorkspacePageAvailabilityAndPreviewKeepVersionAuditAndReceipts() throws Exception {
        long id=createDraft(); addOnsite(id,doctorOneId,periodStart);
        String version=catalogVersion("WorkSchedule",id);
        int audits=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE actor_id=?",Integer.class,headAccountId);
        int receipts=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE account_id=?",Integer.class,headAccountId);
        mvc.perform(get("/api/head/schedules/page").param("departmentId",String.valueOf(departmentId)).param("status","DRAFT").param("size","1")
                .header("Authorization","Bearer "+headToken)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.items[0].id").value(id));
        mvc.perform(get("/api/head/schedules/page?page=1&size=1").param("departmentId",String.valueOf(departmentId))
                .header("Authorization","Bearer "+headToken)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get("/api/head/schedules/"+id+"/availability").param("from",periodStart.toString()).param("to",periodEnd.toString())
                .header("Authorization","Bearer "+headToken)).andExpect(status().isOk()).andExpect(jsonPath("$[0].roomId").value(consultationRoomId));
        mvc.perform(post("/api/head/schedules/"+id+"/validate").header("Authorization","Bearer "+headToken).header("If-Match","\""+version+"\""))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true)).andExpect(jsonPath("$.warnings.length()").value(0));
        assertEquals(version,catalogVersion("WorkSchedule",id));
        assertEquals("DRAFT",jdbc.queryForObject("SELECT status FROM dbo.WorkSchedule WHERE id=?",String.class,id));
        assertEquals(audits,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE actor_id=?",Integer.class,headAccountId));
        assertEquals(receipts,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE account_id=?",Integer.class,headAccountId));
        mvc.perform(post("/api/head/schedules/"+id+"/validate").header("Authorization","Bearer "+headToken).header("If-Match","\"AAAAAAAAAAA=\""))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CHANGED"));
        mvc.perform(get("/api/head/schedules?page=0&size=50").param("departmentId",String.valueOf(departmentId)).header("Authorization","Bearer "+headToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/head/schedules/page?size=51").header("Authorization","Bearer "+headToken)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/head/schedules/"+id+"/validate").header("Authorization","Bearer "+headToken).header("X-P14-Raw","true"))
                .andExpect(status().isPreconditionRequired());
        mvc.perform(get("/api/head/schedules/"+id+"/availability").param("from",periodStart.toString()).param("to",periodStart.plusDays(62).toString())
                .header("Authorization","Bearer "+headToken)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/head/schedules/page").header("Authorization","Bearer "+doctorToken)).andExpect(status().isForbidden());
        mvc.perform(post("/api/head/schedules/"+id+"/validate").header("Authorization","Bearer "+doctorToken)).andExpect(status().isForbidden());
        jdbc.update("UPDATE dbo.ServicePrice SET valid_to=? WHERE service_id=? AND doctor_id=? AND visit_mode='ONSITE'",periodStart.atStartOfDay().minusHours(7),serviceId,doctorOneId);
        mvc.perform(post("/api/head/schedules/"+id+"/validate").header("Authorization","Bearer "+headToken).header("If-Match","\""+version+"\""))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAMINATION_PRICE_UNAVAILABLE"));
        assertEquals(version,catalogVersion("WorkSchedule",id));
    }

    void laboratoryBrowserFixture() {
        jdbc.update("DELETE dbo.ServicePrice WHERE service_id=?",serviceId);
        jdbc.update("UPDATE dbo.Service SET service_type='CLS',result_type='LAB',specialty_id=NULL WHERE id=?",serviceId);
        jdbc.update("DELETE dbo.DepartmentSpecialty WHERE department_id=?",departmentId);
        jdbc.update("UPDATE dbo.Department SET department_type='LAB' WHERE id=?",departmentId);
        jdbc.update("UPDATE dbo.Room SET room_type='LAB',max_concurrent_staff=3 WHERE id IN (?,?)",consultationRoomId,secondRoomId);
        jdbc.update("INSERT dbo.RoomService(room_id,service_id,is_active) VALUES (?,?,1)",consultationRoomId,serviceId);
        for(long account:new long[]{headAccountId,doctorOneAccountId,doctorTwoAccountId}) grantRole(account,"LAB_STAFF");
    }

    java.util.Map<String,Object> browserFixture() {
        jdbc.update("INSERT dbo.AccountRole(account_id,role_id,granted_by,granted_at) SELECT ?,id,NULL,SYSUTCDATETIME() FROM dbo.Role WHERE code='SYSTEM_ADMIN'",headAccountId);
        return java.util.Map.ofEntries(java.util.Map.entry("loginName", "p14.head."+prefix.toLowerCase()),java.util.Map.entry("doctorLoginName", "p14.doctor1."+prefix.toLowerCase()),
                java.util.Map.entry("departmentId",departmentId),java.util.Map.entry("roomId",consultationRoomId),
                java.util.Map.entry("roomCode",jdbc.queryForObject("SELECT code FROM dbo.Room WHERE id=?",String.class,consultationRoomId)),
                java.util.Map.entry("headStaffId",headStaffId),java.util.Map.entry("staffId",doctorOneId),java.util.Map.entry("staffTwoId",doctorTwoId),
                java.util.Map.entry("specialtyId",specialtyId),java.util.Map.entry("date",periodStart.toString()),
                java.util.Map.entry("end",periodEnd.toString()),java.util.Map.entry("shiftId",shiftId));
    }

    private String p14fBody(long staff,LocalDate date,boolean confirmed) throws Exception {
        return json.writeValueAsString(java.util.Map.of("assignment",java.util.Map.of("staffId",staff,"roomId",consultationRoomId,
                "specialtyId",specialtyId,"mode","ONSITE","capacity",4,"workDate",date,"shiftId",shiftId),
                "reason","P14f published replacement fixture","confirmNonFuture",confirmed));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder p14fEdit(long id,long assignment,String body,String key,String version) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/head/schedules/"+id+"/assignments/"+assignment)
                .header("Authorization","Bearer "+headToken).header("Idempotency-Key",key).header("If-Match","\""+version+"\"")
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void p14fPublishedReplacementChainReplayAndPriceFailureAreAtomic() throws Exception {
        long id=createDraft(); addOnsite(id,doctorOneId,periodStart); publish(id).andExpect(status().isOk());
        long old=jdbc.queryForObject("SELECT id FROM dbo.WorkAssignment WHERE schedule_id=?",Long.class,id);
        String version=catalogVersion("WorkSchedule",id),key=UUID.randomUUID().toString(),body=p14fBody(doctorTwoId,periodStart,false);
        var response=mvc.perform(p14fEdit(id,old,body,key,version)).andExpect(status().isOk()).andReturn().getResponse();
        long next=json.readTree(response.getContentAsString()).get(0).get("id").asLong();
        assertEquals(old,jdbc.queryForObject("SELECT replaces_assignment_id FROM dbo.WorkAssignment WHERE id=?",Long.class,next));
        assertEquals(doctorOneId,jdbc.queryForObject("SELECT staff_id FROM dbo.WorkAssignment WHERE id=?",Long.class,old));
        assertEquals("CANCELLED",jdbc.queryForObject("SELECT status FROM dbo.WorkAssignment WHERE id=?",String.class,old));
        assertEquals(doctorTwoId,jdbc.queryForObject("SELECT staff_id FROM dbo.WorkAssignment WHERE id=?",Long.class,next));
        mvc.perform(p14fEdit(id,old,body,key,version)).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Idempotency-Replayed","true"));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?",Integer.class,id));
        String current=catalogVersion("WorkSchedule",id);
        jdbc.update("UPDATE dbo.ServicePrice SET valid_to=SYSUTCDATETIME() WHERE service_id=? AND doctor_id=? AND visit_mode='ONSITE'",serviceId,doctorOneId);
        mvc.perform(p14fEdit(id,next,p14fBody(doctorOneId,periodStart,false),UUID.randomUUID().toString(),current))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAMINATION_PRICE_UNAVAILABLE"));
        assertEquals(current,catalogVersion("WorkSchedule",id));
        assertEquals("ACTIVE",jdbc.queryForObject("SELECT status FROM dbo.WorkAssignment WHERE id=?",String.class,next));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=?",Integer.class,id));
        jdbc.update("UPDATE dbo.ServicePrice SET valid_to=NULL WHERE service_id=? AND doctor_id=? AND visit_mode='ONSITE'",serviceId,doctorOneId);
        long last=json.readTree(mvc.perform(p14fEdit(id,next,p14fBody(doctorOneId,periodStart,false),UUID.randomUUID().toString(),current))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get(0).get("id").asLong();
        assertEquals(next,jdbc.queryForObject("SELECT replaces_assignment_id FROM dbo.WorkAssignment WHERE id=?",Long.class,last));
        mvc.perform(delete("/api/head/schedules/"+id+"/assignments/"+last).param("reason","P14f history")
                .header("Authorization","Bearer "+headToken)).andExpect(status().isOk());
        assertEquals("PUBLISHED",jdbc.queryForObject("SELECT status FROM dbo.WorkSchedule WHERE id=?",String.class,id));
        assertEquals(headAccountId,jdbc.queryForObject("SELECT published_by FROM dbo.WorkSchedule WHERE id=?",Long.class,id));
        assertEquals(3,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=? AND status='CANCELLED'",Integer.class,id));
    }

    @Test
    void p14fPastPublishedReplacementRequiresConfirmationButNoTimeBan() throws Exception {
        long id=createDraft(); addOnsite(id,doctorOneId,periodStart); publish(id).andExpect(status().isOk());
        LocalDate yesterday=LocalDate.now(java.time.ZoneId.of("Asia/Saigon")).minusDays(1);
        long delta=java.time.temporal.ChronoUnit.DAYS.between(periodStart,yesterday);
        jdbc.update("UPDATE dbo.WorkSchedule SET period_start=?,period_end=? WHERE id=?",yesterday,yesterday,id);
        jdbc.update("UPDATE dbo.WorkAssignment SET work_date=?,starts_at=DATEADD(day,?,starts_at),ends_at=DATEADD(day,?,ends_at) WHERE schedule_id=?",yesterday,delta,delta,id);
        jdbc.update("UPDATE dbo.ServicePrice SET valid_from=DATEADD(day,-5,SYSUTCDATETIME()) WHERE service_id=?",serviceId);
        long old=jdbc.queryForObject("SELECT id FROM dbo.WorkAssignment WHERE schedule_id=?",Long.class,id);
        String version=catalogVersion("WorkSchedule",id);
        mvc.perform(p14fEdit(id,old,p14fBody(doctorTwoId,yesterday,false),UUID.randomUUID().toString(),version))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SCHEDULE_CONFIRMATION_REQUIRED"));
        mvc.perform(p14fEdit(id,old,p14fBody(doctorTwoId,yesterday,true),UUID.randomUUID().toString(),version)).andExpect(status().isOk());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=? AND status='ACTIVE' AND replaces_assignment_id=?",Integer.class,id,old));
    }

    @Test void p14fPublishedBatchSwapPreservesBothPredecessors() throws Exception {
        long id=createDraft(); addOnsite(id,doctorOneId,periodStart); addOnsite(id,doctorOneId,periodStart.plusDays(1)); publish(id).andExpect(status().isOk());
        var old=jdbc.queryForList("SELECT id FROM dbo.WorkAssignment WHERE schedule_id=? ORDER BY work_date",Long.class,id);
        var operations=new java.util.ArrayList<java.util.Map<String,Object>>();
        for(int i=0;i<2;i++) operations.add(java.util.Map.of("operation","UPDATE","clientRef","swap"+i,"assignmentId",old.get(i),"reason","P14f atomic swap",
                "assignment",java.util.Map.of("staffId",doctorOneId,"roomId",consultationRoomId,"specialtyId",specialtyId,"shiftId",shiftId,"workDate",periodStart.plusDays(1-i),"capacity",4)));
        String key=UUID.randomUUID().toString(),version=catalogVersion("WorkSchedule",id),body=json.writeValueAsString(java.util.Map.of("operations",operations));
        mvc.perform(post("/api/head/schedules/"+id+"/assignment-changes").header("Authorization","Bearer "+headToken).header("Idempotency-Key",key)
                .header("If-Match","\""+version+"\"").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.mapping.length()").value(2));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=? AND status='ACTIVE' AND replaces_assignment_id IS NOT NULL",Integer.class,id));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.WorkAssignment WHERE schedule_id=? AND status='CANCELLED'",Integer.class,id));
    }

    private long createDraft() throws Exception {
        String response = mvc.perform(post("/api/head/schedules")
                        .header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"departmentId\":" + departmentId + ",\"periodStart\":\"" + periodStart + "\",\"periodEnd\":\"" + periodEnd + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("id").asLong();
    }

    private void addOnsite(long scheduleId, long staffId, LocalDate date) throws Exception {
        String assignment = "{\"staffId\":" + staffId + ",\"roomId\":" + consultationRoomId
                + ",\"specialtyId\":" + specialtyId + ",\"shiftId\":" + shiftId
                + ",\"workDate\":\"" + date + "\",\"capacity\":4}";
        mvc.perform(post("/api/head/schedules/" + scheduleId + "/assignments")
                        .header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isCreated());
    }

    private void addBatchOnsite(long scheduleId, long staffId, List<LocalDate> dates, List<Long> shifts, long roomId) throws Exception {
        String workDates = dates.stream().map(date -> "\"" + date + "\"").collect(java.util.stream.Collectors.joining(","));
        String shiftIds = shifts.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
        String assignment = "{\"staffId\":" + staffId + ",\"roomId\":" + roomId
                + ",\"specialtyId\":" + specialtyId + ",\"workDates\":[" + workDates
                + "],\"mode\":\"ONSITE\",\"capacity\":4,\"shiftIds\":[" + shiftIds + "]}";
        mvc.perform(post("/api/head/schedules/" + scheduleId + "/assignments")
                        .header("Authorization", "Bearer " + headToken)
                        .contentType(MediaType.APPLICATION_JSON).content(assignment))
                .andExpect(status().isCreated());
    }

    private org.springframework.test.web.servlet.ResultActions publish(long scheduleId) throws Exception {
        return mvc.perform(post("/api/head/schedules/" + scheduleId + "/publish")
                .header("Authorization", "Bearer " + headToken));
    }

    private void assertDraftHasNoSlots(long scheduleId) {
        org.junit.jupiter.api.Assertions.assertEquals("DRAFT", jdbc.queryForObject("SELECT status FROM dbo.WorkSchedule WHERE id = ?", String.class, scheduleId));
        org.junit.jupiter.api.Assertions.assertNull(jdbc.queryForObject("SELECT published_at FROM dbo.WorkSchedule WHERE id = ?", LocalDateTime.class, scheduleId));
        org.junit.jupiter.api.Assertions.assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.OnlineSlot slot JOIN dbo.WorkAssignment assignment ON assignment.id = slot.assignment_id WHERE assignment.schedule_id = ?", Integer.class, scheduleId));
    }

    private long insertStaff(String code, String name) {
        return jdbc.queryForObject("INSERT INTO dbo.Staff (code, full_name, sex, is_active) OUTPUT INSERTED.id VALUES (?, ?, 'UNKNOWN', 1)", Long.class, code, name);
    }

    private long insertAccount(String loginName, long staffId) {
        return jdbc.queryForObject("""
                INSERT INTO dbo.[Account] (login_name, password_hash, account_type, staff_id, status)
                OUTPUT INSERTED.id VALUES (?, ?, 'STAFF', ?, 'ACTIVE')
                """, Long.class, loginName, new BCryptPasswordEncoder().encode("p14-test-password-123"), staffId);
    }

    private void grantRole(long accountId, String roleCode) {
        jdbc.update("INSERT INTO dbo.AccountRole (account_id, role_id, granted_by, granted_at) SELECT ?, id, NULL, SYSUTCDATETIME() FROM dbo.[Role] WHERE code = ?", accountId, roleCode);
    }

    private long insertRoom(String roomType, String suffix) {
        return jdbc.queryForObject("""
                INSERT INTO dbo.Room (code, name, room_type, department_id, is_active)
                OUTPUT INSERTED.id VALUES (?, ?, ?, ?, 1)
                """, Long.class, prefix + suffix, "P14 test " + suffix, roomType, departmentId);
    }

    private long getMorningShift() {
        var existing = jdbc.query("""
                SELECT TOP 1 id, local_start, local_end FROM dbo.ShiftDefinition
                WHERE code = 'MORNING' AND is_active = 1 ORDER BY id
                """, (rs, rowNum) -> new ShiftFixture(rs.getLong("id"), rs.getTime("local_start").toLocalTime(),
                rs.getTime("local_end").toLocalTime()));
        if (existing.isEmpty()) {
            shiftId = jdbc.queryForObject("INSERT INTO dbo.ShiftDefinition (code, name, local_start, local_end, is_active) OUTPUT INSERTED.id VALUES ('MORNING', 'P14 test shift', '08:00', '12:00', 1)", Long.class);
            createdShift = true;
            shiftStart = LocalTime.of(8, 0);
            shiftEnd = LocalTime.of(12, 0);
            return shiftId;
        }
        ShiftFixture shift = existing.getFirst();
        shiftStart = shift.start();
        shiftEnd = shift.end();
        return shift.id();
    }

    private long getAfternoonShift() {
        var existing = jdbc.query("""
                SELECT TOP 1 id, local_start, local_end FROM dbo.ShiftDefinition
                WHERE code = 'AFTERNOON' AND is_active = 1 ORDER BY id
                """, (rs, rowNum) -> new ShiftFixture(rs.getLong("id"), rs.getTime("local_start").toLocalTime(),
                rs.getTime("local_end").toLocalTime()));
        if (existing.isEmpty()) {
            afternoonShiftId = jdbc.queryForObject("INSERT INTO dbo.ShiftDefinition (code, name, local_start, local_end, is_active) OUTPUT INSERTED.id VALUES ('AFTERNOON', 'P14 test afternoon shift', '13:30', '17:30', 1)", Long.class);
            createdAfternoonShift = true;
            afternoonStart = LocalTime.of(13, 30);
            afternoonEnd = LocalTime.of(17, 30);
            return afternoonShiftId;
        }
        ShiftFixture shift = existing.getFirst();
        afternoonStart = shift.start();
        afternoonEnd = shift.end();
        return shift.id();
    }

    private String login(String loginName) throws Exception {
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginName\":\"" + loginName + "\",\"password\":\"p14-test-password-123\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode body = json.readTree(response);
        return body.get("accessToken").asText();
    }

    private void addPrice(long doctorId, String mode) {
        jdbc.update("""
                INSERT INTO dbo.ServicePrice (service_id, doctor_id, visit_mode, amount, valid_from, valid_to, created_by)
                VALUES (?, ?, ?, 100000, ?, NULL, ?)
                """, serviceId, doctorId, mode, LocalDateTime.now(ZoneOffset.UTC).minusDays(1), headAccountId);
    }

    private record ShiftFixture(long id, LocalTime start, LocalTime end) { }
}
