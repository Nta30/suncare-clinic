package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.appointment.dto.OnsiteAppointmentBookingRequest;
import com.suncare.clinic.modules.appointment.repository.OnsiteAppointmentBookingRepository;
import com.suncare.clinic.modules.appointment.service.OnsiteAppointmentBookingService;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"suncare.billing.facility-name=P20 Test Clinic", "suncare.billing.facility-address=P20 fictional address",
        "suncare.momo.partner-code=test-partner", "suncare.momo.access-key=test-access",
        "suncare.momo.secret-key=test-secret", "suncare.momo.redirect-url=https://web.example.test/return",
        "suncare.momo.ipn-url=https://api.example.test/ipn",
        "suncare.video.livekit.url=wss://video.example.test",
        "suncare.video.livekit.api-key=demo-api-key",
        "suncare.video.livekit.api-secret=fixture-only-video-secret-at-least-32-bytes"})
@ActiveProfiles("migrationtest")
class OnsiteAppointmentBookingIT {
    private static final String PASSWORD = "p16-test-password-123";
    private static final String COMMAND_TYPE = "ONSITE_APPOINTMENT_BOOKING";
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Saigon");

    @Autowired private com.suncare.clinic.modules.clinical.service.LabCarryoverService carryover;
    @Autowired private WebApplicationContext context;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;
    @Autowired private OnsiteAppointmentBookingService bookingService;
    @MockitoSpyBean private OnsiteAppointmentBookingRepository bookingRepository;
    @MockitoSpyBean private com.suncare.clinic.modules.encounter.repository.EncounterRepository encounterRepository;
    @MockitoSpyBean private com.suncare.clinic.modules.encounter.repository.EncounterHistoryRepository historyRepository;
    @MockitoSpyBean private com.suncare.clinic.modules.encounter.repository.EncounterClinicalRepository clinicalRepository;
    @MockitoSpyBean private com.suncare.clinic.modules.billing.repository.InvoiceRepository invoiceRepository;
    @MockitoSpyBean private com.suncare.clinic.modules.billing.repository.CashPaymentRepository cashPaymentRepository;
    @MockitoSpyBean private com.suncare.clinic.modules.billing.service.MomoSandboxClient momoSandbox;
    @MockitoSpyBean private com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository momoRequests;
    @MockitoSpyBean private com.suncare.clinic.modules.billing.repository.MomoSettlementRepository momoSettlement;
    @MockitoSpyBean private com.suncare.clinic.modules.appointment.repository.OnlineBookingHoldRepository onlineHolds;
    @MockitoSpyBean private com.suncare.clinic.modules.appointment.repository.OnlineAppointmentCancellationRepository onlineCancellations;
    @MockitoSpyBean private com.suncare.clinic.modules.appointment.repository.OnlinePrevisitRepository previsit;
    @MockitoSpyBean private com.suncare.clinic.modules.encounter.repository.SymptomRepository symptomRepository;
    @MockitoSpyBean private com.suncare.clinic.modules.prescription.repository.PrescriptionRepository prescriptionRepository;
    @MockitoSpyBean private com.suncare.clinic.modules.clinical.repository.ClinicalOrderRepository orderRepository;

    @MockitoSpyBean private com.suncare.clinic.modules.clinical.repository.LabWorkspaceRepository labRepository;
    @MockitoSpyBean private com.suncare.clinic.modules.clinical.repository.ClinicalResultRepository resultRepository;
    private MockMvc mvc;
    private String prefix;
    private long departmentId;
    private long labDepartmentId;
    private long specialtyId;
    private long shiftId;
    private boolean createdShift;
    private LocalDate workDate;
    private LocalTime shiftStart;
    private LocalTime shiftEnd;
    private long patientOneId;
    private long patientTwoId;
    private long accountOneId;
    private long accountTwoId;
    private long doctorOneId;
    private long doctorTwoId;
    private long assignmentOneId;
    private long assignmentTwoId;
    private long serviceId;
    private long diagnosisConceptId;
    private String patientOneToken;
    private String patientTwoToken;
    private String doctorToken;
    private String doctorTwoToken;

    @MockitoSpyBean
    private com.suncare.clinic.modules.account.repository.PersonalProfileRepository avatarProfiles;

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "SUNCARE_TEST_CLOUDINARY", matches = "true")
    void avatarUploadsAndReplacesThroughCloudinary() throws Exception {
        var cloud = context.getBean(com.suncare.clinic.modules.media.service.CloudinaryAvatarClient.class);
        var fixture = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var output = new java.io.ByteArrayOutputStream();
        var junk = new org.springframework.mock.web.MockMultipartFile("file", "fake.png", "image/png", new byte[]{1,2,3});
        var oversized = new org.springframework.mock.web.MockMultipartFile("file", "big.png", "image/png", new byte[5 * 1024 * 1024 + 1]);
        String path = "/api/accounts/profile/avatar";
        var assets = new java.util.HashSet<String>();
        try {
            for (boolean patient : new boolean[]{true,false}) {
                output.reset();
                String format = patient ? "png" : "jpeg";
                assertTrue(javax.imageio.ImageIO.write(fixture, format, output));
                var image = new org.springframework.mock.web.MockMultipartFile("file", "fixture." + format, "image/" + format, output.toByteArray());
                String auth = "Bearer " + (patient ? patientOneToken : doctorToken);
                String table = patient ? "Patient" : "Staff";
                long profileId = patient ? patientOneId : doctorOneId;
                String version = json.readTree(mvc.perform(get("/api/accounts/profile").header("Authorization", auth))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("version").asText();
                mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path).file(image).param("version", version))
                        .andExpect(status().isUnauthorized());
                mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path).file(junk).param("version", version)
                        .header("Authorization", auth)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_AVATAR"));
                mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path).file(oversized).param("version", version)
                        .header("Authorization", auth)).andExpect(status().isPayloadTooLarge());
                String currentVersion = version;
                for (int index = 0; index < 2; index++) {
                    var result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path).file(image)
                            .param("version", currentVersion).header("Authorization", auth)).andExpect(status().isOk())
                            .andExpect(jsonPath("$.avatarUrl").isNotEmpty()).andReturn().getResponse().getContentAsString();
                    String id = jdbc.queryForObject("SELECT avatar_public_id FROM dbo." + table + " WHERE id=?", String.class, profileId);
                    assertTrue(id.startsWith("suncare-avatar-"));
                    assertTrue(assets.add(id));
                    var body = json.readTree(result);
                    assertFalse(currentVersion.equals(body.get("version").asText()));
                    currentVersion = body.get("version").asText();
                }
                mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path).file(image)
                        .param("version", version).header("Authorization", auth)).andExpect(status().isConflict());
                mvc.perform(get("/api/accounts/profile").header("Authorization", auth)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.version").value(currentVersion));
                if (patient) {
                    String savedId = jdbc.queryForObject("SELECT avatar_public_id FROM dbo.Patient WHERE id=?", String.class, profileId);
                    org.mockito.Mockito.doAnswer(call -> {
                        var asset = call.getArgument(3, com.suncare.clinic.modules.media.service.CloudinaryAvatarClient.Asset.class);
                        assets.add(asset.publicId());
                        call.callRealMethod();
                        throw new IllegalStateException("Fixture failure after avatar update");
                    }).when(avatarProfiles).replaceAvatar(anyLong(), org.mockito.ArgumentMatchers.anyString(),
                            org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
                    var failingRequest = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path)
                            .file(image).param("version", currentVersion).header("Authorization", auth);
                    assertThrows(jakarta.servlet.ServletException.class, () -> mvc.perform(failingRequest));
                    reset(avatarProfiles);
                    assertEquals(savedId, jdbc.queryForObject("SELECT avatar_public_id FROM dbo.Patient WHERE id=?", String.class, profileId));
                }
            }
        } finally {
            jdbc.update("UPDATE dbo.Patient SET avatar_url=NULL,avatar_public_id=NULL WHERE id=?", patientOneId);
            jdbc.update("UPDATE dbo.Staff SET avatar_url=NULL,avatar_public_id=NULL WHERE id=?", doctorOneId);
            for (String id : assets) cloud.destroy(id);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        assertEquals("SuncareClinicMigrationTest",jdbc.queryForObject("SELECT DB_NAME()",String.class));
        reset(bookingRepository);
        reset(encounterRepository);
        reset(historyRepository);
        reset(clinicalRepository);
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        prefix = "P16" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        diagnosisConceptId = jdbc.queryForObject("INSERT INTO dbo.DiagnosisConcept (code_system,code_version,code,name,is_active,is_selectable,primary_allowed) OUTPUT INSERTED.id VALUES ('TEST','test',?,N'Test diagnosis',1,1,1)", Long.class, prefix);

        departmentId = jdbc.queryForObject("""
                INSERT INTO dbo.Department (code, name, department_type, is_active)
                OUTPUT INSERTED.id VALUES (?, 'Khoa P16 test', 'CLINICAL', 1)
                """, Long.class, prefix + "DEP");
        specialtyId = jdbc.queryForObject("""
                INSERT INTO dbo.Specialty (code, name, is_active)
                OUTPUT INSERTED.id VALUES (?, 'Chuyên khoa P16 test', 1)
                """, Long.class, prefix + "SPEC");
        jdbc.update("INSERT INTO dbo.DepartmentSpecialty (department_id, specialty_id) VALUES (?, ?)",
                departmentId, specialtyId);

        patientOneId = createPatient("One");
        patientTwoId = createPatient("Two");
        accountOneId = accountIdFor(patientOneId);
        accountTwoId = accountIdFor(patientTwoId);

        Integer activeShift = jdbc.query("""
                SELECT TOP 1 id FROM dbo.ShiftDefinition
                WHERE code = 'MORNING' AND is_active = 1 ORDER BY id
                """, (rs, n) -> rs.getInt(1)).stream().findFirst().orElse(null);
        if (activeShift == null) {
            Integer anyMorning = jdbc.query("""
                    SELECT TOP 1 id FROM dbo.ShiftDefinition WHERE code = 'MORNING'
                    """, (rs, n) -> rs.getInt(1)).stream().findFirst().orElse(null);
            if (anyMorning != null) throw new IllegalStateException("P16 test needs an active MORNING shift.");
            shiftId = jdbc.queryForObject("""
                    INSERT INTO dbo.ShiftDefinition (code, name, local_start, local_end, is_active)
                    OUTPUT INSERTED.id VALUES ('MORNING', 'Ca sáng giả lập P16', '08:00', '12:00', 1)
                    """, Long.class);
            createdShift = true;
        } else {
            shiftId = activeShift;
        }
        ShiftTimes shiftTimes = jdbc.queryForObject("""
                SELECT local_start, local_end FROM dbo.ShiftDefinition WHERE id = ?
                """, (rs, rowNum) -> new ShiftTimes(rs.getTime("local_start").toLocalTime(),
                rs.getTime("local_end").toLocalTime()), shiftId);
        shiftStart = shiftTimes.start();
        shiftEnd = shiftTimes.end();
        workDate = LocalDate.now(BUSINESS_ZONE).with(TemporalAdjusters.next(DayOfWeek.MONDAY));

        doctorOneId = createDoctor("A");
        doctorTwoId = createDoctor("B");
        long roomOneId = createRoom("A");
        long roomTwoId = createRoom("B");
        long scheduleId = jdbc.queryForObject("""
                INSERT INTO dbo.WorkSchedule (department_id, period_start, period_end, status, published_at, published_by)
                OUTPUT INSERTED.id VALUES (?, ?, ?, 'PUBLISHED', SYSUTCDATETIME(), ?)
                """, Long.class, departmentId, workDate, workDate, accountOneId);
        assignmentOneId = createAssignment(scheduleId, doctorOneId, roomOneId, 2);
        assignmentTwoId = createAssignment(scheduleId, doctorTwoId, roomTwoId, 2);
        serviceId = jdbc.queryForObject("""
                INSERT INTO dbo.[Service] (code, name, service_type, specialty_id, is_active)
                OUTPUT INSERTED.id VALUES (?, 'Khám P16 test', 'EXAMINATION', ?, 1)
                """, Long.class, prefix + "EXAM", specialtyId);
        createPrice(doctorOneId, new BigDecimal("500000"));
        createPrice(doctorTwoId, new BigDecimal("700000"));

        patientOneToken = login("p16.patient.one." + prefix.toLowerCase());
        patientTwoToken = login("p16.patient.two." + prefix.toLowerCase());
        doctorToken = login("p16.doctor.a." + prefix.toLowerCase());
        doctorTwoToken = login("p16.doctor.b." + prefix.toLowerCase());
    }

    @AfterEach
    void cleanUp() {
        reset(bookingRepository);
        reset(encounterRepository);
        reset(historyRepository);
        reset(clinicalRepository);
        reset(invoiceRepository);
        reset(cashPaymentRepository);
        reset(symptomRepository);
        reset(prescriptionRepository);
        reset(orderRepository);
        reset(labRepository);
        reset(resultRepository);
        if (prefix == null) return;
        jdbc.update("DELETE FROM dbo.AuditEvent WHERE actor_type='SYSTEM' AND entity_type='ClinicalOrder' AND entity_id IN (SELECT id FROM dbo.ClinicalOrder WHERE service_id IN (SELECT id FROM dbo.Service WHERE code=?))",prefix+"CLS");
        jdbc.update("DELETE FROM dbo.AuditEvent WHERE actor_type='SYSTEM' AND entity_type='Encounter' AND entity_id IN (SELECT encounter_id FROM dbo.ClinicalOrder WHERE service_id IN (SELECT id FROM dbo.Service WHERE code=?))",prefix+"CLS");
        jdbc.update("DELETE dbo.CommandReceipt WHERE command_type IN ('CLINICAL_RESULT_DRAFT_SAVE','CLINICAL_IMAGE_UPLOAD','CLINICAL_RESULT_CONFIRMED','CLINICAL_RESULT_PUBLISHED','CLINICAL_RESULT_REVIEW') AND account_id IN (?,?)",accountIdForStaff(doctorOneId),accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE dbo.AuditEvent WHERE entity_type='ClinicalReview' AND actor_id IN (?,?)",accountIdForStaff(doctorOneId),accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE dbo.AuditEvent WHERE entity_type='ResultVersion' AND actor_id IN (?,?)",accountIdForStaff(doctorOneId),accountIdForStaff(doctorTwoId));
        String resultIds="SELECT r.id FROM dbo.ResultVersion r JOIN dbo.ClinicalOrder o ON o.id=r.order_id JOIN dbo.Service s ON s.id=o.service_id WHERE s.code=?";
        jdbc.update("DELETE dbo.ClinicalReview WHERE result_version_id IN ("+resultIds+")",prefix+"CLS");
        jdbc.update("DELETE dbo.ResultAttachment WHERE result_version_id IN ("+resultIds+")",prefix+"CLS");
        jdbc.update("DELETE dbo.FileObject WHERE delivery_type='database' AND uploaded_by IN (?,?) AND NOT EXISTS(SELECT 1 FROM dbo.ResultAttachment a WHERE a.file_id=FileObject.id)",accountIdForStaff(doctorOneId),accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE dbo.ResultValue WHERE result_version_id IN ("+resultIds+")",prefix+"CLS");
        jdbc.update("DELETE dbo.ResultVersion WHERE id IN ("+resultIds+")",prefix+"CLS");
        jdbc.update("DELETE dbo.ServiceAnalyte WHERE service_id IN (SELECT id FROM dbo.Service WHERE code=?)",prefix+"CLS");
        jdbc.update("DELETE dbo.FileObject WHERE cloudinary_public_id=?",prefix+"result");
        jdbc.update("DELETE FROM dbo.ClinicalQueueEntry WHERE order_id IN (SELECT id FROM dbo.ClinicalOrder WHERE service_id IN (SELECT id FROM dbo.Service WHERE code=?))",prefix+"CLS");
        jdbc.update("DELETE FROM dbo.WorkAssignment WHERE schedule_id IN (SELECT id FROM dbo.WorkSchedule WHERE department_id=?)",labDepartmentId);
        jdbc.update("DELETE FROM dbo.WorkSchedule WHERE department_id=?",labDepartmentId);
        jdbc.update("DELETE FROM dbo.StaffDepartment WHERE department_id=?",labDepartmentId);
        jdbc.update("DELETE FROM dbo.SystemSetting WHERE changed_by IN (?,?)",accountIdForStaff(doctorOneId),accountIdForStaff(doctorTwoId));

        jdbc.update("DELETE FROM dbo.AuditEvent WHERE entity_type='ClinicalOrder' AND action='CLINICAL_ORDER_READY' AND entity_id IN (SELECT id FROM dbo.ClinicalOrder WHERE service_id IN (SELECT id FROM dbo.Service WHERE code=?))",prefix+"CLS");
        jdbc.update("DELETE FROM dbo.PaymentAllocation WHERE invoice_line_id IN (SELECT l.id FROM dbo.InvoiceLine l JOIN dbo.ClinicalOrder o ON o.id=l.order_id JOIN dbo.Service s ON s.id=o.service_id WHERE s.code=?)",prefix+"CLS");

        jdbc.update("DELETE FROM dbo.CommandReceipt WHERE resource_type='ClinicalOrder' AND account_id IN (?,?)",accountIdForStaff(doctorOneId),accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.AuditEvent WHERE entity_type='ClinicalOrder' AND actor_id IN (?,?)",accountIdForStaff(doctorOneId),accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.ClinicalOrderEvent WHERE order_id IN (SELECT id FROM dbo.ClinicalOrder WHERE service_id IN (SELECT id FROM dbo.Service WHERE code=?))",prefix+"CLS");
        jdbc.update("DELETE FROM dbo.InvoiceLine WHERE order_id IN (SELECT id FROM dbo.ClinicalOrder WHERE service_id IN (SELECT id FROM dbo.Service WHERE code=?))",prefix+"CLS");
        jdbc.update("DELETE FROM dbo.ClinicalOrder WHERE service_id IN (SELECT id FROM dbo.Service WHERE code=?)",prefix+"CLS");
        jdbc.update("DELETE FROM dbo.RoomService WHERE service_id IN (SELECT id FROM dbo.Service WHERE code=?)",prefix+"CLS");
        jdbc.update("DELETE FROM dbo.ServicePrice WHERE service_id IN (SELECT id FROM dbo.Service WHERE code=?)",prefix+"CLS");
        jdbc.update("DELETE FROM dbo.Service WHERE code=?",prefix+"CLS");
        jdbc.update("DELETE FROM dbo.Room WHERE code=?",prefix+"LAB");
        jdbc.update("DELETE FROM dbo.Department WHERE code=?",prefix+"LABDEP");

        jdbc.update("DELETE FROM dbo.AuditEvent WHERE action='ENCOUNTER_COMPLETED' AND actor_id IN (?,?)", accountIdForStaff(doctorOneId), accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.ClinicalOrder WHERE code=?", prefix + "CLS");

        jdbc.update("DELETE FROM dbo.CommandReceipt WHERE resource_type='Prescription' AND account_id IN (?,?)", accountIdForStaff(doctorOneId),accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.AuditEvent WHERE entity_type='Prescription' AND actor_id IN (?,?)",accountIdForStaff(doctorOneId),accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.PrescriptionItem WHERE prescription_id IN (SELECT p.id FROM dbo.Prescription p JOIN dbo.Encounter e ON e.id=p.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?))",patientOneId,patientTwoId);
        jdbc.update("DELETE p FROM dbo.Prescription p JOIN dbo.Encounter e ON e.id=p.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?)",patientOneId,patientTwoId);
        jdbc.update("DELETE FROM dbo.Drug WHERE code LIKE ?",prefix+"RX%");

        jdbc.update("DELETE FROM dbo.EncounterSymptom WHERE encounter_id IN (SELECT e.id FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?))", patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.Symptom WHERE name LIKE ?", "%" + prefix + "%");

        jdbc.update("DELETE FROM dbo.AuditEvent WHERE entity_type='Payment' AND entity_id IN (SELECT p.id FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?))", patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.PaymentAllocation WHERE payment_id IN (SELECT p.id FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?))", patientOneId, patientTwoId);
        jdbc.update("DELETE ae FROM dbo.AuditEvent ae JOIN dbo.RefundRequest rr ON rr.id=ae.entity_id JOIN dbo.Payment p ON p.id=rr.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE ae.entity_type='RefundRequest' AND a.patient_id IN (?,?)", patientOneId, patientTwoId);
        jdbc.update("DELETE rr FROM dbo.RefundRequest rr JOIN dbo.Payment p ON p.id=rr.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?)", patientOneId, patientTwoId);
        jdbc.update("DELETE p FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?)", patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.CommandReceipt WHERE command_type IN ('ONSITE_EXAM_INVOICE_CREATE','ONSITE_EXAM_INVOICE_ISSUE') AND account_id IN (?,?)", accountIdForStaff(doctorOneId), accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.AuditEvent WHERE entity_type='Invoice' AND actor_id IN (?,?)", accountIdForStaff(doctorOneId), accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.InvoiceLine WHERE invoice_id IN (SELECT id FROM dbo.Invoice WHERE encounter_id IN (SELECT e.id FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?)))", patientOneId,patientTwoId);
        jdbc.update("DELETE pe FROM dbo.PaymentEvent pe JOIN dbo.PaymentRequest r ON r.id=pe.payment_request_id JOIN dbo.Invoice i ON i.id=r.invoice_id JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?)", patientOneId, patientTwoId);
        jdbc.update("DELETE r FROM dbo.PaymentRequest r JOIN dbo.Invoice i ON i.id=r.invoice_id JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?)", patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.Invoice WHERE encounter_id IN (SELECT e.id FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?,?))", patientOneId,patientTwoId);

        jdbc.update("DELETE FROM dbo.CommandReceipt WHERE command_type IN ('ENCOUNTER_VITAL_SIGN','ENCOUNTER_DIAGNOSIS_CREATE') AND account_id IN (?, ?)", accountIdForStaff(doctorOneId), accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.AuditEvent WHERE action IN ('ENCOUNTER_NOTES_UPDATED','VITAL_SIGN_RECORDED','DIAGNOSIS_CREATED','DIAGNOSIS_UPDATED') AND actor_id IN (?, ?)", accountIdForStaff(doctorOneId), accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.VitalSign WHERE encounter_id IN (SELECT e.id FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?, ?))", patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.Diagnosis WHERE encounter_id IN (SELECT e.id FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.patient_id IN (?, ?))", patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.DiagnosisConcept WHERE id=?", diagnosisConceptId);

        jdbc.update("DELETE FROM dbo.AuditEvent WHERE (action = 'ENCOUNTER_STARTED' OR action LIKE 'PATIENT_HISTORY_%' OR action LIKE 'PATIENT_ALLERGY_%') AND actor_id IN (?, ?)",
                accountIdForStaff(doctorOneId), accountIdForStaff(doctorTwoId));
        jdbc.update("""
                DELETE FROM dbo.EncounterHistorySnapshot WHERE encounter_id IN (
                    SELECT e.id FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id = e.appointment_id
                    WHERE a.patient_id IN (?, ?))
                """, patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.PatientHistory WHERE patient_id IN (?, ?)", patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.PatientAllergy WHERE patient_id IN (?, ?)", patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.AuditEvent WHERE entity_type = 'Allergen' AND entity_id IN (SELECT id FROM dbo.Allergen WHERE code LIKE ?)", prefix + "%");
        jdbc.update("DELETE FROM dbo.Allergen WHERE code LIKE ?", prefix + "%");

        jdbc.update("""
                DELETE FROM dbo.CommandReceipt
                WHERE command_type = ? AND idempotency_key LIKE ?
                """, COMMAND_TYPE, prefix + "%");
        jdbc.update("""
                DELETE FROM dbo.AuditEvent
                WHERE action = 'ONSITE_APPOINTMENT_BOOKED' AND actor_id IN (?, ?)
                """, accountOneId, accountTwoId);
        jdbc.update("""
                DELETE FROM dbo.AppointmentEvent
                WHERE appointment_id IN (
                    SELECT id FROM dbo.[Appointment] WHERE patient_id IN (?, ?)
                )
                """, patientOneId, patientTwoId);
        jdbc.update("""
                DELETE FROM dbo.EncounterEvent
                WHERE encounter_id IN (
                    SELECT encounter.id FROM dbo.Encounter encounter
                    JOIN dbo.[Appointment] appointment ON appointment.id = encounter.appointment_id
                    WHERE appointment.patient_id IN (?, ?)
                )
                """, patientOneId, patientTwoId);
        jdbc.update("""
                DELETE FROM dbo.PrevisitResponse
                WHERE appointment_id IN (
                    SELECT id FROM dbo.[Appointment] WHERE patient_id IN (?, ?)
                )
                """, patientOneId, patientTwoId);
        jdbc.update("""
                DELETE FROM dbo.Encounter
                WHERE appointment_id IN (
                    SELECT id FROM dbo.[Appointment] WHERE patient_id IN (?, ?)
                )
                """, patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.[Appointment] WHERE patient_id IN (?, ?)", patientOneId, patientTwoId);
        jdbc.update("DELETE FROM dbo.WorkAssignment WHERE schedule_id IN (SELECT id FROM dbo.WorkSchedule WHERE department_id = ?)", departmentId);
        jdbc.update("DELETE FROM dbo.WorkSchedule WHERE department_id = ?", departmentId);
        jdbc.update("DELETE FROM dbo.ServicePrice WHERE service_id = ?", serviceId);
        jdbc.update("DELETE FROM dbo.[Service] WHERE id = ?", serviceId);
        jdbc.update("DELETE FROM dbo.StaffSpecialty WHERE staff_id IN (?, ?)", doctorOneId, doctorTwoId);
        jdbc.update("DELETE FROM dbo.StaffDepartment WHERE staff_id IN (?, ?)", doctorOneId, doctorTwoId);
        jdbc.update("DELETE FROM dbo.Room WHERE code LIKE ?", prefix + "ROOM%");
        jdbc.update("DELETE FROM dbo.DepartmentSpecialty WHERE department_id = ?", departmentId);
        jdbc.update("DELETE FROM dbo.AuthToken WHERE account_id IN (?, ?, ?, ?)",
                accountOneId, accountTwoId, accountIdForStaff(doctorOneId), accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id IN (?, ?, ?, ?)",
                accountOneId, accountTwoId, accountIdForStaff(doctorOneId), accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.[Account] WHERE id IN (?, ?, ?, ?)",
                accountOneId, accountTwoId, accountIdForStaff(doctorOneId), accountIdForStaff(doctorTwoId));
        jdbc.update("DELETE FROM dbo.Staff WHERE id IN (?, ?)", doctorOneId, doctorTwoId);
        jdbc.update("DELETE FROM dbo.Department WHERE id = ?", departmentId);
        jdbc.update("DELETE FROM dbo.Specialty WHERE id = ?", specialtyId);
        jdbc.update("DELETE FROM dbo.Patient WHERE id IN (?, ?)", patientOneId, patientTwoId);
        if (createdShift) jdbc.update("DELETE FROM dbo.ShiftDefinition WHERE id = ?", shiftId);
    }

    @Test
    void symptomSeedSearchesVietnameseAndUnaccentedTerms() throws Exception {
        assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Symptom", Integer.class) >= 250);
        assertEquals(400, jdbc.queryForObject("SELECT max_length FROM sys.columns WHERE object_id=OBJECT_ID('dbo.Symptom') AND name='normalized_name'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT normalized_name FROM dbo.Symptom GROUP BY normalized_name HAVING COUNT(*)>1) duplicates", Integer.class));
        for (String query : java.util.List.of("ho", "sot", "đau", "dau bung")) {
            var response = json.readTree(mvc.perform(get("/api/doctor/symptoms").param("search", query)
                    .header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            assertTrue(response.size() > 0 && response.size() <= 20, query);
            String expected = switch (query) { case "ho" -> "Ho"; case "sot" -> "Sốt"; case "dau bung" -> "Đau bụng"; default -> null; };
            if (expected != null) assertEquals(expected, response.get(0).get("name").asText(), query);
            for (var symptom : response) {
                String normalized = java.text.Normalizer.normalize(symptom.get("name").asText(), java.text.Normalizer.Form.NFD)
                        .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT).replace('đ', 'd');
                assertTrue(normalized.contains(query.replace('đ', 'd')), query);
            }
        }
        String accented = mvc.perform(get("/api/doctor/symptoms").param("search", "ĐAU BỤNG").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String plain = mvc.perform(get("/api/doctor/symptoms").param("search", "dau bung").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertEquals(plain, accented);
    }

    @Test
    void symptomSeedReplayPreservesExistingRowsAndSupportsFullLengthIndexKeys() {
        var transaction = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource()));
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Symptom", Integer.class);
        transaction.executeWithoutResult(status -> {
            var original = jdbc.queryForMap("SELECT id,name,created_at FROM dbo.Symptom WHERE name=N'Ho'");
            jdbc.update("UPDATE dbo.Symptom SET is_active=0 WHERE id=?", original.get("id"));
            String longName = prefix + "đ".repeat(200 - prefix.length());
            jdbc.update("INSERT dbo.Symptom(name) VALUES (?)", longName);
            jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
                org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
                        new org.springframework.core.io.ClassPathResource("db/migration/V20__seed_outpatient_symptom_catalog.sql"));
                return null;
            });
            assertEquals(before + 1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Symptom", Integer.class));
            assertEquals(original, jdbc.queryForMap("SELECT id,name,created_at FROM dbo.Symptom WHERE id=?", original.get("id")));
            assertFalse(jdbc.queryForObject("SELECT is_active FROM dbo.Symptom WHERE id=?", Boolean.class, original.get("id")));
            assertEquals(400, jdbc.queryForObject("SELECT DATALENGTH(normalized_name) FROM dbo.Symptom WHERE name=?", Integer.class, longName));
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update("INSERT dbo.Symptom(name) VALUES (?)", longName.replace('đ', 'd')));
            status.setRollbackOnly();
        });
        assertEquals(before, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Symptom", Integer.class));
    }

    @Test
    void anamnesisSearchPersistsStructuredAndFreeSymptomsWithoutChangingExamination() throws Exception {
        long encounter = startedEncounter("anamnesis");
        String path = "/api/doctor/encounters/" + encounter + "/clinical";
        String name = "Đau đầu " + prefix;
        long symptomId = jdbc.queryForObject("INSERT dbo.Symptom(name) OUTPUT INSERTED.id VALUES (?)", Long.class, name);
        mvc.perform(get("/api/doctor/symptoms").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        for (String query : java.util.List.of("đau đầu " + prefix, "DAU DAU " + prefix))
            mvc.perform(get("/api/doctor/symptoms").param("search", query).header("Authorization", "Bearer " + doctorToken))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].symptomId").value(symptomId));
        mvc.perform(get("/api/doctor/symptoms").param("search", "%").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        var before = json.readTree(mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andReturn().getResponse().getContentAsString());
        var body = new java.util.HashMap<String, Object>();
        body.put("version", before.get("notes").get("version").asText());
        body.put("chiefComplaint", "Lý do chính");
        body.put("examinationNote", "Kết quả khám thực thể riêng");
        body.put("historyOfPresentIllness", "Khởi phát từ hôm qua; diễn biến và điều trị trước đó.");
        body.put("symptoms", java.util.List.of(java.util.Map.of("symptomId", symptomId, "name", "Client không được đổi tên danh mục"), java.util.Map.of("name", "  Tự nhập   tại lượt khám  ")));
        var saved = json.readTree(mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andExpect(status().isOk())
                .andExpect(jsonPath("$.notes.historyOfPresentIllness").value(body.get("historyOfPresentIllness")))
                .andExpect(jsonPath("$.notes.examinationNote").value("Kết quả khám thực thể riêng"))
                .andExpect(jsonPath("$.notes.symptoms[0].name").value(name))
                .andExpect(jsonPath("$.notes.symptoms[1].symptomId").isEmpty())
                .andExpect(jsonPath("$.notes.symptoms[1].name").value("Tự nhập tại lượt khám"))
                .andReturn().getResponse().getContentAsString());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Symptom WHERE name LIKE ?", Integer.class, "%" + prefix + "%"));
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.notes.symptoms.length()").value(2));
        // An older client omitting the new fields must not erase them.
        var legacy = java.util.Map.of("chiefComplaint", "Lý do đã cập nhật", "examinationNote", "Kết quả khám thực thể riêng", "version", saved.get("notes").get("version").asText());
        var preserved = json.readTree(mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(legacy))).andExpect(status().isOk())
                .andExpect(jsonPath("$.notes.symptoms.length()").value(2)).andExpect(jsonPath("$.notes.historyOfPresentIllness").value(body.get("historyOfPresentIllness")))
                .andReturn().getResponse().getContentAsString());
        jdbc.update("UPDATE dbo.Symptom SET name=?,is_active=0 WHERE id=?", "Đã đổi tên " + prefix, symptomId);
        body.put("version", preserved.get("notes").get("version").asText());
        mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.notes.symptoms[0].name").value(name));
        body.put("version", json.readTree(mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andReturn().getResponse().getContentAsString()).get("notes").get("version").asText());
        body.put("symptoms", java.util.List.of());
        body.put("historyOfPresentIllness", "");
        mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.notes.symptoms.length()").value(0)).andExpect(jsonPath("$.notes.historyOfPresentIllness").isEmpty());
    }

    @Test
    void anamnesisRejectsDuplicateBlankInvalidAndUnauthorizedChanges() throws Exception {
        long encounter = startedEncounter("anamnesis-validation");
        String path = "/api/doctor/encounters/" + encounter + "/clinical";
        var data = json.readTree(mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andReturn().getResponse().getContentAsString());
        var body = new java.util.HashMap<String, Object>();
        body.put("version", data.get("notes").get("version").asText());
        body.put("historyOfPresentIllness", "Không được lưu khi triệu chứng không hợp lệ");
        for (var selections : java.util.List.of(
                java.util.List.of(java.util.Map.of("name", "  ")),
                java.util.List.of(java.util.Map.of("name", "Đau  đầu"), java.util.Map.of("name", "DAU ĐẦU")),
                java.util.List.of(java.util.Map.of("name", "Đau\u00a0đầu"), java.util.Map.of("name", "dau dau")),
                java.util.List.of(java.util.Map.of("name", "Không có mã này", "symptomId", Long.MAX_VALUE)))) {
            body.put("symptoms", selections);
            mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                    .andExpect(status().isBadRequest());
        }
        body.put("symptoms", java.util.List.of(java.util.Map.of("name", "Hợp lệ nhưng sai quyền")));
        mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + patientOneToken).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isForbidden());
        mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorTwoToken).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/doctor/symptoms").param("search", "đau")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/doctor/symptoms").param("search", "đau").header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
        jdbc.update("UPDATE dbo.Encounter SET status='COMPLETED',completed_at=SYSUTCDATETIME() WHERE id=?", encounter);
        mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().isConflict());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterSymptom WHERE encounter_id=?", Integer.class, encounter));
        assertEquals(null, jdbc.queryForObject("SELECT history_of_present_illness FROM dbo.Encounter WHERE id=?", String.class, encounter));
    }

    @Test
    void anamnesisRollsBackAndSerializesConcurrentVersionedReplacement() throws Exception {
        long encounter = startedEncounter("anamnesis-rollback");
        String path = "/api/doctor/encounters/" + encounter + "/clinical";
        var data = json.readTree(mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andReturn().getResponse().getContentAsString());
        String version = data.get("notes").get("version").asText();
        var body = java.util.Map.of("version", version, "examinationNote", "Khám thực thể không ghi đè", "historyOfPresentIllness", "Nhánh kiểm tra rollback", "symptoms", java.util.List.of(java.util.Map.of("name", "Triệu chứng rollback")));
        doThrow(new IllegalStateException("Anamnesis audit rollback probe")).when(clinicalRepository).audit(anyLong(), anyLong(), org.mockito.ArgumentMatchers.eq("ENCOUNTER_NOTES_UPDATED"), anyLong());
        assertThrows(jakarta.servlet.ServletException.class, () -> mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterSymptom WHERE encounter_id=?", Integer.class, encounter));
        assertEquals(null, jdbc.queryForObject("SELECT history_of_present_illness FROM dbo.Encounter WHERE id=?", String.class, encounter));
        reset(clinicalRepository);
        var sessions = java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(call -> { sessions.add(jdbc.queryForObject("SELECT @@SPID", Integer.class)); barrier.await(10, java.util.concurrent.TimeUnit.SECONDS); return call.callRealMethod(); })
                .when(encounterRepository).lockAppointment(anyLong(), anyLong());
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var requests = new java.util.ArrayList<Future<Integer>>();
            for (int index = 0; index < 2; index++) {
                final int branch = index;
                requests.add(executor.submit(() -> {
                    var request = java.util.Map.of("version", version, "examinationNote", "Khám thực thể không ghi đè", "historyOfPresentIllness", "Nhánh " + branch, "symptoms", java.util.List.of(java.util.Map.of("name", "Triệu chứng nhánh " + branch)));
                    return mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(request))).andReturn().getResponse().getStatus();
                }));
            }
            var codes = new java.util.ArrayList<>(java.util.List.of(requests.get(0).get(25, java.util.concurrent.TimeUnit.SECONDS), requests.get(1).get(25, java.util.concurrent.TimeUnit.SECONDS)));
            codes.sort(Integer::compareTo);
            assertEquals(java.util.List.of(200, 409), codes);
            assertEquals(2, sessions.size());
        } finally { executor.shutdownNow(); reset(encounterRepository); }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterSymptom WHERE encounter_id=?", Integer.class, encounter));
        assertEquals("Khám thực thể không ghi đè", jdbc.queryForObject("SELECT examination_note FROM dbo.Encounter WHERE id=?", String.class, encounter));
        String history = jdbc.queryForObject("SELECT history_of_present_illness FROM dbo.Encounter WHERE id=?", String.class, encounter);
        String symptom = jdbc.queryForObject("SELECT name_snapshot FROM dbo.EncounterSymptom WHERE encounter_id=?", String.class, encounter);
        assertEquals(history.substring(history.length() - 1), symptom.substring(symptom.length() - 1));
    }

    @Test
    void recordsClinicalVitalsNotesAndDiagnosisWithRetryAndVersionProtection() throws Exception {
        long encounterId = startedEncounter("p19-basic");
        String path = "/api/doctor/encounters/" + encounterId + "/clinical";
        String vital = "{\"measuredAt\":\"2026-11-25T10:05:00+07:00\",\"temperatureC\":36.75,\"pulseBpm\":75,\"spo2Percent\":98.5}";
        String clinicalBody = mvc.perform(post(path + "/vitals").header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + "VITAL").contentType(MediaType.APPLICATION_JSON).content(vital))
                .andExpect(status().isOk()).andExpect(jsonPath("$.vitals.length()").value(1))
                .andExpect(jsonPath("$.vitals[0].measuredAt").value("2026-11-25T03:05:00Z"))
                .andExpect(jsonPath("$.replayed").value(false)).andReturn().getResponse().getContentAsString();
        mvc.perform(post(path + "/vitals").header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + "VITAL").contentType(MediaType.APPLICATION_JSON).content(vital))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true)).andExpect(jsonPath("$.vitals.length()").value(1));
        mvc.perform(post(path + "/vitals").header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + "VITAL").contentType(MediaType.APPLICATION_JSON).content(vital.replace("36.75", "37.5")))
                .andExpect(status().isConflict());
        String version = json.readTree(clinicalBody).get("notes").get("version").asText();
        String notes = json.writeValueAsString(java.util.Map.of("chiefComplaint", " P19 test complaint ", "examinationNote", "P19 test note", "version", version));
        mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON).content(notes))
                .andExpect(status().isOk()).andExpect(jsonPath("$.notes.chiefComplaint").value("P19 test complaint"));
        mvc.perform(put(path + "/notes").header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON).content(notes))
                .andExpect(status().isConflict());
        String preliminary = "{\"description\":\"P19 test diagnosis\",\"diagnosisType\":\"PRELIMINARY\",\"isPrimary\":true}";
        String diagnosisBody = mvc.perform(post(path + "/diagnoses").header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + "DIAG").contentType(MediaType.APPLICATION_JSON).content(preliminary))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(post(path + "/diagnoses").header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + "DIAG").contentType(MediaType.APPLICATION_JSON).content(preliminary))
                .andExpect(status().isOk()).andExpect(jsonPath("$.diagnoses.length()").value(1)).andExpect(jsonPath("$.replayed").value(true));
        var diagnosis = json.readTree(diagnosisBody).get("diagnoses").get(0);
        String finalBody = json.writeValueAsString(java.util.Map.of("diagnosisConceptId", diagnosisConceptId, "description", "P19 final diagnosis", "diagnosisType", "FINAL", "isPrimary", true, "version", diagnosis.get("version").asText()));
        mvc.perform(put(path + "/diagnoses/" + diagnosis.get("id").asLong()).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(finalBody)).andExpect(status().isOk())
                .andExpect(jsonPath("$.diagnoses[0].diagnosisType").value("FINAL"));
        mvc.perform(put(path + "/diagnoses/" + diagnosis.get("id").asLong()).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(finalBody)).andExpect(status().isConflict());
        assertEquals("IN_PROGRESS", jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounterId));
    }

    @Test
    void clinicalEndpointsValidateInputStateAndDoctorOwnership() throws Exception {
        long encounterId = bookEncounterForStart("p19-guard");
        String path = "/api/doctor/encounters/" + encounterId + "/clinical";
        String vital = "{\"measuredAt\":\"2026-11-25T10:05:00+07:00\",\"pulseBpm\":75}";
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk()).andExpect(jsonPath("$.editable").value(false));
        mvc.perform(post(path + "/vitals").header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "GUARD")
                .contentType(MediaType.APPLICATION_JSON).content(vital)).andExpect(status().isConflict());
        mvc.perform(startRequest(encounterId).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorTwoToken)).andExpect(status().isNotFound());
        mvc.perform(get(path).header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
        mvc.perform(post(path + "/vitals").header("Authorization", "Bearer " + doctorTwoToken).header("Idempotency-Key", prefix + "OTHER")
                .contentType(MediaType.APPLICATION_JSON).content(vital)).andExpect(status().isNotFound());
        for (String body : java.util.List.of("{}", "{\"measuredAt\":\"2026-11-25T10:05:00Z\"}",
                "{\"measuredAt\":\"2026-11-25T10:05:00Z\",\"spo2Percent\":101}",
                "{\"measuredAt\":\"2026-11-25T10:05:00Z\",\"temperatureC\":36.555}",
                "{\"measuredAt\":\"2026-11-25T10:05:00Z\",\"pulseBpm\":75.5}",
                "{\"measuredAt\":\"2026-11-25T10:05:00Z\",\"pulseBpm\":0}")) {
            mvc.perform(post(path + "/vitals").header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "BAD")
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        mvc.perform(post(path + "/vitals").header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(vital)).andExpect(status().isBadRequest());
        mvc.perform(post(path + "/diagnoses").header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "PAIR")
                .contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"P19 test\",\"diagnosisType\":\"FINAL\",\"isPrimary\":false,\"codeSystem\":\"ICD-10\"}"))
                .andExpect(status().isBadRequest());
        jdbc.update("UPDATE dbo.Encounter SET status='COMPLETED', completed_at=SYSUTCDATETIME() WHERE id=?", encounterId);
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk()).andExpect(jsonPath("$.editable").value(false));
        mvc.perform(post(path + "/vitals").header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "CLOSED")
                .contentType(MediaType.APPLICATION_JSON).content(vital)).andExpect(status().isConflict());
    }

    @Test
    void clinicalWriteRollsBackVitalAndReceiptWhenAuditFails() throws Exception {
        long encounterId = startedEncounter("p19-rollback");
        doThrow(new IllegalStateException("P19 audit rollback probe")).when(clinicalRepository).audit(anyLong(), anyLong(), anyString(), anyLong());
        assertThrows(Exception.class, () -> mvc.perform(post("/api/doctor/encounters/" + encounterId + "/clinical/vitals")
                .header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "ROLLBACK")
                .contentType(MediaType.APPLICATION_JSON).content("{\"measuredAt\":\"2026-11-25T10:05:00Z\",\"weightKg\":60.5}")));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.VitalSign WHERE encounter_id=?", Integer.class, encounterId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE command_type='ENCOUNTER_VITAL_SIGN' AND idempotency_key=?", Integer.class, prefix + "ROLLBACK"));
    }

    @Test
    void concurrentPrimaryFinalDiagnosesAllowOneAndRejectCrossEncounterUpdate() throws Exception {
        long encounterId = startedEncounter("p19-primary");
        String path = "/api/doctor/encounters/" + encounterId + "/clinical/diagnoses";
        String diagnosis = json.writeValueAsString(java.util.Map.of("diagnosisConceptId", diagnosisConceptId, "description", "P19 final test", "diagnosisType", "FINAL", "isPrimary", true));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            java.util.List<Future<Integer>> requests = new java.util.ArrayList<>();
            for (int i = 0; i < 2; i++) {
                final String key = prefix + "FINAL" + i;
                requests.add(executor.submit(() -> { start.await(); return mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken)
                        .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(diagnosis)).andReturn().getResponse().getStatus(); }));
            }
            start.countDown();
            var results = new java.util.ArrayList<>(java.util.List.of(requests.get(0).get(20, java.util.concurrent.TimeUnit.SECONDS), requests.get(1).get(20, java.util.concurrent.TimeUnit.SECONDS)));
            java.util.Collections.sort(results);
            assertEquals(java.util.List.of(200, 409), results);
        } finally { executor.shutdownNow(); }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Diagnosis WHERE encounter_id=? AND diagnosis_type='FINAL' AND is_primary=1", Integer.class, encounterId));
        String created = mvc.perform(get("/api/doctor/encounters/" + encounterId + "/clinical").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var item = json.readTree(created).get("diagnoses").get(0);
        String secondBooking = mvc.perform(book(patientTwoToken, prefix + "P19SECOND", doctorOneId)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long secondId = json.readTree(secondBooking).get("encounterId").asLong();
        mvc.perform(startRequest(secondId).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk());
        mvc.perform(put("/api/doctor/encounters/" + secondId + "/clinical/diagnoses/" + item.get("id").asLong())
                .header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("diagnosisConceptId", diagnosisConceptId, "description", "P19 cross attempt", "diagnosisType", "FINAL", "isPrimary", true, "version", item.get("version").asText()))))
                .andExpect(status().isConflict());
        assertEquals("P19 final test", jdbc.queryForObject("SELECT description FROM dbo.Diagnosis WHERE id=?", String.class, item.get("id").asLong()));
    }

    @Test
    void catalogControlsFinalCodesAndPreservesSnapshots() throws Exception {
        long id = startedEncounter("catalog");
        String path = "/api/doctor/encounters/" + id + "/clinical/diagnoses";
        String body = json.writeValueAsString(java.util.Map.of("diagnosisConceptId", diagnosisConceptId, "description", "Clinical detail", "diagnosisType", "FINAL", "isPrimary", true));
        mvc.perform(get("/api/doctor/diagnosis-concepts").param("search", prefix).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(diagnosisConceptId));
        mvc.perform(get("/api/doctor/diagnosis-concepts").param("search", prefix).header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "NOCODE")
                .contentType(MediaType.APPLICATION_JSON).content("{\"description\":\"Final\",\"diagnosisType\":\"FINAL\",\"isPrimary\":true}"))
                .andExpect(status().isBadRequest());
        jdbc.update("UPDATE dbo.DiagnosisConcept SET is_active=0 WHERE id=?", diagnosisConceptId);
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "INACTIVE").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        jdbc.update("UPDATE dbo.DiagnosisConcept SET is_active=1,is_selectable=0 WHERE id=?", diagnosisConceptId);
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "CATEGORY").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        jdbc.update("UPDATE dbo.DiagnosisConcept SET is_selectable=1,primary_allowed=0 WHERE id=?", diagnosisConceptId);
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "SECONDARY").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        jdbc.update("UPDATE dbo.DiagnosisConcept SET primary_allowed=1 WHERE id=?", diagnosisConceptId);
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "VALID").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.diagnoses[0].diagnosisCode").value(prefix))
                .andExpect(jsonPath("$.diagnoses[0].codeSystem").value("TEST")).andExpect(jsonPath("$.diagnoses[0].codeVersion").value("test"))
                .andExpect(jsonPath("$.diagnoses[0].diagnosisName").value("Test diagnosis"));
        jdbc.update("UPDATE dbo.DiagnosisConcept SET name='Changed catalog name' WHERE id=?", diagnosisConceptId);
        assertEquals("Test diagnosis", jdbc.queryForObject("SELECT diagnosis_name_snapshot FROM dbo.Diagnosis WHERE encounter_id=?", String.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Diagnosis WHERE encounter_id=?", Integer.class, id));
    }

    @Test
    void previousVisitsArePaginatedSamePatientCompletedAndReadOnlyAcrossDoctors() throws Exception {
        long contextId = bookEncounterForStart("history-context");
        long previousId = 0;
        for (int i = 0; i < 12; i++) previousId = previousEncounter(patientOneId, doctorTwoId, "HIST" + i, "COMPLETED");
        long wrongPatientId = previousEncounter(patientTwoId, doctorTwoId, "PRIVATE", "COMPLETED");
        long unfinishedId = previousEncounter(patientOneId, doctorTwoId, "UNFINISHED", "IN_PROGRESS");
        String path = "/api/doctor/encounters/" + contextId + "/history";
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(12)).andExpect(jsonPath("$.items.length()").value(10)).andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get(path).param("page", "2").header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
        mvc.perform(get(path + "/" + previousId).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.encounter.encounterId").value(previousId)).andExpect(jsonPath("$.clinical.editable").value(false))
                .andExpect(jsonPath("$.prescriptions.length()").value(0)).andExpect(jsonPath("$.results.length()").value(0));
        for (long excluded : new long[]{contextId, wrongPatientId, unfinishedId}) {
            mvc.perform(get(path + "/" + excluded).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isNotFound());
        }
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorTwoToken)).andExpect(status().isNotFound());
        mvc.perform(get(path).header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
        mvc.perform(get(path).param("page", "0").header("Authorization", "Bearer " + doctorToken)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/doctor/encounters/" + previousId + "/clinical").header("Authorization", "Bearer " + doctorToken)).andExpect(status().isNotFound());
    }

    @Test
    void historyReturnsIssuedPrescriptionAndLatestPublishedResultWithoutDrafts() throws Exception {
        long contextId = bookEncounterForStart("published-history");
        var transaction = new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource()));
        transaction.executeWithoutResult(tx -> {
            try {
                long previousId = previousEncounter(patientOneId, doctorTwoId, "PUBLISHED", "COMPLETED");
                long actorId = accountIdForStaff(doctorTwoId);
                long rxId = jdbc.queryForObject("INSERT dbo.Prescription(code,encounter_id,status,prescribed_by,issued_at,instruction) OUTPUT inserted.id VALUES (?,?,'ISSUED',?,SYSUTCDATETIME(),'Published instruction')",Long.class,prefix+"RX",previousId,actorId);
                jdbc.update("INSERT dbo.Prescription(code,encounter_id,status,prescribed_by,instruction) VALUES (?,?,'DRAFT',?,'PRIVATE DRAFT')",prefix+"RXD",previousId,actorId);
                long drugId = jdbc.queryForObject("INSERT dbo.Drug(code,name,unit,is_active) OUTPUT inserted.id VALUES (?,'Current name','tablet',1)",Long.class,prefix+"DRUG");
                jdbc.update("INSERT dbo.PrescriptionItem(prescription_id,line_no,drug_id,drug_name,strength,unit,dose,route,frequency,duration_days,quantity) VALUES (?,1,?,'Issued snapshot','100 mg','tablet','1 tablet','oral','daily',3,3)",rxId,drugId);
                long orderId = jdbc.queryForObject("INSERT dbo.ClinicalOrder(code,encounter_id,service_id,performing_department_id,ordered_by,indication,status) OUTPUT inserted.id VALUES (?,?,?,?,?,'History test','PENDING_PAYMENT')",Long.class,prefix+"ORDER",previousId,serviceId,departmentId,actorId);
                for (int version = 1; version <= 2; version++) jdbc.update("INSERT dbo.ResultVersion(order_id,version_no,status,description,conclusion,authored_by,confirmed_by,confirmed_at,published_by,published_at) VALUES (?,?,'PUBLISHED',?,'Published conclusion',?,?,SYSUTCDATETIME(),?,SYSUTCDATETIME())",orderId,version,"Published "+version,actorId,actorId,actorId);
                jdbc.update("INSERT dbo.ResultVersion(order_id,version_no,status,description,authored_by) VALUES (?,3,'DRAFT','PRIVATE RESULT DRAFT',?)",orderId,actorId);
                long resultId = jdbc.queryForObject("SELECT id FROM dbo.ResultVersion WHERE order_id=? AND version_no=2",Long.class,orderId);
                jdbc.update("INSERT dbo.ResultValue(result_version_id,line_no,analyte_name,numeric_value,unit,sort_order) VALUES (?,1,'Published analyte',12.5,'unit',1)",resultId);
                mvc.perform(get("/api/doctor/encounters/"+contextId+"/history/"+previousId).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.prescriptions.length()").value(1)).andExpect(jsonPath("$.prescriptions[0].items[0].drugName").value("Issued snapshot"))
                        .andExpect(jsonPath("$.results.length()").value(1)).andExpect(jsonPath("$.results[0].versionNo").value(2))
                        .andExpect(jsonPath("$.results[0].values[0].numericValue").value(12.5));
            } catch (Exception ex) { throw new RuntimeException(ex); }
            finally { tx.setRollbackOnly(); }
        });
    }

    @Test
    void clinicalDetailRetainsCatalogPrimaryRestrictionWhenEditingSecondaryDiagnosis() throws Exception {
        long id = startedEncounter("secondary-edit");
        jdbc.update("UPDATE dbo.DiagnosisConcept SET primary_allowed=0 WHERE id=?", diagnosisConceptId);
        String body = json.writeValueAsString(java.util.Map.of("diagnosisConceptId", diagnosisConceptId,
                "description", "Secondary diagnosis", "diagnosisType", "FINAL", "isPrimary", false));
        mvc.perform(post("/api/doctor/encounters/" + id + "/clinical/diagnoses")
                .header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "SECONDARYEDIT")
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.diagnoses[0].primaryAllowed").value(false));
        mvc.perform(get("/api/doctor/encounters/" + id + "/clinical").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.diagnoses[0].primaryAllowed").value(false));
    }

    @Test
    void diagnosisLookupRanksNamesSupportsEnglishCompactCodesGroupsAndRealPagination() throws Exception {
        var transaction = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource()));
        transaction.executeWithoutResult(tx -> {
            try {
                jdbc.update("INSERT dbo.DiagnosisConcept(code_system,code_version,code,name,english_name,is_active,is_selectable,primary_allowed) VALUES ('TEST',?,'Z99',?,N'Test group',1,0,1)", prefix, prefix + " Group");
                jdbc.update("INSERT dbo.DiagnosisConcept(code_system,code_version,code,name,english_name,is_active,is_selectable,primary_allowed) VALUES ('TEST',?,'Z99.Z9',?,?,1,1,0)", prefix, prefix + " Răng", prefix + " Dental bleeding example");
                jdbc.update("INSERT dbo.DiagnosisConcept(code_system,code_version,code,name,english_name,is_active,is_selectable,primary_allowed) VALUES ('TEST',?,'Z99.Z8',?,N'Test',1,1,1)", prefix, prefix + " Răng extra");
                jdbc.update("INSERT dbo.DiagnosisConcept(code_system,code_version,code,name,is_active,is_selectable,primary_allowed) VALUES ('TEST',?,'Z99.Z7',?,1,1,1)", prefix, prefix + " Trắng");
                for (int i = 0; i < 20; i++) jdbc.update("INSERT dbo.DiagnosisConcept(code_system,code_version,code,name,is_active,is_selectable,primary_allowed) VALUES ('TEST',?,?,?,1,1,1)", prefix, "Y00.X" + i, prefix + " Răng variant " + i);
                String path = "/api/doctor/diagnosis-concepts/search";
                mvc.perform(get(path).param("search", prefix + " rang").header("Authorization", "Bearer " + doctorToken))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(22))
                        .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.items.length()").value(20))
                        .andExpect(jsonPath("$.items[0].code").value("Z99.Z9"))
                        .andExpect(jsonPath("$.items[0].categoryName").value(prefix + " Group"));
                mvc.perform(get(path).param("search", prefix + " rang").param("page", "2").header("Authorization", "Bearer " + doctorToken))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
                mvc.perform(get(path).param("search", prefix + " bleeding").header("Authorization", "Bearer " + doctorToken))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                        .andExpect(jsonPath("$.items[0].englishName").value(prefix + " Dental bleeding example"));
                mvc.perform(get(path).param("search", "z99z9").header("Authorization", "Bearer " + doctorToken))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].code").value("Z99.Z9"));
                mvc.perform(get(path).param("search", prefix).param("groups", "true").header("Authorization", "Bearer " + doctorToken))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                        .andExpect(jsonPath("$.items[0].code").value("Z99"));
                mvc.perform(get(path).param("search", prefix + "%").header("Authorization", "Bearer " + doctorToken))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
                mvc.perform(get(path).header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
                mvc.perform(get(path)).andExpect(status().isUnauthorized());
                mvc.perform(get(path).param("page", "0").header("Authorization", "Bearer " + doctorToken)).andExpect(status().isBadRequest());
            } catch (Exception ex) { throw new RuntimeException(ex); }
            finally { tx.setRollbackOnly(); }
        });
    }

    private String cashierToken() {
        long accountId = accountIdForStaff(doctorTwoId);
        jdbc.update("""
                INSERT dbo.AccountRole(account_id,role_id,granted_at,granted_by)
                SELECT ?,id,SYSUTCDATETIME(),NULL FROM dbo.Role WHERE code='CASHIER'
                """, accountId);
        return doctorTwoToken;
    }

    private long cashInvoice(boolean issue) throws Exception { return cashInvoiceFor(issue, "cash"); }

    private long cashInvoiceFor(boolean issue, String suffix) throws Exception {
        long encounterId = startedEncounter(suffix);
        String path = "/api/doctor/encounters/" + encounterId + "/invoices";
        var draft = json.readTree(mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + suffix + "draft")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        long id = draft.get("id").asLong();
        if (issue) mvc.perform(post(path + "/" + id + "/issue").header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + suffix + "issue").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("version", draft.get("version").asText()))))
                .andExpect(status().isOk());
        return id;
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder cashRequest(
            long invoiceId, String token, String key, String body) {
        var request = post("/api/cashier/invoices/" + invoiceId + "/cash-payments")
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (key != null) request.header("Idempotency-Key", key);
        return request;
    }

    @Test
    void momoReconciliationPreservesPendingAndSettlesWithoutIpn() throws Exception {
        long invoiceId = cashInvoice(true);
        String order = momoOrder(invoiceId);
        String token = cashierToken();
        String path = "/api/cashier/invoices/" + invoiceId + "/momo-reconciliation";
        mvc.perform(post(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/cashier/invoices/0/momo-reconciliation").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        var pending = new com.suncare.clinic.modules.billing.service.MomoSandboxClient.QueryResult(7002, null);
        var unknown = new com.suncare.clinic.modules.billing.service.MomoSandboxClient.QueryResult(99, null);
        var success = new com.suncare.clinic.modules.billing.service.MomoSandboxClient.QueryResult(0, "9821");
        org.mockito.Mockito.doAnswer(call -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            return pending;
        }).doReturn(unknown).doReturn(success).when(momoSandbox).query(order, BigDecimal.valueOf(500_000));
        for (String statusValue : java.util.List.of("PENDING", "UNKNOWN")) {
            mvc.perform(post(path).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value(statusValue));
            assertEquals(0, allocatedTotal(invoiceId));
        }
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(path).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED"));
        }
        org.mockito.Mockito.verify(momoSandbox, org.mockito.Mockito.times(3)).query(order, BigDecimal.valueOf(500_000));
        assertEquals(500_000, allocatedTotal(invoiceId));
    }

    @Test
    void momoReconciliationAndIpnShareTransactionDeduplication() throws Exception {
        long id = cashInvoice(true);
        String order = momoOrder(id);
        String token = cashierToken();
        String ipn = signedMomoIpn("test-partner", order, order, 500_000, 0, 9822);
        org.mockito.Mockito.doReturn(new com.suncare.clinic.modules.billing.service.MomoSandboxClient.QueryResult(0, "9822"))
                .when(momoSandbox).query(order, BigDecimal.valueOf(500_000));
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        var sessions = java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        org.mockito.Mockito.doAnswer(call -> {
            sessions.add(jdbc.queryForObject("SELECT @@SPID", Integer.class));
            barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
            return call.callRealMethod();
        }).when(cashPaymentRepository).lockSource(org.mockito.ArgumentMatchers.any());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var query = executor.submit(() -> mvc.perform(post("/api/cashier/invoices/" + id + "/momo-reconciliation")
                    .header("Authorization", "Bearer " + token)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("SUCCEEDED")));
            var callback = executor.submit(() -> postMomoIpn(ipn));
            query.get();
            assertEquals(204, callback.get().getResponse().getStatus());
        }
        assertEquals(2, sessions.size());
        assertEquals(500_000, allocatedTotal(id));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
        assertEquals(0, overpaymentTotal(id));
    }

    @Test
    void momoReconciliationReleasesOnlyDefinitivelyFailedRequest() throws Exception {
        long id = cashInvoice(true);
        String order = momoOrder(id);
        String token = cashierToken();
        org.mockito.Mockito.doReturn(new com.suncare.clinic.modules.billing.service.MomoSandboxClient.QueryResult(1005, null))
                .when(momoSandbox).query(order, BigDecimal.valueOf(500_000));
        mvc.perform(post("/api/cashier/invoices/" + id + "/momo-reconciliation").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FAILED"));
        assertEquals("FAILED", jdbc.queryForObject("SELECT status FROM dbo.PaymentRequest WHERE invoice_id=?", String.class, id));
        assertEquals(0, allocatedTotal(id));
    }

    @Test
    void momoIpnVerifiesAndSettlesInvoiceExactlyOnce() throws Exception {
        long invoiceId = cashInvoice(true);
        String order = momoOrder(invoiceId);
        String path = "/api/payments/momo/ipn";
        String valid = signedMomoIpn("test-partner", order, order, 500_000, 0, 9812);
        var invalidEvents = java.util.List.of(
                valid.replace("\"amount\":500000", "\"amount\":500001"),
                valid.replace("\"amount\":500000", "\"amount\":500000.5"),
                signedMomoIpn("wrong-partner", order, order, 500_000, 0, 9812),
                signedMomoIpn("test-partner", order, "wrong-key", 500_000, 0, 9812),
                signedMomoIpn("test-partner", "unknown-order", order, 500_000, 0, 9812),
                signedMomoIpn("test-partner", order, order, 500_001, 0, 9812),
                signedMomoIpn("test-partner", order, order, 500_000, 0, 0));
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        for (String invalid : invalidEvents) {
            mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest());
        }
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.PaymentEvent pe JOIN dbo.PaymentRequest r ON r.id=pe.payment_request_id
                WHERE r.invoice_id=?
                """, Integer.class, invoiceId));

        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            java.util.concurrent.Callable<Void> callback = () -> {
                start.await();
                mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(valid))
                        .andExpect(status().isNoContent());
                return null;
            };
            var first = executor.submit(callback);
            var second = executor.submit(callback);
            start.countDown();
            first.get();
            second.get();
        }
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                .content(signedMomoIpn("test-partner", order, order, 500_000, 1006, 0)))
                .andExpect(status().isNoContent());
        assertEquals(java.util.List.of("0", "1006"), jdbc.queryForList("""
                SELECT pe.result_code FROM dbo.PaymentEvent pe JOIN dbo.PaymentRequest r ON r.id=pe.payment_request_id
                WHERE r.invoice_id=? AND pe.verification_status='VALID' AND pe.processing_status='APPLIED'
                    AND pe.redacted_payload IS NULL ORDER BY pe.id
                """, String.class, invoiceId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=? AND method='MOMO' AND provider_transaction_ref='9812'", Integer.class, invoiceId));
        assertEquals(500_000, allocatedTotal(invoiceId));
        assertEquals("SUCCEEDED", jdbc.queryForObject(
                "SELECT status FROM dbo.PaymentRequest WHERE invoice_id=?", String.class, invoiceId));
    }

    @Test
    void momoAndCashRaceAllocatesInvoiceOnce() throws Exception {
        long id = cashInvoice(true);
        String order = momoOrder(id);
        String token = cashierToken();
        String ipn = signedMomoIpn("test-partner", order, order, 500_000, 0, 9813);
        var sessions = java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var beforeLock = new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(call -> {
            sessions.add(jdbc.queryForObject("SELECT @@SPID", Integer.class));
            beforeLock.await(10, java.util.concurrent.TimeUnit.SECONDS);
            return call.callRealMethod();
        }).when(cashPaymentRepository).lockSource(org.mockito.ArgumentMatchers.any());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var cash = executor.submit(() -> {
                start.await();
                return mvc.perform(cashRequest(id, token, prefix + "momo-race", "{\"amount\":500000}"))
                        .andReturn().getResponse().getStatus();
            });
            var momo = executor.submit(() -> {
                start.await();
                return postMomoIpn(ipn).getResponse().getStatus();
            });
            start.countDown();
            assertEquals(204, momo.get());
            int cashStatus = cash.get();
            assertTrue(cashStatus == 200 || cashStatus == 409);
            assertEquals(cashStatus == 200 ? 500_000 : 0, overpaymentTotal(id));
        }
        assertEquals(2, sessions.size());
        assertEquals(500_000, allocatedTotal(id));
    }

    @Test
    void momoAfterCashCreatesOneRefundRequestWithoutDuplicateAllocation() throws Exception {
        long id = cashInvoice(true);
        String order = momoOrder(id);
        mvc.perform(cashRequest(id, cashierToken(), prefix + "cash-first", "{\"amount\":500000}"))
                .andExpect(status().isOk());
        String ipn = signedMomoIpn("test-partner", order, order, 500_000, 0, 9814);
        assertEquals(204, postMomoIpn(ipn).getResponse().getStatus());
        assertEquals(204, postMomoIpn(ipn).getResponse().getStatus());
        assertEquals(500_000, allocatedTotal(id));
        assertEquals(500_000, overpaymentTotal(id));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
    }

    private String momoOrder(long invoiceId) {
        return momoOrder(invoiceId, 500_000);
    }

    private String momoOrder(long invoiceId, long amount) {
        String order = "SC-" + UUID.randomUUID();
        jdbc.update("""
                INSERT dbo.PaymentRequest(invoice_id,provider,merchant_request_key,provider_order_ref,amount,status,expires_at)
                VALUES (?,'MOMO',?,?,?,'CREATED',DATEADD(minute,5,SYSUTCDATETIME()))
                """, invoiceId, order, order, amount);
        return order;
    }

    @Test
    void momoMultilineSettlementRollsBackAndRetriesFromSavedEvent() throws Exception {
        long id = clsCashInvoice();
        String order = momoOrder(id, 450_000);
        String ipn = signedMomoIpn("test-partner", order, order, 450_000, 0, 9815);
        org.mockito.Mockito.doAnswer(call -> {
            call.callRealMethod();
            throw new IllegalStateException("Fixture failure after READY");
        }).when(cashPaymentRepository).ready(anyLong(), anyLong(), org.mockito.ArgumentMatchers.anyInt());
        assertThrows(jakarta.servlet.ServletException.class, () -> postMomoIpn(ipn));
        assertEquals(0, allocatedTotal(id));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
        assertEquals("RECEIVED", jdbc.queryForObject("""
                SELECT e.processing_status FROM dbo.PaymentEvent e JOIN dbo.PaymentRequest r
                    ON r.id=e.payment_request_id WHERE r.invoice_id=?
                """, String.class, id));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id
                WHERE l.invoice_id=? AND o.status='READY'
                """, Integer.class, id));

        reset(cashPaymentRepository);
        assertEquals(204, postMomoIpn(ipn).getResponse().getStatus());
        assertEquals(java.util.List.of(150_000, 300_000), jdbc.queryForList("""
                SELECT a.amount FROM dbo.PaymentAllocation a JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id
                WHERE l.invoice_id=? ORDER BY l.line_no
                """, Integer.class, id));
        assertEquals(2, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id
                WHERE l.invoice_id=? AND o.status='READY' AND o.validity_days>0
                    AND o.expires_at=DATEADD(day,o.validity_days,o.fully_paid_at)
                """, Integer.class, id));
        assertEquals(0, overpaymentTotal(id));
    }

    private MvcResult postMomoIpn(String body) throws Exception {
        return mvc.perform(post("/api/payments/momo/ipn").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn();
    }

    private int allocatedTotal(long invoiceId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(pa.amount),0) FROM dbo.PaymentAllocation pa
                JOIN dbo.Payment p ON p.id=pa.payment_id WHERE p.invoice_id=?
                """, Integer.class, invoiceId);
    }

    private int overpaymentTotal(long invoiceId) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(rr.amount),0) FROM dbo.RefundRequest rr JOIN dbo.Payment p ON p.id=rr.payment_id
                WHERE p.invoice_id=? AND rr.reason='OVERPAYMENT' AND rr.status='REQUESTED'
                """, Integer.class, invoiceId);
    }

    private String signedMomoIpn(String partner, String order, String request, long amount, int result, long transId)
            throws Exception {
        String orderInfo = "Thanh toan hoa don Suncare Clinic";
        String canonical = ("accessKey=test-access&amount=%d&extraData=&message=Fixture&orderId=%s&orderInfo=%s"
                + "&orderType=momo_wallet&partnerCode=%s&payType=qr&requestId=%s&responseTime=1795850000000"
                + "&resultCode=%d&transId=%d").formatted(amount, order, orderInfo, partner, request, result, transId);
        var mac = javax.crypto.Mac.getInstance("HmacSHA256");
        var utf8 = java.nio.charset.StandardCharsets.UTF_8;
        mac.init(new javax.crypto.spec.SecretKeySpec("test-secret".getBytes(utf8), "HmacSHA256"));
        String signature = java.util.HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(utf8)));
        return """
                {"partnerCode":"%s","orderId":"%s","requestId":"%s","amount":%d,"orderInfo":"%s",
                 "orderType":"momo_wallet","transId":%d,"resultCode":%d,"message":"Fixture","payType":"qr",
                 "responseTime":1795850000000,"extraData":"","signature":"%s","partnerUserId":"ignored"}
                """.formatted(partner, order, request, amount, orderInfo, transId, result, signature);
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "suncare.momo.online-demo", matches = "true")
    void cashierDemoQrHandlesExpiryReplayAndCashFirst() throws Exception {
        String cashier = "Bearer " + cashierToken();
        long paidByQr = cashInvoice(true);
        String path = "/api/cashier/invoices/" + paidByQr;
        mvc.perform(post(path + "/momo-checkout").header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isForbidden());
        String expiredKey = openCashierDemo(path, cashier);
        jdbc.update("""
                UPDATE dbo.PaymentRequest SET created_at=DATEADD(minute,-5,SYSUTCDATETIME()),
                    expires_at=SYSUTCDATETIME() WHERE merchant_request_key=?
                """, expiredKey);
        scanCashierDemo(expiredKey).andExpect(status().isConflict());
        String key = openCashierDemo(path, cashier);
        assertFalse(key.equals(expiredKey));
        assertEquals(key, openCashierDemo(path, cashier));
        scanCashierDemo(key).andExpect(status().isOk());
        scanCashierDemo(key).andExpect(status().isOk());
        mvc.perform(post(path + "/momo-reconciliation").header("Authorization", cashier)
                .contentType(MediaType.APPLICATION_JSON).content("{\"key\":\"" + key + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, paidByQr));
        assertEquals(500_000, allocatedTotal(paidByQr));

        long cashFirst = cashInvoiceFor(true, "demoCashFirst");
        String cashFirstKey = openCashierDemo("/api/cashier/invoices/" + cashFirst, cashier);
        mvc.perform(cashRequest(cashFirst, cashier.substring(7), prefix + "demo-cash", "{\"amount\":500000}"))
                .andExpect(status().isOk());
        scanCashierDemo(cashFirstKey).andExpect(status().isConflict());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, cashFirst));
        assertEquals(500_000, allocatedTotal(cashFirst));
    }

    private String openCashierDemo(String path, String cashier) throws Exception {
        var response = mvc.perform(post(path + "/momo-checkout").header("Authorization", cashier))
                .andExpect(status().isOk()).andReturn().getResponse();
        String key = json.readTree(response.getContentAsString()).get("requestKey").asString();
        assertTrue(key.startsWith("DEMO-"));
        return key;
    }

    private org.springframework.test.web.servlet.ResultActions scanCashierDemo(String key) throws Exception {
        return mvc.perform(post("/api/cashier/invoices/demo-scan").contentType(MediaType.APPLICATION_JSON)
                .content("{\"key\":\"" + key + "\"}"));
    }

    @Test
    void momoCheckoutRetriesConcurrentRequestsAndUsesDatabaseBalance() throws Exception {
        long id = cashInvoice(true);
        String token = cashierToken();
        String path = "/api/cashier/invoices/" + id + "/momo-checkout";
        mvc.perform(post(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isForbidden());

        String payUrl = "https://test-payment.momo.vn/v2/gateway/pay";
        org.mockito.Mockito.doThrow(new com.suncare.clinic.common.exception.ApiException(
                org.springframework.http.HttpStatus.BAD_GATEWAY, "MOMO_CHECKOUT_UNAVAILABLE", "Fixture timeout"))
                .doAnswer(call -> {
                    assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager
                            .isActualTransactionActive());
                    assertEquals(call.getArgument(0, String.class), call.getArgument(1, String.class));
                    return new com.suncare.clinic.modules.billing.service.MomoSandboxClient.Checkout(payUrl, "provider-qr-data");
                }).when(momoSandbox).createCheckout(anyString(), anyString(), org.mockito.ArgumentMatchers.eq(500_000L));

        mvc.perform(post(path).header("Authorization", "Bearer " + token)).andExpect(status().isBadGateway());
        String key = jdbc.queryForObject("SELECT merchant_request_key FROM dbo.PaymentRequest WHERE invoice_id=? AND status='CREATED'", String.class, id);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            java.util.concurrent.Callable<Void> retry = () -> {
                start.await();
                mvc.perform(post(path).header("Authorization", "Bearer " + token))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.requestKey").value(key))
                        .andExpect(jsonPath("$.amount").value(500000)).andExpect(jsonPath("$.payUrl").value(payUrl))
                        .andExpect(jsonPath("$.qrCodeData").value("provider-qr-data"));
                return null;
            };
            var first = executor.submit(retry);
            var second = executor.submit(retry);
            start.countDown();
            first.get();
            second.get();
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PaymentRequest WHERE invoice_id=? AND status='PENDING' AND expires_at=DATEADD(minute,5,created_at)", Integer.class, id));
        assertEquals("provider-qr-data", jdbc.queryForObject(
                "SELECT qr_code_data FROM dbo.PaymentRequest WHERE invoice_id=?", String.class, id));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
        jdbc.update("UPDATE dbo.PaymentRequest SET created_at=DATEADD(minute,-6,SYSUTCDATETIME()), expires_at=DATEADD(minute,-1,SYSUTCDATETIME()) WHERE invoice_id=?", id);
        mvc.perform(post(path).header("Authorization", "Bearer " + token)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MOMO_RECONCILIATION_REQUIRED"));
    }

    @Test
    void momoCheckoutRollsBackIfPreparingRequestFailsAfterInsert() throws Exception {
        long id = cashInvoice(true);
        String token = cashierToken();
        org.mockito.Mockito.doAnswer(call -> {
            call.callRealMethod();
            throw new com.suncare.clinic.common.exception.ApiException(
                    org.springframework.http.HttpStatus.CONFLICT, "TEST_ROLLBACK", "Fixture rollback");
        }).when(momoRequests).insert(id, 500_000);
        mvc.perform(post("/api/cashier/invoices/" + id + "/momo-checkout")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TEST_ROLLBACK"));
        assertEquals(0, jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.PaymentRequest WHERE invoice_id=?", Integer.class, id));
        org.mockito.Mockito.verify(momoSandbox, org.mockito.Mockito.never())
                .createCheckout(anyString(), anyString(), anyLong());
    }

    @Test
    void momoCheckoutWithholdsLinkWhenCashSettlesDuringGatewayCall() throws Exception {
        long id = cashInvoice(true);
        String token = cashierToken();
        String path = "/api/cashier/invoices/" + id + "/momo-checkout";
        org.mockito.Mockito.doAnswer(call -> {
            mvc.perform(cashRequest(id, token, prefix + "cash-during-momo", "{\"amount\":500000}"))
                    .andExpect(status().isOk());
            return new com.suncare.clinic.modules.billing.service.MomoSandboxClient.Checkout(
                    "https://test-payment.momo.vn/v2/gateway/pay", null);
        }).when(momoSandbox).createCheckout(anyString(), anyString(), org.mockito.ArgumentMatchers.eq(500_000L));
        mvc.perform(post(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_NO_BALANCE"));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.PaymentRequest WHERE invoice_id=? AND status='CREATED' AND checkout_reference IS NULL",
                Integer.class, id));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=? AND method='CASH'",
                Integer.class, id));
    }

    @Test
    void cashLookupByExactCodeAndMoneyStringPreservesContract() throws Exception {
        long id = cashInvoice(true);
        String token = cashierToken();
        String code = jdbc.queryForObject("SELECT code FROM dbo.Invoice WHERE id=?", String.class, id);
        String path = "/api/cashier/invoices";
        mvc.perform(get(path).param("code", "  " + code + "  ").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].invoice.id").value(id)).andExpect(jsonPath("$[0].outstanding").value(500000));
        mvc.perform(get(path).param("code", code.substring(0, 10)).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(path).param("code", "bad%code").header("Authorization", "Bearer " + token)).andExpect(status().isBadRequest());
        mvc.perform(get(path).header("Authorization", "Bearer " + token)).andExpect(status().isBadRequest());
        mvc.perform(get(path).param("code", code)).andExpect(status().isUnauthorized());
        for (String wrong : java.util.List.of(patientOneToken, doctorToken))
            mvc.perform(get(path).param("code", code).header("Authorization", "Bearer " + wrong)).andExpect(status().isForbidden());
        mvc.perform(cashRequest(id, token, prefix + "stringcash", "{\"amount\":\"500000\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value(500000));
    }

    @Test
    void cashierWorkspaceSearchesPagesProtectsIdentityAndUpdatesStatistics() throws Exception {
        String token = cashierToken();
        String path = "/api/cashier/invoices/search";
        var baseline = json.readTree(mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("statistics");
        jdbc.update("UPDATE dbo.WorkAssignment SET capacity=30 WHERE id=?", assignmentOneId);
        String name = "Nguyễn Thị Ánh " + prefix;
        String identity = "999999999999";
        jdbc.update("UPDATE dbo.Patient SET full_name=?,phone='0999999999',identity_number=? WHERE id=?", name, identity, patientOneId);
        var ids = new java.util.ArrayList<Long>();
        for (int index = 0; index < 11; index++) ids.add(cashInvoiceFor(true, "workspace" + index));
        cashInvoiceFor(false, "workspace-draft");
        jdbc.update("UPDATE dbo.Invoice SET issued_at='2026-01-01T00:00:00' WHERE patient_id=? AND status='ISSUED'", patientOneId);
        String patientCode = jdbc.queryForObject("SELECT code FROM dbo.Patient WHERE id=?", String.class, patientOneId);
        for (String term : java.util.List.of(name, "nguyen thi anh " + prefix.toLowerCase(), identity, "0999999999", patientCode)) {
            var result = mvc.perform(get(path).param("search", term).header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(11))
                    .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.items.length()").value(10))
                    .andExpect(jsonPath("$.items[0].id").value(ids.getLast()))
                    .andExpect(jsonPath("$.items[0].issuedAt").value("2026-01-01T00:00:00Z"))
                    .andExpect(jsonPath("$.items[0].identityNumber").doesNotExist())
                    .andReturn().getResponse().getContentAsString();
            assertFalse(result.contains(identity));
        }
        mvc.perform(get(path).param("search", prefix).param("page", "2").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(get(path).param("search", "%_").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        long id = ids.getFirst();
        String code = jdbc.queryForObject("SELECT code FROM dbo.Invoice WHERE id=?", String.class, id);
        mvc.perform(get(path).param("search", code).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(cashRequest(id, token, prefix + "workspace-full", "{\"amount\":500000}")).andExpect(status().isOk());
        mvc.perform(get(path).param("search", prefix).param("status", "PAID").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.statistics.pending").value(baseline.get("pending").asLong() + 10))
                .andExpect(jsonPath("$.statistics.paid").value(baseline.get("paid").asLong() + 1))
                .andExpect(jsonPath("$.statistics.receivedToday").value(new BigDecimal(baseline.get("receivedToday").asText()).add(new BigDecimal("500000")).toPlainString()));
        mvc.perform(get(path).param("search", prefix).param("status", "ALL").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(11));
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        for (String wrong : java.util.List.of(doctorToken, patientOneToken)) {
            mvc.perform(get(path).header("Authorization", "Bearer " + wrong)).andExpect(status().isForbidden());
            mvc.perform(get("/api/cashier/invoices/" + id + "/detail").header("Authorization", "Bearer " + wrong)).andExpect(status().isForbidden());
        }
        for (String[] invalid : java.util.List.of(new String[]{"status", "DRAFT"}, new String[]{"page", "0"},
                new String[]{"pageSize", "999"}, new String[]{"search", "x".repeat(101)}))
            mvc.perform(get(path).param(invalid[0], invalid[1]).header("Authorization", "Bearer " + token)).andExpect(status().isBadRequest());
    }

    @Test
    void cashierStatisticsUseVietnameseDayBoundaries() throws Exception {
        long id = cashInvoice(true);
        String token = cashierToken();
        String path = "/api/cashier/invoices/search";
        var baseline = json.readTree(mvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andReturn().getResponse().getContentAsString()).get("statistics").get("receivedToday").asText();
        mvc.perform(cashRequest(id, token, prefix + "day-full", "{\"amount\":500000}")).andExpect(status().isOk());
        var start = java.time.LocalDate.now(BUSINESS_ZONE).atStartOfDay(BUSINESS_ZONE).toInstant();
        for (int index = 0; index < 3; index++) {
            var point = index == 0 ? start.minusSeconds(1) : index == 1 ? start : start.plusSeconds(86400);
            jdbc.update("UPDATE dbo.Payment SET paid_at=? WHERE invoice_id=?", java.time.LocalDateTime.ofInstant(point, java.time.ZoneOffset.UTC), id);
            mvc.perform(get(path).header("Authorization", "Bearer " + token)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.statistics.receivedToday").value(new BigDecimal(baseline)
                            .add(index == 1 ? new BigDecimal("500000") : BigDecimal.ZERO).toPlainString()));
        }
    }

    @Test
    void cashRequiresFullPaymentAndRetryDoesNotCollectTwice() throws Exception {
        long id = cashInvoice(true);
        String token = cashierToken();
        mvc.perform(cashRequest(id, token, prefix + "partial", "{\"amount\":200000}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FULL_PAYMENT_REQUIRED"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
        var payment = json.readTree(mvc.perform(cashRequest(id, token, prefix + "full", "{\"amount\":500000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.amount").value(500000))
                .andExpect(jsonPath("$.allocations[0].amount").value(500000))
                .andReturn().getResponse().getContentAsString());
        mvc.perform(cashRequest(id, token, prefix + "full", "{\"amount\":500000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.id").value(payment.get("id").asLong()));
        mvc.perform(cashRequest(id, token, prefix + "second", "{\"amount\":500000}"))
                .andExpect(status().isConflict());
        mvc.perform(get("/api/cashier/invoices/" + id + "/detail").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.canCollect").value(false)).andExpect(jsonPath("$.invoice.status").value("ISSUED"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
    }
    @Test
    void cashRejectsInvalidInputUnauthorizedAndRevokedCashier() throws Exception {
        long id = cashInvoice(true);
        String token = cashierToken();
        mvc.perform(cashRequest(id, null, prefix + "noauth", "{\"amount\":1}" )).andExpect(status().isUnauthorized());
        for (String wrong : java.util.List.of(patientOneToken, doctorToken)) {
            mvc.perform(cashRequest(id, wrong, prefix + "role", "{\"amount\":1}" )).andExpect(status().isForbidden());
            mvc.perform(get("/api/cashier/invoices/" + id).header("Authorization", "Bearer " + wrong)).andExpect(status().isForbidden());
        }
        for (String body : java.util.List.of("{}", "{\"amount\":0}", "{\"amount\":-1}", "{\"amount\":1.5}",
                "{\"amount\":10000000000000000000}", "{\"amount\":1,\"confirmedBy\":1}", "{\"amount\":1,\"method\":\"MOMO\"}"))
            mvc.perform(cashRequest(id, token, prefix + "bad", body)).andExpect(status().isBadRequest());
        mvc.perform(cashRequest(id, token, null, "{\"amount\":1}" )).andExpect(status().isBadRequest());
        mvc.perform(cashRequest(id, token, "bad key", "{\"amount\":1}" )).andExpect(status().isBadRequest());
        mvc.perform(cashRequest(id, token, prefix + "over", "{\"amount\":500001}" )).andExpect(status().isConflict());
        mvc.perform(cashRequest(Long.MAX_VALUE, token, prefix + "missing", "{\"amount\":1}" )).andExpect(status().isNotFound());
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id=? AND role_id=(SELECT id FROM dbo.Role WHERE code='CASHIER')", accountIdForStaff(doctorTwoId));
        mvc.perform(cashRequest(id, token, prefix + "revoked", "{\"amount\":1}" )).andExpect(status().isForbidden());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
    }

    @Test
    void cashRejectsDraftVoidCancelledLineAndReusedKey() throws Exception {
        long id = cashInvoice(false);
        String token = cashierToken();
        mvc.perform(cashRequest(id, token, prefix + "draftcash", "{\"amount\":1}" )).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVOICE_NOT_ISSUED"));
        jdbc.update("UPDATE dbo.Invoice SET status='VOID' WHERE id=?", id);
        mvc.perform(cashRequest(id, token, prefix + "voidcash", "{\"amount\":1}" )).andExpect(status().isConflict());
        jdbc.update("UPDATE dbo.Invoice SET status='ISSUED',issued_at=SYSUTCDATETIME() WHERE id=?", id);
        mvc.perform(cashRequest(id, token, prefix + "cash", "{\"amount\":500000}" )).andExpect(status().isOk());
        mvc.perform(cashRequest(id, token, prefix + "cash", "{\"amount\":2}" )).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        jdbc.update("INSERT dbo.AccountRole(account_id,role_id,granted_at,granted_by) SELECT ?,id,SYSUTCDATETIME(),NULL FROM dbo.Role WHERE code='CASHIER'", accountIdForStaff(doctorOneId));
        mvc.perform(cashRequest(id, doctorToken, prefix + "cash", "{\"amount\":500000}" )).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        jdbc.update("UPDATE dbo.InvoiceLine SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancel_reason='ORDER_CANCELLED' WHERE invoice_id=?", id);
        mvc.perform(get("/api/cashier/invoices/" + id).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outstanding").value(0));
        mvc.perform(cashRequest(id, token, prefix + "cancelled", "{\"amount\":1}" )).andExpect(status().isConflict());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
    }

    @Test
    void cashRejectsOnlineHoldInvoiceWithoutRecordingPayment() throws Exception {
        long id = cashInvoice(true);
        String token = cashierToken();
        var transaction = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource()));
        transaction.executeWithoutResult(tx -> {
            try {
                jdbc.update("UPDATE dbo.WorkAssignment SET mode='ONLINE',capacity=NULL WHERE id=?", assignmentOneId);
                jdbc.update("UPDATE dbo.Room SET room_type='ONLINE' WHERE id=(SELECT room_id FROM dbo.WorkAssignment WHERE id=?)", assignmentOneId);
                long slotId = jdbc.queryForObject("""
                        INSERT dbo.OnlineSlot(assignment_id,starts_at,ends_at,is_open)
                        OUTPUT INSERTED.id SELECT id,starts_at,DATEADD(MINUTE,20,starts_at),1
                        FROM dbo.WorkAssignment WHERE id=?
                        """, Long.class, assignmentOneId);
                long priceId = jdbc.queryForObject("SELECT TOP 1 id FROM dbo.ServicePrice WHERE service_id=? AND doctor_id=?", Long.class, serviceId, doctorOneId);
                long holdId = jdbc.queryForObject("""
                        INSERT dbo.BookingHold(code,patient_id,slot_id,price_id,quoted_amount,status,expires_at,idempotency_key)
                        OUTPUT INSERTED.id VALUES (?,?,?,?,500000,'ACTIVE',DATEADD(MINUTE,5,SYSUTCDATETIME()),?)
                        """, Long.class, prefix + "HOLD", patientOneId, slotId, priceId, prefix + "HOLD");
                jdbc.update("UPDATE dbo.Invoice SET encounter_id=NULL,hold_id=? WHERE id=?", holdId, id);
                mvc.perform(cashRequest(id, token, prefix + "holdcash", "{\"amount\":1}"))
                        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ONLINE_HOLD_CASH_NOT_ALLOWED"));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
            } catch (Exception failure) { throw new RuntimeException(failure); }
            finally { tx.setRollbackOnly(); }
        });
    }

    @Test
    void cashRollbackAllocationAndAuditFailures() throws Exception {
        long id = cashInvoice(true);
        String token = cashierToken();
        doThrow(new IllegalStateException("P21 allocation failure")).when(cashPaymentRepository)
                .allocate(anyLong(), anyLong(), org.mockito.ArgumentMatchers.any());
        assertThrows(jakarta.servlet.ServletException.class, () -> mvc.perform(cashRequest(id, token, prefix + "rollback", "{\"amount\":500000}")));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
        reset(cashPaymentRepository);
        doThrow(new IllegalStateException("P21 audit failure")).when(cashPaymentRepository).audit(anyLong(), anyLong());
        assertThrows(jakarta.servlet.ServletException.class, () -> mvc.perform(cashRequest(id, token, prefix + "rollback", "{\"amount\":500000}")));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PaymentAllocation pa JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id WHERE l.invoice_id=?", Integer.class, id));
        reset(cashPaymentRepository);
        mvc.perform(cashRequest(id, token, prefix + "rollback", "{\"amount\":500000}" )).andExpect(status().isOk());
    }

    @Test
    void cashConcurrentLastBalanceAndSameKeyUseTwoSqlSessions() throws Exception {
        long id = cashInvoice(true);
        long secondId = cashInvoiceFor(true, "cash-race-second");
        String token = cashierToken();
        var sessions = java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var bothConnections = new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(call -> {
            sessions.add(jdbc.queryForObject("SELECT @@SPID", Integer.class));
            bothConnections.await(10, java.util.concurrent.TimeUnit.SECONDS);
            return call.callRealMethod();
        }).when(cashPaymentRepository).lockSource(org.mockito.ArgumentMatchers.any());
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            // Same-key concurrent retry: one real receipt, two successful responses.
            // Different keys compete to settle a second invoice in full.
            for (int phase = 0; phase < 2; phase++) {
                sessions.clear();
                CountDownLatch start = new CountDownLatch(1);
                final int step = phase;
                var requests = new java.util.ArrayList<Future<Integer>>();
                for (int i = 0; i < 2; i++) {
                    final int index = i;
                    requests.add(executor.submit(() -> {
                        start.await();
                        String key = prefix + "race" + step + (step == 0 ? "same" : index);
                        return mvc.perform(cashRequest(step == 0 ? id : secondId, token, key, "{\"amount\":500000}"))
                                .andReturn().getResponse().getStatus();
                    }));
                }
                start.countDown();
                var codes = new java.util.ArrayList<>(java.util.List.of(requests.get(0).get(25, java.util.concurrent.TimeUnit.SECONDS),
                        requests.get(1).get(25, java.util.concurrent.TimeUnit.SECONDS)));
                codes.sort(Integer::compareTo);
                assertEquals(step == 0 ? java.util.List.of(200, 200) : java.util.List.of(200, 409), codes);
                assertEquals(2, sessions.size());
            }
        } finally { executor.shutdownNow(); }
        assertEquals(new BigDecimal("500000"), jdbc.queryForObject("SELECT SUM(amount) FROM dbo.Payment WHERE invoice_id=?", BigDecimal.class, id));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, id));
        assertEquals(new BigDecimal("500000"), jdbc.queryForObject("SELECT SUM(amount) FROM dbo.Payment WHERE invoice_id=?", BigDecimal.class, secondId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, secondId));
    }

    @Test
    void billingSummaryUsesBookedFeeBeforeInvoiceAndSeparatesPaymentFromIssue() throws Exception {
        long encounterId = startedEncounter("billing-summary");
        String base = "/api/doctor/encounters/" + encounterId;
        String summary = base + "/billing-summary";
        jdbc.update("UPDATE dbo.ServicePrice SET amount=900000 WHERE service_id=?", serviceId);
        mvc.perform(get(summary).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.examinationAmount").value("500000"))
                .andExpect(jsonPath("$.invoicedAmount").value("0"))
                .andExpect(jsonPath("$.unbilledAmount").value("500000"))
                .andExpect(jsonPath("$.receivedAmount").value("0"))
                .andExpect(jsonPath("$.costs[0].unitPrice").value("500000"))
                .andExpect(jsonPath("$.costs[0].quantity").value(1))
                .andExpect(jsonPath("$.invoices.length()").value(0))
                .andExpect(jsonPath("$.outstandingAmount").doesNotExist());
        var draft = json.readTree(mvc.perform(post(base + "/invoices").header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + "summary-draft")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        mvc.perform(get(summary).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoicedAmount").value("500000"))
                .andExpect(jsonPath("$.unbilledAmount").value("0"))
                .andExpect(jsonPath("$.invoices[0].paymentStatus").value("NOT_DUE"));
        long id = draft.get("id").asLong();
        mvc.perform(post(base + "/invoices/" + id + "/issue").header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + "summary-issue").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("version", draft.get("version").asText())))).andExpect(status().isOk());
        String serviceSnapshot = jdbc.queryForObject("SELECT service_name FROM dbo.InvoiceLine WHERE invoice_id=?", String.class, id);
        jdbc.update("UPDATE dbo.Service SET name=N'P20 changed after issue' WHERE id=?", serviceId);
        mvc.perform(get(summary).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoices[0].invoice.status").value("ISSUED"))
                .andExpect(jsonPath("$.invoices[0].paymentStatus").value("UNPAID"))
                .andExpect(jsonPath("$.costs[0].serviceName").value(serviceSnapshot));
        String cashier = cashierToken();
        mvc.perform(cashRequest(id, cashier, prefix + "summary-partial", "{\"amount\":200000}")).andExpect(status().isConflict());
        // Legacy partial receipt fixture: new requests cannot create partial payments.
        long legacyPayment = cashPaymentRepository.insert(id, accountIdForStaff(doctorTwoId), prefix + "legacy-partial", new BigDecimal("200000"));
        cashPaymentRepository.allocate(legacyPayment, jdbc.queryForObject("SELECT id FROM dbo.InvoiceLine WHERE invoice_id=?", Long.class, id), new BigDecimal("200000"));
        mvc.perform(cashRequest(id, cashier, prefix + "legacy-partial", "{\"amount\":200000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        mvc.perform(get(summary).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.receivedAmount").value("200000"))
                .andExpect(jsonPath("$.invoices[0].paymentStatus").value("PARTIAL"));
        mvc.perform(cashRequest(id, cashier, prefix + "summary-rest", "{\"amount\":300000}")).andExpect(status().isOk());
        mvc.perform(get(summary).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.receivedAmount").value("500000"))
                .andExpect(jsonPath("$.invoices[0].invoice.status").value("ISSUED"))
                .andExpect(jsonPath("$.invoices[0].paymentStatus").value("PAID"))
                .andExpect(jsonPath("$.invoices[0].outstanding").doesNotExist());
        assertEquals("IN_PROGRESS", jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounterId));
    }

    @Test
    void billingSummaryChecksOwnershipRolesAndVoidInvoiceDoesNotConsumeFee() throws Exception {
        long id = cashInvoice(false);
        long encounterId = jdbc.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?", Long.class, id);
        String path = "/api/doctor/encounters/" + encounterId + "/billing-summary";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorTwoToken)).andExpect(status().isNotFound());
        mvc.perform(cashRequest(id, doctorToken, prefix + "summary-forbidden", "{\"amount\":500000}")).andExpect(status().isForbidden());
        jdbc.update("UPDATE dbo.Invoice SET status='VOID' WHERE id=?", id);
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.examinationInvoiced").value(false))
                .andExpect(jsonPath("$.invoicedAmount").value("0"))
                .andExpect(jsonPath("$.unbilledAmount").value("500000"))
                .andExpect(jsonPath("$.costs.length()").value(1))
                .andExpect(jsonPath("$.invoices[0].paymentStatus").value("NOT_APPLICABLE"));
        jdbc.update("UPDATE dbo.Invoice SET status='ISSUED',issued_at=SYSUTCDATETIME() WHERE id=?", id);
        jdbc.update("UPDATE dbo.InvoiceLine SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancel_reason='APPOINTMENT_CANCELLED' WHERE invoice_id=?", id);
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoices[0].paymentStatus").value("NOT_APPLICABLE"))
                .andExpect(jsonPath("$.receivedAmount").value("0"));
    }

    @Test
    void invoiceDraftAndIssuePreserveBookedAmountSnapshotsAndRetry() throws Exception {
        long encounterId=startedEncounter("invoice");
        String path="/api/doctor/encounters/"+encounterId+"/invoices";
        jdbc.update("UPDATE dbo.ServicePrice SET amount=900000 WHERE service_id=?",serviceId);
        var draft=json.readTree(mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"draft"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.totalAmount").value(500000)).andExpect(jsonPath("$.lines[0].unitPrice").value(500000))
                .andReturn().getResponse().getContentAsString());
        mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"draft"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true)).andExpect(jsonPath("$.id").value(draft.get("id").asLong()));
        mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"duplicate"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXAMINATION_ALREADY_INVOICED"));
        jdbc.update("UPDATE dbo.Patient SET full_name=N'P20 name at issue' WHERE id=?",patientOneId);
        jdbc.update("UPDATE dbo.Service SET name=N'P20 exam at issue' WHERE id=?",serviceId);
        String body=json.writeValueAsString(java.util.Map.of("version",draft.get("version").asText()));
        String issue=path+"/"+draft.get("id").asLong()+"/issue";
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"issue").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.patientName").value("P20 name at issue"))
                .andExpect(jsonPath("$.facilityName").value("P20 Test Clinic"))
                .andExpect(jsonPath("$.issuedAt").isNotEmpty()).andExpect(jsonPath("$.lines[0].serviceName").value("P20 exam at issue"));
        jdbc.update("UPDATE dbo.Patient SET full_name=N'P20 later name' WHERE id=?",patientOneId);
        jdbc.update("UPDATE dbo.Service SET name=N'P20 later service' WHERE id=?",serviceId);
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"issue").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true)).andExpect(jsonPath("$.patientName").value("P20 name at issue"));
        mvc.perform(get(path).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].totalAmount").value(500000)).andExpect(jsonPath("$[0].lines[0].serviceName").value("P20 exam at issue"));
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"newissue").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_NOT_DRAFT"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Diagnosis WHERE encounter_id=?",Integer.class,encounterId));
    }

    @Test
    void invoiceRejectsWrongOwnerInvalidVersionAndReusedKey() throws Exception {
        long encounterId=bookEncounterForStart("invoice-validation");
        String path="/api/doctor/encounters/"+encounterId+"/invoices";
        mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"planned"))
                .andExpect(status().isConflict());
        mvc.perform(startRequest(encounterId).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk());
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization","Bearer "+patientOneToken)).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization","Bearer "+doctorTwoToken).header("Idempotency-Key",prefix+"owner"))
                .andExpect(status().isNotFound());
        mvc.perform(post(path).header("Authorization","Bearer "+doctorToken)).andExpect(status().isBadRequest());
        var draft=json.readTree(mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"draft"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String issue=path+"/"+draft.get("id").asLong()+"/issue";
        mvc.perform(get(path).header("Authorization","Bearer "+doctorTwoToken)).andExpect(status().isNotFound());
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorTwoToken).header("Idempotency-Key",prefix+"issue").contentType(MediaType.APPLICATION_JSON).content("{\"version\":\"AAAAAAAAAAA=\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"issue").contentType(MediaType.APPLICATION_JSON).content("{\"version\":\"bad\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_VERSION"));
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"issue").contentType(MediaType.APPLICATION_JSON).content("{\"version\":\"AAAAAAAAAAA=\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_CHANGED"));
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"issue").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        long other=startedEncounter("invoice-other");
        mvc.perform(post("/api/doctor/encounters/"+other+"/invoices").header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"draft"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=?",Integer.class,other));
    }

    @Test
    void invoiceCreationAndIssueRollbackAllSteps() throws Exception {
        long encounterId=startedEncounter("invoice-rollback");
        String path="/api/doctor/encounters/"+encounterId+"/invoices";
        org.mockito.Mockito.doThrow(new IllegalStateException("P20 test insert failure")).when(invoiceRepository).insertExamination(anyLong(),org.mockito.ArgumentMatchers.any());
        assertThrows(jakarta.servlet.ServletException.class,()->mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"draft")));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=?",Integer.class,encounterId));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,prefix+"draft"));
        reset(invoiceRepository);
        var draft=json.readTree(mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"draft"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        org.mockito.Mockito.doThrow(new IllegalStateException("P20 test audit failure")).when(invoiceRepository).audit(anyLong(),anyLong(),org.mockito.ArgumentMatchers.eq("INVOICE_ISSUED"));
        assertThrows(jakarta.servlet.ServletException.class,()->mvc.perform(post(path+"/"+draft.get("id").asLong()+"/issue").header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"issue")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("version",draft.get("version").asText())))));
        mvc.perform(get(path).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("DRAFT")).andExpect(jsonPath("$[0].issuedAt").isEmpty());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,prefix+"issue"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='Invoice' AND entity_id=? AND action='INVOICE_ISSUED'",Integer.class,draft.get("id").asLong()));
    }

    @Test
    void invoiceConcurrentCreationAndIssueUseTwoSqlSessions() throws Exception {
        long encounterId=startedEncounter("invoice-race");
        String path="/api/doctor/encounters/"+encounterId+"/invoices";
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        org.mockito.Mockito.doAnswer(call->{sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class)); return call.callRealMethod();})
                .when(encounterRepository).lockAppointment(anyLong(),anyLong());
        ExecutorService executor=Executors.newFixedThreadPool(2);
        try {
            for(int phase=0;phase<2;phase++) {
                CountDownLatch start=new CountDownLatch(1);
                final int step=phase;
                var drafts=json.readTree(mvc.perform(get(path).header("Authorization","Bearer "+doctorToken)).andReturn().getResponse().getContentAsString());
                String url=phase==0?path:path+"/"+drafts.get(0).get("id").asLong()+"/issue";
                String body=phase==0?"":json.writeValueAsString(java.util.Map.of("version",drafts.get(0).get("version").asText()));
                sessions.clear();
                var requests=new java.util.ArrayList<Future<Integer>>();
                for(int i=0;i<2;i++) { final int index=i; requests.add(executor.submit(()->{
                    start.await(); return mvc.perform(post(url).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"race"+step+index)
                            .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
                })); }
                start.countDown();
                var codes=new java.util.ArrayList<>(java.util.List.of(requests.get(0).get(25,java.util.concurrent.TimeUnit.SECONDS),requests.get(1).get(25,java.util.concurrent.TimeUnit.SECONDS)));
                codes.sort(Integer::compareTo);
                assertEquals(java.util.List.of(200,409),codes);
                assertEquals(2,sessions.size());
            }
        } finally {executor.shutdownNow();}
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=? AND status='ISSUED'",Integer.class,encounterId));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?",Integer.class,encounterId));
    }

    @Test
    void invoiceMissingFacilityFailsWithoutWriting() throws Exception {
        long encounterId=startedEncounter("invoice-config");
        var service=new com.suncare.clinic.modules.billing.service.InvoiceService(invoiceRepository,encounterRepository,cashPaymentRepository,"","");
        var transaction=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource()));
        var error=assertThrows(com.suncare.clinic.common.exception.ApiException.class,()->transaction.execute(tx->
                service.create(new CurrentAccountResponse(accountIdForStaff(doctorOneId),"fixture","STAFF",null,doctorOneId,java.util.List.of("DOCTOR"),java.util.List.of()),encounterId,prefix+"config")));
        assertEquals("BILLING_FACILITY_NOT_CONFIGURED",error.getCode());
        assertEquals(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,error.getStatus());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=?",Integer.class,encounterId));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,prefix+"config"));
    }

    @Test
    void invoiceRejectsMismatchedTotalAndClientSuppliedMoney() throws Exception {
        long encounterId=startedEncounter("invoice-total");
        String path="/api/doctor/encounters/"+encounterId+"/invoices";
        var draft=json.readTree(mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"draft"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String issue=path+"/"+draft.get("id").asLong()+"/issue";
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"money").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("version",draft.get("version").asText(),"totalAmount",1))))
                .andExpect(status().isBadRequest());
        jdbc.update("UPDATE dbo.Invoice SET total_amount=1 WHERE id=?",draft.get("id").asLong());
        var current=json.readTree(mvc.perform(get(path).header("Authorization","Bearer "+doctorToken)).andReturn().getResponse().getContentAsString()).get(0);
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"invalid").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("version",current.get("version").asText()))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_INVALID"));
        assertEquals("DRAFT",jdbc.queryForObject("SELECT status FROM dbo.Invoice WHERE id=?",String.class,draft.get("id").asLong()));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,prefix+"invalid"));
    }

    private long previousEncounter(long patientId, long doctorId, String suffix, String state) {
        insertExistingAppointment(assignmentTwoId, doctorId, patientId, suffix);
        long appointmentId = jdbc.queryForObject("SELECT id FROM dbo.Appointment WHERE code=?", Long.class, prefix + suffix);
        return jdbc.queryForObject("INSERT INTO dbo.Encounter(code,appointment_id,status,started_at,completed_at) OUTPUT INSERTED.id VALUES (?,?,?,SYSUTCDATETIME(),CASE WHEN ?='COMPLETED' THEN SYSUTCDATETIME() ELSE NULL END)", Long.class,
                prefix + "E" + suffix, appointmentId, state, state);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder completeRequest(long encounterId) {
        return post("/api/doctor/encounters/" + encounterId + "/complete")
                .header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"completionConfirmed\":true}");
    }

    private void completionDiagnosis(long encounterId) throws Exception {
        mvc.perform(post("/api/doctor/encounters/" + encounterId + "/clinical/diagnoses")
                .header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "final")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of(
                        "diagnosisConceptId", diagnosisConceptId, "description", "Chẩn đoán test P23",
                        "diagnosisType", "FINAL", "isPrimary", true))))
                .andExpect(status().isOk());
    }

    private long completionReady() throws Exception {
        long invoiceId = cashInvoice(true);
        long encounterId = jdbc.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?", Long.class, invoiceId);
        completionDiagnosis(encounterId);
        mvc.perform(cashRequest(invoiceId, cashierToken(), prefix + "paid", "{\"amount\":500000}"))
                .andExpect(status().isOk());
        return encounterId;
    }

    @Test
    void completionWithoutPrescriptionIsAtomicAndRetryDoesNotDuplicateEvents() throws Exception {
        long encounterId = completionReady();
        assertVideoUnavailable(encounterId, 404);
        var first = json.readTree(mvc.perform(completeRequest(encounterId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.replayed").value(false))
                .andReturn().getResponse().getContentAsString());
        mvc.perform(completeRequest(encounterId)).andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.completedAt").value(first.get("completedAt").asText()));
        assertEquals("COMPLETED", jdbc.queryForObject("SELECT a.status FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?", String.class, encounterId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='COMPLETED'", Integer.class, encounterId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AppointmentEvent WHERE appointment_id=(SELECT appointment_id FROM dbo.Encounter WHERE id=?) AND event_type='COMPLETED'", Integer.class, encounterId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='Encounter' AND entity_id=? AND action='ENCOUNTER_COMPLETED'", Integer.class, encounterId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=?", Integer.class, encounterId));
        mvc.perform(post("/api/doctor/encounters/" + encounterId + "/clinical/diagnoses")
                .header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "after")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of(
                        "diagnosisConceptId", diagnosisConceptId, "description", "After completion", "diagnosisType", "FINAL", "isPrimary", false))))
                .andExpect(status().isConflict());
    }

    @Test
    void completionRejectsMissingFinalUnpaidPartialAllocationDraftAndCls() throws Exception {
        long invoiceId = cashInvoice(true);
        long encounterId = jdbc.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?", Long.class, invoiceId);
        mvc.perform(completeRequest(encounterId)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FINAL_DIAGNOSIS_REQUIRED"));
        completionDiagnosis(encounterId);
        mvc.perform(completeRequest(encounterId)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ENCOUNTER_OUTSTANDING"));
        mvc.perform(cashRequest(invoiceId, cashierToken(), prefix + "paid", "{\"amount\":500000}" )).andExpect(status().isOk());
        jdbc.update("UPDATE dbo.PaymentAllocation SET amount=200000 WHERE invoice_line_id IN (SELECT id FROM dbo.InvoiceLine WHERE invoice_id=?)", invoiceId);
        mvc.perform(completeRequest(encounterId)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ENCOUNTER_OUTSTANDING"));
        jdbc.update("UPDATE dbo.PaymentAllocation SET amount=500000 WHERE invoice_line_id IN (SELECT id FROM dbo.InvoiceLine WHERE invoice_id=?)", invoiceId);
        var draft = prescriptionCreate(encounterId, prefix + "draft");
        mvc.perform(completeRequest(encounterId)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRAFT_PRESCRIPTION_EXISTS"));
        mvc.perform(delete(prescriptionPath(encounterId) + "/" + draft.get("id").asLong())
                .header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "discard")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("version", draft.get("version").asText()))))
                .andExpect(status().isOk());
        jdbc.update("INSERT dbo.ClinicalOrder(code,encounter_id,service_id,performing_department_id,ordered_by,indication,status) VALUES (?,?,?,?,?,N'Fixture CLS','PENDING_PAYMENT')",
                prefix + "CLS", encounterId, serviceId, departmentId, accountIdForStaff(doctorOneId));
        mvc.perform(completeRequest(encounterId)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLINICAL_RESULTS_NOT_REVIEWED"));
        assertEquals("IN_PROGRESS", jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounterId));
        jdbc.update("DELETE dbo.ClinicalOrder WHERE encounter_id=?", encounterId);
        mvc.perform(completeRequest(encounterId)).andExpect(status().isOk());
    }

    @Test
    void completionChecksOwnershipInputStateAndRoleOnEveryRetry() throws Exception {
        long encounterId = bookEncounterForStart("plannedcomplete");
        String path = "/api/doctor/encounters/" + encounterId + "/complete";
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"completionConfirmed\":true}")).andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", "Bearer " + patientOneToken).contentType(MediaType.APPLICATION_JSON).content("{\"completionConfirmed\":true}")).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorTwoToken).contentType(MediaType.APPLICATION_JSON).content("{\"completionConfirmed\":true}")).andExpect(status().isNotFound());
        mvc.perform(completeRequest(encounterId)).andExpect(status().isConflict());
        for (String body : java.util.List.of("{}", "{\"completionConfirmed\":false}", "{\"completionConfirmed\":true,\"status\":\"COMPLETED\"}"))
            mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        mvc.perform(completeRequest(Long.MAX_VALUE)).andExpect(status().isNotFound());
        jdbc.update("DELETE dbo.AccountRole WHERE account_id=?", accountIdForStaff(doctorOneId));
        mvc.perform(completeRequest(encounterId)).andExpect(status().isForbidden());
    }

    @Test
    void completionRollsBackBothStatesAndEventsWhenAuditFails() throws Exception {
        long encounterId = completionReady();
        doThrow(new IllegalStateException("P23 audit failure")).when(encounterRepository).auditCompletion(anyLong(), anyLong());
        assertThrows(Exception.class, () -> mvc.perform(completeRequest(encounterId)));
        assertEquals("IN_PROGRESS", jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounterId));
        assertEquals("BOOKED", jdbc.queryForObject("SELECT a.status FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?", String.class, encounterId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='COMPLETED'", Integer.class, encounterId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AppointmentEvent WHERE appointment_id=(SELECT appointment_id FROM dbo.Encounter WHERE id=?) AND event_type='COMPLETED'", Integer.class, encounterId));
        reset(encounterRepository);
        mvc.perform(completeRequest(encounterId)).andExpect(status().isOk());
    }

    @Test
    void completionRequiresIssuedExaminationAndAllowsIssuedPrescription() throws Exception {
        long encounterId = startedEncounter("nofee");
        completionDiagnosis(encounterId);
        mvc.perform(completeRequest(encounterId)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ENCOUNTER_OUTSTANDING"));
        String invoices = "/api/doctor/encounters/" + encounterId + "/invoices";
        var draft = json.readTree(mvc.perform(post(invoices).header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + "fee")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mvc.perform(completeRequest(encounterId)).andExpect(status().isConflict());
        mvc.perform(post(invoices + "/" + draft.get("id").asLong() + "/issue").header("Authorization", "Bearer " + doctorToken)
                .header("Idempotency-Key", prefix + "feeissue").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("version", draft.get("version").asText())))).andExpect(status().isOk());
        mvc.perform(cashRequest(draft.get("id").asLong(), cashierToken(), prefix + "paid", "{\"amount\":500000}")).andExpect(status().isOk());
        var rx = prescriptionCreate(encounterId, prefix + "rx");
        mvc.perform(post(prescriptionPath(encounterId) + "/" + rx.get("id").asLong() + "/issue")
                .header("Authorization", "Bearer " + doctorToken).header("Idempotency-Key", prefix + "rxissue")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("version", rx.get("version").asText()))))
                .andExpect(status().isOk());
        mvc.perform(completeRequest(encounterId)).andExpect(status().isOk());
        mvc.perform(post("/api/doctor/encounters/" + encounterId + "/complete")
                .header("Authorization", "Bearer " + doctorTwoToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"completionConfirmed\":true}")).andExpect(status().isNotFound());
        jdbc.update("UPDATE dbo.Account SET status='LOCKED' WHERE id=?", accountIdForStaff(doctorOneId));
        mvc.perform(completeRequest(encounterId)).andExpect(status().isUnauthorized());
    }

    @Test
    void completionConcurrentRetryUsesIndependentSqlSessions() throws Exception {
        long encounterId = completionReady();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        var sessions = java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        org.mockito.Mockito.doAnswer(invocation -> {
            sessions.add(jdbc.queryForObject("SELECT @@SPID", Integer.class));
            ready.countDown();
            if (!go.await(15, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("P23 barrier timeout");
            return invocation.callRealMethod();
        }).when(encounterRepository).appointmentId(encounterId);
        try {
            var first = pool.submit(() -> mvc.perform(completeRequest(encounterId)).andReturn());
            var second = pool.submit(() -> mvc.perform(completeRequest(encounterId)).andReturn());
            assertTrue(ready.await(15, java.util.concurrent.TimeUnit.SECONDS));
            go.countDown();
            var a = first.get(30, java.util.concurrent.TimeUnit.SECONDS).getResponse();
            var b = second.get(30, java.util.concurrent.TimeUnit.SECONDS).getResponse();
            assertEquals(200, a.getStatus());
            assertEquals(200, b.getStatus());
            assertEquals(2, sessions.size());
            assertTrue(json.readTree(a.getContentAsString()).get("replayed").asBoolean()
                    != json.readTree(b.getContentAsString()).get("replayed").asBoolean());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='COMPLETED'", Integer.class, encounterId));
        } finally {
            go.countDown();
            pool.shutdownNow();
            reset(encounterRepository);
        }
    }

    private long clinicalOrderService() {
        labDepartmentId=jdbc.queryForObject("INSERT dbo.Department(code,name,department_type,is_active) OUTPUT INSERTED.id VALUES (?,N'Khoa giả P24','LAB',1)",Long.class,prefix+"LABDEP");
        long service=jdbc.queryForObject("INSERT dbo.Service(code,name,service_type,result_type,is_active) OUTPUT INSERTED.id VALUES (?,N'CLS giả P24','CLS','LAB',1)",Long.class,prefix+"CLS");
        long room=jdbc.queryForObject("INSERT dbo.Room(code,name,room_type,department_id,is_active) OUTPUT INSERTED.id VALUES (?,N'Phòng giả P24','LAB',?,1)",Long.class,prefix+"LAB",labDepartmentId);
        jdbc.update("INSERT dbo.RoomService(room_id,service_id,is_active) VALUES (?,?,1)",room,service);
        jdbc.update("INSERT dbo.ServicePrice(service_id,amount,valid_from,created_by) VALUES (?,150000,DATEADD(DAY,-1,SYSUTCDATETIME()),?)",service,accountIdForStaff(doctorOneId));
        return service;
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder orderRequest(long encounter,long service,String key) {
        return post("/api/doctor/encounters/"+encounter+"/clinical-orders")
                .header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"serviceId\":"+service+",\"performingDepartmentId\":"+labDepartmentId+",\"indication\":\"Kiểm tra giả P24\"}");
    }

    @Test
    void clinicalOrderCreatesAtomicDraftSnapshotsAndReplays() throws Exception {
        long encounter=startedEncounter("cls-create");
        long service=clinicalOrderService();
        var first=json.readTree(mvc.perform(orderRequest(encounter,service,prefix+"order")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_PAYMENT")).andReturn().getResponse().getContentAsString());
        long invoice=first.get("invoiceId").asLong();
        assertEquals(new BigDecimal("650000"),jdbc.queryForObject("SELECT total_amount FROM dbo.Invoice WHERE id=?",BigDecimal.class,invoice));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine WHERE invoice_id=?",Integer.class,invoice));
        jdbc.update("UPDATE dbo.Service SET name=N'Tên mới' WHERE id=?",service);
        jdbc.update("UPDATE dbo.ServicePrice SET amount=300000 WHERE service_id=?",service);
        mvc.perform(orderRequest(encounter,service,prefix+"order")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(first.get("id").asLong())).andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.amount").value(150000)).andExpect(jsonPath("$.serviceName").value("CLS giả P24"));
        mvc.perform(orderRequest(encounter,service,prefix+"order2")).andExpect(status().isOk()).andExpect(jsonPath("$.invoiceId").value(invoice));
        mvc.perform(orderRequest(encounter,service,prefix+"order").content("{\"serviceId\":"+service+",\"performingDepartmentId\":"+labDepartmentId+",\"indication\":\"Nội dung khác\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine WHERE invoice_id=? AND line_type='EXAMINATION'",Integer.class,invoice));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=? AND (fully_paid_at IS NOT NULL OR expires_at IS NOT NULL)",Integer.class,encounter));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id IN (SELECT id FROM dbo.ClinicalOrder WHERE encounter_id=?)",Integer.class,encounter));
    }

    @Test
    void clinicalOrderCreatesSupplementWithoutChangingIssuedInvoice() throws Exception {
        long invoice=cashInvoice(true);
        long encounter=jdbc.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,invoice);
        long service=clinicalOrderService();
        mvc.perform(orderRequest(encounter,service,prefix+"supplement")).andExpect(status().isOk());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=?",Integer.class,encounter));
        assertEquals(new BigDecimal("500000"),jdbc.queryForObject("SELECT total_amount FROM dbo.Invoice WHERE id=? AND status='ISSUED'",BigDecimal.class,invoice));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine WHERE invoice_id=?",Integer.class,invoice));
        assertEquals(new BigDecimal("150000"),jdbc.queryForObject("SELECT total_amount FROM dbo.Invoice WHERE encounter_id=? AND status='DRAFT'",BigDecimal.class,encounter));
    }

    @Test
    void clinicalOrderChecksInputOwnershipStatePriceAndRoom() throws Exception {
        long encounter=startedEncounter("cls-invalid");
        long service=clinicalOrderService();
        mvc.perform(orderRequest(encounter,service,prefix+"bad").with(request -> {
            request.removeHeader("Authorization");
            request.addHeader("Authorization","Bearer "+doctorTwoToken);
            return request;
        }))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/doctor/encounters/"+encounter+"/clinical-orders").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/doctor/encounters/"+encounter+"/clinical-orders").header("Authorization","Bearer "+patientOneToken).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(orderRequest(encounter,service,prefix+"bad").content("{}" )).andExpect(status().isBadRequest());
        mvc.perform(orderRequest(encounter,service,prefix+"bad").content("{\"serviceId\":"+service+",\"performingDepartmentId\":"+labDepartmentId+",\"requestedRoomId\":999999,\"indication\":\"test\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLINICAL_ROOM_UNSUPPORTED"));
        jdbc.update("UPDATE dbo.RoomService SET is_active=0 WHERE service_id=?",service);
        mvc.perform(orderRequest(encounter,service,prefix+"bad")).andExpect(status().isConflict());
        jdbc.update("UPDATE dbo.RoomService SET is_active=1 WHERE service_id=?",service);
        jdbc.update("UPDATE dbo.ServicePrice SET valid_from=DATEADD(DAY,1,SYSUTCDATETIME()) WHERE service_id=?",service);
        mvc.perform(orderRequest(encounter,service,prefix+"bad")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLINICAL_PRICE_UNAVAILABLE"));
        jdbc.update("UPDATE dbo.Encounter SET status='COMPLETED',completed_at=SYSUTCDATETIME() WHERE id=?",encounter);
        mvc.perform(orderRequest(encounter,service,prefix+"bad")).andExpect(status().isConflict());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=?",Integer.class,encounter));
    }

    @Test
    void clinicalOrderAllowsOmittedNullEmptyReasonAndReplaysCanonicalPayload() throws Exception {
        long encounter = startedEncounter("cls-optional");
        long service = clinicalOrderService();
        String base = "{\"serviceId\":" + service + ",\"performingDepartmentId\":" + labDepartmentId;
        String key = prefix + "optional";
        String[] reasons = { "", ",\"indication\":null", ",\"indication\":\"\"", ",\"indication\":\"   \"" };
        for (int i = 0; i < reasons.length; i++) {
            mvc.perform(orderRequest(encounter, service, key).content(base + reasons[i] + "}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(i > 0));
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=? AND indication=N''", Integer.class, encounter));
        mvc.perform(orderRequest(encounter, service, prefix + "too-long")
                .content(base + ",\"indication\":\"" + "a".repeat(2001) + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void clinicalOrderRollsBackOrderLineInvoiceAndReceiptWhenAuditFails() throws Exception {
        long encounter=startedEncounter("cls-rollback");
        long service=clinicalOrderService();
        org.mockito.Mockito.doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("P24 injected failure after event/audit");
        }).when(orderRepository).event(anyLong(),anyLong());
        assertThrows(jakarta.servlet.ServletException.class, () -> mvc.perform(orderRequest(encounter,service,prefix+"rollback")));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=?",Integer.class,encounter));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=?",Integer.class,encounter));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,prefix+"rollback"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='ClinicalOrder' AND actor_id=?",Integer.class,accountIdForStaff(doctorOneId)));
        reset(orderRepository);
        reset(labRepository);
        mvc.perform(orderRequest(encounter,service,prefix+"rollback")).andExpect(status().isOk());
        doThrow(new IllegalStateException("P24 existing draft failure")).when(orderRepository).event(anyLong(),anyLong());
        assertThrows(jakarta.servlet.ServletException.class, () -> mvc.perform(orderRequest(encounter,service,prefix+"rollback2")));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=?",Integer.class,encounter));
        assertEquals(new BigDecimal("650000"),jdbc.queryForObject("SELECT total_amount FROM dbo.Invoice WHERE encounter_id=?",BigDecimal.class,encounter));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?",Integer.class,encounter));
    }

    @Test
    void clinicalOrderConcurrentRetryUsesTwoSqlSessions() throws Exception {
        clinicalOrderRace(false);
    }

    @Test
    void clinicalOrderConcurrentDifferentKeysShareOneDraftAndOneExaminationFee() throws Exception {
        clinicalOrderRace(true);
    }

    private void clinicalOrderRace(boolean differentKeys) throws Exception {
        long encounter=startedEncounter("cls-race");
        long service=clinicalOrderService();
        ExecutorService pool=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2);
        CountDownLatch go=new CountDownLatch(1);
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        org.mockito.Mockito.doAnswer(invocation -> {
            sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class));
            ready.countDown();
            if (!go.await(15,java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("P24 barrier timeout");
            return invocation.callRealMethod();
        }).when(encounterRepository).appointmentId(encounter);
        try {
            var first=pool.submit(() -> mvc.perform(orderRequest(encounter,service,prefix+"race")).andReturn());
            var second=pool.submit(() -> mvc.perform(orderRequest(encounter,service,prefix+(differentKeys ? "race2" : "race"))).andReturn());
            assertTrue(ready.await(15,java.util.concurrent.TimeUnit.SECONDS));
            go.countDown();
            assertEquals(200,first.get(30,java.util.concurrent.TimeUnit.SECONDS).getResponse().getStatus());
            assertEquals(200,second.get(30,java.util.concurrent.TimeUnit.SECONDS).getResponse().getStatus());
            assertEquals(2,sessions.size());
            assertEquals(differentKeys ? 2 : 1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=?",Integer.class,encounter));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=?",Integer.class,encounter));
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=? AND l.line_type='EXAMINATION'",Integer.class,encounter));
            assertEquals(new BigDecimal(differentKeys ? "800000" : "650000"),jdbc.queryForObject("SELECT total_amount FROM dbo.Invoice WHERE encounter_id=?",BigDecimal.class,encounter));
        } finally { go.countDown(); pool.shutdownNow(); reset(encounterRepository); }
    }

    private tools.jackson.databind.JsonNode clsDraft(long encounter,long service,String suffix) throws Exception {
        return json.readTree(mvc.perform(orderRequest(encounter,service,prefix+suffix)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder clsIssue(
            long encounter,long invoice,String version,String key) throws Exception {
        return post("/api/doctor/encounters/"+encounter+"/invoices/"+invoice+"/issue")
                .header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",key)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("version",version)));
    }

    @Test
    void clsInvoiceIssuesMixedLinesWithoutRepricingAndReplays() throws Exception {
        long encounter=startedEncounter("cls-issue");
        long service=clinicalOrderService();
        long invoice=clsDraft(encounter,service,"first").get("invoiceId").asLong();
        jdbc.update("UPDATE dbo.ServicePrice SET amount=300000 WHERE service_id=?",service);
        clsDraft(encounter,service,"second");
        var draft=invoiceRepository.detail(encounter,invoice,false);
        jdbc.update("UPDATE dbo.ServicePrice SET valid_to=DATEADD(SECOND,-1,SYSUTCDATETIME()) WHERE service_id=?",service);
        jdbc.update("UPDATE dbo.Service SET name=N'Tên danh mục thay đổi' WHERE id=?",service);
        mvc.perform(clsIssue(encounter,invoice,draft.version(),prefix+"issue"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.totalAmount").value(950000)).andExpect(jsonPath("$.lines.length()").value(3))
                .andExpect(jsonPath("$.lines[1].serviceName").value("CLS giả P24"))
                .andExpect(jsonPath("$.lines[1].unitPrice").value(150000)).andExpect(jsonPath("$.lines[2].unitPrice").value(300000));
        var issued=invoiceRepository.detail(encounter,invoice,false);
        jdbc.update("UPDATE dbo.Patient SET full_name=N'Tên sau phát hành' WHERE id=?",patientOneId);
        mvc.perform(clsIssue(encounter,invoice,draft.version(),prefix+"issue"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.patientName").value(issued.patientName()));
        mvc.perform(clsIssue(encounter,invoice,issued.version(),prefix+"issue"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        mvc.perform(clsIssue(encounter,invoice,issued.version(),prefix+"new-issue"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_NOT_DRAFT"));
        assertEquals(issued,invoiceRepository.detail(encounter,invoice,false));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='Invoice' AND entity_id=? AND action='INVOICE_ISSUED'",Integer.class,invoice));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=? AND status='PENDING_PAYMENT' AND fully_paid_at IS NULL AND validity_days IS NULL AND expires_at IS NULL",Integer.class,encounter));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
    }

    @Test
    void clsInvoiceIssuesSupplementAndPreservesPaidOriginal() throws Exception {
        long original=cashInvoice(true);
        long encounter=jdbc.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,original);
        mvc.perform(cashRequest(original,cashierToken(),prefix+"paid","{\"amount\":500000}")).andExpect(status().isOk());
        var before=invoiceRepository.detail(encounter,original,false);
        long service=clinicalOrderService();
        long invoice=clsDraft(encounter,service,"supplement").get("invoiceId").asLong();
        var draft=invoiceRepository.detail(encounter,invoice,false);
        mvc.perform(clsIssue(encounter,invoice,draft.version(),prefix+"issue"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ISSUED"))
                .andExpect(jsonPath("$.lines.length()").value(1)).andExpect(jsonPath("$.lines[0].lineType").value("CLS"))
                .andExpect(jsonPath("$.totalAmount").value(150000));
        assertEquals(before,invoiceRepository.detail(encounter,original,false));
        assertEquals(new BigDecimal("500000"),jdbc.queryForObject("SELECT SUM(amount) FROM dbo.Payment WHERE invoice_id=?",BigDecimal.class,original));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=? AND l.line_type='EXAMINATION'",Integer.class,encounter));
        mvc.perform(cashRequest(invoice,doctorTwoToken,prefix+"not-yet","{\"amount\":150000}"))
                .andExpect(status().isOk());
    }

    @Test
    void clsInvoiceRejectsInvalidTotalsSnapshotsAndOrderReferences() throws Exception {
        long encounter=startedEncounter("cls-invalid-issue");
        long service=clinicalOrderService();
        var order=clsDraft(encounter,service,"order");
        long invoice=order.get("invoiceId").asLong();
        long id=order.get("id").asLong();
        long line=order.get("invoiceLineId").asLong();
        String version=invoiceRepository.detail(encounter,invoice,false).version();
        jdbc.update("UPDATE dbo.Invoice SET total_amount=1 WHERE id=?",invoice);
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"invalid")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_INVALID"));
        jdbc.update("UPDATE dbo.Invoice SET total_amount=650000 WHERE id=?",invoice);
        jdbc.update("UPDATE dbo.InvoiceLine SET service_name=N' ' WHERE id=?",line);
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"invalid")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_INVALID"));
        jdbc.update("UPDATE dbo.InvoiceLine SET service_name=N'CLS giả P24' WHERE id=?",line);
        long other=startedEncounter("cls-other-issue");
        jdbc.update("UPDATE dbo.ClinicalOrder SET encounter_id=? WHERE id=?",other,id);
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"invalid")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_INVALID"));
        jdbc.update("UPDATE dbo.ClinicalOrder SET encounter_id=?,service_id=? WHERE id=?",encounter,serviceId,id);
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"invalid")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_INVALID"));
        jdbc.update("UPDATE dbo.ClinicalOrder SET service_id=?,status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancel_reason='CLINICAL_DECISION' WHERE id=?",service,id);
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"invalid")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_INVALID"));
        jdbc.update("UPDATE dbo.ClinicalOrder SET status='PENDING_PAYMENT',cancelled_at=NULL,cancel_reason=NULL WHERE id=?",id);
        long examPrice=jdbc.queryForObject("SELECT price_id FROM dbo.InvoiceLine WHERE invoice_id=? AND line_type='EXAMINATION'",Long.class,invoice);
        jdbc.update("UPDATE dbo.InvoiceLine SET price_id=? WHERE id=?",examPrice,line);
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"invalid")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_INVALID"));
        jdbc.update("UPDATE dbo.InvoiceLine SET price_id=? WHERE id=?",order.get("priceId").asLong(),line);
        version=invoiceRepository.detail(encounter,invoice,false).version();
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"invalid")).andExpect(status().isOk());
    }

    @Test
    void clsInvoiceChecksOwnershipInputStaleVersionAndRevokedRole() throws Exception {
        long encounter=startedEncounter("cls-issue-auth");
        long service=clinicalOrderService();
        long invoice=clsDraft(encounter,service,"first").get("invoiceId").asLong();
        String oldVersion=invoiceRepository.detail(encounter,invoice,false).version();
        clsDraft(encounter,service,"second");
        String version=invoiceRepository.detail(encounter,invoice,false).version();
        mvc.perform(clsIssue(encounter,invoice,oldVersion,prefix+"stale")).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVOICE_CHANGED"));
        for(String token:java.util.List.of(doctorTwoToken,patientOneToken)) {
            mvc.perform(clsIssue(encounter,invoice,version,prefix+"auth").with(request -> {
                request.removeHeader("Authorization"); request.addHeader("Authorization","Bearer "+token); return request;
            })).andExpect(token.equals(doctorTwoToken) ? status().isNotFound() : status().isForbidden());
        }
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"auth").with(request -> {request.removeHeader("Authorization"); return request;}))
                .andExpect(status().isUnauthorized());
        mvc.perform(clsIssue(encounter,invoice,"bad",prefix+"auth")).andExpect(status().isBadRequest());
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"auth").content("{\"version\":\""+version+"\",\"amount\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"auth")).andExpect(status().isOk());
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id=? AND role_id=(SELECT id FROM dbo.Role WHERE code='DOCTOR')",accountIdForStaff(doctorOneId));
        mvc.perform(clsIssue(encounter,invoice,version,prefix+"auth")).andExpect(status().isForbidden());
    }

    @Test
    void clsInvoiceRollsBackPublicationSnapshotsAuditAndReceipt() throws Exception {
        long encounter=startedEncounter("cls-issue-rollback");
        long service=clinicalOrderService();
        long invoice=clsDraft(encounter,service,"order").get("invoiceId").asLong();
        var draft=invoiceRepository.detail(encounter,invoice,false);
        jdbc.update("UPDATE dbo.Patient SET full_name=N'Tên mới trước phát hành' WHERE id=?",patientOneId);
        org.mockito.Mockito.doAnswer(call -> { call.callRealMethod(); throw new IllegalStateException("P24.b audit failure"); })
                .when(invoiceRepository).audit(anyLong(),anyLong(),org.mockito.ArgumentMatchers.eq("INVOICE_ISSUED"));
        assertThrows(jakarta.servlet.ServletException.class,() -> mvc.perform(clsIssue(encounter,invoice,draft.version(),prefix+"issue")));
        assertEquals(draft,invoiceRepository.detail(encounter,invoice,false));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,prefix+"issue"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_id=? AND entity_type='Invoice' AND action='INVOICE_ISSUED'",Integer.class,invoice));
        reset(invoiceRepository);
        mvc.perform(clsIssue(encounter,invoice,draft.version(),prefix+"issue")).andExpect(status().isOk());
    }

    @Test
    void clsInvoiceConcurrentRetryUsesTwoSqlSessions() throws Exception {
        long encounter=startedEncounter("cls-issue-race");
        long service=clinicalOrderService();
        long invoice=clsDraft(encounter,service,"order").get("invoiceId").asLong();
        String version=invoiceRepository.detail(encounter,invoice,false).version();
        ExecutorService pool=Executors.newFixedThreadPool(2);
        CountDownLatch ready=new CountDownLatch(2);
        CountDownLatch go=new CountDownLatch(1);
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        org.mockito.Mockito.doAnswer(call -> {
            sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class)); ready.countDown();
            if(!go.await(15,java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("P24.b barrier timeout");
            return call.callRealMethod();
        }).when(encounterRepository).appointmentId(encounter);
        try {
            var first=pool.submit(() -> mvc.perform(clsIssue(encounter,invoice,version,prefix+"race")).andReturn());
            var second=pool.submit(() -> mvc.perform(clsIssue(encounter,invoice,version,prefix+"race")).andReturn());
            assertTrue(ready.await(15,java.util.concurrent.TimeUnit.SECONDS)); go.countDown();
            var a=first.get(30,java.util.concurrent.TimeUnit.SECONDS).getResponse();
            var b=second.get(30,java.util.concurrent.TimeUnit.SECONDS).getResponse();
            assertEquals(200,a.getStatus()); assertEquals(200,b.getStatus()); assertEquals(2,sessions.size());
            assertTrue(json.readTree(a.getContentAsString()).get("replayed").asBoolean()!=json.readTree(b.getContentAsString()).get("replayed").asBoolean());
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='Invoice' AND entity_id=? AND action='INVOICE_ISSUED'",Integer.class,invoice));
        } finally {go.countDown(); pool.shutdownNow(); reset(encounterRepository);}
    }

    private long clsCashInvoice() throws Exception {
        long original=cashInvoice(true);
        long encounter=jdbc.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,original);
        long service=clinicalOrderService();
        long invoice=clsDraft(encounter,service,"cash-cls1").get("invoiceId").asLong();
        jdbc.update("UPDATE dbo.ServicePrice SET amount=300000 WHERE service_id=?",service);
        clsDraft(encounter,service,"cash-cls2");
        mvc.perform(clsIssue(encounter,invoice,invoiceRepository.detail(encounter,invoice,false).version(),prefix+"issue-cls"))
                .andExpect(status().isOk());
        return invoice;
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void clsCashFullPaymentAllocatesBothLinesAndSetsDefaultDeadlineOnce() throws Exception {
        jdbc.update("DELETE FROM dbo.SystemSetting WHERE setting_key='CLS_VALIDITY_DAYS'");
        long invoice=clsCashInvoice();
        String token=cashierToken();
        mvc.perform(get("/api/cashier/invoices/"+invoice+"/detail").header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canCollect").value(true));
        mvc.perform(cashRequest(invoice,token,prefix+"short","{\"amount\":300000}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FULL_PAYMENT_REQUIRED"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
        var payment=json.readTree(mvc.perform(cashRequest(invoice,token,prefix+"full","{\"amount\":450000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allocations[0].amount").value(150000))
                .andExpect(jsonPath("$.allocations[1].amount").value(300000)).andReturn().getResponse().getContentAsString());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id JOIN dbo.Payment p ON p.invoice_id=l.invoice_id WHERE l.invoice_id=? AND o.status='READY' AND o.validity_days=10 AND o.fully_paid_at=p.paid_at AND o.expires_at=DATEADD(DAY,10,p.paid_at)",Integer.class,invoice));
        var deadlines=jdbc.queryForList("SELECT o.id,o.fully_paid_at,o.expires_at,o.version FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id WHERE l.invoice_id=? ORDER BY o.id",invoice);
        mvc.perform(cashRequest(invoice,token,prefix+"full","{\"amount\":450000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true)).andExpect(jsonPath("$.id").value(payment.get("id").asLong()));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE to_status='READY' AND order_id IN (SELECT order_id FROM dbo.InvoiceLine WHERE invoice_id=?)",Integer.class,invoice));
        var after=jdbc.queryForList("SELECT o.id,o.fully_paid_at,o.expires_at,o.version FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id WHERE l.invoice_id=? ORDER BY o.id",invoice);
        for(int i=0;i<2;i++) {
            assertEquals(deadlines.get(i).get("expires_at"),after.get(i).get("expires_at"));
            org.junit.jupiter.api.Assertions.assertArrayEquals((byte[])deadlines.get(i).get("version"),(byte[])after.get(i).get("version"));
        }
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id IN (SELECT order_id FROM dbo.InvoiceLine WHERE invoice_id=?)",Integer.class,invoice));
        mvc.perform(get("/api/cashier/invoices/"+invoice+"/detail").header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canCollect").value(false));
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void clsCashConfigurationChangeOnlyAffectsNewlyPaidOrders() throws Exception {
        jdbc.update("DELETE FROM dbo.SystemSetting WHERE setting_key='CLS_VALIDITY_DAYS'");
        long invoice=clsCashInvoice();
        String token=cashierToken();
        mvc.perform(cashRequest(invoice,token,prefix+"ten","{\"amount\":450000}")).andExpect(status().isOk());
        jdbc.update("INSERT dbo.SystemSetting(setting_key,setting_value,changed_by) VALUES ('CLS_VALIDITY_DAYS','7',?)",accountIdForStaff(doctorOneId));
        long encounter=jdbc.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,invoice);
        long service=jdbc.queryForObject("SELECT id FROM dbo.Service WHERE code=?",Long.class,prefix+"CLS");
        var order=clsDraft(encounter,service,"new-seven");
        long next=order.get("invoiceId").asLong();
        mvc.perform(clsIssue(encounter,next,invoiceRepository.detail(encounter,next,false).version(),prefix+"issue-seven")).andExpect(status().isOk());
        mvc.perform(cashRequest(next,token,prefix+"seven","{\"amount\":300000}")).andExpect(status().isOk());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id WHERE l.invoice_id=? AND o.validity_days=10 AND o.expires_at=DATEADD(DAY,10,o.fully_paid_at)",Integer.class,invoice));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE id=? AND validity_days=7 AND expires_at=DATEADD(DAY,7,fully_paid_at)",Integer.class,order.get("id").asLong()));
    }

    @Test
    void clsCashRejectsWrongRoleInvalidOrderAndExpiredRepayment() throws Exception {
        long invoice=clsCashInvoice();
        String token=cashierToken();
        mvc.perform(cashRequest(invoice,null,prefix+"auth","{\"amount\":450000}")).andExpect(status().isUnauthorized());
        mvc.perform(cashRequest(invoice,doctorToken,prefix+"auth","{\"amount\":450000}")).andExpect(status().isForbidden());
        mvc.perform(cashRequest(invoice,token,prefix+"over","{\"amount\":450001}")).andExpect(status().isConflict());
        long order=jdbc.queryForObject("SELECT TOP 1 order_id FROM dbo.InvoiceLine WHERE invoice_id=? ORDER BY line_no",Long.class,invoice);
        jdbc.update("UPDATE dbo.ClinicalOrder SET status='READY',fully_paid_at=DATEADD(DAY,-20,SYSUTCDATETIME()),validity_days=10,expires_at=DATEADD(DAY,-10,SYSUTCDATETIME()) WHERE id=?",order);
        mvc.perform(cashRequest(invoice,token,prefix+"expired","{\"amount\":450000}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLINICAL_ORDER_NOT_PAYABLE"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
        jdbc.update("UPDATE dbo.ClinicalOrder SET status='PENDING_PAYMENT',fully_paid_at=NULL,validity_days=NULL,expires_at=NULL WHERE id=?",order);
        mvc.perform(cashRequest(invoice,token,prefix+"paid","{\"amount\":450000}")).andExpect(status().isOk());
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id=? AND role_id=(SELECT id FROM dbo.Role WHERE code='CASHIER')",accountIdForStaff(doctorTwoId));
        mvc.perform(cashRequest(invoice,token,prefix+"paid","{\"amount\":450000}")).andExpect(status().isForbidden());
    }

    @Test
    void clsCashRollbackIncludesPaymentAllocationOrdersEventsAndAudit() throws Exception {
        long invoice=clsCashInvoice();
        String token=cashierToken();
        org.mockito.Mockito.doAnswer(call->{call.callRealMethod();throw new IllegalStateException("P24.c failure after READY");})
                .when(cashPaymentRepository).ready(anyLong(),anyLong(),org.mockito.ArgumentMatchers.anyInt());
        assertThrows(jakarta.servlet.ServletException.class,()->mvc.perform(cashRequest(invoice,token,prefix+"rollback","{\"amount\":450000}")));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PaymentAllocation WHERE invoice_line_id IN (SELECT id FROM dbo.InvoiceLine WHERE invoice_id=?)",Integer.class,invoice));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id WHERE l.invoice_id=? AND o.status='PENDING_PAYMENT' AND fully_paid_at IS NULL AND expires_at IS NULL",Integer.class,invoice));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE to_status='READY' AND order_id IN (SELECT order_id FROM dbo.InvoiceLine WHERE invoice_id=?)",Integer.class,invoice));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE action='CLINICAL_ORDER_READY' AND entity_id IN (SELECT order_id FROM dbo.InvoiceLine WHERE invoice_id=?)",Integer.class,invoice));
        reset(cashPaymentRepository);
        mvc.perform(cashRequest(invoice,token,prefix+"rollback","{\"amount\":450000}")).andExpect(status().isOk());
    }

    @Test
    void clsCashConcurrentRetryAndCompetingKeysUseTwoSqlSessions() throws Exception {
        long invoice=clsCashInvoice();
        long encounter=jdbc.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,invoice);
        long service=jdbc.queryForObject("SELECT id FROM dbo.Service WHERE code=?",Long.class,prefix+"CLS");
        long next=clsDraft(encounter,service,"race-next").get("invoiceId").asLong();
        mvc.perform(clsIssue(encounter,next,invoiceRepository.detail(encounter,next,false).version(),prefix+"issue-next")).andExpect(status().isOk());
        String token=cashierToken();
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(call->{sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class));barrier.await(15,java.util.concurrent.TimeUnit.SECONDS);return call.callRealMethod();})
                .when(cashPaymentRepository).lockSource(org.mockito.ArgumentMatchers.any());
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            for(int phase=0;phase<2;phase++) {
                sessions.clear(); final int step=phase;
                var tasks=new java.util.ArrayList<Future<Integer>>();
                for(int i=0;i<2;i++) { final int index=i; tasks.add(pool.submit(()->mvc.perform(cashRequest(step==0?invoice:next,token,
                        prefix+"race"+step+(step==0?"same":index),step==0?"{\"amount\":450000}":"{\"amount\":300000}"))
                        .andReturn().getResponse().getStatus())); }
                var codes=new java.util.ArrayList<>(java.util.List.of(tasks.get(0).get(30,java.util.concurrent.TimeUnit.SECONDS),tasks.get(1).get(30,java.util.concurrent.TimeUnit.SECONDS)));
                codes.sort(Integer::compareTo);
                assertEquals(step==0?java.util.List.of(200,200):java.util.List.of(200,409),codes);
                assertEquals(2,sessions.size());
            }
        } finally {pool.shutdownNow();reset(cashPaymentRepository);}
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id IN (?,?)",Integer.class,invoice,next));
        assertEquals(3,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE to_status='READY' AND order_id IN (SELECT order_id FROM dbo.InvoiceLine WHERE invoice_id IN (?,?))",Integer.class,invoice,next));
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void clsCashRejectsValidityOutsideSqlDateRangeBeforeRecordingMoney() throws Exception {
        long invoice=clsCashInvoice();
        String token=cashierToken();
        jdbc.update("DELETE FROM dbo.SystemSetting WHERE setting_key='CLS_VALIDITY_DAYS'");
        jdbc.update("INSERT dbo.SystemSetting(setting_key,setting_value,changed_by) VALUES ('CLS_VALIDITY_DAYS','2147483647',?)",accountIdForStaff(doctorOneId));
        mvc.perform(cashRequest(invoice,token,prefix+"bad-config","{\"amount\":450000}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("CLS_VALIDITY_INVALID"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?",Integer.class,invoice));
    }

    @Test
    void clsCashSettlesLegacyPartialAllocationsWithoutRenewingPaidOrder() throws Exception {
        long invoice=clsCashInvoice();
        String token=cashierToken();
        var lines=jdbc.queryForList("SELECT id,order_id FROM dbo.InvoiceLine WHERE invoice_id=? ORDER BY line_no",invoice);
        long firstLine=((Number)lines.get(0).get("id")).longValue();
        long secondLine=((Number)lines.get(1).get("id")).longValue();
        long firstOrder=((Number)lines.get(0).get("order_id")).longValue();
        long legacy=cashPaymentRepository.insert(invoice,accountIdForStaff(doctorTwoId),prefix+"legacy",new BigDecimal("200000"));
        cashPaymentRepository.allocate(legacy,firstLine,new BigDecimal("150000"));
        cashPaymentRepository.allocate(legacy,secondLine,new BigDecimal("50000"));
        cashPaymentRepository.ready(firstOrder,legacy,10);
        long encounter=jdbc.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?",Long.class,invoice);
        mvc.perform(get(clsReadPath(encounter)).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].paidAmount").value("50000"))
                .andExpect(jsonPath("$[0].outstandingAmount").value("250000"))
                .andExpect(jsonPath("$[1].paidAmount").value("150000"))
                .andExpect(jsonPath("$[1].outstandingAmount").value("0"));
        byte[] version=jdbc.queryForObject("SELECT version FROM dbo.ClinicalOrder WHERE id=?",byte[].class,firstOrder);
        mvc.perform(cashRequest(invoice,token,prefix+"remainder","{\"amount\":250000}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allocations.length()").value(1))
                .andExpect(jsonPath("$.allocations[0].invoiceLineId").value(secondLine))
                .andExpect(jsonPath("$.allocations[0].amount").value(250000));
        org.junit.jupiter.api.Assertions.assertArrayEquals(version,jdbc.queryForObject("SELECT version FROM dbo.ClinicalOrder WHERE id=?",byte[].class,firstOrder));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE to_status='READY' AND order_id IN (SELECT order_id FROM dbo.InvoiceLine WHERE invoice_id=?)",Integer.class,invoice));
    }

    private String clsReadPath(long encounter) { return "/api/doctor/encounters/"+encounter+"/clinical-orders"; }

    @Test
    void clsReadOptionsOnlyExposeEffectiveServicesAndSupportedActiveRooms() throws Exception {
        long encounter=startedEncounter("cls-options");
        long service=clinicalOrderService();
        String path=clsReadPath(encounter)+"/options";
        mvc.perform(get(path).param("search",prefix).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].serviceId").value(service)).andExpect(jsonPath("$[0].amount").value("150000"))
                .andExpect(jsonPath("$[0].rooms[0].departmentId").value(labDepartmentId));
        mvc.perform(get(path).param("search","%_'[]").header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(path).param("search","x".repeat(101)).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isBadRequest());
        jdbc.update("UPDATE dbo.RoomService SET is_active=0 WHERE service_id=?",service);
        mvc.perform(get(path).param("search",prefix).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        jdbc.update("UPDATE dbo.RoomService SET is_active=1 WHERE service_id=?",service);
        jdbc.update("UPDATE dbo.ServicePrice SET valid_to=DATEADD(SECOND,-1,SYSUTCDATETIME()) WHERE service_id=?",service);
        mvc.perform(get(path).param("search",prefix).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void clsReadListPreservesSnapshotsAndShowsPaymentDeadlineWithoutWriting() throws Exception {
        long encounter=startedEncounter("cls-read");
        String path=clsReadPath(encounter);
        mvc.perform(get(path).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        long service=clinicalOrderService();
        var order=clsDraft(encounter,service,"read-order");
        long invoice=order.get("invoiceId").asLong();
        jdbc.update("UPDATE dbo.Service SET name=N'Tên danh mục mới' WHERE id=?",service);
        jdbc.update("UPDATE dbo.ServicePrice SET amount=999999 WHERE service_id=?",service);
        mvc.perform(get(path).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].serviceName").value("CLS giả P24"))
                .andExpect(jsonPath("$[0].amount").value("150000")).andExpect(jsonPath("$[0].paymentStatus").value("NOT_DUE"))
                .andExpect(jsonPath("$[0].serviceCode").value(prefix+"CLS"))
                .andExpect(jsonPath("$[0].paidAmount").value("0")).andExpect(jsonPath("$[0].outstandingAmount").value("150000"));
        mvc.perform(clsIssue(encounter,invoice,invoiceRepository.detail(encounter,invoice,false).version(),prefix+"read-issue")).andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].paymentStatus").value("UNPAID"));
        mvc.perform(cashRequest(invoice,cashierToken(),prefix+"read-pay","{\"amount\":650000}")).andExpect(status().isOk());
        byte[] version=jdbc.queryForObject("SELECT version FROM dbo.ClinicalOrder WHERE id=?",byte[].class,order.get("id").asLong());
        mvc.perform(get(path).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].paymentStatus").value("PAID")).andExpect(jsonPath("$[0].status").value("READY"))
                .andExpect(jsonPath("$[0].fullyPaidAt").isNotEmpty()).andExpect(jsonPath("$[0].expiresAt").isNotEmpty())
                .andExpect(jsonPath("$[0].paidAmount").value("150000")).andExpect(jsonPath("$[0].outstandingAmount").value("0"));
        org.junit.jupiter.api.Assertions.assertArrayEquals(version,jdbc.queryForObject("SELECT version FROM dbo.ClinicalOrder WHERE id=?",byte[].class,order.get("id").asLong()));
    }

    @Test
    void clsReadChecksRoleOwnerAndRevocationOnBothEndpoints() throws Exception {
        long encounter=startedEncounter("cls-read-auth");
        for(String suffix:java.util.List.of("","/options")) {
            String path=clsReadPath(encounter)+suffix;
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization","Bearer "+patientOneToken)).andExpect(status().isForbidden());
            mvc.perform(get(path).header("Authorization","Bearer "+doctorTwoToken)).andExpect(status().isNotFound());
            mvc.perform(get(clsReadPath(Long.MAX_VALUE)+suffix).header("Authorization","Bearer "+doctorToken)).andExpect(status().isNotFound());
        }
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id=? AND role_id=(SELECT id FROM dbo.Role WHERE code='DOCTOR')",accountIdForStaff(doctorOneId));
        for(String suffix:java.util.List.of("","/options"))
            mvc.perform(get(clsReadPath(encounter)+suffix).header("Authorization","Bearer "+doctorToken)).andExpect(status().isForbidden());
    }

    @Test
    void clsReadIncludesOrdersWithoutInvoiceLinesAsUnknownInsteadOfHidingThem() throws Exception {
        long encounter=startedEncounter("cls-read-missing");
        long service=clinicalOrderService();
        jdbc.update("INSERT dbo.ClinicalOrder(code,encounter_id,service_id,performing_department_id,ordered_by,indication,status) VALUES (?,?,?,?,?,N'Fixture thiếu line','PENDING_PAYMENT')",
                prefix+"missing",encounter,service,labDepartmentId,accountIdForStaff(doctorOneId));
        mvc.perform(get(clsReadPath(encounter)).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].paymentStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$[0].invoiceId").isEmpty()).andExpect(jsonPath("$[0].amount").isEmpty());
    }

    @Test
    void invoicePrintDetailChecksScopeAndPreservesExaminationSnapshot() throws Exception {
        long invoice = cashInvoice(true);
        long encounter = jdbc.queryForObject("SELECT encounter_id FROM dbo.Invoice WHERE id=?", Long.class, invoice);
        String path = "/api/doctor/encounters/" + encounter + "/invoices/" + invoice + "/print-detail";
        byte[] version = jdbc.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?", byte[].class, invoice);
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorTwoToken)).andExpect(status().isNotFound());
        mvc.perform(get(path.replace("/invoices/" + invoice, "/invoices/" + Long.MAX_VALUE))
                .header("Authorization", "Bearer " + doctorToken)).andExpect(status().isNotFound());
        var expected = invoiceRepository.detail(encounter, invoice, false);
        jdbc.update("UPDATE dbo.Patient SET full_name=N'Tên mới sau phát hành',address=N'Địa chỉ mới' WHERE id=?", expected.patientId());
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.invoice.totalAmount").value(500000))
                .andExpect(jsonPath("$.invoice.patientName").value(expected.patientName()))
                .andExpect(jsonPath("$.patientCode").isNotEmpty()).andExpect(jsonPath("$.encounterCode").isNotEmpty())
                .andExpect(jsonPath("$.rooms.length()").value(0));
        org.junit.jupiter.api.Assertions.assertArrayEquals(version, jdbc.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?", byte[].class, invoice));
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id=? AND role_id=(SELECT id FROM dbo.Role WHERE code='DOCTOR')", accountIdForStaff(doctorOneId));
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isForbidden());
    }

    @Test
    void invoicePrintGuidanceTracksEachOrderAndQueueWithoutChangingIssuedSnapshot() throws Exception {
        long encounter = startedEncounter("print-rooms");
        long service = clinicalOrderService();
        var first = clsDraft(encounter, service, "print-first");
        long invoice = first.get("invoiceId").asLong();
        var second = clsDraft(encounter, service, "print-second");
        long preferred = jdbc.queryForObject("SELECT id FROM dbo.Room WHERE code=?", Long.class, prefix + "LAB");
        jdbc.update("UPDATE dbo.ClinicalOrder SET requested_room_id=? WHERE id=?", preferred, first.get("id").asLong());
        mvc.perform(clsIssue(encounter, invoice, invoiceRepository.detail(encounter, invoice, false).version(), prefix + "print-issue"))
                .andExpect(status().isOk());
        String path = "/api/doctor/encounters/" + encounter + "/invoices/" + invoice + "/print-detail";
        var before = invoiceRepository.detail(encounter, invoice, false);
        jdbc.update("UPDATE dbo.Service SET name=N'Tên danh mục mới sau phát hành' WHERE id=?", service);
        jdbc.update("UPDATE dbo.ServicePrice SET amount=999999 WHERE service_id=?", service);
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rooms.length()").value(2))
                .andExpect(jsonPath("$.rooms[0].lineId").value(first.get("invoiceLineId").asLong()))
                .andExpect(jsonPath("$.rooms[0].source").value("PREFERRED"))
                .andExpect(jsonPath("$.rooms[0].roomCode").value(prefix + "LAB"))
                .andExpect(jsonPath("$.invoice.lines[1].serviceName").value("CLS giả P24"))
                .andExpect(jsonPath("$.rooms[1].source").value("UNASSIGNED"));
        mvc.perform(cashRequest(invoice, cashierToken(), prefix + "print-pay", "{\"amount\":800000}"))
                .andExpect(status().isOk());
        long actual = jdbc.queryForObject("INSERT dbo.Room(code,name,room_type,department_id,is_active) OUTPUT INSERTED.id VALUES (?,N'Phòng thực hiện giả','LAB',?,1)", Long.class, prefix + "PRINTROOM", labDepartmentId);
        try {
            jdbc.update("INSERT dbo.RoomService(room_id,service_id,is_active) VALUES (?,?,1)", actual, service);
            // Operational fixture only: P25's write workflow is outside this read/print task.
            jdbc.update("INSERT dbo.ClinicalQueueEntry(order_id,room_id,checked_in_by,checked_in_at,status) VALUES (?,?,?,SYSUTCDATETIME(),'WAITING')",
                    first.get("id").asLong(), actual, accountIdForStaff(doctorOneId));
            mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.rooms[0].source").value("ASSIGNED"))
                    .andExpect(jsonPath("$.rooms[0].roomCode").value(prefix + "PRINTROOM"))
                    .andExpect(jsonPath("$.invoice.lines.length()").value(3))
                    .andExpect(jsonPath("$.invoice.totalAmount").value(800000));
            assertEquals(before, invoiceRepository.detail(encounter, invoice, false));
            mvc.perform(get("/api/doctor/encounters/" + encounter + "/billing-summary").header("Authorization", "Bearer " + doctorToken))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.invoices[0].outstandingAmount").value("0"));
        } finally {
            jdbc.update("DELETE FROM dbo.ClinicalQueueEntry WHERE order_id IN (?,?)", first.get("id").asLong(), second.get("id").asLong());
            jdbc.update("DELETE FROM dbo.RoomService WHERE room_id=?", actual);
            jdbc.update("DELETE FROM dbo.Room WHERE id=?", actual);
        }
    }

    private long startedEncounter(String suffix) throws Exception {
        long id = bookEncounterForStart(suffix);
        mvc.perform(startRequest(id).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk());
        return id;
    }

    @Test
    void usesCatalogForMultipleAllergiesAndRequiresNoteForUnlistedSubstance() throws Exception {
        long encounterId = bookEncounterForStart("allergen-catalog");
        String path = "/api/doctor/encounters/" + encounterId + "/allergies";
        long first = jdbc.queryForObject("INSERT INTO dbo.Allergen (code, name, is_active) OUTPUT INSERTED.id VALUES (?, ?, 1)", Long.class, prefix + "ALG1", prefix + " Test allergen one");
        long second = jdbc.queryForObject("INSERT INTO dbo.Allergen (code, name, is_active) OUTPUT INSERTED.id VALUES (?, ?, 1)", Long.class, prefix + "ALG2", prefix + " Test allergen two");
        for (long id : java.util.List.of(first, second)) {
            mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(java.util.Map.of("allergenId", id, "severity", "MILD", "isActive", true))))
                    .andExpect(status().isOk());
        }
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("allergenId", first, "severity", "SEVERE", "isActive", true))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PATIENT_ALLERGEN_EXISTS"));
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"severity\":\"UNKNOWN\",\"isActive\":true}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ALLERGEN_NOTE_REQUIRED"));
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"otherNote\":\"P18 unlisted substance\",\"severity\":\"UNKNOWN\",\"isActive\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allergies.length()").value(3));
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("allergenId", second, "otherNote", "P18 mixed source", "severity", "MILD", "isActive", true))))
                .andExpect(status().isBadRequest());
        String started = mvc.perform(startRequest(encounterId).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(json.readTree(started).get("allergyText").asText().contains(prefix + "ALG1"));
        jdbc.update("UPDATE dbo.Allergen SET name = ?, is_active = 0 WHERE id = ?", prefix + " Renamed catalog entry", first);
        mvc.perform(startRequest(encounterId).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allergyText").value(json.readTree(started).get("allergyText").asText()));
        long inactive = jdbc.queryForObject("INSERT INTO dbo.Allergen (code, name, is_active) OUTPUT INSERTED.id VALUES (?, ?, 0)", Long.class, prefix + "ALG3", prefix + " Inactive test allergen");
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("allergenId", inactive, "severity", "MILD", "isActive", true))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void managesUniqueAllergenCodesAndNamesWithPermissionAndVersionChecks() throws Exception {
        String path = "/api/admin/allergens";
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isForbidden());
        grantRole(accountIdForStaff(doctorOneId), "SYSTEM_ADMIN");
        String code = prefix + "CAT";
        String name = prefix + " Controlled test substance";
        String response = mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("code", code, "name", name, "isActive", true))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var saved = java.util.stream.StreamSupport.stream(json.readTree(response).spliterator(), false)
                .filter(item -> code.equals(item.get("code").asText())).findFirst().orElseThrow();
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(java.util.Map.of("code", prefix + "OTHER", "name", name.toLowerCase(), "isActive", true))))
                .andExpect(status().isConflict());
        String update = json.writeValueAsString(java.util.Map.of("code", code, "name", name, "isActive", false, "version", saved.get("version").asText()));
        mvc.perform(put(path + "/" + saved.get("id").asLong()).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isOk());
        mvc.perform(put(path + "/" + saved.get("id").asLong()).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isConflict());
        mvc.perform(post(path).header("Authorization", "Bearer " + patientOneToken)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    }

    @Test
    void paginatesAndFiltersEncounterWorklistOnServerWithoutLeakingOtherDoctors() throws Exception {
        jdbc.update("UPDATE dbo.WorkAssignment SET capacity = 20 WHERE id = ?", assignmentOneId);
        for (int i = 0; i < 12; i++) {
            String suffix = "PAGE" + i;
            insertExistingAppointment(assignmentOneId, doctorOneId, patientOneId, suffix);
            jdbc.update("""
                    INSERT INTO dbo.Encounter (code, appointment_id, status)
                    SELECT ?, id, ? FROM dbo.Appointment WHERE code = ?
                    """, prefix + "ENC" + i, i % 2 == 0 ? "PLANNED" : "IN_PROGRESS", prefix + suffix);
        }
        insertExistingAppointment(assignmentTwoId, doctorTwoId, patientTwoId, "OTHERDOC");
        jdbc.update("INSERT INTO dbo.Encounter (code, appointment_id, status) SELECT ?, id, 'PLANNED' FROM dbo.Appointment WHERE code = ?",
                prefix + "OTHERENC", prefix + "OTHERDOC");
        String path = "/api/doctor/encounters?date=" + workDate;
        String first = mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(12))
                .andExpect(jsonPath("$.items.length()").value(10)).andExpect(jsonPath("$.totalPages").value(2))
                .andReturn().getResponse().getContentAsString();
        String second = mvc.perform(get(path + "&page=2").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.page").value(2)).andReturn().getResponse().getContentAsString();
        var firstIds = new java.util.HashSet<Long>();
        for (var item : json.readTree(first).get("items")) firstIds.add(item.get("encounterId").asLong());
        for (var item : json.readTree(second).get("items")) assertFalse(firstIds.contains(item.get("encounterId").asLong()));
        mvc.perform(get(path + "&page=99").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(2));
        mvc.perform(get(path + "&status=IN_PROGRESS&pageSize=20").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.items.length()").value(6)).andExpect(jsonPath("$.items[0].status").value("IN_PROGRESS"));
        mvc.perform(get("/api/doctor/encounters?date=" + workDate.plusDays(1)).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0)).andExpect(jsonPath("$.page").value(1));
    }

    @Test
    void searchesEncounterWorklistByVietnameseNameAndIdentifiersWithLiteralWildcards() throws Exception {
        long encounterId = bookEncounterForStart("search");
        jdbc.update("UPDATE dbo.Patient SET full_name = N'Đặng Thị Ánh' WHERE id = ?", patientOneId);
        String path = "/api/doctor/encounters";
        for (String term : java.util.List.of("anh DANG", "Đặng Ánh", prefix + "PATOne",
                jdbc.queryForObject("SELECT code FROM dbo.Encounter WHERE id = ?", String.class, encounterId),
                jdbc.queryForObject("SELECT a.code FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id = a.id WHERE e.id = ?", String.class, encounterId))) {
            mvc.perform(get(path).param("date", workDate.toString()).param("search", term)
                    .header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.items[0].encounterId").value(encounterId));
        }
        for (String term : java.util.List.of("%", "_", "[", "' OR 1=1--")) {
            mvc.perform(get(path).param("date", workDate.toString()).param("search", term)
                    .header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(0));
        }
        mvc.perform(get(path).param("date", workDate.toString()).param("search", "anh")
                .param("status", "COMPLETED").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void validatesWorklistPagingStatusAndSearchParameters() throws Exception {
        String path = "/api/doctor/encounters?date=" + workDate;
        for (String query : java.util.List.of("&page=0", "&page=-1", "&pageSize=500", "&status=CHECKED_IN", "&search=" + "a".repeat(101))) {
            mvc.perform(get(path + query).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isBadRequest());
        }
        mvc.perform(get(path).header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
    }

    @Test
    void managesHistoryAndAllergyThroughEncounterAndKeepsStartedSnapshotImmutable() throws Exception {
        long encounterId = bookEncounterForStart("history-ui");
        String base = "/api/doctor/encounters/" + encounterId;
        mvc.perform(get("/api/doctor/encounters?date=" + workDate).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].encounterId").value(encounterId));
        mvc.perform(get("/api/doctor/encounters?date=" + workDate).header("Authorization", "Bearer " + doctorTwoToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(base).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.editable").value(true)).andExpect(jsonPath("$.snapshot").isEmpty());
        String created = mvc.perform(post(base + "/histories").header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"historyType\":\"FAMILY\",\"description\":\" P18 test history \",\"isActive\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.histories[0].description").value("P18 test history"))
                .andReturn().getResponse().getContentAsString();
        var history = json.readTree(created).get("histories").get(0);
        long historyId = history.get("id").asLong();
        String version = history.get("version").asText();
        String allergyBody = mvc.perform(post(base + "/allergies").header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"otherNote\":\"P18 test allergen\",\"reaction\":\"Test rash\",\"severity\":\"SEVERE\",\"isActive\":true}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var allergy = json.readTree(allergyBody).get("allergies").get(0);
        mvc.perform(startRequest(encounterId).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk());
        String update = json.writeValueAsString(java.util.Map.of("historyType", "PERSONAL", "description", "P18 changed history", "isActive", false, "version", version));
        mvc.perform(put(base + "/histories/" + historyId).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isOk()).andExpect(jsonPath("$.histories[0].isActive").value(false))
                .andExpect(jsonPath("$.snapshot.historyText").value("FAMILY: P18 test history"));
        mvc.perform(put(base + "/histories/" + historyId).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(update)).andExpect(status().isConflict());
        mvc.perform(put(base + "/allergies/" + allergy.get("id").asLong()).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of(
                        "otherNote", "P18 changed allergen", "reaction", "", "severity", "MILD", "isActive", false,
                        "version", allergy.get("version").asText()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allergies[0].isActive").value(false))
                .andExpect(jsonPath("$.snapshot.allergyText").value("P18 test allergen [SEVERE]: Test rash"));
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type = 'Encounter' AND entity_id = ? AND (action LIKE 'PATIENT_HISTORY_%' OR action LIKE 'PATIENT_ALLERGY_%')", Integer.class, encounterId));
    }

    @Test
    void historyEndpointsRejectWrongOwnerRoleForeignPatientRecordsInvalidInputAndClosedEncounter() throws Exception {
        long encounterId = bookEncounterForStart("history-auth");
        String base = "/api/doctor/encounters/" + encounterId;
        String body = "{\"historyType\":\"PERSONAL\",\"description\":\"P18 valid\",\"isActive\":true}";
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(get(base).header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
        mvc.perform(get(base).header("Authorization", "Bearer " + doctorTwoToken)).andExpect(status().isNotFound());
        mvc.perform(post(base + "/histories").header("Authorization", "Bearer " + doctorTwoToken)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(post(base + "/allergies").header("Authorization", "Bearer " + patientOneToken)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mvc.perform(post(base + "/histories").header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"historyType\":\"BAD\",\"description\":\" \",\"isActive\":true}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(base + "/allergies").header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"otherNote\":\"Test\",\"severity\":\"INVALID\",\"isActive\":true}"))
                .andExpect(status().isBadRequest());
        long foreignId = jdbc.queryForObject("""
                INSERT INTO dbo.PatientHistory (patient_id, history_type, description, is_active, recorded_by, recorded_at)
                OUTPUT INSERTED.id VALUES (?, 'PERSONAL', 'P18 foreign patient history', 1, ?, SYSUTCDATETIME())
                """, Long.class, patientTwoId, accountIdForStaff(doctorOneId));
        String foreignVersion = java.util.Base64.getEncoder().encodeToString(jdbc.queryForObject("SELECT version FROM dbo.PatientHistory WHERE id = ?", byte[].class, foreignId));
        mvc.perform(put(base + "/histories/" + foreignId).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of(
                        "historyType", "PERSONAL", "description", "P18 overwrite attempt", "isActive", true, "version", foreignVersion))))
                .andExpect(status().isConflict());
        assertEquals("P18 foreign patient history", jdbc.queryForObject("SELECT description FROM dbo.PatientHistory WHERE id = ?", String.class, foreignId));
        mvc.perform(put(base + "/histories/" + foreignId).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        jdbc.update("UPDATE dbo.Encounter SET status = 'CANCELLED' WHERE id = ?", encounterId);
        mvc.perform(post(base + "/histories").header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mvc.perform(get(base).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.editable").value(false));
    }

    @Test
    void historyMutationAndAuditRollBackTogether() throws Exception {
        long encounterId = bookEncounterForStart("history-rollback");
        doThrow(new IllegalStateException("P18 history audit rollback probe")).when(historyRepository)
                .audit(anyLong(), anyLong(), anyString(), anyLong());
        assertThrows(Exception.class, () -> mvc.perform(post("/api/doctor/encounters/" + encounterId + "/allergies")
                .header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"otherNote\":\"P18 rollback allergen\",\"severity\":\"UNKNOWN\",\"isActive\":true}")));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PatientAllergy WHERE patient_id = ?", Integer.class, patientOneId));
    }

    @Test
    void twoConcurrentHistoryEditsWithSameVersionAllowOnlyOneWriter() throws Exception {
        long encounterId = bookEncounterForStart("history-race");
        String base = "/api/doctor/encounters/" + encounterId + "/histories";
        String created = mvc.perform(post(base).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"historyType\":\"SURGERY\",\"description\":\"P18 initial\",\"isActive\":true}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var item = json.readTree(created).get("histories").get(0);
        String body = json.writeValueAsString(java.util.Map.of("historyType", "SURGERY", "description", "P18 concurrent edit", "isActive", true, "version", item.get("version").asText()));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        java.util.concurrent.Callable<Integer> request = () -> {
            start.await();
            return mvc.perform(put(base + "/" + item.get("id").asLong()).header("Authorization", "Bearer " + doctorToken)
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
        };
        try {
            Future<Integer> first = executor.submit(request);
            Future<Integer> second = executor.submit(request);
            start.countDown();
            var results = new java.util.ArrayList<>(java.util.List.of(first.get(20, java.util.concurrent.TimeUnit.SECONDS), second.get(20, java.util.concurrent.TimeUnit.SECONDS)));
            java.util.Collections.sort(results);
            assertEquals(java.util.List.of(200, 409), results);
        } finally { executor.shutdownNow(); }
    }

    @Test
    void startsEncounterOnceAndPreservesHistorySnapshotOnRetry() throws Exception {
        long encounterId = bookEncounterForStart("snapshot");
        long actorId = accountIdForStaff(doctorOneId);
        jdbc.update("""
                INSERT INTO dbo.PatientHistory (patient_id, history_type, description, recorded_by, recorded_at, is_active)
                VALUES (?, 'PERSONAL', N'Tiền sử giả lập P18', ?, SYSUTCDATETIME(), 1)
                """, patientOneId, actorId);
        jdbc.update("""
                INSERT INTO dbo.PatientAllergy (patient_id, substance, other_note, reaction, severity, recorded_by, is_active)
                VALUES (?, 'P18 test substance', 'P18 test substance', 'P18 test reaction', 'MILD', ?, 1)
                """, patientOneId, actorId);
        jdbc.update("""
                INSERT INTO dbo.PatientHistory (patient_id, history_type, description, recorded_by, recorded_at, is_active)
                VALUES (?, 'FAMILY', 'P18 inactive history', ?, SYSUTCDATETIME(), 0)
                """, patientOneId, actorId);
        mvc.perform(startRequest(encounterId).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.historyText").value("PERSONAL: Tiền sử giả lập P18"))
                .andExpect(jsonPath("$.allergyText").value("P18 test substance [MILD]: P18 test reaction"))
                .andExpect(jsonPath("$.startedAt").isNotEmpty());
        jdbc.update("UPDATE dbo.PatientHistory SET description = 'P18 changed' WHERE patient_id = ?", patientOneId);
        mvc.perform(startRequest(encounterId).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.historyText").value("PERSONAL: Tiền sử giả lập P18"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id = ? AND to_status = 'IN_PROGRESS'", Integer.class, encounterId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE action = 'ENCOUNTER_STARTED' AND entity_id = ?", Integer.class, encounterId));
    }

    @Test
    void startEncounterRejectsWrongOwnerRoleAndInvalidState() throws Exception {
        long encounterId = bookEncounterForStart("auth");
        mvc.perform(startRequest(encounterId).content("{\"presenceConfirmed\":false}")
                .header("Authorization", "Bearer " + doctorToken)).andExpect(status().isBadRequest());
        mvc.perform(startRequest(encounterId).content("{}")
                .header("Authorization", "Bearer " + doctorToken)).andExpect(status().isBadRequest());
        mvc.perform(startRequest(encounterId)).andExpect(status().isUnauthorized());
        mvc.perform(startRequest(encounterId).header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
        mvc.perform(startRequest(encounterId).header("Authorization", "Bearer " + doctorTwoToken)).andExpect(status().isNotFound());
        mvc.perform(post("/api/doctor/encounters/" + encounterId + "/no-show")
                .header("Authorization", "Bearer " + doctorToken).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Onsite fixture\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_SHOW_ONLINE_ONLY"));
        jdbc.update("UPDATE dbo.Encounter SET status = 'CANCELLED' WHERE id = ?", encounterId);
        mvc.perform(startRequest(encounterId).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isConflict());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterHistorySnapshot WHERE encounter_id = ?", Integer.class, encounterId));
    }

    @Test
    void startEncounterRollsBackSnapshotWhenLaterStepFails() throws Exception {
        long encounterId = bookEncounterForStart("rollback");
        doThrow(new IllegalStateException("P18 rollback probe")).when(encounterRepository).start(anyLong(), anyLong());
        assertThrows(Exception.class, () -> mvc.perform(startRequest(encounterId)
                .header("Authorization", "Bearer " + doctorToken)));
        assertEquals("PLANNED", jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id = ?", String.class, encounterId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterHistorySnapshot WHERE encounter_id = ?", Integer.class, encounterId));
    }

    @Test
    void concurrentStartRequestsCreateOneSnapshotAndOneEvent() throws Exception {
        long encounterId = bookEncounterForStart("race");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        java.util.concurrent.Callable<Integer> call = () -> {
            start.await();
            return mvc.perform(startRequest(encounterId)
                    .header("Authorization", "Bearer " + doctorToken)).andReturn().getResponse().getStatus();
        };
        try {
            Future<Integer> first = executor.submit(call);
            Future<Integer> second = executor.submit(call);
            start.countDown();
            assertEquals(200, first.get(20, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(200, second.get(20, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterHistorySnapshot WHERE encounter_id = ?", Integer.class, encounterId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id = ? AND to_status = 'IN_PROGRESS'", Integer.class, encounterId));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder startRequest(long encounterId) {
        return post("/api/doctor/encounters/" + encounterId + "/start")
                .contentType(MediaType.APPLICATION_JSON).content("{\"presenceConfirmed\":true}");
    }


    private long prescriptionDrug(String suffix,boolean active) {
        assertEquals("SuncareClinicMigrationTest",jdbc.queryForObject("SELECT DB_NAME()",String.class));
        return jdbc.queryForObject("""
                INSERT dbo.Drug(code,name,ingredient,strength,dosage_form,unit,is_active,dose_unit,dispensing_unit)
                OUTPUT INSERTED.id VALUES (?,N'Thuốc giả P22',N'Hoạt chất gốc',N'100 mg',N'Viên nén',N'viên',?,N'viên',N'viên')
                """,Long.class,prefix+"RX"+suffix,active);
    }

    private String prescriptionPath(long encounterId) { return "/api/doctor/encounters/"+encounterId+"/prescriptions"; }

    private String prescriptionCreateBody(long drug) {
        var body=(tools.jackson.databind.node.ObjectNode)json.readTree(prescriptionBody("",drug));
        body.remove("version");
        return json.writeValueAsString(body);
    }

    private tools.jackson.databind.JsonNode prescriptionCreate(long encounterId,String key) throws Exception {
        var existing=jdbc.query("SELECT id FROM dbo.Drug WHERE code LIKE ? AND is_active=1 ORDER BY id",(rs,n)->rs.getLong(1),prefix+"RX%");
        long drug=existing.isEmpty()?prescriptionDrug("CREATE",true):existing.get(0);
        return json.readTree(mvc.perform(post(prescriptionPath(encounterId)).header("Authorization","Bearer "+doctorToken)
                .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(prescriptionCreateBody(drug))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private String prescriptionBody(String version,long drugId) {
        return json.writeValueAsString(java.util.Map.of("version",version,"instruction"," Dặn dò giả ",
                "items",java.util.List.of(java.util.Map.of("drugId",drugId,"dose"," 1 ","route","Uống",
                "frequency","2 lần/ngày","durationDays",5,"quantity",new BigDecimal("10.125"),"instruction","Sau ăn"))));
    }

    private tools.jackson.databind.JsonNode prescriptionSave(long encounterId,tools.jackson.databind.JsonNode draft,long drug,String key) throws Exception {
        return json.readTree(mvc.perform(put(prescriptionPath(encounterId)+"/"+draft.get("id").asLong())
                .header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
                .content(prescriptionBody(draft.get("version").asText(),drug))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    @Test
    void prescriptionDraftIssueSnapshotsAndRetryAreImmutable() throws Exception {
        long encounter=startedEncounter("rx-snapshot");
        long drug=prescriptionDrug("ONE",true);
        var draft=prescriptionCreate(encounter,prefix+"create");
        long id=draft.get("id").asLong();
        var saved=prescriptionSave(encounter,draft,drug,prefix+"save");
        assertEquals("1",saved.get("items").get(0).get("dose").asText());
        assertEquals(new BigDecimal("10.125"),saved.get("items").get(0).get("quantity").decimalValue());
        assertEquals("Dặn dò giả",saved.get("instruction").asText());
        String base=prescriptionPath(encounter);
        String version=json.writeValueAsString(java.util.Map.of("version",saved.get("version").asText()));
        jdbc.update("UPDATE dbo.Drug SET name=N'Tên mới',ingredient=N'Hoạt chất mới',strength=N'200 mg',unit=N'gói' WHERE id=?",drug);
        var issued=json.readTree(mvc.perform(post(base+"/"+id+"/issue").header("Authorization","Bearer "+doctorToken)
                .header("Idempotency-Key",prefix+"issue").contentType(MediaType.APPLICATION_JSON).content(version))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ISSUED")).andReturn().getResponse().getContentAsString());
        assertTrue(issued.get("issuedAt").asText().endsWith("Z"));
        assertEquals("Thuốc giả P22",issued.get("items").get(0).get("drugName").asText());
        assertEquals("100 mg",issued.get("items").get(0).get("strength").asText());
        assertEquals("viên",issued.get("items").get(0).get("unit").asText());
        assertEquals("viên",issued.get("items").get(0).get("doseUnit").asText());
        assertEquals("viên",issued.get("items").get(0).get("dispensingUnit").asText());
        jdbc.update("UPDATE dbo.Drug SET is_active=0 WHERE id=?",drug);
        mvc.perform(post(base+"/"+id+"/issue").header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"issue")
                .contentType(MediaType.APPLICATION_JSON).content(version)).andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        mvc.perform(put(base+"/"+id).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"save2")
                .contentType(MediaType.APPLICATION_JSON).content(prescriptionBody(issued.get("version").asText(),drug)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRESCRIPTION_IMMUTABLE"));
        mvc.perform(delete(base+"/"+id).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"delete")
                .contentType(MediaType.APPLICATION_JSON).content(version)).andExpect(status().isConflict());
        mvc.perform(post(base).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"new").contentType(MediaType.APPLICATION_JSON).content(prescriptionCreateBody(drug)))
                .andExpect(status().isConflict());
        mvc.perform(get(base).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].items[0].ingredient").value("Hoạt chất gốc"));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='Prescription' AND entity_id=? AND action='PRESCRIPTION_ISSUED'",Integer.class,id));
        assertEquals("IN_PROGRESS",jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
    }

    @Test
    void prescriptionValidationAndInactiveDrugDoNotWrite() throws Exception {
        long encounter=startedEncounter("rx-validation");
        long drug=prescriptionDrug("VALID",true);
        var draft=prescriptionCreate(encounter,prefix+"create");
        String base=prescriptionPath(encounter)+"/"+draft.get("id").asLong();
        // Legacy empty draft is still guarded on issue; public POST now requires items.
        jdbc.update("DELETE FROM dbo.PrescriptionItem WHERE prescription_id=?",draft.get("id").asLong());
        String version=json.writeValueAsString(java.util.Map.of("version",draft.get("version").asText()));
        mvc.perform(post(base+"/issue").header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"empty")
                .contentType(MediaType.APPLICATION_JSON).content(version))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMPTY_PRESCRIPTION"));
        String body=prescriptionBody(draft.get("version").asText(),drug);
        for(String invalid:java.util.List.of(body.replace("10.125","0"),body.replace("10.125","1.2345"),
                body.replace("10.125","1000000000"),body.replace("\"durationDays\":5","\"durationDays\":0"),
                body.replace(" 1 "," "),body.replace(" 1 ","0"),body.replace(" 1 ","-1"),body.replace(" 1 ","abc"),body.replace(" 1 ","1/0"),body.replace("Uống"," "),body.replace("2 lần/ngày"," "))) {
            mvc.perform(put(base).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"bad")
                    .contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
        }
        mvc.perform(put(base).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"unknown")
                .contentType(MediaType.APPLICATION_JSON).content(body.replace("\"drugId\":", "\"drugName\":\"forged\",\"drugId\":")))
                .andExpect(status().isBadRequest());
        long inactive=prescriptionDrug("OFF",false);
        mvc.perform(put(base).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"inactive")
                .contentType(MediaType.APPLICATION_JSON).content(prescriptionBody(draft.get("version").asText(),inactive)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRUG_UNAVAILABLE"));
        mvc.perform(put(base).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"missing")
                .contentType(MediaType.APPLICATION_JSON).content(prescriptionBody(draft.get("version").asText(),Long.MAX_VALUE)))
                .andExpect(status().isConflict());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PrescriptionItem WHERE prescription_id=?",Integer.class,draft.get("id").asLong()));
        assertEquals(draft.get("version").asText(),json.readTree(mvc.perform(get(prescriptionPath(encounter)).header("Authorization","Bearer "+doctorToken)).andReturn().getResponse().getContentAsString()).get(0).get("version").asText());
    }

    @Test
    void prescriptionStaleVersionKeyConflictsAndDraftDiscard() throws Exception {
        long encounter=startedEncounter("rx-version");
        long drug=prescriptionDrug("VER",true);
        var draft=prescriptionCreate(encounter,prefix+"create");
        assertEquals(draft.get("id").asLong(),prescriptionCreate(encounter,prefix+"create").get("id").asLong());
        var saved=prescriptionSave(encounter,draft,drug,prefix+"save");
        var replay=prescriptionSave(encounter,draft,drug,prefix+"save");
        assertTrue(replay.get("replayed").asBoolean());
        String path=prescriptionPath(encounter)+"/"+draft.get("id").asLong();
        mvc.perform(put(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"stale")
                .contentType(MediaType.APPLICATION_JSON).content(prescriptionBody(draft.get("version").asText(),drug)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRESCRIPTION_CHANGED"));
        mvc.perform(put(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"save")
                .contentType(MediaType.APPLICATION_JSON).content(prescriptionBody(saved.get("version").asText(),drug)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        String v=json.writeValueAsString(java.util.Map.of("version",saved.get("version").asText()));
        for(int index=0;index<2;index++) mvc.perform(delete(path).header("Authorization","Bearer "+doctorToken)
                .header("Idempotency-Key",prefix+"discard").contentType(MediaType.APPLICATION_JSON).content(v))
                .andExpect(status().isOk()).andExpect(jsonPath("$.discarded").value(true)).andExpect(jsonPath("$.replayed").value(index==1));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PrescriptionItem WHERE prescription_id=?",Integer.class,draft.get("id").asLong()));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=?",Integer.class,encounter));
        var next=prescriptionCreate(encounter,prefix+"next");
        assertTrue(next.get("id").asLong()!=draft.get("id").asLong());
        mvc.perform(post(prescriptionPath(encounter)).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"create").contentType(MediaType.APPLICATION_JSON).content(prescriptionCreateBody(drug)))
                .andExpect(status().isNotFound());
    }

    @Test
    void prescriptionOwnershipStateAndRevokedRoleAreEnforced() throws Exception {
        long encounter=bookEncounterForStart("rx-auth");
        String base=prescriptionPath(encounter);
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(get(base).header("Authorization","Bearer "+patientOneToken)).andExpect(status().isForbidden());
        long plannedDrug=prescriptionDrug("PLANNED",true);
        mvc.perform(post(base).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"planned").contentType(MediaType.APPLICATION_JSON).content(prescriptionCreateBody(plannedDrug)))
                .andExpect(status().isConflict());
        long started=startedEncounter("rx-active");
        var draft=prescriptionCreate(started,prefix+"create");
        long drug=prescriptionDrug("AUTH",true);
        String path=prescriptionPath(started)+"/"+draft.get("id").asLong();
        String version=json.writeValueAsString(java.util.Map.of("version",draft.get("version").asText()));
        mvc.perform(get(prescriptionPath(started)).header("Authorization","Bearer "+doctorTwoToken)).andExpect(status().isNotFound());
        mvc.perform(put(path).header("Authorization","Bearer "+doctorTwoToken).header("Idempotency-Key",prefix+"other")
                .contentType(MediaType.APPLICATION_JSON).content(prescriptionBody(draft.get("version").asText(),drug))).andExpect(status().isNotFound());
        mvc.perform(post(path+"/issue").header("Authorization","Bearer "+doctorTwoToken).header("Idempotency-Key",prefix+"otherissue")
                .contentType(MediaType.APPLICATION_JSON).content(version)).andExpect(status().isNotFound());
        mvc.perform(delete(path).header("Authorization","Bearer "+doctorTwoToken).header("Idempotency-Key",prefix+"otherdelete")
                .contentType(MediaType.APPLICATION_JSON).content(version)).andExpect(status().isNotFound());
        jdbc.update("UPDATE dbo.Encounter SET status='WAITING_CLS' WHERE id=?",started);
        mvc.perform(put(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"waiting")
                .contentType(MediaType.APPLICATION_JSON).content(prescriptionBody(draft.get("version").asText(),drug))).andExpect(status().isConflict());
        jdbc.update("DELETE FROM dbo.AccountRole WHERE account_id=?",accountIdForStaff(doctorOneId));
        mvc.perform(get(prescriptionPath(started)).header("Authorization","Bearer "+doctorToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/doctor/drugs").header("Authorization","Bearer "+doctorToken)).andExpect(status().isForbidden());
    }

    @Test
    void prescriptionRollbackCoversItemsAuditAndReceipts() throws Exception {
        long encounter=startedEncounter("rx-rollback");
        long drug=prescriptionDrug("ROLL",true);
        String base=prescriptionPath(encounter);
        org.mockito.Mockito.doThrow(new IllegalStateException("Test audit failure")).when(prescriptionRepository).audit(anyLong(),anyLong(),anyString());
        assertThrows(Exception.class,()->prescriptionCreate(encounter,prefix+"create"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=?",Integer.class,encounter));
        reset(prescriptionRepository);
        var draft=prescriptionCreate(encounter,prefix+"create");
        var saved=prescriptionSave(encounter,draft,drug,prefix+"save");
        long id=saved.get("id").asLong();
        org.mockito.Mockito.doThrow(new IllegalStateException("Test receipt failure")).when(prescriptionRepository)
                .receipt(anyLong(),anyString(),anyString(),anyString(),anyLong());
        assertThrows(Exception.class,()->prescriptionSave(encounter,saved,drug,prefix+"fail-save"));
        String version=json.writeValueAsString(java.util.Map.of("version",saved.get("version").asText()));
        assertThrows(Exception.class,()->mvc.perform(post(base+"/"+id+"/issue").header("Authorization","Bearer "+doctorToken)
                .header("Idempotency-Key",prefix+"fail-issue").contentType(MediaType.APPLICATION_JSON).content(version)));
        assertThrows(Exception.class,()->mvc.perform(delete(base+"/"+id).header("Authorization","Bearer "+doctorToken)
                .header("Idempotency-Key",prefix+"fail-delete").contentType(MediaType.APPLICATION_JSON).content(version)));
        assertEquals("DRAFT",jdbc.queryForObject("SELECT status FROM dbo.Prescription WHERE id=?",String.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PrescriptionItem WHERE prescription_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key IN (?,?,?)",Integer.class,prefix+"fail-save",prefix+"fail-issue",prefix+"fail-delete"));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='Prescription' AND entity_id=?",Integer.class,id));
        assertEquals(saved.get("version").asText(),java.util.Base64.getEncoder().encodeToString(jdbc.queryForObject("SELECT version FROM dbo.Prescription WHERE id=?",byte[].class,id)));
    }

    @Test
    void prescriptionConcurrentCommandsUseTwoIndependentSqlSessions() throws Exception {
        long encounter=startedEncounter("rx-race");
        long drug=prescriptionDrug("RACE",true);
        String base=prescriptionPath(encounter);
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(call->{
            sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class));
            barrier.await(15,java.util.concurrent.TimeUnit.SECONDS);
            return call.callRealMethod();
        }).when(encounterRepository).lockAppointment(anyLong(),anyLong());
        ExecutorService executor=Executors.newFixedThreadPool(2);
        try {
            var createTasks=new java.util.ArrayList<Future<MvcResult>>();
            for(int i=0;i<2;i++) createTasks.add(executor.submit(()->mvc.perform(post(base).header("Authorization","Bearer "+doctorToken)
                    .header("Idempotency-Key",prefix+"same-create").contentType(MediaType.APPLICATION_JSON).content(prescriptionCreateBody(drug))).andReturn()));
            for(var task:createTasks) assertEquals(200,task.get(25,java.util.concurrent.TimeUnit.SECONDS).getResponse().getStatus());
            assertEquals(2,sessions.size());
            reset(encounterRepository);
            var draft=json.readTree(createTasks.getFirst().get().getResponse().getContentAsString());
            var saved=prescriptionSave(encounter,draft,drug,prefix+"save");
            for(boolean sameKey:java.util.List.of(false,true)) {
                // Hai request khác key tranh phiên bản save; cùng key issue phải replay một lần.
                sessions.clear();
                org.mockito.Mockito.doAnswer(call->{
                    sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class));
                    barrier.await(15,java.util.concurrent.TimeUnit.SECONDS);
                    return call.callRealMethod();
                }).when(encounterRepository).lockAppointment(anyLong(),anyLong());
                String path=base+"/"+saved.get("id").asLong()+(sameKey?"/issue":"");
                String body=sameKey?json.writeValueAsString(java.util.Map.of("version",saved.get("version").asText())):prescriptionBody(saved.get("version").asText(),drug);
                var tasks=new java.util.ArrayList<Future<Integer>>();
                for(int i=0;i<2;i++) {
                    final int index=i;
                    tasks.add(executor.submit(()->mvc.perform((sameKey?post(path):put(path)).header("Authorization","Bearer "+doctorToken)
                            .header("Idempotency-Key",prefix+(sameKey?"same-issue":"save-race"+index))
                            .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus()));
                }
                var codes=new java.util.ArrayList<>(java.util.List.of(tasks.get(0).get(25,java.util.concurrent.TimeUnit.SECONDS),tasks.get(1).get(25,java.util.concurrent.TimeUnit.SECONDS)));
                codes.sort(Integer::compareTo);
                assertEquals(sameKey?java.util.List.of(200,200):java.util.List.of(200,409),codes);
                assertEquals(2,sessions.size());
                reset(encounterRepository);
                saved=json.readTree(mvc.perform(get(base).header("Authorization","Bearer "+doctorToken)).andReturn().getResponse().getContentAsString()).get(0);
            }
        } finally { reset(encounterRepository); executor.shutdownNow(); }
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=? AND status='ISSUED'",Integer.class,encounter));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PrescriptionItem WHERE prescription_id IN (SELECT id FROM dbo.Prescription WHERE encounter_id=?)",Integer.class,encounter));
    }

    @Test
    void prescriptionIssueChecksActiveDrugVersionAndReadOnlyEncounter() throws Exception {
        long encounter=startedEncounter("rx-issue-guards");
        long drug=prescriptionDrug("GUARD",true);
        long inactive=prescriptionDrug("HIDDEN",false);
        mvc.perform(get("/api/doctor/drugs").header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == "+drug+")]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.id == "+inactive+")]").isEmpty());
        mvc.perform(get("/api/doctor/drugs").header("Authorization","Bearer "+patientOneToken)).andExpect(status().isForbidden());
        var draft=prescriptionCreate(encounter,prefix+"create");
        var saved=prescriptionSave(encounter,draft,drug,prefix+"save");
        long id=saved.get("id").asLong();
        String base=prescriptionPath(encounter);
        String issue=base+"/"+id+"/issue";
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"invalid")
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":\"bad\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_VERSION"));
        String version=json.writeValueAsString(java.util.Map.of("version",saved.get("version").asText()));
        jdbc.update("UPDATE dbo.Drug SET is_active=0 WHERE id=?",drug);
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"inactive")
                .contentType(MediaType.APPLICATION_JSON).content(version))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRUG_UNAVAILABLE"));
        jdbc.update("UPDATE dbo.Drug SET is_active=1 WHERE id=?",drug);
        jdbc.update("UPDATE dbo.Encounter SET status='COMPLETED',completed_at=SYSUTCDATETIME() WHERE id=?",encounter);
        mvc.perform(post(issue).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"completed")
                .contentType(MediaType.APPLICATION_JSON).content(version)).andExpect(status().isConflict());
        mvc.perform(get(base).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].status").value("DRAFT"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key IN (?,?,?)",Integer.class,prefix+"invalid",prefix+"inactive",prefix+"completed"));
    }

    @Test
    void prescriptionDifferentKeysCompeteForSingleDraftAndIssuedDocument() throws Exception {
        long encounter=startedEncounter("rx-different-keys");
        long drug=prescriptionDrug("DIFF",true);
        String base=prescriptionPath(encounter);
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        ExecutorService executor=Executors.newFixedThreadPool(2);
        try {
            for(int phase=0;phase<2;phase++) {
                String path=base;
                String body=prescriptionCreateBody(drug);
                if(phase==1) {
                    var current=json.readTree(mvc.perform(get(base).header("Authorization","Bearer "+doctorToken)).andReturn().getResponse().getContentAsString()).get(0);
                    current=prescriptionSave(encounter,current,drug,prefix+"save");
                    path=base+"/"+current.get("id").asLong()+"/issue";
                    body=json.writeValueAsString(java.util.Map.of("version",current.get("version").asText()));
                }
                final String url=path;
                final String payload=body;
                final int step=phase;
                sessions.clear();
                org.mockito.Mockito.doAnswer(call->{
                    sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class));
                    barrier.await(15,java.util.concurrent.TimeUnit.SECONDS);
                    return call.callRealMethod();
                }).when(encounterRepository).lockAppointment(anyLong(),anyLong());
                var tasks=new java.util.ArrayList<Future<Integer>>();
                for(int index=0;index<2;index++) {
                    final int item=index;
                    tasks.add(executor.submit(()->mvc.perform(post(url).header("Authorization","Bearer "+doctorToken)
                            .header("Idempotency-Key",prefix+"diff"+step+item).contentType(MediaType.APPLICATION_JSON).content(payload))
                            .andReturn().getResponse().getStatus()));
                }
                var codes=new java.util.ArrayList<>(java.util.List.of(tasks.get(0).get(25,java.util.concurrent.TimeUnit.SECONDS),tasks.get(1).get(25,java.util.concurrent.TimeUnit.SECONDS)));
                codes.sort(Integer::compareTo);
                assertEquals(java.util.List.of(200,409),codes);
                assertEquals(2,sessions.size());
                reset(encounterRepository);
            }
        } finally { reset(encounterRepository); executor.shutdownNow(); }
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=? AND status='ISSUED'",Integer.class,encounter));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='Prescription' AND action='PRESCRIPTION_ISSUED' AND actor_id=?",Integer.class,accountIdForStaff(doctorOneId)));
    }
    @Test
    void prescriptionAtomicCreateRejectsInvalidDataAndSavesMultipleDrugs() throws Exception {
        long encounter=startedEncounter("rx-atomic");
        long first=prescriptionDrug("ATOM1",true);
        long second=prescriptionDrug("ATOM2",true);
        String path=prescriptionPath(encounter);
        String one=prescriptionCreateBody(first);
        for(String invalid:java.util.List.of("{}", "{\"items\":[]}", one.replace(" 1 ","0"),
                one.replace(" 1 ","-1"),one.replace(" 1 ","1/0"),one.replace(" 1 ","abc"))) {
            mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"invalid-create")
                    .contentType(MediaType.APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
            assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=?",Integer.class,encounter));
        }
        mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"no-body"))
                .andExpect(status().isBadRequest());
        long inactive=prescriptionDrug("ATOMOFF",false);
        mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"inactive-create")
                .contentType(MediaType.APPLICATION_JSON).content(prescriptionCreateBody(inactive))).andExpect(status().isConflict());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=?",Integer.class,encounter));
        String body=json.writeValueAsString(java.util.Map.of("instruction","Hai thuốc giả", "items",java.util.List.of(
                json.readTree(one).get("items").get(0),json.readTree(prescriptionCreateBody(second)).get("items").get(0))));
        var created=json.readTree(mvc.perform(post(path).header("Authorization","Bearer "+doctorToken)
                .header("Idempotency-Key",prefix+"atomic").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(2,created.get("items").size());
        long id=created.get("id").asLong();
        mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"atomic")
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        mvc.perform(put(path+"/"+id).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"empty-save")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of(
                        "version",created.get("version").asText(),"items",java.util.List.of())))).andExpect(status().isBadRequest());
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PrescriptionItem WHERE prescription_id=?",Integer.class,id));
        assertEquals(created.get("version").asText(),java.util.Base64.getEncoder().encodeToString(
                jdbc.queryForObject("SELECT version FROM dbo.Prescription WHERE id=?",byte[].class,id)));
        jdbc.update("UPDATE dbo.PrescriptionItem SET dose=N'0 viên' WHERE prescription_id=? AND line_no=1",id);
        mvc.perform(post(path+"/"+id+"/issue").header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"invalid-issue")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of(
                        "version",created.get("version").asText())))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRESCRIPTION_INVALID"));
    }

    @Test
    void prescriptionSeparatesUnitsAndPreservesThemOnIssue() throws Exception {
        long encounter=startedEncounter("rx-units");
        long drug=prescriptionDrug("UNITS",true);
        String path=prescriptionPath(encounter);
        jdbc.update("UPDATE dbo.Drug SET dose_unit=NULL WHERE id=?",drug);
        mvc.perform(post(path).header("Authorization","Bearer "+doctorToken).header("Idempotency-Key",prefix+"no-unit")
                .contentType(MediaType.APPLICATION_JSON).content(prescriptionCreateBody(drug)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DRUG_UNITS_REQUIRED"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WHERE encounter_id=?",Integer.class,encounter));
        jdbc.update("UPDATE dbo.Drug SET dose_unit=N'mL',dispensing_unit=N'chai',unit=N'chai' WHERE id=?",drug);
        String body=prescriptionCreateBody(drug).replace("\"dose\":\" 1 \"","\"dose\":\"5\"").replace("10.125","1");
        var saved=json.readTree(mvc.perform(post(path).header("Authorization","Bearer "+doctorToken)
                .header("Idempotency-Key",prefix+"units-create").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("mL",saved.get("items").get(0).get("doseUnit").asText());
        assertEquals("chai",saved.get("items").get(0).get("dispensingUnit").asText());
        long id=saved.get("id").asLong();
        String version=json.writeValueAsString(java.util.Map.of("version",saved.get("version").asText()));
        jdbc.update("UPDATE dbo.PrescriptionItem SET dose_unit=NULL,dispensing_unit=NULL WHERE prescription_id=?",id);
        mvc.perform(post(path+"/"+id+"/issue").header("Authorization","Bearer "+doctorToken)
                .header("Idempotency-Key",prefix+"legacy-unit-issue").contentType(MediaType.APPLICATION_JSON).content(version))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRESCRIPTION_INVALID"));
        saved=prescriptionSave(encounter,saved,drug,prefix+"review-units");
        jdbc.update("UPDATE dbo.Drug SET dose_unit=N'g',dispensing_unit=N'tuýp',unit=N'tuýp' WHERE id=?",drug);
        version=json.writeValueAsString(java.util.Map.of("version",saved.get("version").asText()));
        mvc.perform(post(path+"/"+id+"/issue").header("Authorization","Bearer "+doctorToken)
                .header("Idempotency-Key",prefix+"units-issue").contentType(MediaType.APPLICATION_JSON).content(version))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].doseUnit").value("mL"))
                .andExpect(jsonPath("$.items[0].dispensingUnit").value("chai"))
                .andExpect(jsonPath("$.items[0].unit").value("chai"));
    }

    private long bookEncounterForStart(String suffix) throws Exception {
        String body = mvc.perform(book(patientOneToken, prefix + "-p18-" + suffix, doctorOneId))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("encounterId").asLong();
    }

    @Test
    void doctorTimetableIncludesEmptyShiftsAndProtectsOwnershipAndDateRange() throws Exception {
        String url = "/api/doctor/appointments/timetable?from=" + workDate + "&to=" + workDate;
        mvc.perform(get(url).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].assignmentId").value(assignmentOneId))
                .andExpect(jsonPath("$[0].visitMode").value("ONSITE"))
                .andExpect(jsonPath("$[0].roomCode").isNotEmpty())
                .andExpect(jsonPath("$[0].patientName").doesNotExist());
        mvc.perform(get(url).header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isForbidden());
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/doctor/appointments/timetable?from=" + workDate + "&to=" + workDate.minusDays(1))
                .header("Authorization", "Bearer " + doctorToken)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/doctor/appointments/timetable?from=" + workDate + "&to=" + workDate.plusDays(31))
                .header("Authorization", "Bearer " + doctorToken)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/doctor/appointments/timetable/" + assignmentTwoId + "/slots")
                .header("Authorization", "Bearer " + doctorToken)).andExpect(status().isNotFound());
        mvc.perform(get("/api/doctor/appointments/timetable/" + assignmentOneId + "/slots")
                .header("Authorization", "Bearer " + doctorToken)).andExpect(status().isNotFound());
        jdbc.update("UPDATE dbo.WorkSchedule SET status = 'DRAFT', published_at = NULL, published_by = NULL WHERE department_id = ?", departmentId);
        mvc.perform(get(url).header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void onlineConfirmedIpnBooksOnceAndRollsBackOnFailure() throws Exception {
        verifyOnlineConfirmation(false, false);
    }

    @Test
    void onlineCancellationRejectsOnsiteAppointment() throws Exception {
        long invoiceId = cashInvoice(true);
        long appointmentId = jdbc.queryForObject("""
                SELECT e.appointment_id FROM dbo.Invoice i JOIN dbo.Encounter e ON e.id=i.encounter_id WHERE i.id=?
                """, Long.class, invoiceId);
        mvc.perform(post("/api/patient/appointments/" + appointmentId + "/cancel")
                        .header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ONSITE_CANCELLATION_NOT_ALLOWED"));
        assertEquals("BOOKED", jdbc.queryForObject("SELECT status FROM dbo.Appointment WHERE id=?", String.class, appointmentId));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "suncare.momo.online-demo", matches = "true")
    void onlineDemoScanConfirmsOnceAndRejectsExpiredCode() {
        var transaction = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource()));
        transaction.executeWithoutResult(tx -> {
            try {
                jdbc.update("UPDATE dbo.WorkAssignment SET mode='ONLINE',capacity=NULL WHERE id=?", assignmentOneId);
                jdbc.update("UPDATE dbo.Room SET room_type='ONLINE' WHERE id=(SELECT room_id FROM dbo.WorkAssignment WHERE id=?)",
                        assignmentOneId);
                jdbc.update("UPDATE dbo.ServicePrice SET visit_mode='ONLINE' WHERE doctor_id=? AND service_id=?", doctorOneId, serviceId);
                assertDemoScan(false, 0);
                assertDemoScan(true, 20);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            } finally {
                tx.setRollbackOnly();
            }
        });
    }

    private void assertDemoScan(boolean expired, int offset) throws Exception {
        long slotId = jdbc.queryForObject("""
                INSERT dbo.OnlineSlot(assignment_id,starts_at,ends_at,is_open)
                OUTPUT INSERTED.id SELECT id,DATEADD(minute,?,starts_at),DATEADD(minute,?,starts_at),1
                FROM dbo.WorkAssignment WHERE id=?
                """, Long.class, offset, offset + 20, assignmentOneId);
        String body = """
                {"specialtyId":%d,"date":"%s","shiftId":%d,"slotId":%d}
                """.formatted(specialtyId, workDate, shiftId, slotId);
        var held = postOnlineHold(patientOneToken, prefix + "demo" + offset, body).getResponse();
        assertEquals(200, held.getStatus());
        String holdCode = json.readTree(held.getContentAsString()).get("code").asString();
        String path = "/api/appointments/online/holds/" + holdCode;
        mvc.perform(post(path + "/momo-checkout").header("Authorization", "Bearer " + patientTwoToken))
                .andExpect(status().isNotFound());
        var checkout = mvc.perform(post(path + "/momo-checkout").header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isOk()).andReturn().getResponse();
        String key = json.readTree(checkout.getContentAsString()).get("requestKey").asString();
        assertTrue(key.startsWith("DEMO-"));
        if (expired) {
            jdbc.update("""
                    UPDATE dbo.BookingHold SET created_at=DATEADD(minute,-5,SYSUTCDATETIME()),
                      expires_at=SYSUTCDATETIME() WHERE code=?
                    """, holdCode);
        }
        String scan = "/api/appointments/online/demo-scan";
        String payload = "{\"key\":\"" + key + "\"}";
        if (expired) {
            mvc.perform(post(scan).contentType(MediaType.APPLICATION_JSON).content(payload))
                    .andExpect(status().isConflict());
        } else {
            for (int attempt = 0; attempt < 2; attempt++) {
                mvc.perform(post(scan).contentType(MediaType.APPLICATION_JSON).content(payload))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.confirmed").value(true));
            }
            mvc.perform(get(path).header("Authorization", "Bearer " + patientOneToken))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.holdStatus").value("CONFIRMED"))
                    .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"));
        }
        assertEquals(expired ? 0 : 1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.Appointment WHERE online_slot_id=?", Integer.class, slotId));
        assertEquals(expired ? 0 : 1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM dbo.Payment WHERE provider_transaction_ref=?", Integer.class, key));
    }

    @Test
    void onlineIpnAtExpiredHoldDoesNotBook() throws Exception {
        verifyOnlineConfirmation(true, false);
    }

    @Test
    void onlineLateIpnKeepsReassignedSlotAndRetriesReview() throws Exception {
        verifyOnlineConfirmation(true, true);
    }

    private void verifyOnlineConfirmation(boolean expired, boolean reassigned) throws Exception {
        jdbc.update("UPDATE dbo.WorkAssignment SET mode='ONLINE',capacity=NULL WHERE id=?", assignmentOneId);
        jdbc.update("UPDATE dbo.Room SET room_type='ONLINE' WHERE id=(SELECT room_id FROM dbo.WorkAssignment WHERE id=?)",
                assignmentOneId);
        jdbc.update("UPDATE dbo.ServicePrice SET visit_mode='ONLINE' WHERE doctor_id=? AND service_id=?", doctorOneId, serviceId);
        long slotId = jdbc.queryForObject("""
                INSERT dbo.OnlineSlot(assignment_id,starts_at,ends_at,is_open)
                OUTPUT INSERTED.id SELECT id,starts_at,DATEADD(minute,20,starts_at),1 FROM dbo.WorkAssignment WHERE id=?
                """, Long.class, assignmentOneId);
        try {
            String body = """
                    {"specialtyId":%d,"date":"%s","shiftId":%d,"slotId":%d}
                    """.formatted(specialtyId, workDate, shiftId, slotId);
            assertEquals(200, postOnlineHold(patientOneToken, prefix + "confirmation", body).getResponse().getStatus());
            long holdId = jdbc.queryForObject("SELECT id FROM dbo.BookingHold WHERE slot_id=?", Long.class, slotId);
            long invoiceId = jdbc.queryForObject("SELECT id FROM dbo.Invoice WHERE hold_id=?", Long.class, holdId);
            String holdCode = jdbc.queryForObject("SELECT code FROM dbo.BookingHold WHERE id=?", String.class, holdId);
            String statusPath = "/api/appointments/online/holds/" + holdCode;
            String owner = "Bearer " + patientOneToken;
            mvc.perform(get(statusPath)).andExpect(status().isUnauthorized());
            mvc.perform(get(statusPath).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isForbidden());
            mvc.perform(get(statusPath).header("Authorization", "Bearer " + patientTwoToken)).andExpect(status().isNotFound());
            mvc.perform(post(statusPath + "/momo-reconciliation").header("Authorization", "Bearer " + patientTwoToken))
                    .andExpect(status().isNotFound());
            mvc.perform(get(statusPath).header("Authorization", owner)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.holdStatus").value("ACTIVE"))
                    .andExpect(jsonPath("$.paymentStatus").value("NOT_STARTED"));
            String order = momoOrder(invoiceId);
            long ref = reassigned ? 9843 : expired ? 9842 : 9841;
            String ipn = signedMomoIpn("test-partner", order, order, 500_000, 0, ref);
            if (expired) {
                jdbc.update("""
                        UPDATE dbo.BookingHold SET created_at=DATEADD(minute,-5,SYSUTCDATETIME()),
                          expires_at=SYSUTCDATETIME() WHERE id=?
                        """, holdId);
                if (reassigned) {
                    assertEquals(200, postOnlineHold(patientTwoToken, prefix + "reassigned", body).getResponse().getStatus());
                }
                org.mockito.Mockito.doAnswer(call -> {
                    call.callRealMethod();
                    throw new IllegalStateException("Fixture failure after late-payment refund request");
                }).when(momoSettlement).requestLatePaymentRefund(anyLong(), org.mockito.ArgumentMatchers.any());
                assertThrows(jakarta.servlet.ServletException.class, () -> postMomoIpn(ipn));
                assertEquals("RECEIVED", onlineEventStatus(invoiceId));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, invoiceId));
                assertEquals(reassigned ? "EXPIRED" : "ACTIVE",
                        jdbc.queryForObject("SELECT status FROM dbo.BookingHold WHERE id=?", String.class, holdId));
                reset(momoSettlement);
                if (reassigned) {
                    jdbc.update("""
                            UPDATE e SET processing_status='REVIEW' FROM dbo.PaymentEvent e
                            JOIN dbo.PaymentRequest r ON r.id=e.payment_request_id WHERE r.invoice_id=?
                            """, invoiceId);
                }
                assertEquals(204, postMomoIpn(ipn).getResponse().getStatus());
                assertEquals(204, postMomoIpn(ipn).getResponse().getStatus());
                assertEquals("APPLIED", onlineEventStatus(invoiceId));
                assertEquals(0, allocatedTotal(invoiceId));
                assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Appointment WHERE hold_id=?", Integer.class, holdId));
                assertEquals(1, jdbc.queryForObject("""
                        SELECT COUNT(*) FROM dbo.Payment p JOIN dbo.RefundRequest r ON r.payment_id=p.id
                        WHERE p.invoice_id=? AND p.amount=500000 AND r.amount=p.amount AND r.reason='LATE_PAYMENT'
                          AND r.status='REQUESTED' AND r.allocation_id IS NULL
                        """, Integer.class, invoiceId));
                assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, invoiceId));
                assertEquals(1, jdbc.queryForObject("""
                        SELECT COUNT(*) FROM dbo.BookingHold h JOIN dbo.Invoice i ON i.hold_id=h.id
                        JOIN dbo.InvoiceLine l ON l.invoice_id=i.id
                        WHERE h.id=? AND h.status='EXPIRED' AND l.status='CANCELLED' AND l.cancel_reason='BOOKING_EXPIRED'
                        """, Integer.class, holdId));
                assertEquals(reassigned ? 1 : 0, jdbc.queryForObject("""
                        SELECT COUNT(*) FROM dbo.SlotReservation sr JOIN dbo.BookingHold h ON h.id=sr.hold_id
                        WHERE sr.slot_id=? AND h.patient_id=? AND h.status='ACTIVE'
                        """, Integer.class, slotId, patientTwoId));
                assertEquals(reassigned ? 1 : 0, jdbc.queryForObject(
                        "SELECT COUNT(*) FROM dbo.SlotReservation WHERE slot_id=?", Integer.class, slotId));
                mvc.perform(post(statusPath + "/momo-reconciliation").header("Authorization", owner))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.holdStatus").value("EXPIRED"))
                        .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
                        .andExpect(jsonPath("$.appointment").doesNotExist())
                        .andExpect(jsonPath("$.refunds.length()").value(1))
                        .andExpect(jsonPath("$.refunds[0].amount").value("500000"))
                        .andExpect(jsonPath("$.refunds[0].status").value("REQUESTED"));
                return;
            }

            jdbc.update("UPDATE dbo.ServicePrice SET amount=700000 WHERE doctor_id=? AND service_id=?", doctorOneId, serviceId);
            org.mockito.Mockito.doAnswer(call -> {
                call.callRealMethod();
                throw new IllegalStateException("Fixture failure after allocation");
            }).when(cashPaymentRepository).allocate(anyLong(), anyLong(), org.mockito.ArgumentMatchers.any());
            assertThrows(jakarta.servlet.ServletException.class, () -> postMomoIpn(ipn));
            assertEquals("RECEIVED", onlineEventStatus(invoiceId));
            assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM dbo.BookingHold WHERE id=?", String.class, holdId));
            assertEquals(0, allocatedTotal(invoiceId));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, invoiceId));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Appointment WHERE hold_id=?", Integer.class, holdId));
            reset(cashPaymentRepository);

            org.mockito.Mockito.doReturn(new com.suncare.clinic.modules.billing.service.MomoSandboxClient.QueryResult(0, Long.toString(ref)))
                    .when(momoSandbox).query(order, BigDecimal.valueOf(500_000));
            mvc.perform(post(statusPath + "/momo-reconciliation").header("Authorization", owner))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.holdStatus").value("CONFIRMED"))
                    .andExpect(jsonPath("$.paymentStatus").value("SUCCEEDED"))
                    .andExpect(jsonPath("$.appointment.status").value("BOOKED"))
                    .andExpect(jsonPath("$.appointment.code").isNotEmpty())
                    .andExpect(jsonPath("$.refunds.length()").value(0));
            try (var executor = Executors.newFixedThreadPool(2)) {
                var start = new CountDownLatch(1);
                java.util.concurrent.Callable<Integer> retry = () -> {
                    start.await();
                    return postMomoIpn(ipn).getResponse().getStatus();
                };
                var first = executor.submit(retry);
                var second = executor.submit(retry);
                start.countDown();
                assertEquals(204, first.get());
                assertEquals(204, second.get());
            }
            assertEquals("APPLIED", onlineEventStatus(invoiceId));
            assertEquals(500_000, allocatedTotal(invoiceId));
            assertEquals(1, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.BookingHold h JOIN dbo.Appointment ap ON ap.hold_id=h.id
                    JOIN dbo.Encounter e ON e.appointment_id=ap.id
                    JOIN dbo.AppointmentEvent ae ON ae.appointment_id=ap.id
                    JOIN dbo.EncounterEvent ee ON ee.encounter_id=e.id
                    JOIN dbo.SlotReservation sr ON sr.hold_id=h.id
                    WHERE h.id=? AND h.status='CONFIRMED' AND h.confirmed_at<h.expires_at
                        AND ap.status='BOOKED' AND ap.examination_amount=500000 AND ap.visit_mode='ONLINE'
                        AND ap.price_id=h.price_id AND ap.patient_id=h.patient_id AND sr.slot_id=ap.online_slot_id
                        AND e.status='PLANNED' AND ae.event_type='BOOKED' AND ee.to_status='PLANNED'
                        AND ae.actor_id IS NULL AND ee.actor_id IS NULL
                    """, Integer.class, holdId));
            assertOnlinePrevisit(holdId);
            var clinicalTransaction = new org.springframework.transaction.support.TransactionTemplate(
                    new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource()));
            clinicalTransaction.executeWithoutResult(tx -> {
                try {
                    assertOnlineClinicalEncounter(holdId, invoiceId);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                } finally {
                    tx.setRollbackOnly();
                }
            });
            clinicalTransaction.executeWithoutResult(tx -> {
                try {
                    assertOnlineSupplementalInvoice(holdId, invoiceId);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                } finally {
                    tx.setRollbackOnly();
                }
            });
            clinicalTransaction.executeWithoutResult(tx -> {
                try {
                    assertOnlineNoShow(holdId, invoiceId);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                } finally {
                    tx.setRollbackOnly();
                }
            });
            assertOnlineCancellation(holdId, invoiceId);
        } finally {
            cleanOnlineConfirmationFixture(slotId);
        }
    }

    private void assertOnlineNoShow(long holdId, long invoiceId) throws Exception {
        long appointment = jdbc.queryForObject("SELECT id FROM dbo.Appointment WHERE hold_id=?", Long.class, holdId);
        long encounter = jdbc.queryForObject("SELECT id FROM dbo.Encounter WHERE appointment_id=?", Long.class, appointment);
        long slot = jdbc.queryForObject("SELECT online_slot_id FROM dbo.Appointment WHERE id=?", Long.class, appointment);
        var request = post("/api/doctor/encounters/" + encounter + "/no-show").contentType(MediaType.APPLICATION_JSON);
        String body = "{\"reason\":\"Patient absent after slot end\"}";
        mvc.perform(request.content(body)).andExpect(status().isUnauthorized());
        mvc.perform(request.header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
        mvc.perform(post("/api/doctor/encounters/" + encounter + "/no-show").header("Authorization", "Bearer " + doctorTwoToken)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        var doctor = post("/api/doctor/encounters/" + encounter + "/no-show").header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON);
        mvc.perform(doctor.content("{\"reason\":\"   \"}")).andExpect(status().isBadRequest());
        mvc.perform(doctor.content("{\"reason\":\"" + "x".repeat(501) + "\"}")).andExpect(status().isBadRequest());
        mvc.perform(doctor.content(body)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_SHOW_TOO_EARLY"));
        jdbc.update("""
                DECLARE @ended datetime2(3)=DATEADD(second,-1,SYSUTCDATETIME());
                UPDATE dbo.OnlineSlot SET starts_at=DATEADD(minute,-20,@ended),ends_at=@ended WHERE id=?
                """, slot);
        jdbc.update("UPDATE dbo.Encounter SET status='IN_PROGRESS',started_at=SYSUTCDATETIME() WHERE id=?", encounter);
        mvc.perform(doctor.content(body)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_SHOW_NOT_ELIGIBLE"));
        jdbc.update("UPDATE dbo.Encounter SET status='PLANNED',started_at=NULL WHERE id=?", encounter);
        mvc.perform(doctor.content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NO_SHOW"))
                .andExpect(jsonPath("$.replayed").value(false));
        mvc.perform(doctor.content("{\"reason\":\"Different retry reason\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true)).andExpect(jsonPath("$.reason").value("Patient absent after slot end"));
        assertEquals("NO_SHOW", jdbc.queryForObject("SELECT status FROM dbo.Appointment WHERE id=?", String.class, appointment));
        assertEquals("NO_SHOW", jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounter));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AppointmentEvent WHERE appointment_id=? AND event_type='NO_SHOW'", Integer.class, appointment));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='NO_SHOW'", Integer.class, encounter));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='Encounter' AND entity_id=? AND action='ENCOUNTER_NO_SHOW'", Integer.class, encounter));
        assertEquals(500_000, allocatedTotal(invoiceId));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.SlotReservation WHERE hold_id=? AND slot_id=?
                """, Integer.class, holdId, slot));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RefundRequest r JOIN dbo.Payment p ON p.id=r.payment_id WHERE p.invoice_id=?
                """, Integer.class, invoiceId));
    }

    private void assertOnlineClinicalEncounter(long holdId, long invoiceId) throws Exception {
        long encounterId = jdbc.queryForObject("""
                SELECT e.id FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.hold_id=?
                """, Long.class, holdId);
        String root = "/api/doctor/encounters";
        String item = root + "/" + encounterId;
        String doctor = "Bearer " + doctorToken;
        String other = "Bearer " + doctorTwoToken;
        assertVideoRoom(holdId, encounterId);
        mvc.perform(get(root + "?date=" + workDate).header("Authorization", doctor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(root + "?date=" + workDate + "&visitMode=ONLINE").header("Authorization", doctor))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].encounterId").value(encounterId))
                .andExpect(jsonPath("$.items[0].appointmentId").isNumber());
        mvc.perform(get(root + "?date=" + workDate + "&visitMode=ONLINE").header("Authorization", other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(item).header("Authorization", other)).andExpect(status().isNotFound());
        mvc.perform(get(item + "/clinical").header("Authorization", other)).andExpect(status().isNotFound());
        mvc.perform(post(item + "/start").header("Authorization", other)
                .contentType(MediaType.APPLICATION_JSON).content("{\"presenceConfirmed\":true}"))
                .andExpect(status().isNotFound());
        mvc.perform(get(item + "/billing-summary").header("Authorization", doctor))
                .andExpect(status().isOk()).andExpect(jsonPath("$.unbilledAmount").value("0"))
                .andExpect(jsonPath("$.receivedAmount").value("500000"))
                .andExpect(jsonPath("$.invoices.length()").value(1))
                .andExpect(jsonPath("$.invoices[0].invoice.id").value(invoiceId))
                .andExpect(jsonPath("$.invoices[0].paymentStatus").value("PAID"));
        mvc.perform(get(item + "/invoices/" + invoiceId + "/print-detail").header("Authorization", doctor))
                .andExpect(status().isOk());
        mvc.perform(startRequest(encounterId).header("Authorization", doctor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(get(item + "/clinical").header("Authorization", doctor)).andExpect(status().isOk());
        mvc.perform(post(item + "/invoices").header("Authorization", doctor)
                        .header("Idempotency-Key", prefix + "online-duplicate"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ONSITE_INVOICE_ONLY"));
        completionDiagnosis(encounterId);
        mvc.perform(completeRequest(encounterId)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertVideoUnavailable(encounterId, 409);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Invoice WHERE encounter_id=?", Integer.class, encounterId));
    }

    private void assertVideoUnavailable(long encounterId, int expectedStatus) throws Exception {
        long appointmentId = jdbc.queryForObject("SELECT appointment_id FROM dbo.Encounter WHERE id=?", Long.class, encounterId);
        mvc.perform(post("/api/video/appointments/" + appointmentId + "/token").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().is(expectedStatus));
    }

    private void assertVideoRoom(long holdId, long encounterId) throws Exception {
        long appointmentId = jdbc.queryForObject("SELECT id FROM dbo.Appointment WHERE hold_id=?", Long.class, holdId);
        String path = "/api/video/appointments/" + appointmentId + "/token";
        mvc.perform(post(path)).andExpect(status().isUnauthorized());
        for (String token : java.util.List.of(patientTwoToken, doctorTwoToken)) {
            mvc.perform(post(path).header("Authorization", "Bearer " + token)).andExpect(status().isNotFound());
        }
        mvc.perform(post(path).header("Authorization", "Bearer " + cashierToken())).andExpect(status().isNotFound());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.VideoSession WHERE encounter_id=?", Integer.class, encounterId));

        var patient = videoToken(path, patientOneToken);
        var doctor = videoToken(path, doctorToken);
        var retry = videoToken(path, patientOneToken);
        var patientGrant = patient.getJSONObjectClaim("video");
        assertEquals(patientGrant.get("room"), doctor.getJSONObjectClaim("video").get("room"));
        assertEquals(patient.getSubject(), retry.getSubject());
        assertFalse(patient.getSubject().equals(doctor.getSubject()));
        assertEquals(true, patientGrant.get("roomJoin"));
        assertEquals(false, patientGrant.get("roomRecord"));
        assertEquals(false, patientGrant.get("canPublishData"));
        assertEquals(java.util.List.of("camera", "microphone"), patientGrant.get("canPublishSources"));
        assertEquals(300_000, patient.getExpirationTime().getTime() - patient.getNotBeforeTime().getTime());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.VideoSession WHERE encounter_id=?", Integer.class, encounterId));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.VideoParticipation p JOIN dbo.VideoSession s ON s.id=p.session_id WHERE s.encounter_id=?
                """, Integer.class, encounterId));
        assertVideoParticipation(appointmentId, encounterId);
        jdbc.update("UPDATE dbo.VideoSession SET status='FAILED' WHERE encounter_id=?", encounterId);
        mvc.perform(post(path).header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VIDEO_ROOM_UNAVAILABLE"));
    }

    private void assertVideoParticipation(long appointmentId, long encounterId) throws Exception {
        String root = "/api/video/appointments/" + appointmentId + "/participation/";
        String first = root + java.util.UUID.randomUUID();
        String second = root + java.util.UUID.randomUUID();
        String owner = "Bearer " + patientOneToken;
        mvc.perform(put(root + "invalid").header("Authorization", owner)).andExpect(status().isBadRequest());
        mvc.perform(put(first).header("Authorization", "Bearer " + patientTwoToken)).andExpect(status().isNotFound());
        mvc.perform(put(first).header("Authorization", owner)).andExpect(status().isNoContent());
        mvc.perform(put(first).header("Authorization", owner)).andExpect(status().isNoContent());
        mvc.perform(delete(first).header("Authorization", owner)).andExpect(status().isNoContent());
        mvc.perform(put(second).header("Authorization", owner)).andExpect(status().isNoContent());
        mvc.perform(put(first).header("Authorization", owner)).andExpect(status().isNoContent());
        mvc.perform(delete(first).header("Authorization", owner)).andExpect(status().isNoContent());
        mvc.perform(delete(second).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isNoContent());
        long session = jdbc.queryForObject("SELECT id FROM dbo.VideoSession WHERE encounter_id=?", Long.class, encounterId);
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.VideoParticipation WHERE session_id=?", Integer.class, session));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.VideoParticipation WHERE session_id=? AND left_at IS NULL", Integer.class, session));
        assertEquals("PLANNED", jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounterId));
        assertEquals("BOOKED", jdbc.queryForObject("SELECT status FROM dbo.Appointment WHERE id=?", String.class, appointmentId));
        mvc.perform(delete(second).header("Authorization", owner)).andExpect(status().isNoContent());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.VideoParticipation WHERE session_id=? AND left_at IS NULL", Integer.class, session));
    }

    private com.nimbusds.jwt.JWTClaimsSet videoToken(String path, String accessToken) throws Exception {
        var response = mvc.perform(post(path).header("Authorization", "Bearer " + accessToken))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.url").value("wss://video.example.test"))
                .andReturn().getResponse().getContentAsString();
        var jwt = com.nimbusds.jwt.SignedJWT.parse(json.readTree(response).get("token").asText());
        assertTrue(jwt.verify(new com.nimbusds.jose.crypto.MACVerifier("fixture-only-video-secret-at-least-32-bytes")));
        return jwt.getJWTClaimsSet();
    }

    private void assertOnlineSupplementalInvoice(long holdId, long holdInvoiceId) throws Exception {
        long encounter = jdbc.queryForObject("""
                SELECT e.id FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.hold_id=?
                """, Long.class, holdId);
        String doctor = "Bearer " + doctorToken;
        mvc.perform(startRequest(encounter).header("Authorization", doctor)).andExpect(status().isOk());
        long service = clinicalOrderService();
        long invoice = clsDraft(encounter, service, "online-cls1").get("invoiceId").asLong();
        assertTrue(holdInvoiceId != invoice);
        jdbc.update("UPDATE dbo.ServicePrice SET amount=300000 WHERE service_id=?", service);
        assertEquals(invoice, clsDraft(encounter, service, "online-cls2").get("invoiceId").asLong());
        mvc.perform(clsIssue(encounter, invoice, invoiceRepository.detail(encounter, invoice, false).version(),
                prefix + "online-cls-issue")).andExpect(status().isOk());
        assertEquals(2, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.InvoiceLine WHERE invoice_id=? AND line_type='CLS'
                """, Integer.class, invoice));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.InvoiceLine WHERE invoice_id=?", Integer.class, invoice));

        String cashier = "Bearer " + cashierToken();
        String detail = "/api/cashier/invoices/";
        mvc.perform(get(detail + invoice + "/detail").header("Authorization", cashier))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canCollect").value(true));
        mvc.perform(get(detail + holdInvoiceId + "/detail").header("Authorization", cashier))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ONLINE_HOLD_CASH_NOT_ALLOWED"));
        String patientCode = jdbc.queryForObject("SELECT code FROM dbo.Patient WHERE id=?", String.class, patientOneId);
        mvc.perform(get(detail + "search").param("search", patientCode).header("Authorization", cashier))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(invoice));
        mvc.perform(get("/api/doctor/encounters/" + encounter + "/billing-summary").header("Authorization", doctor))
                .andExpect(status().isOk()).andExpect(jsonPath("$.invoices.length()").value(2))
                .andExpect(jsonPath("$.receivedAmount").value("500000"));
    }

    private void assertOnlinePrevisit(long holdId) throws Exception {
        long appointmentId = jdbc.queryForObject("SELECT id FROM dbo.Appointment WHERE hold_id=?", Long.class, holdId);
        String patientPath = "/api/patient/appointments/" + appointmentId + "/previsit";
        String doctorPath = "/api/doctor/appointments/" + appointmentId + "/previsit";
        String owner = "Bearer " + patientOneToken;
        String body = """
                {"symptoms":"Đau họng","symptomProgression":"Tăng từ hôm qua","currentMedications":"  ","otherNotes":"Dị ứng giả lập"}
                """;
        var submit = post(patientPath).header("Authorization", owner).contentType(MediaType.APPLICATION_JSON);
        mvc.perform(get(patientPath)).andExpect(status().isUnauthorized());
        mvc.perform(get(patientPath).header("Authorization", owner))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("PREVISIT_NOT_FOUND"));
        mvc.perform(get(patientPath).header("Authorization", "Bearer " + patientTwoToken)).andExpect(status().isNotFound());
        mvc.perform(get(doctorPath).header("Authorization", "Bearer " + doctorTwoToken)).andExpect(status().isNotFound());
        mvc.perform(post(patientPath).header("Authorization", "Bearer " + doctorToken)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post(patientPath).header("Authorization", "Bearer " + patientTwoToken)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        mvc.perform(submit.content(body.replace("Đau họng", "x".repeat(501)))).andExpect(status().isBadRequest());
        mvc.perform(submit.content(body.replace("Tăng từ hôm qua", "  "))).andExpect(status().isBadRequest());
        jdbc.update("UPDATE dbo.Encounter SET status='IN_PROGRESS',started_at=SYSUTCDATETIME() WHERE appointment_id=?", appointmentId);
        mvc.perform(submit.content(body)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PREVISIT_SUBMISSION_CLOSED"));
        jdbc.update("UPDATE dbo.Encounter SET status='PLANNED',started_at=NULL WHERE appointment_id=?", appointmentId);

        org.mockito.Mockito.doAnswer(call -> {
            call.callRealMethod();
            throw new IllegalStateException("Fixture failure after declaration audit");
        }).when(previsit).insert(anyLong(), anyLong(), org.mockito.ArgumentMatchers.any());
        assertThrows(jakarta.servlet.ServletException.class, () -> mvc.perform(submit.content(body)));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PrevisitResponse WHERE appointment_id=?", Integer.class, appointmentId));
        reset(previsit);

        String saved = mvc.perform(submit.content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.symptoms").value("Đau họng"))
                .andExpect(jsonPath("$.symptomProgression").value("Tăng từ hôm qua"))
                .andExpect(jsonPath("$.currentMedications").doesNotExist())
                .andExpect(jsonPath("$.submittedAt").isNotEmpty()).andReturn().getResponse().getContentAsString();
        assertEquals(json.readTree(saved), json.readTree(mvc.perform(submit.content(body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()));
        mvc.perform(submit.content(body.replace("Đau họng", "Nội dung khác")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PREVISIT_ALREADY_SUBMITTED"));
        mvc.perform(get(doctorPath).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.otherNotes").value("Dị ứng giả lập"));
        mvc.perform(get(patientPath).header("Authorization", owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.symptoms").value("Đau họng"));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.AuditEvent a JOIN dbo.PrevisitResponse p ON p.id=a.entity_id
                WHERE p.appointment_id=? AND a.entity_type='PrevisitResponse'
                    AND a.action='ONLINE_PREVISIT_SUBMITTED' AND a.redacted_change IS NULL
                """, Integer.class, appointmentId));
    }

    private void assertOnlineCancellation(long holdId, long invoiceId) throws Exception {
        long appointmentId = jdbc.queryForObject("SELECT id FROM dbo.Appointment WHERE hold_id=?", Long.class, holdId);
        long encounterId = jdbc.queryForObject("SELECT id FROM dbo.Encounter WHERE appointment_id=?", Long.class, appointmentId);
        var startsAt = jdbc.queryForObject("""
                SELECT s.starts_at FROM dbo.Appointment a JOIN dbo.OnlineSlot s ON s.id=a.online_slot_id WHERE a.id=?
                """, (rs, row) -> rs.getObject(1, LocalDateTime.class), appointmentId);
        LocalDateTime cutoff = startsAt.minusHours(24);
        String path = "/api/patient/appointments/" + appointmentId + "/cancel";
        String owner = "Bearer " + patientOneToken;
        mvc.perform(get(path).header("Authorization", owner)).andExpect(status().isNotFound());
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isForbidden());
        mvc.perform(post(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization", "Bearer " + patientTwoToken)).andExpect(status().isNotFound());
        org.mockito.Mockito.doReturn(cutoff.plusNanos(1_000_000)).when(onlineCancellations).now();
        mvc.perform(post(path).header("Authorization", owner)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ONLINE_CANCELLATION_DEADLINE"));
        jdbc.update("UPDATE dbo.Encounter SET status='IN_PROGRESS',started_at=SYSUTCDATETIME() WHERE id=?", encounterId);
        mvc.perform(post(path).header("Authorization", owner)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("APPOINTMENT_NOT_CANCELLABLE"));
        jdbc.update("UPDATE dbo.Encounter SET status='PLANNED',started_at=NULL WHERE id=?", encounterId);

        org.mockito.Mockito.doReturn(cutoff.minusNanos(1_000_000)).when(onlineCancellations).now();
        org.mockito.Mockito.doAnswer(call -> {
            call.callRealMethod();
            throw new IllegalStateException("Fixture failure after refund request");
        }).when(onlineCancellations).requestRefunds(anyLong(), anyLong(), org.mockito.ArgumentMatchers.any());
        assertThrows(jakarta.servlet.ServletException.class, () -> mvc.perform(post(path).header("Authorization", owner)));
        assertEquals("BOOKED", jdbc.queryForObject("SELECT status FROM dbo.Appointment WHERE id=?", String.class, appointmentId));
        assertEquals("PLANNED", jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounterId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.SlotReservation WHERE hold_id=?", Integer.class, holdId));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RefundRequest r JOIN dbo.Payment p ON p.id=r.payment_id WHERE p.invoice_id=?
                """, Integer.class, invoiceId));

        reset(onlineCancellations);
        org.mockito.Mockito.doReturn(cutoff).when(onlineCancellations).now();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            java.util.concurrent.Callable<tools.jackson.databind.JsonNode> cancel = () -> {
                start.await();
                return json.readTree(mvc.perform(post(path).header("Authorization", owner))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
                        .andExpect(jsonPath("$.refunds.length()").value(1))
                        .andExpect(jsonPath("$.refunds[0].amount").value("500000"))
                        .andExpect(jsonPath("$.refunds[0].status").value("REQUESTED"))
                        .andReturn().getResponse().getContentAsString());
            };
            var first = executor.submit(cancel);
            var second = executor.submit(cancel);
            start.countDown();
            assertEquals(first.get(), second.get());
        }
        assertEquals(cutoff, jdbc.queryForObject("SELECT cancelled_at FROM dbo.Appointment WHERE id=?",
                (rs, row) -> rs.getObject(1, LocalDateTime.class), appointmentId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.SlotReservation WHERE hold_id=?", Integer.class, holdId));
        mvc.perform(get(path).header("Authorization", "Bearer " + patientTwoToken)).andExpect(status().isNotFound());
        mvc.perform(get(path).header("Authorization", owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.refunds.length()").value(1))
                .andExpect(jsonPath("$.refunds[0].status").value("REQUESTED"));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.Payment p JOIN dbo.PaymentAllocation pa ON pa.payment_id=p.id
                JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id JOIN dbo.RefundRequest r ON r.allocation_id=pa.id
                WHERE p.invoice_id=? AND p.status='CONFIRMED' AND p.amount=500000 AND pa.amount=500000
                    AND l.cancel_reason='APPOINTMENT_CANCELLED' AND l.amount=500000 AND r.reason='LINE_CANCELLED'
                """, Integer.class, invoiceId));
    }

    private String onlineEventStatus(long invoiceId) {
        return jdbc.queryForObject("""
                SELECT e.processing_status FROM dbo.PaymentEvent e
                JOIN dbo.PaymentRequest r ON r.id=e.payment_request_id
                WHERE r.invoice_id=? AND e.provider_event_key LIKE 'MOMO:IPN:%'
                """, String.class, invoiceId);
    }

    private void cleanOnlineConfirmationFixture(long slotId) {
        jdbc.update("""
                DELETE ae FROM dbo.AuditEvent ae JOIN dbo.PrevisitResponse pr ON pr.id=ae.entity_id
                JOIN dbo.Appointment ap ON ap.id=pr.appointment_id
                WHERE ae.entity_type='PrevisitResponse' AND ap.online_slot_id=?
                """, slotId);
        jdbc.update("DELETE pr FROM dbo.PrevisitResponse pr JOIN dbo.Appointment ap ON ap.id=pr.appointment_id WHERE ap.online_slot_id=?", slotId);
        jdbc.update("DELETE ae FROM dbo.AuditEvent ae JOIN dbo.Appointment a ON a.id=ae.entity_id WHERE ae.entity_type='Appointment' AND a.online_slot_id=?", slotId);
        jdbc.update("DELETE ee FROM dbo.EncounterEvent ee JOIN dbo.Encounter e ON e.id=ee.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.online_slot_id=?", slotId);
        jdbc.update("DELETE e FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE a.online_slot_id=?", slotId);
        jdbc.update("DELETE ae FROM dbo.AppointmentEvent ae JOIN dbo.Appointment a ON a.id=ae.appointment_id WHERE a.online_slot_id=?", slotId);
        jdbc.update("DELETE FROM dbo.Appointment WHERE online_slot_id=?", slotId);
        var ids = jdbc.queryForList("SELECT i.id FROM dbo.Invoice i JOIN dbo.BookingHold h ON h.id=i.hold_id WHERE h.slot_id=?", Long.class, slotId);
        for (long invoiceId : ids) {
            jdbc.update("DELETE a FROM dbo.AuditEvent a JOIN dbo.Payment p ON p.id=a.entity_id WHERE a.entity_type='Payment' AND p.invoice_id=?", invoiceId);
            jdbc.update("DELETE a FROM dbo.AuditEvent a JOIN dbo.RefundRequest r ON r.id=a.entity_id JOIN dbo.Payment p ON p.id=r.payment_id WHERE a.entity_type='RefundRequest' AND p.invoice_id=?", invoiceId);
            jdbc.update("DELETE r FROM dbo.RefundRequest r JOIN dbo.Payment p ON p.id=r.payment_id WHERE p.invoice_id=?", invoiceId);
            jdbc.update("DELETE a FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id WHERE p.invoice_id=?", invoiceId);
            jdbc.update("DELETE FROM dbo.Payment WHERE invoice_id=?", invoiceId);
            jdbc.update("DELETE e FROM dbo.PaymentEvent e JOIN dbo.PaymentRequest r ON r.id=e.payment_request_id WHERE r.invoice_id=?", invoiceId);
            jdbc.update("DELETE FROM dbo.PaymentRequest WHERE invoice_id=?", invoiceId);
            jdbc.update("DELETE FROM dbo.InvoiceLine WHERE invoice_id=?", invoiceId);
            jdbc.update("DELETE FROM dbo.Invoice WHERE id=?", invoiceId);
        }
        jdbc.update("DELETE a FROM dbo.AuditEvent a JOIN dbo.BookingHold h ON h.id=a.entity_id WHERE a.entity_type='BookingHold' AND h.slot_id=?", slotId);
        jdbc.update("DELETE FROM dbo.SlotReservation WHERE slot_id=?", slotId);
        jdbc.update("DELETE FROM dbo.BookingHold WHERE slot_id=?", slotId);
        jdbc.update("DELETE FROM dbo.OnlineSlot WHERE id=?", slotId);
    }

    @Test
    void onlineHoldRaceReplaysAndReclaimsExpiredSlotAtomically() throws Exception {
        jdbc.update("UPDATE dbo.WorkAssignment SET mode='ONLINE',capacity=NULL WHERE id=?", assignmentOneId);
        jdbc.update("UPDATE dbo.Room SET room_type='ONLINE' WHERE id=(SELECT room_id FROM dbo.WorkAssignment WHERE id=?)", assignmentOneId);
        jdbc.update("UPDATE dbo.ServicePrice SET visit_mode='ONLINE' WHERE doctor_id=? AND service_id=?", doctorOneId, serviceId);
        long slotId = jdbc.queryForObject("""
                INSERT dbo.OnlineSlot(assignment_id,starts_at,ends_at,is_open)
                OUTPUT INSERTED.id SELECT id,starts_at,DATEADD(minute,20,starts_at),1 FROM dbo.WorkAssignment WHERE id=?
                """, Long.class, assignmentOneId);
        try {
            String body = """
                    {"specialtyId":%d,"date":"%s","shiftId":%d,"slotId":%d}
                    """.formatted(specialtyId, workDate, shiftId, slotId);
            mvc.perform(post("/api/appointments/online/holds").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnauthorized());
            assertEquals(403, postOnlineHold(doctorToken, prefix + "wrong", body).getResponse().getStatus());
            assertEquals(400, postOnlineHold(patientOneToken, "bad key", body).getResponse().getStatus());

            var sessions = java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
            var barrier = new java.util.concurrent.CyclicBarrier(2);
            org.mockito.Mockito.doAnswer(call -> {
                assertTrue(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
                if (call.getArgument(0, String.class).startsWith("scope:")) {
                    sessions.add(jdbc.queryForObject("SELECT @@SPID", Integer.class));
                    barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
                }
                return call.callRealMethod();
            }).when(onlineHolds).lock(anyString());

            MvcResult first;
            MvcResult second;
            try (var executor = Executors.newFixedThreadPool(2)) {
                var one = executor.submit(() -> postOnlineHold(patientOneToken, prefix + "one", body));
                var two = executor.submit(() -> postOnlineHold(patientTwoToken, prefix + "two", body));
                first = one.get();
                second = two.get();
            }
            assertEquals(2, sessions.size(), first.getResponse().getContentAsString()
                    + " / " + second.getResponse().getContentAsString());
            boolean firstWon = first.getResponse().getStatus() == 200;
            MvcResult winner = firstWon ? first : second;
            MvcResult loser = firstWon ? second : first;
            assertEquals(200, winner.getResponse().getStatus());
            assertEquals(409, loser.getResponse().getStatus());
            assertEquals("ONLINE_SLOT_UNAVAILABLE", json.readTree(loser.getResponse().getContentAsString()).get("code").asString());
            String token = firstWon ? patientOneToken : patientTwoToken;
            String otherToken = firstWon ? patientTwoToken : patientOneToken;
            String key = prefix + (firstWon ? "one" : "two");
            var saved = json.readTree(winner.getResponse().getContentAsString());
            assertEquals("500000", saved.get("amount").asString());
            assertEquals(1, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.BookingHold h JOIN dbo.SlotReservation r ON r.hold_id=h.id
                    JOIN dbo.Invoice i ON i.hold_id=h.id JOIN dbo.InvoiceLine l ON l.invoice_id=i.id
                    WHERE h.slot_id=? AND h.expires_at=DATEADD(minute,5,h.created_at)
                        AND i.status='ISSUED' AND i.total_amount=500000 AND l.amount=500000
                    """, Integer.class, slotId));
            reset(onlineHolds);
            jdbc.update("UPDATE dbo.ServicePrice SET amount=550000 WHERE doctor_id=? AND service_id=?", doctorOneId, serviceId);
            assertEquals(saved, json.readTree(postOnlineHold(token, key, body).getResponse().getContentAsString()));
            assertEquals(409, postOnlineHold(otherToken, key, body).getResponse().getStatus());
            assertEquals("ONLINE_HOLD_ACTIVE", json.readTree(postOnlineHold(token, prefix + "new", body)
                    .getResponse().getContentAsString()).get("code").asString());
            assertOnlineHoldCheckout(slotId, saved, token, otherToken);
            jdbc.update("""
                    UPDATE dbo.BookingHold SET created_at=DATEADD(minute,-6,SYSUTCDATETIME()),
                        expires_at=DATEADD(minute,-1,SYSUTCDATETIME()) WHERE slot_id=?
                    """, slotId);
            mvc.perform(post("/api/appointments/online/holds/" + saved.get("code").asString() + "/momo-checkout")
                    .header("Authorization", "Bearer " + token)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ONLINE_HOLD_UNAVAILABLE"));
            org.mockito.Mockito.doAnswer(call -> {
                call.callRealMethod();
                throw new IllegalStateException("Fixture rollback after creating hold invoice");
            }).when(onlineHolds).audit(anyLong(), anyLong());
            assertThrows(jakarta.servlet.ServletException.class, () -> postOnlineHold(otherToken, prefix + "reuse", body));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.BookingHold WHERE slot_id=?", Integer.class, slotId));
            assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM dbo.BookingHold WHERE slot_id=?", String.class, slotId));
            reset(onlineHolds);
            String start = jdbc.queryForObject("SELECT starts_at FROM dbo.OnlineSlot WHERE id=?",
                    (rs, row) -> rs.getObject(1, LocalDateTime.class).toInstant(java.time.ZoneOffset.UTC).toString(), slotId);
            String auto = body.replace("\"slotId\":" + slotId, "\"startsAt\":\"" + start + "\"");
            var reused = postOnlineHold(otherToken, prefix + "reuse", auto);
            assertEquals(200, reused.getResponse().getStatus());
            var newHold = json.readTree(reused.getResponse().getContentAsString());
            assertEquals("550000", newHold.get("amount").asString());
            assertEquals(1, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.BookingHold h JOIN dbo.Invoice i ON i.hold_id=h.id
                    JOIN dbo.InvoiceLine l ON l.invoice_id=i.id
                    WHERE h.slot_id=? AND h.status='EXPIRED' AND l.status='CANCELLED' AND l.cancel_reason='BOOKING_EXPIRED'
                    """, Integer.class, slotId));
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Appointment WHERE online_slot_id=?", Integer.class, slotId));
            assertOnlineCheckoutWithholdsLateLink(newHold.get("code").asString(), otherToken);
        } finally {
            jdbc.update("DELETE FROM dbo.AuditEvent WHERE entity_type='BookingHold' AND entity_id IN (SELECT id FROM dbo.BookingHold WHERE slot_id=?)", slotId);
            jdbc.update("""
                    DELETE r FROM dbo.PaymentRequest r JOIN dbo.Invoice i ON i.id=r.invoice_id
                    JOIN dbo.BookingHold h ON h.id=i.hold_id WHERE h.slot_id=?
                    """, slotId);
            jdbc.update("DELETE FROM dbo.InvoiceLine WHERE invoice_id IN (SELECT i.id FROM dbo.Invoice i JOIN dbo.BookingHold h ON h.id=i.hold_id WHERE h.slot_id=?)", slotId);
            jdbc.update("DELETE FROM dbo.Invoice WHERE hold_id IN (SELECT id FROM dbo.BookingHold WHERE slot_id=?)", slotId);
            jdbc.update("DELETE FROM dbo.SlotReservation WHERE slot_id=?", slotId);
            jdbc.update("DELETE FROM dbo.BookingHold WHERE slot_id=?", slotId);
            jdbc.update("DELETE FROM dbo.OnlineSlot WHERE id=?", slotId);
        }
    }

    private void assertOnlineCheckoutWithholdsLateLink(String holdCode, String token) throws Exception {
        org.mockito.Mockito.doAnswer(call -> {
            jdbc.update("""
                    UPDATE dbo.BookingHold SET created_at=DATEADD(minute,-6,SYSUTCDATETIME()),
                        expires_at=DATEADD(minute,-1,SYSUTCDATETIME()) WHERE code=?
                    """, holdCode);
            return new com.suncare.clinic.modules.billing.service.MomoSandboxClient.Checkout(
                    "https://test-payment.momo.vn/pay", "late-test-qr");
        }).when(momoSandbox).createCheckout(anyString(), anyString(), org.mockito.ArgumentMatchers.eq(550_000L));
        mvc.perform(post("/api/appointments/online/holds/" + holdCode + "/momo-checkout")
                .header("Authorization", "Bearer " + token)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ONLINE_HOLD_UNAVAILABLE"));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.PaymentRequest r JOIN dbo.Invoice i ON i.id=r.invoice_id
                JOIN dbo.BookingHold h ON h.id=i.hold_id
                WHERE h.code=? AND r.status='CREATED' AND r.checkout_reference IS NULL AND r.qr_code_data IS NULL
                """, Integer.class, holdCode));
    }

    private void assertOnlineHoldCheckout(long slotId, tools.jackson.databind.JsonNode hold, String token, String otherToken)
            throws Exception {
        String path = "/api/appointments/online/holds/" + hold.get("code").asString() + "/momo-checkout";
        mvc.perform(post(path)).andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization", "Bearer " + otherToken)).andExpect(status().isNotFound());

        var providerCalls = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(call -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            providerCalls.add(call.getArgument(1, String.class));
            assertEquals(call.getArgument(0, String.class), call.getArgument(1, String.class));
            assertEquals(1, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.PaymentRequest r JOIN dbo.Invoice i ON i.id=r.invoice_id
                    JOIN dbo.BookingHold h ON h.id=i.hold_id
                    WHERE h.slot_id=? AND r.expires_at=h.expires_at AND r.created_at>=h.created_at
                      AND r.amount=h.quoted_amount AND r.merchant_request_key=?
                    """, Integer.class, slotId, call.getArgument(1, String.class)));
            if (providerCalls.size() == 1) {
                throw new com.suncare.clinic.common.exception.ApiException(
                        org.springframework.http.HttpStatus.BAD_GATEWAY, "MOMO_CHECKOUT_UNAVAILABLE", "Fixture timeout");
            }
            barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
            return new com.suncare.clinic.modules.billing.service.MomoSandboxClient.Checkout(
                    "https://test-payment.momo.vn/pay", "hold-test-qr");
        }).when(momoSandbox).createCheckout(anyString(), anyString(), org.mockito.ArgumentMatchers.eq(500_000L));
        var checkout = post(path).header("Authorization", "Bearer " + token);
        mvc.perform(checkout).andExpect(status().isBadGateway());
        try (var executor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<tools.jackson.databind.JsonNode> retry = () -> json.readTree(
                    mvc.perform(post(path).header("Authorization", "Bearer " + token)).andExpect(status().isOk())
                            .andReturn().getResponse().getContentAsString());
            var first = executor.submit(retry);
            var second = executor.submit(retry);
            var result = first.get();
            assertEquals(result, second.get());
            assertEquals(hold.get("expiresAt"), result.get("expiresAt"));
            assertEquals("hold-test-qr", result.get("qrCodeData").asString());
        }
        assertEquals(3, providerCalls.size());
        assertEquals(1, providerCalls.stream().distinct().count());
        mvc.perform(post(path).header("Authorization", "Bearer " + token)).andExpect(status().isOk());
        assertEquals(3, providerCalls.size());
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.PaymentRequest r JOIN dbo.Invoice i ON i.id=r.invoice_id
                JOIN dbo.BookingHold h ON h.id=i.hold_id
                WHERE h.slot_id=? AND r.status='PENDING' AND r.expires_at=h.expires_at
                """, Integer.class, slotId));
    }

    private MvcResult postOnlineHold(String token, String key, String body) throws Exception {
        return mvc.perform(post("/api/appointments/online/holds").header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    @Test
    void onlineSlotSearchReturnsOnlyBookablePricedSlots() throws Exception {
        var transaction = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource()));
        transaction.executeWithoutResult(tx -> {
            try {
                assertOnlineSlotSearch();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            } finally {
                tx.setRollbackOnly();
            }
        });
    }

    private void assertOnlineSlotSearch() throws Exception {
        String path = "/api/appointments/online/slots?specialtyId=" + specialtyId
                + "&date=" + workDate + "&shiftId=" + shiftId;
        String bearer = "Bearer " + patientOneToken;
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isForbidden());
        mvc.perform(get(path + "&doctorId=0").header("Authorization", bearer)).andExpect(status().isBadRequest());
        mvc.perform(get(path.replace(workDate.toString(), "2000-01-01")).header("Authorization", bearer))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_WORK_DATE"));
        mvc.perform(get(path).header("Authorization", bearer)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        jdbc.update("UPDATE dbo.WorkAssignment SET mode='ONLINE',capacity=NULL WHERE id IN (?,?)",
                assignmentOneId, assignmentTwoId);
        jdbc.update("UPDATE dbo.Room SET room_type='ONLINE' WHERE id IN (SELECT room_id FROM dbo.WorkAssignment WHERE id IN (?,?))",
                assignmentOneId, assignmentTwoId);
        long priceId = jdbc.queryForObject(
                "SELECT id FROM dbo.ServicePrice WHERE service_id=? AND doctor_id=?", Long.class, serviceId, doctorOneId);
        jdbc.update("UPDATE dbo.ServicePrice SET visit_mode='ONLINE' WHERE id=?", priceId);
        long slotId = jdbc.queryForObject("""
                INSERT dbo.OnlineSlot(assignment_id,starts_at,ends_at,is_open)
                OUTPUT INSERTED.id SELECT id,starts_at,DATEADD(minute,20,starts_at),1
                FROM dbo.WorkAssignment WHERE id=?
                """, Long.class, assignmentOneId);
        jdbc.update("""
                INSERT dbo.OnlineSlot(assignment_id,starts_at,ends_at,is_open)
                SELECT id,starts_at,DATEADD(minute,20,starts_at),1 FROM dbo.WorkAssignment WHERE id=?
                """, assignmentTwoId);
        jdbc.update("""
                INSERT dbo.OnlineSlot(assignment_id,starts_at,ends_at,is_open)
                SELECT assignment_id,ends_at,DATEADD(minute,20,ends_at),0 FROM dbo.OnlineSlot WHERE id=?
                """, slotId);

        mvc.perform(get(path).header("Authorization", bearer)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].slotId").value(slotId))
                .andExpect(jsonPath("$[0].doctorId").value(doctorOneId)).andExpect(jsonPath("$[0].amount").value("500000"))
                .andExpect(jsonPath("$[0].patientId").doesNotExist());
        mvc.perform(get(path + "&doctorId=" + doctorTwoId).header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        jdbc.update("UPDATE dbo.ServicePrice SET valid_to=(SELECT starts_at FROM dbo.OnlineSlot WHERE id=?) WHERE id=?",
                slotId, priceId);
        mvc.perform(get(path).header("Authorization", bearer)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        jdbc.update("UPDATE dbo.ServicePrice SET valid_to=NULL WHERE id=?", priceId);
        long holdId = jdbc.queryForObject("""
                INSERT dbo.BookingHold(code,patient_id,slot_id,price_id,quoted_amount,status,expires_at,idempotency_key)
                OUTPUT INSERTED.id VALUES (?,?,?,?,500000,'ACTIVE',DATEADD(minute,5,SYSUTCDATETIME()),?)
                """, Long.class, prefix + "SEARCH", patientTwoId, slotId, priceId, prefix + "search");
        jdbc.update("INSERT dbo.SlotReservation(slot_id,hold_id) VALUES (?,?)", slotId, holdId);
        mvc.perform(get(path).header("Authorization", bearer)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        jdbc.update("""
                UPDATE dbo.BookingHold SET created_at=DATEADD(minute,-6,SYSUTCDATETIME()),
                    expires_at=DATEADD(minute,-1,SYSUTCDATETIME()) WHERE id=?
                """, holdId);
        mvc.perform(get(path).header("Authorization", bearer)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.SlotReservation WHERE hold_id=?", Integer.class, holdId));
        jdbc.update("""
                UPDATE dbo.WorkSchedule SET status='DRAFT',published_at=NULL,published_by=NULL
                WHERE id=(SELECT schedule_id FROM dbo.WorkAssignment WHERE id=?)
                """, assignmentOneId);
        mvc.perform(get(path).header("Authorization", bearer)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void onlineTimetableShowsSlotsAndOnlyAssignedDoctorCanReadBasicPatient() throws Exception {
        // Roll back the online fixture before the shared cleanup removes its parent assignments.
        var transaction = new org.springframework.transaction.support.TransactionTemplate(
                new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource()));
        transaction.executeWithoutResult(tx -> {
            try {
                jdbc.update("UPDATE dbo.WorkAssignment SET mode = 'ONLINE', capacity = NULL WHERE id = ?", assignmentOneId);
                jdbc.update("UPDATE dbo.Room SET room_type = 'ONLINE' WHERE id = (SELECT room_id FROM dbo.WorkAssignment WHERE id = ?)", assignmentOneId);
                long slotId = jdbc.queryForObject("""
                        INSERT INTO dbo.OnlineSlot (assignment_id, starts_at, ends_at, is_open)
                        OUTPUT INSERTED.id SELECT id, starts_at, DATEADD(MINUTE, 20, starts_at), 1
                        FROM dbo.WorkAssignment WHERE id = ?
                        """, Long.class, assignmentOneId);
                long priceId = jdbc.queryForObject("SELECT TOP 1 id FROM dbo.ServicePrice WHERE service_id = ? AND doctor_id = ?", Long.class, serviceId, doctorOneId);
                jdbc.update("UPDATE dbo.ServicePrice SET visit_mode = 'ONLINE' WHERE id = ?", priceId);
                jdbc.update("""
                        INSERT INTO dbo.OnlineSlot (assignment_id, starts_at, ends_at, is_open)
                        SELECT assignment_id, ends_at, DATEADD(MINUTE, 20, ends_at), 1 FROM dbo.OnlineSlot WHERE id = ?
                        """, slotId);
                long holdId = jdbc.queryForObject("""
                        INSERT INTO dbo.BookingHold (code, patient_id, slot_id, price_id, quoted_amount, status,
                            expires_at, confirmed_at, idempotency_key)
                        OUTPUT INSERTED.id VALUES (?, ?, ?, ?, 500000, 'CONFIRMED',
                            DATEADD(MINUTE, 5, SYSUTCDATETIME()), SYSUTCDATETIME(), ?)
                        """, Long.class, prefix + "HOLD", patientOneId, slotId, priceId, prefix + "ONLINE");
                jdbc.update("""
                        INSERT INTO dbo.Appointment (code, patient_id, doctor_id, department_id, specialty_id,
                            visit_mode, online_slot_id, hold_id, price_id, examination_amount, status, booked_at)
                        VALUES (?, ?, ?, ?, ?, 'ONLINE', ?, ?, ?, 500000, 'BOOKED', SYSUTCDATETIME())
                        """, prefix + "ONLINE", patientOneId, doctorOneId, departmentId, specialtyId, slotId, holdId, priceId);
                String slotsUrl = "/api/doctor/appointments/timetable/" + assignmentOneId + "/slots";
                String patientUrl = "/api/doctor/appointments/timetable/slots/" + slotId + "/patient";
                mvc.perform(get(slotsUrl).header("Authorization", "Bearer " + doctorToken))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                        .andExpect(jsonPath("$[1].appointmentId").isEmpty())
                        .andExpect(jsonPath("$[0].patientName").isNotEmpty())
                        .andExpect(jsonPath("$[0].patientCode").doesNotExist());
                mvc.perform(get(patientUrl).header("Authorization", "Bearer " + doctorToken))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.patientCode").isNotEmpty())
                        .andExpect(jsonPath("$.identityNumber").doesNotExist());
                mvc.perform(get(slotsUrl).header("Authorization", "Bearer " + doctorTwoToken)).andExpect(status().isNotFound());
                mvc.perform(get(patientUrl).header("Authorization", "Bearer " + doctorTwoToken)).andExpect(status().isNotFound());
                mvc.perform(get(patientUrl).header("Authorization", "Bearer " + patientOneToken)).andExpect(status().isForbidden());
                jdbc.update("UPDATE dbo.Appointment SET status = 'CANCELLED', cancelled_at = SYSUTCDATETIME() WHERE online_slot_id = ?", slotId);
                mvc.perform(get(slotsUrl).header("Authorization", "Bearer " + doctorToken))
                        .andExpect(status().isOk()).andExpect(jsonPath("$[0].appointmentId").isEmpty());
                mvc.perform(get(patientUrl).header("Authorization", "Bearer " + doctorToken)).andExpect(status().isNotFound());
            } catch (Exception ex) {
                throw new RuntimeException(ex);
            } finally {
                tx.setRollbackOnly();
            }
        });
    }

    @Test
    void booksSelectedDoctorAndMakesRetryIdempotentWithoutLeakingAnotherPatientsBooking() throws Exception {
        String key = prefix + "-selected";
        String createdBody = mvc.perform(book(patientOneToken, key, doctorTwoId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.doctorName").value("P16 Doctor B"))
                .andExpect(jsonPath("$.examinationAmount").value("700000"))
                .andExpect(jsonPath("$.appointmentStatus").value("BOOKED"))
                .andExpect(jsonPath("$.encounterStatus").value("PLANNED"))
                .andExpect(jsonPath("$.replayed").value(false))
                .andReturn().getResponse().getContentAsString();
        var created = json.readTree(createdBody);

        String replayedBody = mvc.perform(book(patientOneToken, key, doctorTwoId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andReturn().getResponse().getContentAsString();
        var replayed = json.readTree(replayedBody);
        assertEquals(created.get("appointmentId").asLong(), replayed.get("appointmentId").asLong());
        assertEquals(created.get("encounterId").asLong(), replayed.get("encounterId").asLong());

        mvc.perform(book(patientOneToken, key, doctorOneId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        MvcResult otherPatient = mvc.perform(book(patientTwoToken, key, doctorTwoId))
                .andExpect(status().isConflict()).andReturn();
        assertFalse(otherPatient.getResponse().getContentAsString().contains(created.get("appointmentCode").asText()));
        assertEquals(1, countAppointmentsForPatients());
        assertEquals(1, countEncountersForPatients());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AppointmentEvent WHERE appointment_id = ?",
                Integer.class, created.get("appointmentId").asLong()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id = ?",
                Integer.class, created.get("encounterId").asLong()));
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.AuditEvent
                WHERE action = 'ONSITE_APPOINTMENT_BOOKED' AND entity_id = ?
                """, Integer.class, created.get("appointmentId").asLong()));
    }

    @Test
    void patientAndDoctorSchedulesOnlyExposeAppointmentsWithinTheirOwnScope() throws Exception {
        String symptoms = "Ho khan và đau họng.";
        String patientOneBooking = mvc.perform(bookWithSymptoms(patientOneToken, prefix + "-list-one", doctorOneId, symptoms))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String patientTwoBooking = mvc.perform(book(patientTwoToken, prefix + "-list-two", doctorTwoId))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long patientOneAppointmentId = json.readTree(patientOneBooking).get("appointmentId").asLong();
        long patientTwoAppointmentId = json.readTree(patientTwoBooking).get("appointmentId").asLong();

        var patientOneAppointments = json.readTree(mvc.perform(get("/api/patient/appointments")
                        .header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var patientTwoAppointments = json.readTree(mvc.perform(get("/api/patient/appointments")
                        .header("Authorization", "Bearer " + patientTwoToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var doctorOneAppointments = json.readTree(mvc.perform(get("/api/doctor/appointments")
                        .header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        var doctorTwoAppointments = json.readTree(mvc.perform(get("/api/doctor/appointments")
                        .header("Authorization", "Bearer " + doctorTwoToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertEquals(1, patientOneAppointments.size());
        assertEquals(patientOneAppointmentId, patientOneAppointments.get(0).get("appointmentId").asLong());
        assertTrue(patientOneAppointments.get(0).has("specialtyName"));
        assertFalse(patientOneAppointments.get(0).has("symptoms"));
        assertFalse(patientOneAppointments.get(0).has("examinationAmount"));
        assertEquals(1, patientTwoAppointments.size());
        assertEquals(patientTwoAppointmentId, patientTwoAppointments.get(0).get("appointmentId").asLong());
        assertTrue(patientOneAppointments.get(0).get("startsAt").asText().endsWith("+07:00"));

        assertEquals(1, doctorOneAppointments.size());
        assertEquals(patientOneAppointmentId, doctorOneAppointments.get(0).get("appointmentId").asLong());
        assertEquals("P16 Patient One", doctorOneAppointments.get(0).get("patientName").asText());
        assertEquals(1, doctorTwoAppointments.size());
        assertEquals(patientTwoAppointmentId, doctorTwoAppointments.get(0).get("appointmentId").asLong());
        assertEquals("P16 Patient Two", doctorTwoAppointments.get(0).get("patientName").asText());

        var patientOneDetail = json.readTree(mvc.perform(get("/api/patient/appointments/" + patientOneAppointmentId)
                        .header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("P16 Patient One", patientOneDetail.get("patientName").asText());
        assertEquals("P16 Doctor A", patientOneDetail.get("doctorName").asText());
        assertEquals(symptoms, patientOneDetail.get("symptoms").asText());
        assertEquals("500000", patientOneDetail.get("examinationAmount").asText());
        assertEquals("BOOKED", patientOneDetail.get("appointmentStatus").asText());

        var doctorOneDetail = json.readTree(mvc.perform(get("/api/doctor/appointments/" + patientOneAppointmentId)
                        .header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("P16 Patient One", doctorOneDetail.get("patientName").asText());
        assertEquals(symptoms, doctorOneDetail.get("symptoms").asText());

        mvc.perform(get("/api/patient/appointments/" + patientTwoAppointmentId)
                        .header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/doctor/appointments/" + patientOneAppointmentId)
                        .header("Authorization", "Bearer " + doctorTwoToken))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/doctor/appointments").header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/patient/appointments").header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/patient/appointments/" + patientOneAppointmentId)
                        .header("Authorization", "Bearer " + doctorToken))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/patient/appointments/" + patientOneAppointmentId)
                        .header("Authorization", "Bearer " + patientOneToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void automaticallySelectsLowestBookingToCapacityRatio() throws Exception {
        insertExistingAppointment(assignmentOneId, doctorOneId, patientOneId, "BASEA");
        String selectedBody = mvc.perform(book(patientTwoToken, prefix + "-balance", null))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertEquals("P16 Doctor B", json.readTree(selectedBody).get("doctorName").asText());
    }

    @Test
    void breaksEqualBookingToCapacityRatiosByDoctorCode() throws Exception {
        insertExistingAppointment(assignmentOneId, doctorOneId, patientTwoId, "TIEA");
        insertExistingAppointment(assignmentTwoId, doctorTwoId, patientOneId, "TIEB");
        String tieBody = mvc.perform(book(patientOneToken, prefix + "-tie", null))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        assertEquals("P16 Doctor A", json.readTree(tieBody).get("doctorName").asText());
    }

    @Test
    void rejectsInvalidDatesUnavailableDoctorsAndNonPatientAccounts() throws Exception {
        mvc.perform(book(patientOneToken, prefix + "-sunday", null, workDate.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WORK_DATE"));
        mvc.perform(book(patientOneToken, prefix + "-missing-doctor", 999999L))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_UNAVAILABLE"));
        mvc.perform(book(doctorToken, prefix + "-doctor-role", doctorOneId))
                .andExpect(status().isForbidden());
        mvc.perform(book(null, prefix + "-anonymous", doctorOneId))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/appointments/onsite/bookings").header("Authorization", "Bearer " + patientOneToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(
                                new OnsiteAppointmentBookingRequest(specialtyId, workDate, shiftId, doctorOneId))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    void twoPatientsCompetingForTheLastPlaceCreateOnlyOneAppointmentAndEncounter() throws Exception {
        jdbc.update("UPDATE dbo.WorkAssignment SET capacity = 1 WHERE id = ?", assignmentOneId);
        jdbc.update("UPDATE dbo.Staff SET is_active = 0 WHERE id = ?", doctorTwoId);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = executor.submit(() -> {
                start.await();
                return postBookingStatus(patientOneToken, prefix + "-race-one", doctorOneId);
            });
            Future<Integer> second = executor.submit(() -> {
                start.await();
                return postBookingStatus(patientTwoToken, prefix + "-race-two", doctorOneId);
            });
            start.countDown();
            int firstStatus = first.get();
            int secondStatus = second.get();
            assertTrue((firstStatus == 201 && secondStatus == 409) || (firstStatus == 409 && secondStatus == 201),
                    "Expected one booking and one full-capacity conflict, received " + firstStatus + " and " + secondStatus);
            assertEquals(1, countAppointmentsForPatients());
            assertEquals(1, countEncountersForPatients());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rollsBackAppointmentAndEventsWhenEncounterInsertFails() throws Exception {
        doThrow(new IllegalStateException("P16 rollback probe"))
                .when(bookingRepository).insertEncounter(anyString(), anyLong(), anyLong());

        CurrentAccountResponse patient = new CurrentAccountResponse(accountOneId, "p16-test", "PATIENT",
                patientOneId, null, java.util.List.of("PATIENT"), java.util.List.of());
        assertThrows(IllegalStateException.class, () -> bookingService.book(patient,
                new OnsiteAppointmentBookingRequest(specialtyId, workDate, shiftId, doctorOneId), prefix + "-rollback"));
        assertEquals(0, countAppointmentsForPatients());
        assertEquals(0, countEncountersForPatients());
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.AppointmentEvent event
                JOIN dbo.[Appointment] appointment ON appointment.id = event.appointment_id
                WHERE appointment.patient_id IN (?, ?)
                """, Integer.class, patientOneId, patientTwoId));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.CommandReceipt
                WHERE command_type = ? AND idempotency_key LIKE ?
                """, Integer.class, COMMAND_TYPE, prefix + "%"));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder book(
            String token, String key, Long doctorId) throws Exception {
        return book(token, key, doctorId, workDate);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder book(
            String token, String key, Long doctorId, LocalDate date) throws Exception {
        var request = post("/api/appointments/onsite/bookings")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new OnsiteAppointmentBookingRequest(specialtyId, date, shiftId, doctorId)));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return request;
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder bookWithSymptoms(
            String token, String key, Long doctorId, String symptoms) throws Exception {
        var request = post("/api/appointments/onsite/bookings")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new OnsiteAppointmentBookingRequest(
                        specialtyId, workDate, shiftId, doctorId, symptoms)));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return request;
    }

    private int postBookingStatus(String token, String key, Long doctorId) throws Exception {
        return mvc.perform(book(token, key, doctorId)).andReturn().getResponse().getStatus();
    }

    private long createPatient(String suffix) {
        long patientId = jdbc.queryForObject("""
                INSERT INTO dbo.Patient (code, full_name, sex, is_active)
                OUTPUT INSERTED.id VALUES (?, ?, 'UNKNOWN', 1)
                """, Long.class, prefix + "PAT" + suffix, "P16 Patient " + suffix);
        long accountId = jdbc.queryForObject("""
                INSERT INTO dbo.[Account] (login_name, password_hash, account_type, patient_id, status)
                OUTPUT INSERTED.id VALUES (?, ?, 'PATIENT', ?, 'ACTIVE')
                """, Long.class, "p16.patient." + suffix.toLowerCase() + "." + prefix.toLowerCase(),
                new BCryptPasswordEncoder().encode(PASSWORD), patientId);
        grantRole(accountId, "PATIENT");
        return patientId;
    }

    private long createDoctor(String suffix) {
        long staffId = jdbc.queryForObject("""
                INSERT INTO dbo.Staff (code, full_name, sex, is_active)
                OUTPUT INSERTED.id VALUES (?, ?, 'UNKNOWN', 1)
                """, Long.class, prefix + "DOC" + suffix, "P16 Doctor " + suffix);
        long accountId = jdbc.queryForObject("""
                INSERT INTO dbo.[Account] (login_name, password_hash, account_type, staff_id, status)
                OUTPUT INSERTED.id VALUES (?, ?, 'STAFF', ?, 'ACTIVE')
                """, Long.class, "p16.doctor." + suffix.toLowerCase() + "." + prefix.toLowerCase(),
                new BCryptPasswordEncoder().encode(PASSWORD), staffId);
        grantRole(accountId, "DOCTOR");
        LocalDateTime departmentStart = LocalDate.now(BUSINESS_ZONE).minusDays(60).atStartOfDay().minusHours(7);
        jdbc.update("""
                INSERT INTO dbo.StaffDepartment (staff_id, department_id, valid_from, is_primary)
                VALUES (?, ?, ?, 1)
                """, staffId, departmentId, departmentStart);
        jdbc.update("INSERT INTO dbo.StaffSpecialty (staff_id, specialty_id, is_active) VALUES (?, ?, 1)",
                staffId, specialtyId);
        return staffId;
    }

    private long createRoom(String suffix) {
        return jdbc.queryForObject("""
                INSERT INTO dbo.Room (code, name, room_type, department_id, is_active)
                OUTPUT INSERTED.id VALUES (?, 'Phòng khám P16 test', 'CONSULTATION', ?, 1)
                """, Long.class, prefix + "ROOM" + suffix, departmentId);
    }

    private long createAssignment(long scheduleId, long staffId, long roomId, int capacity) {
        LocalDateTime startsAt = workDate.atTime(shiftStart).minusHours(7);
        LocalDateTime endsAt = workDate.atTime(shiftEnd).minusHours(7);
        return jdbc.queryForObject("""
                INSERT INTO dbo.WorkAssignment (schedule_id, staff_id, room_id, specialty_id, work_date, shift_id,
                                                mode, starts_at, ends_at, capacity)
                OUTPUT INSERTED.id VALUES (?, ?, ?, ?, ?, ?, 'ONSITE', ?, ?, ?)
                """, Long.class, scheduleId, staffId, roomId, specialtyId, workDate, shiftId,
                startsAt, endsAt, capacity);
    }

    private void createPrice(long doctorId, BigDecimal amount) {
        jdbc.update("""
                INSERT INTO dbo.ServicePrice (service_id, doctor_id, visit_mode, amount, valid_from, valid_to, created_by)
                VALUES (?, ?, 'ONSITE', ?, ?, NULL, ?)
                """, serviceId, doctorId, amount,
                workDate.atTime(shiftStart).minusHours(7).minusDays(30), accountOneId);
    }

    private void grantRole(long accountId, String roleCode) {
        jdbc.update("""
                INSERT INTO dbo.AccountRole (account_id, role_id, granted_by, granted_at)
                SELECT ?, id, NULL, SYSUTCDATETIME() FROM dbo.[Role] WHERE code = ?
                """, accountId, roleCode);
    }

    private void insertExistingAppointment(long assignmentId, long doctorId, long patientId, String suffix) {
        long priceId = jdbc.queryForObject("""
                SELECT TOP 1 id FROM dbo.ServicePrice WHERE service_id = ? AND doctor_id = ?
                """, Long.class, serviceId, doctorId);
        jdbc.update("""
                INSERT INTO dbo.[Appointment] (code, patient_id, doctor_id, department_id, specialty_id,
                                               visit_mode, onsite_assignment_id, price_id, examination_amount,
                                               status, booked_at)
                VALUES (?, ?, ?, ?, ?, 'ONSITE', ?, ?, 500000, 'BOOKED', SYSUTCDATETIME())
                """, prefix + suffix, patientId, doctorId, departmentId, specialtyId, assignmentId, priceId);
    }

    private long accountIdFor(long patientId) {
        return jdbc.queryForObject("SELECT id FROM dbo.[Account] WHERE patient_id = ?", Long.class, patientId);
    }

    private long accountIdForStaff(long staffId) {
        return jdbc.queryForObject("SELECT id FROM dbo.[Account] WHERE staff_id = ?", Long.class, staffId);
    }

    private int countAppointmentsForPatients() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.[Appointment] WHERE patient_id IN (?, ?)",
                Integer.class, patientOneId, patientTwoId);
    }

    private int countEncountersForPatients() {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.Encounter encounter
                JOIN dbo.[Appointment] appointment ON appointment.id = encounter.appointment_id
                WHERE appointment.patient_id IN (?, ?)
                """, Integer.class, patientOneId, patientTwoId);
    }

    private String login(String loginName) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginName\":\"" + loginName + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("accessToken").asText();
    }

    private record ShiftTimes(LocalTime start, LocalTime end) { }

    private long labRoom;
    private long[] labSetup(boolean pay) throws Exception {
        long invoice=clsCashInvoice();
        labRoom=jdbc.queryForObject("SELECT id FROM dbo.Room WHERE code=?",Long.class,prefix+"LAB");
        long schedule=jdbc.queryForObject("INSERT dbo.WorkSchedule(department_id,period_start,period_end,status) OUTPUT INSERTED.id VALUES (?,CAST(GETDATE() AS date),CAST(GETDATE() AS date),'PUBLISHED')",Long.class,labDepartmentId);
        for(long staff:new long[]{doctorOneId,doctorTwoId}) {
            jdbc.update("INSERT dbo.AccountRole(account_id,role_id,granted_at) SELECT ?,id,SYSUTCDATETIME() FROM dbo.Role WHERE code='LAB_STAFF'",accountIdForStaff(staff));
            jdbc.update("INSERT dbo.StaffDepartment(staff_id,department_id,valid_from) VALUES (?,?,DATEADD(day,-1,SYSUTCDATETIME()))",staff,labDepartmentId);
            jdbc.update("INSERT dbo.WorkAssignment(schedule_id,staff_id,room_id,work_date,mode,starts_at,ends_at) VALUES (?,?,?,CAST(GETDATE() AS date),'LAB',DATEADD(hour,-1,SYSUTCDATETIME()),DATEADD(hour,1,SYSUTCDATETIME()))",schedule,staff,labRoom);
        }
        if(pay) mvc.perform(cashRequest(invoice,cashierToken(),prefix+"labpaid","{\"amount\":450000}")).andExpect(status().isOk());
        return jdbc.queryForList("SELECT order_id FROM dbo.InvoiceLine WHERE invoice_id=? ORDER BY id",Long.class,invoice).stream().mapToLong(Long::longValue).toArray();
    }
    private String labBody(long id,boolean present) throws Exception {
        return json.writeValueAsString(java.util.Map.of("roomId",labRoom,"version",labRepository.detail(id).version(),"patientPresent",present));
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder labRequest(long id,String action,String token,String key,String body) {
        return post("/api/lab/orders/"+id+"/"+action).header("Authorization","Bearer "+token).header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(body);
    }
    // P27.c uses the existing real SQL Server/P25 fixture; all added records are removed above.
    private long resultSetup() throws Exception {
        long id=labSetup(true)[0];
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"accept",labBody(id,true))).andExpect(status().isOk());
        mvc.perform(labRequest(id,"start",doctorToken,prefix+"start",labBody(id,false))).andExpect(status().isOk());
        long service=jdbc.queryForObject("SELECT service_id FROM dbo.ClinicalOrder WHERE id=?",Long.class,id);
        for(String[] row:new String[][]{{"N","NUMERIC","1"},{"T","TEXT","1"},{"OFF","TEXT","0"}}) {
            jdbc.update("INSERT dbo.ServiceAnalyte(service_id,code,name,default_unit,reference_text,sort_order,is_active,value_type) VALUES (?,?,?,'test-unit',NULL,?,?,?)",
                    service,row[0],"Fixture "+row[0],row[0].equals("N")?1:2,Integer.parseInt(row[2]),row[1]);
        }
        return id;
    }
    private long resultAnalyte(long id,String code) {
        return jdbc.queryForObject("SELECT a.id FROM dbo.ServiceAnalyte a JOIN dbo.ClinicalOrder o ON o.service_id=a.service_id WHERE o.id=? AND a.code=?",Long.class,id,code);
    }
    private java.util.Map<String,Object> resultBody(long id,String version,java.util.List<?> values) {
        var body=new java.util.HashMap<String,Object>();
        body.put("roomId",labRoom);body.put("orderVersion",labRepository.detail(id).version());
        body.put("version",version);body.put("description","Draft report");body.put("conclusion",null);body.put("values",values);
        return body;
    }
    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder resultRequest(long id,String token,String key,Object body) throws Exception {
        return put("/api/lab/orders/"+id+"/result/draft").header("Authorization","Bearer "+token)
                .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }
    private tools.jackson.databind.JsonNode resultSave(long id,String key,Object body) throws Exception {
        return json.readTree(mvc.perform(resultRequest(id,doctorToken,prefix+key,body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    @Test
    void clinicalResultLabReloadRetrySnapshotsAndAttachmentIdentity() throws Exception {
        long id=resultSetup(),numeric=resultAnalyte(id,"N"),text=resultAnalyte(id,"T");
        mvc.perform(get("/api/lab/orders/"+id+"/result-config").param("roomId",""+labRoom).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.analytes.length()").value(2))
                .andExpect(jsonPath("$.analytes[0].valueType").value("NUMERIC")).andExpect(jsonPath("$.analytes[1].valueType").value("TEXT"));
        mvc.perform(get("/api/lab/orders/"+id+"/result").param("roomId",""+labRoom).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").isEmpty());
        var body=resultBody(id,null,java.util.List.of(java.util.Map.of("analyteId",numeric,"numericValue",new BigDecimal("12.123456")),java.util.Map.of("analyteId",text,"textValue","Negative")));
        var first=resultSave(id,"save",body).get("result");long resultId=first.get("id").asLong();
        resultSave(id,"save",body); // Transport retry must not add a header, values, audit or receipt.
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultVersion WHERE order_id=?",Integer.class,id));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultValue WHERE result_version_id=?",Integer.class,resultId));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE entity_type='ResultVersion' AND entity_id=?",Integer.class,resultId));
        long file=jdbc.queryForObject("INSERT dbo.FileObject(cloudinary_public_id,url,resource_type,delivery_type,original_name,media_type,byte_size,uploaded_by,access_class,status) OUTPUT INSERTED.id VALUES (?,'https://example.invalid/test','IMAGE','authenticated','fixture.png','image/png',0,?,'MEDICAL','ACTIVE')",Long.class,prefix+"result",accountIdForStaff(doctorOneId));
        jdbc.update("INSERT dbo.ResultAttachment(result_version_id,file_id) VALUES (?,?)",resultId,file);
        jdbc.update("UPDATE dbo.ServiceAnalyte SET name='Changed catalog',default_unit='changed',reference_text='Unconfirmed fixture note' WHERE id=?",numeric);
        var update=resultBody(id,first.get("version").asText(),java.util.List.of(java.util.Map.of("analyteId",numeric,"numericValue",new BigDecimal("13"))));
        var second=resultSave(id,"update",update).get("result");
        assertEquals(resultId,second.get("id").asLong());assertEquals(first.get("values").get(0).get("id").asLong(),second.get("values").get(0).get("id").asLong());
        assertEquals("Fixture N",second.get("values").get(0).get("analyteName").asText());
        assertEquals("test-unit",second.get("values").get(0).get("unit").asText());assertTrue(second.get("values").get(0).get("referenceText").isNull());
        assertTrue(second.get("values").get(0).get("abnormalFlag").isNull());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultAttachment WHERE result_version_id=? AND file_id=?",Integer.class,resultId,file));
        mvc.perform(get("/api/lab/orders/"+id+"/result").param("roomId",""+labRoom).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.id").value(resultId)).andExpect(jsonPath("$.result.values.length()").value(1))
                .andExpect(jsonPath("$.result.values[0].numericValue").value(13)).andExpect(jsonPath("$.result.status").value("DRAFT"));
        assertEquals("IN_PROGRESS",labRepository.detail(id).status());
        assertEquals("STARTED",jdbc.queryForObject("SELECT status FROM dbo.ClinicalQueueEntry WHERE order_id=?",String.class,id));
    }

    @Test
    void clinicalResultImagingAndPartialTextReports() throws Exception {
        long id=resultSetup();
        var first=resultSave(id,"partial",resultBody(id,null,java.util.List.of())).get("result");
        jdbc.update("UPDATE dbo.Service SET result_type='IMAGING' WHERE id=(SELECT service_id FROM dbo.ClinicalOrder WHERE id=?)",id);
        mvc.perform(get("/api/lab/orders/"+id+"/result-config").param("roomId",""+labRoom).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.resultType").value("IMAGING")).andExpect(jsonPath("$.analytes").isEmpty());
        var body=resultBody(id,first.get("version").asText(),java.util.List.of());body.put("description","Imaging description");body.put("conclusion","Imaging conclusion");
        var saved=resultSave(id,"imaging",body).get("result");assertEquals("Imaging conclusion",saved.get("conclusion").asText());
        mvc.perform(get("/api/lab/orders/"+id+"/result").param("roomId",""+labRoom).header("Authorization","Bearer "+doctorToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.description").value("Imaging description"));
        body.put("version",saved.get("version").asText());body.put("values",java.util.List.of(java.util.Map.of("analyteId",resultAnalyte(id,"N"),"numericValue",1)));
        mvc.perform(resultRequest(id,doctorToken,prefix+"badimage",body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IMAGING_VALUES_NOT_ALLOWED"));
    }

    @Test
    void clinicalResultRejectsInvalidTypesForeignInactiveDuplicatesAndPrecision() throws Exception {
        long id=resultSetup(),n=resultAnalyte(id,"N"),t=resultAnalyte(id,"T"),off=resultAnalyte(id,"OFF");
        long foreign=jdbc.queryForObject("SELECT TOP 1 a.id FROM dbo.ServiceAnalyte a WHERE a.service_id<>(SELECT service_id FROM dbo.ClinicalOrder WHERE id=?)",Long.class,id);
        var invalid=java.util.List.of(
            java.util.List.of(java.util.Map.of("analyteId",n,"textValue","12")),
            java.util.List.of(java.util.Map.of("analyteId",t,"numericValue",12)),
            java.util.List.of(java.util.Map.of("analyteId",t,"textValue","   ")),
            java.util.List.of(java.util.Map.of("analyteId",n,"numericValue",12,"textValue","both")),
            java.util.List.of(java.util.Map.of("analyteId",n)),
            java.util.List.of(java.util.Map.of("analyteId",off,"textValue","inactive")),
            java.util.List.of(java.util.Map.of("analyteId",foreign,"numericValue",12)),
            java.util.List.of(java.util.Map.of("analyteId",n,"numericValue",12),java.util.Map.of("analyteId",n,"numericValue",13)),
            java.util.List.of(java.util.Map.of("analyteId",n,"numericValue",new BigDecimal("1.1234567"))),
            java.util.List.of(java.util.Map.of("analyteId",n,"numericValue",new BigDecimal("1000000000000"))),
            java.util.List.of(java.util.Map.of("analyteId",n,"numericValue","<0.1")),
            java.util.List.of(java.util.Map.of("analyteId",t,"textValue","x".repeat(1001))));
        int i=0;for(var values:invalid) mvc.perform(resultRequest(id,doctorToken,prefix+"invalid"+(i++),resultBody(id,null,values))).andExpect(status().isBadRequest());
        var bad=resultBody(id,null,java.util.List.of());bad.put("orderVersion","bad");
        mvc.perform(resultRequest(id,doctorToken,prefix+"badversion",bad)).andExpect(status().isBadRequest());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultVersion WHERE order_id=?",Integer.class,id));
    }

    @Test
    void clinicalResultScopeRoleRoomShiftAndRoomServiceGuards() throws Exception {
        long id=resultSetup();var body=resultBody(id,null,java.util.List.of());
        mvc.perform(get("/api/lab/orders/"+id+"/result").param("roomId",""+labRoom)).andExpect(status().isUnauthorized());
        mvc.perform(resultRequest(id,patientOneToken,prefix+"patient",body)).andExpect(status().isForbidden());
        mvc.perform(resultRequest(id,doctorTwoToken,prefix+"other",body)).andExpect(status().isNotFound());
        mvc.perform(get("/api/lab/orders/"+id+"/result-config").param("roomId",""+labRoom).header("Authorization","Bearer "+doctorTwoToken)).andExpect(status().isNotFound());
        body.put("roomId",99999999);
        mvc.perform(resultRequest(id,doctorToken,prefix+"room",body)).andExpect(status().isNotFound());body.put("roomId",labRoom);
        jdbc.update("UPDATE dbo.RoomService SET is_active=0 WHERE room_id=?",labRoom);
        mvc.perform(resultRequest(id,doctorToken,prefix+"unsupported",body)).andExpect(status().isConflict());
        jdbc.update("UPDATE dbo.RoomService SET is_active=1 WHERE room_id=?",labRoom);
        jdbc.update("UPDATE dbo.WorkAssignment SET ends_at=DATEADD(second,-1,SYSUTCDATETIME()) WHERE staff_id=? AND room_id=?",doctorOneId,labRoom);
        mvc.perform(resultRequest(id,doctorToken,prefix+"shift",body)).andExpect(status().isConflict());
        mvc.perform(get("/api/lab/orders/"+id+"/result").param("roomId",""+labRoom).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk());
        jdbc.update("DELETE dbo.AccountRole WHERE account_id=? AND role_id=(SELECT id FROM dbo.Role WHERE code='LAB_STAFF')",accountIdForStaff(doctorOneId));
        mvc.perform(resultRequest(id,doctorToken,prefix+"revoked",body)).andExpect(status().isForbidden());
    }

    @Test
    void clinicalResultRequiresStartButAllowsSavingAfterDeadline() throws Exception {
        long id=labSetup(true)[0];
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"accept",labBody(id,true))).andExpect(status().isOk());
        mvc.perform(resultRequest(id,doctorToken,prefix+"early",resultBody(id,null,java.util.List.of()))).andExpect(status().isConflict());
        mvc.perform(labRequest(id,"start",doctorToken,prefix+"start",labBody(id,false))).andExpect(status().isOk());
        jdbc.update("UPDATE dbo.ClinicalOrder SET fully_paid_at=DATEADD(day,-11,SYSUTCDATETIME()),started_at=DATEADD(day,-2,SYSUTCDATETIME()),expires_at=DATEADD(day,-1,SYSUTCDATETIME()) WHERE id=?",id);
        resultSave(id,"late",resultBody(id,null,java.util.List.of()));
        jdbc.update("UPDATE dbo.ClinicalQueueEntry SET status='DONE',closed_at=SYSUTCDATETIME() WHERE order_id=?",id);
        var current=resultRepository.latest(id);
        mvc.perform(resultRequest(id,doctorToken,prefix+"donequeue",resultBody(id,current.version(),java.util.List.of()))).andExpect(status().isConflict());
    }

    @Test
    void clinicalResultOptimisticVersionsIdempotencyAndImmutableStatuses() throws Exception {
        long id=resultSetup();var body=resultBody(id,null,java.util.List.of());
        var saved=resultSave(id,"first",body).get("result");
        mvc.perform(resultRequest(id,doctorToken,prefix+"duplicate",body)).andExpect(status().isConflict());
        body.put("description","different");
        mvc.perform(resultRequest(id,doctorToken,prefix+"first",body)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        var update=resultBody(id,saved.get("version").asText(),java.util.List.of());resultSave(id,"second",update);
        mvc.perform(resultRequest(id,doctorToken,prefix+"stale",update)).andExpect(status().isConflict());
        update.put("version",resultRepository.latest(id).version());jdbc.update("UPDATE dbo.ClinicalOrder SET indication='Concurrent change' WHERE id=?",id);
        mvc.perform(resultRequest(id,doctorToken,prefix+"staleorder",update)).andExpect(status().isConflict());
        for(String state:java.util.List.of("CONFIRMED","PUBLISHED")) {
            jdbc.update("UPDATE dbo.ResultVersion SET status=?,confirmed_by=?,confirmed_at=SYSUTCDATETIME(),published_by=?,published_at=SYSUTCDATETIME() WHERE order_id=?",state,accountIdForStaff(doctorOneId),accountIdForStaff(doctorOneId),id);
            mvc.perform(resultRequest(id,doctorToken,prefix+state,resultBody(id,resultRepository.latest(id).version(),java.util.List.of())))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RESULT_NOT_DRAFT"));
        }
    }

    @Test
    void clinicalResultRollsBackHeaderValuesAndReceiptOnFailure() throws Exception {
        long id=resultSetup();var body=resultBody(id,null,java.util.List.of(java.util.Map.of("analyteId",resultAnalyte(id,"N"),"numericValue",1)));
        doThrow(new IllegalStateException("P27 audit fault")).when(resultRepository).record(anyLong(),anyLong(),anyString(),anyString(),org.mockito.ArgumentMatchers.anyBoolean(),org.mockito.ArgumentMatchers.any());
        assertThrows(Exception.class,()->mvc.perform(resultRequest(id,doctorToken,prefix+"rollback",body)));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultVersion WHERE order_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,prefix+"rollback"));
        reset(resultRepository);var first=resultSave(id,"rollback",body).get("result");
        var update=resultBody(id,first.get("version").asText(),java.util.List.of());
        doThrow(new IllegalStateException("P27 update audit fault")).when(resultRepository).record(anyLong(),anyLong(),anyString(),anyString(),org.mockito.ArgumentMatchers.anyBoolean(),org.mockito.ArgumentMatchers.any());
        assertThrows(Exception.class,()->mvc.perform(resultRequest(id,doctorToken,prefix+"rollback2",update)));
        reset(resultRepository);assertEquals(first.get("version").asText(),resultRepository.latest(id).version());assertEquals(1,resultRepository.latest(id).values().size());
    }

    @Test
    void clinicalResultConcurrentCreationUsesIndependentSqlConnections() throws Exception {
        long id=resultSetup();var body=resultBody(id,null,java.util.List.of());
        var barrier=new java.util.concurrent.CyclicBarrier(2);var connections=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        org.mockito.Mockito.doAnswer(invocation->{connections.add(jdbc.queryForObject("SELECT @@SPID",Integer.class));barrier.await(15,java.util.concurrent.TimeUnit.SECONDS);return invocation.callRealMethod();}).when(labRepository).encounterId(id);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->mvc.perform(resultRequest(id,doctorToken,prefix+"raceA",body)).andReturn().getResponse().getStatus());
            var b=pool.submit(()->mvc.perform(resultRequest(id,doctorToken,prefix+"raceB",body)).andReturn().getResponse().getStatus());
            var statuses=new java.util.ArrayList<>(java.util.List.of(a.get(25,java.util.concurrent.TimeUnit.SECONDS),b.get(25,java.util.concurrent.TimeUnit.SECONDS)));java.util.Collections.sort(statuses);
            assertEquals(java.util.List.of(200,409),statuses);assertEquals(2,connections.size());
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ResultVersion WHERE order_id=?",Integer.class,id));
        } finally {pool.shutdownNow();reset(labRepository);}
    }

    private void previousLabDay(long id) {
        jdbc.update("UPDATE dbo.ClinicalOrder SET created_at=DATEADD(day,-1,SYSUTCDATETIME()) WHERE id=?",id);
        jdbc.update("UPDATE dbo.ClinicalQueueEntry SET checked_in_at=DATEADD(day,-1,SYSUTCDATETIME()),accepted_at=DATEADD(day,-1,SYSUTCDATETIME()) WHERE order_id=? AND status IN ('WAITING','ACCEPTED')",id);
    }

    @Test
    void labCarryoverReturnRepeatedlyPreservesOrderEncounterPaymentAndDeadline() throws Exception {
        long id=labSetup(true)[0];
        long encounter=labRepository.encounterId(id);
        var original=jdbc.queryForMap("SELECT encounter_id,fully_paid_at,validity_days,expires_at FROM dbo.ClinicalOrder WHERE id=?",id);
        int payments=jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PaymentAllocation pa JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id WHERE l.order_id=?",Integer.class,id);
        for(int round=0;round<2;round++) {
            mvc.perform(labRequest(id,"accept",doctorToken,prefix+"before"+round,labBody(id,true))).andExpect(status().isOk());
            previousLabDay(id);
            carryover.refresh(labRoom);
            assertEquals("READY",labRepository.detail(id).status());
            assertTrue(labRepository.detail(id).pending());
            assertEquals("WAITING_CLS",jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
            assertEquals(round+1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=? AND status='DEFERRED' AND closed_at IS NOT NULL",Integer.class,id));
            carryover.refresh(labRoom);
            assertEquals(round+1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=?",Integer.class,id));
        }
        String body=labBody(id,true);
        mvc.perform(labRequest(id,"accept",doctorTwoToken,prefix+"return",body)).andExpect(status().isOk()).andExpect(jsonPath("$.pending").value(false));
        mvc.perform(labRequest(id,"accept",doctorTwoToken,prefix+"return",body)).andExpect(status().isOk());
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"duplicate",labBody(id,true))).andExpect(status().isConflict());
        assertEquals(3,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=?",Integer.class,id));
        assertEquals(original,jdbc.queryForMap("SELECT encounter_id,fully_paid_at,validity_days,expires_at FROM dbo.ClinicalOrder WHERE id=?",id));
        assertEquals(payments,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.PaymentAllocation pa JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id WHERE l.order_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='WAITING_CLS'",Integer.class,encounter));
        mvc.perform(labRequest(id,"start",doctorTwoToken,prefix+"returnStart",labBody(id,false))).andExpect(status().isOk());
        assertEquals("WAITING_CLS",jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,encounter));
    }

    @Test
    void labCarryoverDoesNotMoveStartedExpiredUnpaidOrTodayOrders() throws Exception {
        long[] ids=labSetup(true);
        mvc.perform(labRequest(ids[0],"accept",doctorToken,prefix+"accept",labBody(ids[0],true))).andExpect(status().isOk());
        mvc.perform(labRequest(ids[0],"start",doctorToken,prefix+"start",labBody(ids[0],false))).andExpect(status().isOk());
        previousLabDay(ids[0]);
        carryover.refresh(labRoom);
        assertEquals("IN_PROGRESS",labRepository.detail(ids[0]).status());
        assertFalse(labRepository.detail(ids[0]).pending());
        assertFalse(labRepository.detail(ids[1]).pending());
        previousLabDay(ids[1]);
        jdbc.update("UPDATE dbo.InvoiceLine SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancel_reason='ORDER_CANCELLED' WHERE order_id=?",ids[1]);
        carryover.refresh(labRoom);
        mvc.perform(get("/api/lab/orders?roomId="+labRoom).header("Authorization","Bearer "+doctorTwoToken)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        jdbc.update("UPDATE dbo.InvoiceLine SET status='ACTIVE',cancelled_at=NULL,cancel_reason=NULL WHERE order_id=?",ids[1]);
        jdbc.update("UPDATE dbo.ClinicalOrder SET fully_paid_at=DATEADD(day,-11,SYSUTCDATETIME()),expires_at=DATEADD(day,-1,SYSUTCDATETIME()) WHERE id=?",ids[1]);
        carryover.refresh(labRoom);
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=?",Integer.class,ids[1]));
        mvc.perform(get("/api/lab/orders?roomId="+labRoom).header("Authorization","Bearer "+doctorTwoToken)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void labCarryoverUnqueuedPreviousDayAndRollbackAreAtomic() throws Exception {
        long[] ids=labSetup(true);long id=ids[0];
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"accept",labBody(id,true))).andExpect(status().isOk());
        previousLabDay(id);
        previousLabDay(ids[1]);
        org.mockito.Mockito.doAnswer(call->{call.callRealMethod();throw new IllegalStateException("P26 audit rollback");})
            .when(labRepository).carryover(org.mockito.ArgumentMatchers.eq(id),anyLong(),org.mockito.ArgumentMatchers.any());
        assertThrows(Exception.class,()->carryover.refresh(labRoom));
        assertEquals("IN_PROGRESS",jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,labRepository.encounterId(id)));
        assertEquals("ACCEPTED",labRepository.detail(id).status());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=? AND status='DEFERRED'",Integer.class,id));
        reset(labRepository);
        mvc.perform(get("/api/lab/orders?roomId="+labRoom).header("Authorization","Bearer "+doctorToken))
            .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == "+id+")].pending").value(org.hamcrest.Matchers.contains(true)));
        assertEquals("WAITING_CLS",jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,labRepository.encounterId(id)));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=?",Integer.class,ids[1]));
    }

    @Test
    void labCarryoverUsesVietnamMidnightRatherThanUtcDate() throws Exception {
        long id=labSetup(true)[0];
        var midnight=labRepository.now().toInstant(java.time.ZoneOffset.UTC).atZone(BUSINESS_ZONE)
            .toLocalDate().atStartOfDay(BUSINESS_ZONE).withZoneSameInstant(java.time.ZoneOffset.UTC).toLocalDateTime();
        jdbc.update("UPDATE dbo.ClinicalOrder SET created_at=? WHERE id=?",midnight,id);
        assertFalse(labRepository.detail(id).pending());
        jdbc.update("UPDATE dbo.ClinicalOrder SET created_at=? WHERE id=?",midnight.minusNanos(1000000),id);
        assertTrue(labRepository.detail(id).pending());
        carryover.refresh(labRoom);
        assertEquals("WAITING_CLS",jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?",String.class,labRepository.encounterId(id)));
    }

    @Test
    void labCarryoverRacesStartAcrossIndependentSqlSessions() throws Exception {
        long id=labSetup(true)[0];
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"accept",labBody(id,true))).andExpect(status().isOk());
        previousLabDay(id);
        String body=labBody(id,false);
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(call->{sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class));barrier.await(15,java.util.concurrent.TimeUnit.SECONDS);return call.callRealMethod();})
            .when(labRepository).encounterId(anyLong());
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            var start=pool.submit(()->mvc.perform(labRequest(id,"start",doctorToken,prefix+"raceStart",body)).andReturn().getResponse().getStatus());
            var rollover=pool.submit(()->{carryover.refresh(labRoom);return true;});
            int code=start.get(30,java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(rollover.get(30,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(2,sessions.size());
            assertEquals(409,code);
            assertEquals("READY",labRepository.detail(id).status());
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=? AND status='DEFERRED'",Integer.class,id));
        } finally {pool.shutdownNow();reset(labRepository);}
    }

    @Test
    void labAcceptStartReloadAndReplayPreserveAssignment() throws Exception {
        long[] orders=labSetup(true); long id=orders[0];
        mvc.perform(get("/api/lab/orders?roomId="+labRoom).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=?",Integer.class,id));
        String body=labBody(id,true);
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"accept",body)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"accept",body)).andExpect(status().isOk());
        mvc.perform(get("/api/lab/orders/"+id+"?roomId="+labRoom).header("Authorization","Bearer "+doctorTwoToken)).andExpect(status().isNotFound());
        mvc.perform(labRequest(id,"start",doctorTwoToken,prefix+"wrong",labBody(id,false))).andExpect(status().isConflict());
        body=labBody(id,false);
        mvc.perform(labRequest(id,"start",doctorToken,prefix+"start",body)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        mvc.perform(labRequest(id,"start",doctorToken,prefix+"start",body)).andExpect(status().isOk());
        mvc.perform(labRequest(orders[1],"accept",doctorToken,prefix+"second-accept",labBody(orders[1],true))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        mvc.perform(labRequest(orders[1],"start",doctorToken,prefix+"second-start",labBody(orders[1],false))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id IN (?,?) AND accepted_by=? AND status='STARTED'",Integer.class,id,orders[1],doctorOneId));
        jdbc.update("UPDATE dbo.ClinicalOrder SET fully_paid_at=DATEADD(day,-20,SYSUTCDATETIME()),expires_at=DATEADD(day,-10,SYSUTCDATETIME()) WHERE id=?",id);
        mvc.perform(get("/api/lab/orders/"+id+"?roomId="+labRoom).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk()).andExpect(jsonPath("$.acceptedBy").value(doctorOneId));
        mvc.perform(get("/api/lab/orders?roomId="+labRoom).header("Authorization","Bearer "+doctorTwoToken)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=? AND status='STARTED'",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrderEvent WHERE order_id=? AND to_status='IN_PROGRESS'",Integer.class,id));
    }
    @Test
    void labRejectsUnpaidWrongRoomOutsideShiftAndInvalidRole() throws Exception {
        long id=labSetup(false)[0];
        mvc.perform(get("/api/lab/orders?roomId="+labRoom).header("Authorization","Bearer "+doctorToken)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"unpaid",labBody(id,true))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAB_PAYMENT_REQUIRED"));
        mvc.perform(get("/api/lab/assignments")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/lab/assignments").header("Authorization","Bearer "+patientOneToken)).andExpect(status().isForbidden());
        jdbc.update("UPDATE dbo.WorkAssignment SET ends_at=DATEADD(minute,-1,SYSUTCDATETIME()) WHERE staff_id=? AND mode='LAB'",doctorOneId);
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"shift",labBody(id,true))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAB_NOT_ON_DUTY"));
        mvc.perform(labRequest(id,"accept",doctorTwoToken,prefix+"room",labBody(id,true).replace("\"roomId\":"+labRoom,"\"roomId\":99999999"))).andExpect(status().isConflict());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=?",Integer.class,id));
    }
    @Test
    void labExpiryVersionPresenceAndCancelledLineAreCheckedUnderLock() throws Exception {
        long id=labSetup(true)[0];
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"presence",labBody(id,false))).andExpect(status().isBadRequest());
        String old=labBody(id,true);jdbc.update("UPDATE dbo.ClinicalOrder SET indication='Changed' WHERE id=?",id);
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"stale",old)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAB_VERSION_CONFLICT"));
        jdbc.update("UPDATE dbo.InvoiceLine SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancel_reason='ORDER_CANCELLED' WHERE order_id=?",id);
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"cancel",labBody(id,true))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAB_PAYMENT_REQUIRED"));
        jdbc.update("UPDATE dbo.InvoiceLine SET status='ACTIVE',cancelled_at=NULL,cancel_reason=NULL WHERE order_id=?",id);
        jdbc.update("UPDATE dbo.ClinicalOrder SET fully_paid_at=DATEADD(day,-20,SYSUTCDATETIME()),expires_at=SYSUTCDATETIME() WHERE id=?",id);
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"expired",labBody(id,true))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAB_ORDER_EXPIRED"));
        jdbc.update("UPDATE dbo.ClinicalOrder SET expires_at=DATEADD(day,1,SYSUTCDATETIME()) WHERE id=?",id);
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"accept",labBody(id,true))).andExpect(status().isOk());
        jdbc.update("UPDATE dbo.ClinicalOrder SET expires_at=SYSUTCDATETIME() WHERE id=?",id);
        mvc.perform(labRequest(id,"start",doctorToken,prefix+"late",labBody(id,false))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAB_ORDER_EXPIRED"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE id=? AND started_at IS NOT NULL",Integer.class,id));
    }
    @Test
    void labAuditFailureRollsBackQueueStateEventsAndReceipt() throws Exception {
        long id=labSetup(true)[0];String body=labBody(id,true);
        doThrow(new IllegalStateException("P25 audit failure")).when(labRepository).event(org.mockito.ArgumentMatchers.eq(id),anyLong(),anyString(),anyString(),org.mockito.ArgumentMatchers.any());
        assertThrows(Exception.class,()->mvc.perform(labRequest(id,"accept",doctorToken,prefix+"rollback",body)));
        assertEquals("READY",labRepository.detail(id).status());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.CommandReceipt WHERE idempotency_key=?",Integer.class,prefix+"rollback"));
        reset(labRepository);
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"rollback",body)).andExpect(status().isOk());
        jdbc.update("DELETE dbo.AccountRole WHERE account_id=? AND role_id=(SELECT id FROM dbo.Role WHERE code='LAB_STAFF')",accountIdForStaff(doctorOneId));
        mvc.perform(labRequest(id,"start",doctorToken,prefix+"revoked",labBody(id,false))).andExpect(status().isForbidden());
    }

    @Test
    void labStartChecksExactExpiryBoundaryAndRollsBackWhenAuditFails() throws Exception {
        long id=labSetup(true)[0];
        mvc.perform(labRequest(id,"accept",doctorToken,prefix+"accept",labBody(id,true))).andExpect(status().isOk());
        var expiry=labRepository.now().plusSeconds(30);
        jdbc.update("UPDATE dbo.ClinicalOrder SET expires_at=? WHERE id=?",expiry,id);
        org.mockito.Mockito.doReturn(expiry).when(labRepository).now();
        mvc.perform(labRequest(id,"start",doctorToken,prefix+"at-expiry",labBody(id,false))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAB_ORDER_EXPIRED"));
        org.mockito.Mockito.doReturn(expiry.minusNanos(1000000)).when(labRepository).now();
        String body=labBody(id,false);
        doThrow(new IllegalStateException("P25 start audit failure")).when(labRepository).event(org.mockito.ArgumentMatchers.eq(id),anyLong(),anyString(),org.mockito.ArgumentMatchers.eq("IN_PROGRESS"),org.mockito.ArgumentMatchers.any());
        assertThrows(Exception.class,()->mvc.perform(labRequest(id,"start",doctorToken,prefix+"start",body)));
        assertEquals("ACCEPTED",labRepository.detail(id).status());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE id=? AND started_at IS NOT NULL",Integer.class,id));
        reset(labRepository);org.mockito.Mockito.doReturn(expiry.minusNanos(1000000)).when(labRepository).now();
        mvc.perform(labRequest(id,"start",doctorToken,prefix+"start",body)).andExpect(status().isOk());
        assertEquals(expiry.minusNanos(1000000),jdbc.queryForObject("SELECT started_at FROM dbo.ClinicalOrder WHERE id=?",LocalDateTime.class,id));
    }
    @Test
    void labTwoStaffCannotAcceptSameOrderAcrossSqlSessions() throws Exception { labRace(false); }
    @Test
    void labOneStaffCanAcceptTwoOrdersAcrossSqlSessions() throws Exception { labRace(true); }
    private void labRace(boolean sameStaff) throws Exception {
        long[] ids=labSetup(true);
        if(sameStaff) {
            long encounter=previousEncounter(patientTwoId,doctorOneId,"LABRACE","IN_PROGRESS");
            long service=jdbc.queryForObject("SELECT id FROM dbo.Service WHERE code=?",Long.class,prefix+"CLS");
            var extra=clsDraft(encounter,service,"lab-extra");long invoice=extra.get("invoiceId").asLong();
            mvc.perform(clsIssue(encounter,invoice,invoiceRepository.detail(encounter,invoice,false).version(),prefix+"lab-extra-issue")).andExpect(status().isOk());
            mvc.perform(cashRequest(invoice,doctorTwoToken,prefix+"lab-extra-paid","{\"amount\":800000}")).andExpect(status().isOk());
            ids[1]=extra.get("id").asLong();
        }
        String firstBody=labBody(ids[0],true);String secondBody=labBody(sameStaff?ids[1]:ids[0],true);
        var sessions=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var barrier=new java.util.concurrent.CyclicBarrier(2);
        org.mockito.Mockito.doAnswer(call->{sessions.add(jdbc.queryForObject("SELECT @@SPID",Integer.class));barrier.await(15,java.util.concurrent.TimeUnit.SECONDS);return call.callRealMethod();})
            .when(labRepository).encounterId(anyLong());
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->mvc.perform(labRequest(ids[0],"accept",doctorToken,prefix+"race1",firstBody)).andReturn().getResponse().getStatus());
            var b=pool.submit(()->mvc.perform(labRequest(sameStaff?ids[1]:ids[0],"accept",sameStaff?doctorToken:doctorTwoToken,prefix+"race2",secondBody)).andReturn().getResponse().getStatus());
            var codes=new java.util.ArrayList<>(java.util.List.of(a.get(30,java.util.concurrent.TimeUnit.SECONDS),b.get(30,java.util.concurrent.TimeUnit.SECONDS)));codes.sort(Integer::compareTo);
            assertEquals(sameStaff?java.util.List.of(200,200):java.util.List.of(200,409),codes);assertEquals(2,sessions.size());
            assertEquals(sameStaff?2:1,jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalQueueEntry WHERE order_id IN (?,?) AND status='ACCEPTED'",Integer.class,ids[0],ids[1]));
        } finally {pool.shutdownNow();reset(labRepository);}
    }
}
