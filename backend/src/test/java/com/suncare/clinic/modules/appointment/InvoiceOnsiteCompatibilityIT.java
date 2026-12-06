package com.suncare.clinic.modules.appointment;

import com.suncare.clinic.modules.billing.service.MomoSettlementService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class InvoiceOnsiteCompatibilityIT extends OnsiteAppointmentBookingIT {
    @Autowired private JdbcTemplate db;
    @Autowired private MomoSettlementService settlement;

    private String fixturePrefix() throws Exception {
        var field = OnsiteAppointmentBookingIT.class.getDeclaredField("prefix");
        field.setAccessible(true);
        return (String) field.get(this);
    }

    @Test void verifiedLateMomoEventStillSettlesOnsiteSupplementAndDeduplicatesAcrossSources() throws Exception {
        assertEquals("SuncareClinicMigrationTest", db.queryForObject("SELECT DB_NAME()", String.class));
        var fixture = OnsiteAppointmentBookingIT.class.getDeclaredMethod("clsCashInvoice");
        fixture.setAccessible(true);
        long invoice = (long) fixture.invoke(this);
        String key = fixturePrefix() + "COMPAT";
        byte[] version = db.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?", byte[].class, invoice);
        long request = db.queryForObject("""
                INSERT dbo.PaymentRequest(invoice_id,provider,merchant_request_key,provider_order_ref,amount,
                    status,created_at,updated_at,expires_at)
                OUTPUT INSERTED.id VALUES (?,'MOMO',?,?,450000,'EXPIRED',
                    DATEADD(minute,-10,SYSUTCDATETIME()),SYSUTCDATETIME(),DATEADD(minute,-5,SYSUTCDATETIME()))
                """, Long.class, invoice, key, key);
        // Verified-event fixtures exercise SQL settlement compatibility, not provider signature verification.
        for (String source : new String[]{"IPN", "QUERY"}) {
            String event = key + source;
            db.update("""
                    INSERT dbo.PaymentEvent(provider,provider_event_key,payment_request_id,received_at,
                        provider_transaction_ref,verification_status,processing_status,result_code,payload_hash)
                    VALUES ('MOMO',?,?,SYSUTCDATETIME(),?,'VALID','RECEIVED','0',?)
                    """, event, request, key + "TX", "0".repeat(64));
            settlement.apply(event);
            settlement.apply(event);
        }
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE invoice_id=?", Integer.class, invoice));
        assertEquals(450000, db.queryForObject("SELECT SUM(amount) FROM dbo.Payment WHERE invoice_id=?", Integer.class, invoice));
        assertEquals(450000, db.queryForObject("""
                SELECT SUM(a.amount) FROM dbo.PaymentAllocation a JOIN dbo.Payment p ON p.id=a.payment_id
                WHERE p.invoice_id=?
                """, Integer.class, invoice));
        assertEquals(2, db.queryForObject("""
                SELECT COUNT(*) FROM dbo.ClinicalOrder o JOIN dbo.InvoiceLine l ON l.order_id=o.id
                WHERE l.invoice_id=? AND o.status='READY' AND o.validity_days=10
                    AND o.expires_at=DATEADD(day,10,o.fully_paid_at)
                """, Integer.class, invoice));
        assertEquals("SUCCEEDED", db.queryForObject("SELECT status FROM dbo.PaymentRequest WHERE id=?", String.class, request));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM dbo.PaymentEvent WHERE payment_request_id=? AND processing_status='APPLIED'", Integer.class, request));
        assertEquals(0, db.queryForObject("""
                SELECT COUNT(*) FROM dbo.RefundRequest r JOIN dbo.Payment p ON p.id=r.payment_id WHERE p.invoice_id=?
                """, Integer.class, invoice));
        assertArrayEquals(version, db.queryForObject("SELECT version FROM dbo.Invoice WHERE id=?", byte[].class, invoice));
    }
}
