package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ContractionPreflightIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate db;
    @Autowired private CashPaymentRepository payments;

    private record Metric(String policy, long rows) {}
    private record Scan(int error, Map<String, Metric> metrics) {}
    @FunctionalInterface private interface Scenario { void run() throws Exception; }

    private Object field(String name) throws Exception {
        var field = OnsiteAppointmentBookingIT.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(this);
    }

    private Object fixture(String name, Class<?>[] types, Object... args) throws Exception {
        var method = OnsiteAppointmentBookingIT.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(this, args);
    }

    private String sql() throws Exception {
        return Files.readString(Path.of(System.getProperty("basedir", "."), "..", "docs", "database",
                "ONSITE_CONTRACTION_PREFLIGHT.sql"));
    }

    private Scan scan(String script) {
        return db.execute((ConnectionCallback<Scan>) connection -> {
            int initialOptions = sessionOptions(connection);
            var metrics = new LinkedHashMap<String, Metric>();
            int error = 0;
            try (var statement = connection.createStatement()) {
                statement.setQueryTimeout(60);
                boolean result = statement.execute(script);
                while (true) {
                    if (result) {
                        try (var rows = statement.getResultSet()) {
                            while (rows.next()) {
                                metrics.put(rows.getString("metric"), new Metric(rows.getString("policy"), rows.getLong("row_count")));
                                assertFalse(rows.getBoolean("migration_authorized"));
                            }
                        }
                    } else if (statement.getUpdateCount() == -1) break;
                    result = statement.getMoreResults();
                }
            } catch (SQLException failure) { error = failure.getErrorCode(); }
            assertEquals(initialOptions, sessionOptions(connection), "Preflight must preserve SQL session options even after THROW");
            return new Scan(error, metrics);
        });
    }

    private int sessionOptions(java.sql.Connection connection) throws SQLException {
        try (var statement = connection.createStatement(); var result = statement.executeQuery("SELECT @@OPTIONS")) {
            assertTrue(result.next());
            return result.getInt(1);
        }
    }

    private void rollback(Scenario scenario) {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        var transaction = new TransactionTemplate(new JdbcTransactionManager(db.getDataSource()));
        transaction.executeWithoutResult(tx -> {
            try { scenario.run(); }
            catch (Exception failure) { throw new IllegalStateException(failure); }
            finally { tx.setRollbackOnly(); }
        });
    }

    private long invoice() throws Exception {
        // The data-retention gate is independent of invoice issuance/payability.
        return (long) fixture("cashInvoice", new Class<?>[]{boolean.class}, false);
    }

    private long actor() throws Exception {
        return (long) fixture("accountIdForStaff", new Class<?>[]{long.class}, field("doctorTwoId"));
    }

    @Test void preflightPreservesRowCountsForFollowingInvoiceIssuance() {
        rollback(() -> {
            assertEquals(0, db.queryForObject("SELECT @@OPTIONS & 512", Integer.class));
            assertEquals(0, scan(sql()).error());
            long invoice = (long) fixture("cashInvoice", new Class<?>[]{boolean.class}, true);
            assertEquals("ISSUED", db.queryForObject("SELECT status FROM dbo.Invoice WHERE id=?", String.class, invoice));
        });
    }

    private void previsit(long invoice, String progression) throws Exception {
        long appointment = db.queryForObject("SELECT e.appointment_id FROM dbo.Invoice i JOIN dbo.Encounter e ON e.id=i.encounter_id WHERE i.id=?", Long.class, invoice);
        if (db.queryForObject("SELECT COUNT(*) FROM dbo.PrevisitResponse WHERE appointment_id=?", Integer.class, appointment) == 0) {
            db.update("INSERT dbo.PrevisitResponse(appointment_id,symptoms,submitted_at,submitted_by) VALUES (?,N'Onsite symptoms to retain',SYSUTCDATETIME(),?)", appointment, field("accountOneId"));
        }
        db.update("UPDATE dbo.PrevisitResponse SET symptom_progression=? WHERE appointment_id=?", progression, appointment);
    }

    @Test void onsiteSymptomsPendingQrAndUnallocatedMoneyArePreservedWithoutBlocking() {
        rollback(() -> {
            long invoice = invoice();
            previsit(invoice, null);
            String prefix = field("prefix").toString();
            payments.insert(invoice, actor(), prefix + "receipt", new BigDecimal("100"));
            long request = db.queryForObject("""
                    INSERT dbo.PaymentRequest(invoice_id,provider,merchant_request_key,amount,status,expires_at,qr_code_data)
                    OUTPUT INSERTED.id VALUES (?,'MOMO',?,500000,'PENDING',DATEADD(minute,5,SYSUTCDATETIME()),'fixture-qr')
                    """, Long.class, invoice, prefix + "qr");
            db.update("""
                    INSERT dbo.PaymentEvent(provider,provider_event_key,payment_request_id,received_at,
                        verification_status,processing_status,result_code,payload_hash)
                    VALUES ('MOMO',?,?,SYSUTCDATETIME(),'VALID','REVIEW','0',?)
                    """, prefix + "event", request, "0".repeat(64));
            byte[] version = db.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?", byte[].class, invoice);
            Scan scan = scan(sql());
            assertEquals(0, scan.error());
            for (String key : new String[]{"KEEP_PrevisitResponse", "KEEP_PendingPaymentRequest", "KEEP_UnprocessedPaymentEvent", "KEEP_UnallocatedPayment"}) {
                assertTrue(scan.metrics().get(key).rows() > 0, key);
                assertEquals("KEEP", scan.metrics().get(key).policy());
            }
            assertArrayEquals(version, db.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?", byte[].class, invoice));
            assertEquals("fixture-qr", db.queryForObject("SELECT qr_code_data FROM dbo.PaymentRequest WHERE id=?", String.class, request));
        });
    }

    @Test void legacyHoldAndInvoiceBlockWithoutExpiringOrDeletingHistory() {
        rollback(() -> {
            long[] legacy = (long[]) fixture("legacyOnlineHoldInvoice", new Class<?>[]{});
            db.update("INSERT dbo.SlotReservation(slot_id,hold_id) VALUES (?,?)", legacy[0], legacy[1]);
            Scan scan = scan(sql());
            assertEquals(51003, scan.error());
            for (String key : new String[]{"BookingHold", "OnlineSlot", "SlotReservation", "Invoice_unsupported_source"})
                assertTrue(scan.metrics().get(key).rows() > 0, key);
            assertEquals("ACTIVE", db.queryForObject("SELECT status FROM dbo.BookingHold WHERE id=?", String.class, legacy[1]));
        });
    }

    @Test void refundRequestAndActualRefundBothBlockWithoutChangingDisbursement() {
        rollback(() -> {
            long invoice = invoice();
            String prefix = field("prefix").toString();
            long payment = payments.insert(invoice, actor(), prefix + "receipt", new BigDecimal("500000"));
            long request = db.queryForObject("""
                    INSERT dbo.RefundRequest(code,payment_id,reason,amount,status,requested_at,idempotency_key)
                    OUTPUT INSERTED.id VALUES (?,?,'OVERPAYMENT',100,'REQUESTED',SYSUTCDATETIME(),?)
                    """, Long.class, prefix + "request", payment, prefix + "request");
            Scan pending = scan(sql());
            assertEquals(51003, pending.error());
            assertTrue(pending.metrics().get("RefundRequest").rows() > 0);
            db.update("""
                    INSERT dbo.Refund(code,request_id,amount,refunded_at,processed_by,method,idempotency_key)
                    VALUES (?,?,100,SYSUTCDATETIME(),?,'CASH',?)
                    """, prefix + "refund", request, actor(), prefix + "refund");
            Scan paid = scan(sql());
            assertEquals(51003, paid.error());
            assertTrue(paid.metrics().get("Refund").rows() > 0);
            assertEquals(100, db.queryForObject("SELECT SUM(amount) FROM dbo.Refund WHERE request_id=?", Integer.class, request));
            assertEquals("REQUESTED", db.queryForObject("SELECT status FROM dbo.RefundRequest WHERE id=?", String.class, request));
        });
    }

    @Test void progressionContentBlocksButOriginalSymptomsAreNotRemoved() {
        rollback(() -> {
            long invoice = invoice();
            previsit(invoice, "Historical progression to retain");
            Scan scan = scan(sql());
            assertEquals(51003, scan.error());
            assertTrue(scan.metrics().get("PrevisitResponse_symptom_progression").rows() > 0);
            assertEquals("Historical progression to retain", db.queryForObject("SELECT p.symptom_progression FROM dbo.PrevisitResponse p JOIN dbo.Encounter e ON e.appointment_id=p.appointment_id JOIN dbo.Invoice i ON i.encounter_id=e.id WHERE i.id=?", String.class, invoice));
        });
    }

    @Test void legacyEnumsBlockBeforeAnyConstraintIsNarrowed() {
        rollback(() -> {
            long invoice = invoice();
            db.update("UPDATE dbo.Room SET room_type='ONLINE' WHERE id=(SELECT room_id FROM dbo.WorkAssignment WHERE id=?)", field("assignmentOneId"));
            db.update("UPDATE dbo.WorkAssignment SET mode='ONLINE',capacity=NULL WHERE id=?", field("assignmentOneId"));
            db.update("UPDATE dbo.ServicePrice SET visit_mode='ONLINE' WHERE doctor_id=?", field("doctorOneId"));
            db.update("UPDATE dbo.InvoiceLine SET status='CANCELLED',cancel_reason='APPOINTMENT_CANCELLED',cancelled_at=SYSUTCDATETIME() WHERE invoice_id=?", invoice);
            Scan scan = scan(sql());
            assertEquals(51003, scan.error());
            for (String key : new String[]{"Room_ONLINE", "WorkAssignment_ONLINE", "ServicePrice_ONLINE", "InvoiceLine_legacy_cancel_reason"})
                assertTrue(scan.metrics().get(key).rows() > 0, key);
        });
    }

    @Test void videoSessionAndParticipationHistoryBlock() {
        rollback(() -> {
            long invoice = invoice();
            long session = db.queryForObject("""
                    INSERT dbo.VideoSession(encounter_id,provider,external_session_ref,status)
                    OUTPUT INSERTED.id SELECT encounter_id,'LIVEKIT',?,'CREATED' FROM dbo.Invoice WHERE id=?
                    """, Long.class, field("prefix") + "video", invoice);
            db.update("INSERT dbo.VideoParticipation(session_id,account_id,joined_at) VALUES (?,?,SYSUTCDATETIME())", session, field("accountOneId"));
            Scan scan = scan(sql());
            assertEquals(51003, scan.error());
            assertTrue(scan.metrics().get("VideoSession").rows() > 0);
            assertTrue(scan.metrics().get("VideoParticipation").rows() > 0);
        });
    }

    @Test void mismatchedManifestFailsWithoutEditingFlywayHistory() throws Exception {
        String script = sql();
        String bad = script.replaceFirst("\\('1',-?\\d+\\)", "('1',0)");
        assertNotEquals(script, bad);
        assertEquals(51002, scan(bad).error());
        assertEquals(0, scan(script).error());
    }
}
