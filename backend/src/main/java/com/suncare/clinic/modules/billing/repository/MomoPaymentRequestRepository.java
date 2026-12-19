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
                FROM dbo.PaymentRequest WHERE provider='MOMO' AND invoice_id=? AND status IN ('CREATED','PENDING','EXPIRED')
                ORDER BY id DESC
                """, (rs, row) -> new Request(rs.getString(1), rs.getString(2), rs.getLong(3),
                rs.getTimestamp(4, java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))).toInstant(),
                rs.getString(5), rs.getString(6), rs.getBoolean(7)), invoiceId).stream().findFirst().orElse(null);
    }

    public boolean isDoctorInvoice(long invoiceId, long encounterId, long doctorId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (SELECT 1 FROM dbo.Invoice i
                    JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id
                    WHERE i.id=? AND e.id=? AND a.doctor_id=? AND a.visit_mode='ONSITE') THEN 1 ELSE 0 END
                """, Boolean.class, invoiceId, encounterId, doctorId));
    }

    public Request insert(long invoiceId, long amount) {
        String key = "SC-" + UUID.randomUUID();
        jdbc.update("""
                DECLARE @now datetime2(3)=SYSUTCDATETIME();
                INSERT dbo.PaymentRequest(invoice_id,provider,merchant_request_key,provider_order_ref,
                    amount,status,created_at,updated_at,expires_at)
                SELECT i.id,'MOMO',?,?,?,'CREATED',@now,@now,DATEADD(minute,5,@now)
                FROM dbo.Invoice i JOIN dbo.Encounter e ON e.id=i.encounter_id
                JOIN dbo.Appointment a ON a.id=e.appointment_id
                WHERE i.id=? AND i.status='ISSUED' AND a.visit_mode='ONSITE'
                """, key, key, amount, invoiceId);
        return unresolved(invoiceId);
    }

    public boolean isOnsiteInvoice(long invoiceId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (SELECT 1 FROM dbo.Invoice i
                JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id
                WHERE i.id=? AND a.visit_mode='ONSITE') THEN 1 ELSE 0 END
                """, Boolean.class, invoiceId));
    }

    public boolean isPayableInvoice(long invoiceId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (SELECT 1 FROM dbo.Invoice i
                JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id
                WHERE i.id=? AND i.status='ISSUED' AND a.visit_mode='ONSITE' AND a.status='BOOKED'
                  AND e.status IN ('IN_PROGRESS','WAITING_CLS')) THEN 1 ELSE 0 END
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

    public java.util.List<ReconciliationTarget> forInvoice(long invoiceId) {
        return jdbc.query("""
                SELECT r.id,r.provider_order_ref,r.merchant_request_key,r.amount,r.status
                FROM dbo.PaymentRequest r JOIN dbo.Invoice i ON i.id=r.invoice_id
                JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id
                WHERE r.invoice_id=? AND r.provider='MOMO' AND r.provider_order_ref IS NOT NULL
                  AND r.merchant_request_key NOT LIKE 'DEMO-%' AND a.visit_mode='ONSITE'
                ORDER BY r.id
                """, (rs,row)->new ReconciliationTarget(rs.getLong(1),rs.getString(2),rs.getString(3),
                rs.getBigDecimal(4),rs.getString(5)),invoiceId);
    }

    public String status(long requestId) {
        return jdbc.queryForObject("SELECT status FROM dbo.PaymentRequest WHERE id=?", String.class, requestId);
    }

    public void recordVerifiedEvent(Long requestId, String eventKey, String transactionRef,
                                    String resultCode, String payloadHash, String redactedPayload) {
        jdbc.update("""
                INSERT dbo.PaymentEvent(provider,provider_event_key,payment_request_id,received_at,
                    provider_transaction_ref,verification_status,processing_status,result_code,payload_hash,redacted_payload)
                SELECT 'MOMO',?,?,SYSUTCDATETIME(),?,'VALID','RECEIVED',?,?,?
                WHERE NOT EXISTS (
                    SELECT 1 FROM dbo.PaymentEvent WITH (UPDLOCK,HOLDLOCK) WHERE provider_event_key=?
                )
                """,eventKey,requestId,transactionRef,resultCode,payloadHash,redactedPayload,eventKey);
    }

    public record IpnTarget(long id, String orderId, String requestKey, BigDecimal amount) {}
    public record ReconciliationTarget(long id, String orderId, String requestKey, BigDecimal amount, String status) {}

    public record Request(String key, String orderId, long amount, Instant expiresAt, String payUrl,
                          String qrCodeData, boolean expired) {}
}
