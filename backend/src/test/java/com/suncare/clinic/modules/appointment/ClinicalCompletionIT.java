package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.flyway.enabled=false", "suncare.clinical.carryover-enabled=false",
        "suncare.billing.facility-name=P20 Test Clinic", "suncare.billing.facility-address=P20 fictional address"})
class ClinicalCompletionIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate db;
    @Autowired private PlatformTransactionManager transactions;
    private long encounter, order, result, actor;
    private MockMvc client;
    private EncounterRepository repository;
    private String token, prefix;

    private Object field(String name) throws Exception {
        var f = OnsiteAppointmentBookingIT.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(this);
    }

    private Object fixture(String name, Class<?>[] types, Object... args) throws Exception {
        var m = OnsiteAppointmentBookingIT.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(this, args);
    }

    private void ready() throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        client = (MockMvc) field("mvc");
        repository = (EncounterRepository) field("encounterRepository");
        token = (String) field("doctorToken");
        prefix = (String) field("prefix");
        encounter = (long) fixture("completionReady", new Class<?>[0]);
        actor = (long) fixture("accountIdForStaff", new Class<?>[]{long.class}, field("doctorOneId"));
        long service = (long) fixture("clinicalOrderService", new Class<?>[0]);
        // Fictional completed order/result fixtures; production Lab publication is covered separately.
        order = db.queryForObject("""
                INSERT dbo.ClinicalOrder(code,encounter_id,service_id,performing_department_id,ordered_by,indication,status)
                OUTPUT INSERTED.id VALUES (?,?,?,?,?,N'P28 completion fixture','COMPLETED')
                """, Long.class, prefix + "CLS", encounter, service, field("labDepartmentId"), actor);
        result = db.queryForObject("""
                INSERT dbo.ResultVersion(order_id,version_no,status,description,authored_by,confirmed_by,confirmed_at,published_by,published_at)
                OUTPUT INSERTED.id VALUES (?,1,'PUBLISHED',N'Fictional result',?,?,SYSUTCDATETIME(),?,SYSUTCDATETIME())
                """, Long.class, order, actor, actor, actor);
    }

    private MockHttpServletRequestBuilder complete() {
        return post("/api/doctor/encounters/" + encounter + "/complete")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"completionConfirmed\":true}");
    }

    private void review(long id) throws Exception {
        String version = db.queryForObject("SELECT version FROM dbo.ResultVersion WHERE id=?",
                (rs, n) -> java.util.Base64.getEncoder().encodeToString(rs.getBytes(1)), id);
        client.perform(post("/api/doctor/encounters/" + encounter + "/clinical-results/" + id + "/review")
                .header("Authorization", "Bearer " + token).header("Idempotency-Key", prefix + "review" + id)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":\"" + version + "\",\"assessment\":\"Đã đọc kết quả giả\"}"))
                .andExpect(status().isOk());
    }

    private void blocked(String code) throws Exception {
        client.perform(complete()).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(code));
    }

    @AfterEach void cleanupCompletion() {
        if (repository != null) reset(repository);
        if (actor != 0) db.update("DELETE dbo.AuditEvent WHERE actor_id=? AND action='ENCOUNTER_RESUMED'", actor);
        if (encounter != 0) {
            db.update("""
                    DELETE f FROM dbo.Refund f JOIN dbo.RefundRequest rr ON rr.id=f.request_id
                    JOIN dbo.PaymentAllocation pa ON pa.id=rr.allocation_id
                    JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id JOIN dbo.Invoice i ON i.id=l.invoice_id
                    WHERE i.encounter_id=?
                    """, encounter);
            db.update("""
                DELETE dbo.RefundRequest WHERE allocation_id IN
                (SELECT pa.id FROM dbo.PaymentAllocation pa JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id
                 JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?)
                """, encounter);
        }
    }

    @Test void completesReviewedCurrentVersionAndReplaysWithoutChangingResults() throws Exception {
        ready();
        blocked("CLINICAL_RESULTS_NOT_REVIEWED");
        review(result);
        byte[] version = db.queryForObject("SELECT version FROM dbo.ResultVersion WHERE id=?", byte[].class, result);
        client.perform(complete()).andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(false));
        client.perform(complete()).andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        assertArrayEquals(version, db.queryForObject("SELECT version FROM dbo.ResultVersion WHERE id=?", byte[].class, result));
        assertEquals("COMPLETED", db.queryForObject("SELECT a.status FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?", String.class, encounter));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='COMPLETED'", Integer.class, encounter));
    }

    @Test void pendingOrdersAndMissingPublishedResultBlockEvenWithOtherReviewedOrder() throws Exception {
        ready(); review(result);
        long additional = db.queryForObject("""
                INSERT dbo.ClinicalOrder(code,encounter_id,service_id,performing_department_id,ordered_by,indication,status)
                OUTPUT INSERTED.id SELECT ?,encounter_id,service_id,performing_department_id,ordered_by,N'Additional fixture','READY'
                FROM dbo.ClinicalOrder WHERE id=?
                """, Long.class, prefix + "CLS2", order);
        blocked("CLINICAL_RESULTS_NOT_REVIEWED");
        db.update("UPDATE dbo.ClinicalOrder SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancel_reason='CLINICAL_DECISION' WHERE id=?", additional);
        for (String state : new String[]{"PENDING_PAYMENT", "READY", "QUEUED", "ACCEPTED", "IN_PROGRESS"}) {
            db.update("UPDATE dbo.ClinicalOrder SET status=? WHERE id=?", state, order);
            blocked("CLINICAL_RESULTS_NOT_REVIEWED");
        }
        db.update("UPDATE dbo.ClinicalOrder SET status='COMPLETED' WHERE id=?", order);
        db.update("DELETE dbo.ClinicalReview WHERE encounter_id=?", encounter);
        db.update("DELETE dbo.ResultVersion WHERE id=?", result);
        blocked("CLINICAL_RESULTS_NOT_REVIEWED");
    }

    @Test void latestPublishedNeedsReviewWhileDraftSuccessorDoesNotHideCurrent() throws Exception {
        ready(); review(result);
        long next = db.queryForObject("""
                INSERT dbo.ResultVersion(order_id,version_no,replaces_version_id,status,description,correction_reason,authored_by)
                OUTPUT INSERTED.id VALUES (?,2,?,'DRAFT',N'Fixture only',N'Fixture successor',?)
                """, Long.class, order, result, actor);
        assertTrue(repository.clinicalResultsReviewed(encounter));
        db.update("UPDATE dbo.ResultVersion SET status='PUBLISHED',confirmed_by=?,confirmed_at=SYSUTCDATETIME(),published_by=?,published_at=SYSUTCDATETIME() WHERE id=?", actor, actor, next);
        blocked("CLINICAL_RESULTS_NOT_REVIEWED");
        review(next);
        client.perform(complete()).andExpect(status().isOk());
    }

    @Test void waitingRequiresExplicitDoctorResumeAndKeepsOriginalSnapshot() throws Exception {
        ready(); review(result);
        String snapshot = db.queryForObject("SELECT (SELECT * FROM dbo.EncounterHistorySnapshot WHERE encounter_id=? FOR JSON PATH)", String.class, encounter);
        db.update("UPDATE dbo.Encounter SET status='WAITING_CLS' WHERE id=?", encounter);
        blocked("ENCOUNTER_NOT_IN_PROGRESS");
        var resume = post("/api/doctor/encounters/" + encounter + "/start")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"presenceConfirmed\":true}");
        client.perform(resume).andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(false));
        client.perform(resume).andExpect(status().isOk()).andExpect(jsonPath("$.replayed").value(true));
        assertEquals(snapshot, db.queryForObject("SELECT (SELECT * FROM dbo.EncounterHistorySnapshot WHERE encounter_id=? FOR JSON PATH)", String.class, encounter));
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND from_status='WAITING_CLS' AND to_status='IN_PROGRESS'", Integer.class, encounter));
        client.perform(complete()).andExpect(status().isOk());
    }

    @Test void cancelledOrderAndPendingRefundDoNotBlockCompletion() throws Exception {
        ready();
        db.update("UPDATE dbo.ClinicalOrder SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancel_reason='CLINICAL_DECISION' WHERE id=?", order);
        // Paid cancelled line plus outstanding refund: charge is zero; refund is tracked separately.
        long invoice = db.queryForObject("SELECT id FROM dbo.Invoice WHERE encounter_id=?", Long.class, encounter);
        long line = db.queryForObject("""
                INSERT dbo.InvoiceLine(invoice_id,line_no,order_id,line_type,service_id,price_id,service_name,unit_name,quantity,unit_price,amount,status,cancelled_at,cancelled_by,cancel_reason)
                OUTPUT INSERTED.id SELECT ?,2,?,'CLS',service_id,price_id,N'Fixture cancelled CLS',unit_name,1,100,100,'CANCELLED',SYSUTCDATETIME(),?,'ORDER_CANCELLED'
                FROM dbo.InvoiceLine WHERE invoice_id=? AND line_type='EXAMINATION'
                """, Long.class, invoice, order, actor, invoice);
        long payment = db.queryForObject("SELECT payment_id FROM dbo.PaymentAllocation WHERE invoice_line_id IN (SELECT id FROM dbo.InvoiceLine WHERE invoice_id=? AND line_type='EXAMINATION')", Long.class, invoice);
        long allocation = db.queryForObject("INSERT dbo.PaymentAllocation(payment_id,invoice_line_id,amount) OUTPUT INSERTED.id VALUES (?,?,100)", Long.class, payment, line);
        db.update("INSERT dbo.RefundRequest(code,payment_id,allocation_id,reason,amount,status,requested_at,idempotency_key) VALUES (?,?,?,'LINE_CANCELLED',100,'REQUESTED',SYSUTCDATETIME(),?)", prefix + "REFUND", payment, allocation, prefix + "refund");
        client.perform(complete()).andExpect(status().isOk());
        assertEquals("REQUESTED", db.queryForObject("SELECT status FROM dbo.RefundRequest WHERE allocation_id=?", String.class, allocation));
    }

    @Test void clsCompletionStillRequiresFinalFullPaymentAndNoDraftPrescription() throws Exception {
        ready(); review(result);
        db.update("UPDATE dbo.Diagnosis SET diagnosis_type='PRELIMINARY' WHERE encounter_id=?", encounter);
        blocked("FINAL_DIAGNOSIS_REQUIRED");
        db.update("UPDATE dbo.Diagnosis SET diagnosis_type='FINAL' WHERE encounter_id=?", encounter);
        db.update("UPDATE dbo.PaymentAllocation SET amount=100 WHERE invoice_line_id IN (SELECT l.id FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?)", encounter);
        blocked("ENCOUNTER_OUTSTANDING");
        db.update("UPDATE dbo.PaymentAllocation SET amount=500000 WHERE invoice_line_id IN (SELECT l.id FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?)", encounter);
        fixture("prescriptionCreate", new Class<?>[]{long.class, String.class}, encounter, prefix + "draft");
        blocked("DRAFT_PRESCRIPTION_EXISTS");
    }

    @Test void clsCompletionUsesNetAllocationAfterActualRefundOnly() throws Exception {
        ready(); review(result);
        long allocation = db.queryForObject("SELECT pa.id FROM dbo.PaymentAllocation pa JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.encounter_id=?", Long.class, encounter);
        long request = db.queryForObject("""
                INSERT dbo.RefundRequest(code,payment_id,allocation_id,reason,amount,status,requested_at,idempotency_key)
                OUTPUT INSERTED.id SELECT ?,payment_id,id,'OVERPAYMENT',100,'REQUESTED',SYSUTCDATETIME(),?
                FROM dbo.PaymentAllocation WHERE id=?
                """, Long.class, prefix + "NETREFUND", prefix + "netrefund", allocation);
        assertTrue(repository.billingSettled(encounter));
        db.update("""
                INSERT dbo.Refund(code,request_id,amount,refunded_at,processed_by,method,idempotency_key)
                VALUES (?,?,100,SYSUTCDATETIME(),?,'CASH',?)
                """, prefix + "REFUND", request, actor, prefix + "refunded");
        blocked("ENCOUNTER_OUTSTANDING");
    }

    @Test void auditFailureRollsBackClsCompletion() throws Exception {
        ready(); review(result);
        doThrow(new IllegalStateException("P28 completion audit fixture")).when(repository).auditCompletion(anyLong(), anyLong());
        assertThrows(Exception.class, () -> client.perform(complete()));
        assertEquals("IN_PROGRESS", db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounter));
        assertEquals("BOOKED", db.queryForObject("SELECT a.status FROM dbo.Appointment a JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?", String.class, encounter));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='COMPLETED'", Integer.class, encounter));
        reset(repository);
        client.perform(complete()).andExpect(status().isOk());
    }

    @Test void concurrentClsCompletionUsesTwoSqlSessionsAndOneEvent() throws Exception {
        ready(); review(result);
        var sessions = ConcurrentHashMap.<Integer>newKeySet();
        var barrier = new CyclicBarrier(2);
        doAnswer(call -> {
            sessions.add(db.queryForObject("SELECT @@SPID", Integer.class));
            barrier.await(15, TimeUnit.SECONDS);
            return call.callRealMethod();
        }).when(repository).appointmentId(encounter);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> client.perform(complete()).andReturn().getResponse().getStatus());
            var second = pool.submit(() -> client.perform(complete()).andReturn().getResponse().getStatus());
            assertEquals(200, first.get(30, TimeUnit.SECONDS));
            assertEquals(200, second.get(30, TimeUnit.SECONDS));
            assertEquals(2, sessions.size());
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='COMPLETED'", Integer.class, encounter));
        } finally { reset(repository); pool.shutdownNow(); }
    }

    @Test void revokedStaffAndForeignDoctorCannotCompleteOrResume() throws Exception {
        ready(); review(result);
        client.perform(post("/api/doctor/encounters/" + encounter + "/complete")
                .header("Authorization", "Bearer " + field("doctorTwoToken"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"completionConfirmed\":true}"))
                .andExpect(status().isNotFound());
        db.update("UPDATE dbo.Encounter SET status='WAITING_CLS' WHERE id=?", encounter);
        client.perform(post("/api/doctor/encounters/" + encounter + "/start")
                .header("Authorization", "Bearer " + field("doctorTwoToken"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"presenceConfirmed\":true}"))
                .andExpect(status().isNotFound());
        db.update("UPDATE dbo.Staff SET is_active=0 WHERE id=?", field("doctorOneId"));
        client.perform(complete()).andExpect(status().isForbidden());
        client.perform(post("/api/doctor/encounters/" + encounter + "/start")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"presenceConfirmed\":true}"))
                .andExpect(status().isForbidden());
    }

    @Test void auditFailureResumeRollsBackStateEventsAndSnapshot() throws Exception {
        ready();
        db.update("UPDATE dbo.Encounter SET status='WAITING_CLS' WHERE id=?", encounter);
        String snapshot = db.queryForObject("SELECT (SELECT * FROM dbo.EncounterHistorySnapshot WHERE encounter_id=? FOR JSON PATH)", String.class, encounter);
        doAnswer(call -> { call.callRealMethod(); throw new IllegalStateException("Resume rollback fixture"); })
                .when(repository).resume(encounter, actor);
        assertThrows(Exception.class, () -> client.perform(post("/api/doctor/encounters/" + encounter + "/start")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"presenceConfirmed\":true}")));
        assertEquals("WAITING_CLS", db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounter));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND from_status='WAITING_CLS'", Integer.class, encounter));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dbo.AuditEvent WHERE actor_id=? AND action='ENCOUNTER_RESUMED'", Integer.class, actor));
        assertEquals(snapshot, db.queryForObject("SELECT (SELECT * FROM dbo.EncounterHistorySnapshot WHERE encounter_id=? FOR JSON PATH)", String.class, encounter));
    }

    @Test void reviewRacingCompletionCannotBypassCurrentReviewRequirement() throws Exception {
        ready();
        var sessions = ConcurrentHashMap.<Integer>newKeySet();
        var barrier = new CyclicBarrier(2);
        doAnswer(call -> {
            sessions.add(db.queryForObject("SELECT @@SPID", Integer.class));
            barrier.await(15, TimeUnit.SECONDS);
            return call.callRealMethod();
        }).when(repository).appointmentId(encounter);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var reviewing = pool.submit(() -> { review(result); return true; });
            var completing = pool.submit(() -> client.perform(complete()).andReturn().getResponse().getStatus());
            assertTrue(reviewing.get(30, TimeUnit.SECONDS));
            int status = completing.get(30, TimeUnit.SECONDS);
            assertTrue(status == 200 || status == 409);
            assertEquals(2, sessions.size());
            reset(repository);
            client.perform(complete()).andExpect(status().isOk());
            assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.EncounterEvent WHERE encounter_id=? AND to_status='COMPLETED'", Integer.class, encounter));
        } finally { reset(repository); pool.shutdownNow(); }
    }

    @Test void concurrentClsPublicationFixtureIsRecheckedAfterEncounterLock() throws Exception {
        ready(); review(result);
        long next = db.queryForObject("""
                INSERT dbo.ResultVersion(order_id,version_no,replaces_version_id,status,description,correction_reason,authored_by)
                OUTPUT INSERTED.id VALUES (?,2,?,'DRAFT',N'Fixture only',N'Fixture successor',?)
                """, Long.class, order, result, actor);
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var attempting = new CountDownLatch(1);
        var sessions = ConcurrentHashMap.<Integer>newKeySet();
        var pool = Executors.newFixedThreadPool(2);
        doAnswer(call -> {
            sessions.add(db.queryForObject("SELECT @@SPID", Integer.class));
            attempting.countDown();
            return call.callRealMethod();
        }).when(repository).appointmentId(encounter);
        try {
            // Simulate publication under its Encounter lock; no correction workflow is added.
            var publishing = pool.submit(() -> new TransactionTemplate(transactions).execute(tx -> {
                db.queryForObject("SELECT id FROM dbo.Encounter WITH (UPDLOCK,HOLDLOCK) WHERE id=?", Long.class, encounter);
                sessions.add(db.queryForObject("SELECT @@SPID", Integer.class));
                db.update("UPDATE dbo.ResultVersion SET status='PUBLISHED',confirmed_by=?,confirmed_at=SYSUTCDATETIME(),published_by=?,published_at=SYSUTCDATETIME() WHERE id=?", actor, actor, next);
                held.countDown();
                try { if (!release.await(15, TimeUnit.SECONDS)) throw new IllegalStateException("Fixture publication timeout"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
                return true;
            }));
            assertTrue(held.await(15, TimeUnit.SECONDS));
            var completing = pool.submit(() -> client.perform(complete()).andReturn().getResponse().getStatus());
            assertTrue(attempting.await(15, TimeUnit.SECONDS));
            release.countDown();
            assertTrue(publishing.get(30, TimeUnit.SECONDS));
            assertEquals(409, completing.get(30, TimeUnit.SECONDS));
            assertEquals(2, sessions.size());
            assertEquals("IN_PROGRESS", db.queryForObject("SELECT status FROM dbo.Encounter WHERE id=?", String.class, encounter));
            reset(repository);
            review(next);
            client.perform(complete()).andExpect(status().isOk());
        } finally { release.countDown(); reset(repository); pool.shutdownNow(); }
    }
}
