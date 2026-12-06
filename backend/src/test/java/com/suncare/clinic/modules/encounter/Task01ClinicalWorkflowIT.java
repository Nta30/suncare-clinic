package com.suncare.clinic.modules.encounter;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in against existing Test accounts/visits only. Never seeds, mocks or cleans up clinical data. */
@EnabledIfSystemProperty(named = "suncare.task01.existing", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:sqlserver://127.0.0.1:1433;databaseName=SuncareClinicMigrationTest;integratedSecurity=true;authenticationScheme=NativeAuthentication;encrypt=true;trustServerCertificate=true",
        "spring.flyway.enabled=false", "spring.sql.init.mode=never", "suncare.bootstrap.admin.enabled=false",
        "suncare.clinical.carryover-enabled=false", "suncare.clinical.expiry-enabled=false", "suncare.sepay.enabled=false"
})
class Task01ClinicalWorkflowIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    final HttpClient http = HttpClient.newHttpClient();
    long encounterId;
    String doctor;
    String patient;
    String otherDoctor;

    @BeforeEach void existingDataOnly() throws Exception {
        assertEquals("SuncareClinicMigrationTest", jdbc.queryForObject("SELECT DB_NAME()", String.class));
        encounterId = Long.parseLong(required("SUNCARE_TASK01_PENDING_ENCOUNTER"));
        doctor = login(required("SUNCARE_TASK01_DOCTOR_LOGIN"), required("SUNCARE_TASK01_DOCTOR_PASSWORD"));
        patient = login(required("SUNCARE_TASK01_PATIENT_LOGIN"), required("SUNCARE_TASK01_PATIENT_PASSWORD"));
        otherDoctor = login(required("SUNCARE_TASK01_OTHER_DOCTOR_LOGIN"), required("SUNCARE_TASK01_OTHER_DOCTOR_PASSWORD"));
        assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ClinicalOrder WHERE encounter_id=? AND status<>'CANCELLED'", Integer.class, encounterId) > 0);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Diagnosis WHERE encounter_id=? AND diagnosis_type='FINAL'", Integer.class, encounterId));
        assertTrue(java.util.Set.of("IN_PROGRESS", "WAITING_CLS").contains(
                jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounterId)));
    }

    @AfterEach void revokeOnlyOwnTestSessions() throws Exception {
        for (String token : new String[]{doctor, patient, otherDoctor}) {
            if (token != null) assertEquals(204, request("POST", "/api/auth/logout", token, null).statusCode());
        }
    }

    @Test void printRequiresFinalAndDoesNotWriteClinicalData() throws Exception {
        var before = version();
        var response = request("GET", root()+"/clinical/print-detail", doctor, null);
        assertEquals(409, response.statusCode());
        assertEquals("FINAL_DIAGNOSIS_REQUIRED", json.readTree(response.body()).path("code").asString());
        assertArrayEquals(before, version());
    }

    @Test void patientAndGuestCannotReadDoctorPrintDocument() throws Exception {
        assertEquals(403, request("GET", root()+"/clinical/print-detail", patient, null).statusCode());
        assertEquals(401, request("GET", root()+"/clinical/print-detail", null, null).statusCode());
        assertEquals(404, request("GET", root()+"/clinical/print-detail", otherDoctor, null).statusCode());
        assertEquals(404, request("GET", "/api/doctor/encounters/9223372036854775807/clinical/print-detail", doctor, null).statusCode());
    }

    @Test void treatmentCannotBeWrittenBeforeAllCurrentResultsAreReviewed() throws Exception {
        var response = request("GET", root()+"/clinical", doctor, null);
        assertEquals(200, response.statusCode());
        JsonNode notes = json.readTree(response.body()).path("notes");
        Map<String, Object> body = new LinkedHashMap<>();
        for (String field : new String[]{"chiefComplaint", "examinationNote", "followupNote", "historyOfPresentIllness", "version"}) {
            body.put(field, notes.path(field).isNull() ? null : notes.path(field).asString());
        }
        body.put("treatmentPlan", "Rejected request before CLS review");
        var before = version();
        var denied = request("PUT", root()+"/clinical/notes", doctor, body);
        assertEquals(409, denied.statusCode());
        String status = jdbc.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounterId);
        assertEquals("WAITING_CLS".equals(status) ? "ENCOUNTER_NOT_IN_PROGRESS" : "CLINICAL_TREATMENT_NOT_READY",
                json.readTree(denied.body()).path("code").asString());
        assertArrayEquals(before, version());
    }

    @Test void readyOrdersHaveFullyPaidActiveLinesAndNoDuplicateActiveQueues() {
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id
                JOIN dbo.Invoice i ON i.id=l.invoice_id
                OUTER APPLY (SELECT COALESCE(SUM(a.amount),0) paid FROM dbo.PaymentAllocation a
                    JOIN dbo.Payment p ON p.id=a.payment_id WHERE a.invoice_line_id=l.id AND p.status='CONFIRMED') x
                WHERE o.encounter_id=? AND o.status='READY'
                  AND (i.status<>'ISSUED' OR l.status<>'ACTIVE' OR x.paid-COALESCE((SELECT SUM(r.amount) FROM dbo.Refund r
                    JOIN dbo.RefundRequest rr ON rr.id=r.request_id JOIN dbo.PaymentAllocation pa ON pa.id=rr.allocation_id
                    WHERE pa.invoice_line_id=l.id),0)<l.amount OR o.fully_paid_at IS NULL OR o.expires_at IS NULL)
                """, Integer.class, encounterId));
        assertEquals(0, jdbc.queryForObject("""
                SELECT COUNT(*) FROM (SELECT q.order_id FROM dbo.ClinicalQueueEntry q
                JOIN dbo.ClinicalOrder o ON o.id=q.order_id WHERE o.encounter_id=? AND q.status IN ('WAITING','ACCEPTED','STARTED')
                GROUP BY q.order_id HAVING COUNT(*)>1) x
                """, Integer.class, encounterId));
    }

    byte[] version() { return jdbc.queryForObject("SELECT version FROM dbo.Encounter WHERE id=?", byte[].class, encounterId); }
    String root() { return "/api/doctor/encounters/"+encounterId; }
    String required(String key) { return java.util.Objects.requireNonNull(System.getenv(key), "Missing local setting: "+key); }
    String login(String login, String password) throws Exception {
        var result = request("POST", "/api/auth/login", null, Map.of("loginName", login, "password", password));
        assertEquals(200, result.statusCode(), "Existing Test account must be able to log in");
        return json.readTree(result.body()).path("accessToken").asString();
    }
    HttpResponse<String> request(String method, String path, String token, Object body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
                .header("Idempotency-Key", UUID.randomUUID().toString());
        if (token != null) request.header("Authorization", "Bearer "+token);
        if (body != null) request.header("Content-Type", "application/json");
        return http.send(request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(), HttpResponse.BodyHandlers.ofString());
    }
}
