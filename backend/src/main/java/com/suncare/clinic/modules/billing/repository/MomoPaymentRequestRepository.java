package com.suncare.clinic.modules.billing.repository;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MomoPaymentRequestRepository {
    private final JdbcTemplate jdbc;

    public MomoPaymentRequestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Request unresolved(long invoiceId) {
        return jdbc.query("""
                SELECT TOP (1) merchant_request_key,provider_order_ref,amount,expires_at,
                       checkout_reference, qr_code_data, CASE WHEN expires_at <= SYSUTCDATETIME()
                           OR status='EXPIRED' THEN 1 ELSE 0 END expired
                FROM dbo.PaymentRequest WHERE invoice_id=? AND status IN ('CREATED','PENDING','EXPIRED')
                ORDER BY id DESC
                """, (rs, row) -> new Request(rs.getString(1), rs.getString(2), rs.getLong(3),
                rs.getTimestamp(4, java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))).toInstant(),
                rs.getString(5), rs.getString(6), rs.getBoolean(7)), invoiceId).stream().findFirst().orElse(null);
    }

    public Request insert(long invoiceId, long amount) {
        return insert(invoiceId, amount, false);
    }

    public Request insert(long invoiceId, long amount, boolean demo) {
        String key = (demo ? "DEMO-" : "SC-") + UUID.randomUUID();
        jdbc.update("""
                DECLARE @now datetime2(3)=SYSUTCDATETIME();
                INSERT dbo.PaymentRequest(invoice_id,provider,merchant_request_key,provider_order_ref,
                                           amount,status,created_at,updated_at,expires_at)
                VALUES (?,'MOMO',?,?,?,'CREATED',@now,@now,DATEADD(minute,5,@now))
                """, invoiceId, key, key, amount);
        return unresolved(invoiceId);
    }

    public void discardDemoRequest(String key) {
        jdbc.update("""
                UPDATE dbo.PaymentRequest SET status='FAILED',updated_at=SYSUTCDATETIME()
                WHERE merchant_request_key=? AND merchant_request_key LIKE 'DEMO-%'
                    AND status IN ('CREATED','PENDING','EXPIRED')
                """, key);
    }

    public DemoInvoiceTarget demoInvoiceTarget(String key) {
        return jdbc.query("""
                SELECT r.id,r.invoice_id,r.amount
                FROM dbo.PaymentRequest r JOIN dbo.Invoice i ON i.id=r.invoice_id
                WHERE r.merchant_request_key=? AND r.merchant_request_key LIKE 'DEMO-%'
                  AND r.provider='MOMO' AND i.encounter_id IS NOT NULL AND i.hold_id IS NULL
                """, (rs, row) -> new DemoInvoiceTarget(rs.getLong(1), rs.getLong(2), rs.getBigDecimal(3)),
                key).stream().findFirst().orElse(null);
    }

    public String demoInvoiceStatus(long invoiceId, String key) {
        return jdbc.query("""
                SELECT CASE WHEN status IN ('CREATED','PENDING') AND expires_at<=SYSUTCDATETIME()
                    THEN 'EXPIRED' ELSE status END
                FROM dbo.PaymentRequest WHERE invoice_id=? AND merchant_request_key=?
                    AND merchant_request_key LIKE 'DEMO-%'
                """, (rs, row) -> rs.getString(1), invoiceId, key).stream().findFirst().orElse(null);
    }

    public HoldSource holdSource(String code, long patientId) {
        return jdbc.query("""
                SELECT id,slot_id FROM dbo.BookingHold WHERE code=? AND patient_id=?
                """, (rs, row) -> new HoldSource(rs.getLong(1), rs.getLong(2)), code, patientId)
                .stream().findFirst().orElse(null);
    }

    public HoldInvoice activeHoldInvoice(HoldSource hold) {
        boolean active = !jdbc.query("""
                SELECT id FROM dbo.BookingHold WITH (UPDLOCK,HOLDLOCK)
                WHERE id=? AND status='ACTIVE' AND expires_at>SYSUTCDATETIME()
                """, (rs, row) -> rs.getLong(1), hold.id()).isEmpty();
        if (!active) {
            return null;
        }
        return jdbc.query("""
                SELECT i.id,i.total_amount FROM dbo.Invoice i WITH (UPDLOCK,HOLDLOCK)
                JOIN dbo.BookingHold h ON h.id=i.hold_id AND h.patient_id=i.patient_id
                WHERE i.hold_id=? AND i.status='ISSUED' AND i.total_amount=h.quoted_amount
                    AND EXISTS (SELECT 1 FROM dbo.SlotReservation WHERE hold_id=h.id AND slot_id=h.slot_id)
                    AND EXISTS (SELECT 1 FROM dbo.InvoiceLine WHERE invoice_id=i.id AND line_type='EXAMINATION'
                        AND status='ACTIVE' AND price_id=h.price_id AND amount=h.quoted_amount)
                """, (rs, row) -> new HoldInvoice(rs.getLong(1), rs.getBigDecimal(2)), hold.id())
                .stream().findFirst().orElse(null);
    }

    public Request insertForHold(HoldInvoice invoice) {
        return insertForHold(invoice, "SC-");
    }

    public Request insertForHold(HoldInvoice invoice, String prefix) {
        String key = prefix + UUID.randomUUID();
        int created = jdbc.update("""
                DECLARE @now datetime2(3)=SYSUTCDATETIME();
                INSERT dbo.PaymentRequest(invoice_id,provider,merchant_request_key,provider_order_ref,
                    amount,status,created_at,updated_at,expires_at)
                SELECT i.id,'MOMO',?,?,i.total_amount,'CREATED',@now,@now,h.expires_at
                FROM dbo.Invoice i JOIN dbo.BookingHold h ON h.id=i.hold_id
                WHERE i.id=? AND h.expires_at>@now
                """, key, key, invoice.id());
        return created == 0 ? null : unresolved(invoice.id());
    }

    public boolean hasRequest(long invoiceId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (
                    SELECT 1 FROM dbo.PaymentRequest WHERE invoice_id=? AND provider='MOMO'
                ) THEN 1 ELSE 0 END
                """, Boolean.class, invoiceId));
    }

    public void publishCheckout(String key, String payUrl, String qrCodeData) {
        jdbc.update("""
                UPDATE dbo.PaymentRequest
                SET checkout_reference=?,qr_code_data=?,status='PENDING',updated_at=SYSUTCDATETIME()
                WHERE merchant_request_key=? AND status='CREATED' AND expires_at>SYSUTCDATETIME()
                """, payUrl, qrCodeData, key);
    }

    public IpnTarget findByOrder(String orderId) {
        return jdbc.query("""
                SELECT id,provider_order_ref,merchant_request_key,amount
                FROM dbo.PaymentRequest WHERE provider='MOMO' AND provider_order_ref=? AND merchant_request_key NOT LIKE 'DEMO-%'
                """, (rs, row) -> new IpnTarget(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getBigDecimal(4)), orderId).stream().findFirst().orElse(null);
    }

    public DemoTarget demoTarget(String key) {
        return jdbc.query("""
                SELECT r.id, h.id, h.slot_id, r.status
                FROM dbo.PaymentRequest r JOIN dbo.Invoice i ON i.id=r.invoice_id
                JOIN dbo.BookingHold h ON h.id=i.hold_id
                WHERE r.provider='MOMO' AND r.merchant_request_key=? AND r.merchant_request_key LIKE 'DEMO-%'
                """, (rs, row) -> new DemoTarget(rs.getLong(1), new HoldSource(rs.getLong(2), rs.getLong(3)),
                rs.getString(4)), key).stream().findFirst().orElse(null);
    }

    public String databaseName() {
        return jdbc.queryForObject("SELECT DB_NAME()", String.class);
    }

    public ReconciliationTarget latestForInvoice(long invoiceId) {
        return latestForInvoice(invoiceId, false);
    }

    public ReconciliationTarget latestForHoldInvoice(long invoiceId) {
        return latestForInvoice(invoiceId, true);
    }

    private ReconciliationTarget latestForInvoice(long invoiceId, boolean hold) {
        return jdbc.query("""
                SELECT TOP (1) r.id,r.provider_order_ref,r.merchant_request_key,r.amount,r.status
                FROM dbo.PaymentRequest r JOIN dbo.Invoice i ON i.id=r.invoice_id
                WHERE r.invoice_id=? AND r.provider='MOMO' AND r.provider_order_ref IS NOT NULL
                    AND r.merchant_request_key NOT LIKE 'DEMO-%'
                    AND ((?=1 AND i.hold_id IS NOT NULL) OR (?=0 AND i.encounter_id IS NOT NULL))
                ORDER BY r.id DESC
                """, (rs, row) -> new ReconciliationTarget(rs.getLong(1), rs.getString(2),
                rs.getString(3), rs.getBigDecimal(4), rs.getString(5)), invoiceId, hold, hold).stream().findFirst().orElse(null);
    }

    public String status(long requestId) {
        return jdbc.queryForObject("SELECT status FROM dbo.PaymentRequest WHERE id=?", String.class, requestId);
    }

    public void recordVerifiedEvent(long requestId, String eventKey, String transactionRef,
                                  String resultCode, String payloadHash) {
        jdbc.update("""
                INSERT dbo.PaymentEvent(provider,provider_event_key,payment_request_id,received_at,
                    provider_transaction_ref,verification_status,processing_status,result_code,payload_hash)
                SELECT 'MOMO',?,?,SYSUTCDATETIME(),?,'VALID','RECEIVED',?,?
                WHERE (? NOT LIKE 'MOMO:DEMO:%' OR EXISTS (
                    SELECT 1 FROM dbo.PaymentRequest WHERE id=? AND expires_at>SYSUTCDATETIME()
                )) AND NOT EXISTS (
                    SELECT 1 FROM dbo.PaymentEvent WITH (UPDLOCK,HOLDLOCK) WHERE provider_event_key=?
                )
                """, eventKey, requestId, transactionRef, resultCode, payloadHash, eventKey, requestId, eventKey);
    }

    public record IpnTarget(long id, String orderId, String requestKey, BigDecimal amount) {}
    public record DemoTarget(long requestId, HoldSource hold, String status) {}
    public record DemoInvoiceTarget(long requestId, long invoiceId, BigDecimal amount) {}
    public record HoldSource(long id, long slotId) {}
    public record HoldInvoice(long id, BigDecimal amount) {}
    public record ReconciliationTarget(long id, String orderId, String requestKey, BigDecimal amount, String status) {}

    public record Request(String key, String orderId, long amount, Instant expiresAt, String payUrl,
                          String qrCodeData, boolean expired) {}
}
