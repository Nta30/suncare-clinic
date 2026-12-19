package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import com.suncare.clinic.modules.billing.repository.CashierWorkspaceRepository;
import com.suncare.clinic.modules.billing.service.MomoSettlementService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class InvoiceSourceCompatibilityIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate db;
    @Autowired private CashPaymentRepository payments;
    @Autowired private CashierWorkspaceRepository workspace;
    @Autowired private MomoSettlementService settlement;

    private Object field(String name) throws Exception {
        var field = OnsiteAppointmentBookingIT.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(this);
    }

    private Object fixture(String name) throws Exception {
        var method = OnsiteAppointmentBookingIT.class.getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(this);
    }

    @Test void invoiceWithoutEncounterRejectsCheckoutButPreservesVerifiedMoney() throws Exception {
        unsupportedSource(false);
    }

    @Test void remoteEncounterCannotBeUsedAsOnsiteSourceOrReceiveAllocations() throws Exception {
        unsupportedSource(true);
    }

    private void unsupportedSource(boolean remoteEncounter) throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        String token = (String) fixture("cashierToken");
        var mvc = (MockMvc) field("mvc");
        String prefix = (String) field("prefix");
        var transaction = new TransactionTemplate(new JdbcTransactionManager(db.getDataSource()));
        transaction.executeWithoutResult(tx -> {
            try {
                long[] legacy = (long[]) fixture("legacyOnlineHoldInvoice");
                long invoice = legacy[2];
                if (remoteEncounter) {
                    long appointment = db.queryForObject("""
                            INSERT dbo.Appointment(code,patient_id,doctor_id,department_id,specialty_id,visit_mode,
                                online_slot_id,hold_id,price_id,examination_amount,status,booked_at)
                            OUTPUT INSERTED.id SELECT ?,patient_id,requested_doctor_id,?,?,'ONLINE',
                                slot_id,id,price_id,quoted_amount,'BOOKED',SYSUTCDATETIME()
                            FROM dbo.BookingHold WHERE id=?
                            """, Long.class, prefix + "remote", field("departmentId"), field("specialtyId"), legacy[1]);
                    long encounter = db.queryForObject("""
                            INSERT dbo.Encounter(code,appointment_id,status) OUTPUT INSERTED.id VALUES (?,?,'IN_PROGRESS')
                            """, Long.class, prefix + "remoteEncounter", appointment);
                    db.update("UPDATE dbo.Invoice SET encounter_id=?,hold_id=NULL WHERE id=?", encounter, invoice);
                }
                String code = db.queryForObject("SELECT code FROM dbo.Invoice WHERE id=?", String.class, invoice);
                byte[] version = db.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?", byte[].class, invoice);
                assertNull(payments.source(invoice).appointmentId());
                assertNull(payments.findByCode(code));
                assertTrue(workspace.search(code, "ALL", 1, 10).items().isEmpty());
                String root = "/api/cashier/invoices/" + invoice;
                for (String path : new String[]{root, root + "/detail", root + "/print-detail"}) {
                    mvc.perform(get(path).header("Authorization", "Bearer " + token))
                            .andExpect(status().isNotFound());
                }
                for (String path : new String[]{root + "/cash-payments", root + "/momo-checkout"}) {
                    mvc.perform(post(path).header("Authorization", "Bearer " + token)
                                    .header("Idempotency-Key", prefix + "unsupported")
                                    .contentType("application/json").content("{\"amount\":500000}"))
                            .andExpect(status().isNotFound());
                }
                assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentRequest WHERE invoice_id=?", Integer.class, invoice));
                long request = db.queryForObject("""
                        INSERT dbo.PaymentRequest(invoice_id,provider,merchant_request_key,provider_order_ref,
                            amount,status,created_at,expires_at) OUTPUT INSERTED.id
                        VALUES (?,'MOMO',?,?,500000,'EXPIRED',DATEADD(minute,-10,SYSUTCDATETIME()),DATEADD(minute,-1,SYSUTCDATETIME()))
                        """, Long.class, invoice, prefix + "request", prefix + "request");
                // Already-verified event fixture: this does not test provider verification or Sandbox.
                String event = prefix + "verified";
                db.update("""
                        INSERT dbo.PaymentEvent(provider,provider_event_key,payment_request_id,received_at,
                            provider_transaction_ref,verification_status,processing_status,result_code,payload_hash)
                        VALUES ('MOMO',?,?,SYSUTCDATETIME(),?,'VALID','RECEIVED','0',?)
                        """, event, request, prefix + "transaction", "0".repeat(64));
                settlement.apply(event);
                settlement.apply(event);
                assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, invoice));
                assertEquals(500000, db.queryForObject("SELECT SUM(amount) FROM dbo.Payment WHERE invoice_id=?", Integer.class, invoice));
                assertEquals(0, db.queryForObject("""
                        SELECT COUNT(*) FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id WHERE p.invoice_id=?
                        """, Integer.class, invoice));
                assertEquals("REVIEW", db.queryForObject("SELECT processing_status FROM dbo.PaymentEvent WHERE provider_event_key=?", String.class, event));
                assertEquals(0, db.queryForObject("""
                        SELECT COUNT(*) FROM dbo.RefundRequest r JOIN dbo.Payment p ON p.id=r.payment_id WHERE p.invoice_id=?
                        """, Integer.class, invoice));
                assertEquals("ACTIVE", db.queryForObject("SELECT status FROM dbo.BookingHold WHERE id=?", String.class, legacy[1]));
                assertArrayEquals(version, db.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?", byte[].class, invoice));
            } catch (Exception failure) { throw new IllegalStateException(failure); }
            finally { tx.setRollbackOnly(); }
        });
    }
}
