package com.suncare.clinic.modules.billing.repository;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MomoSettlementRepository {
    private final JdbcTemplate jdbc;

    public MomoSettlementRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Event event(String key) {
        return jdbc.query("""
                SELECT e.id,e.processing_status,e.result_code,e.provider_transaction_ref,
                       r.id request_id,r.invoice_id,r.amount
                FROM dbo.PaymentEvent e JOIN dbo.PaymentRequest r ON r.id=e.payment_request_id
                WHERE e.provider_event_key=? AND e.provider='MOMO' AND e.verification_status='VALID'
                """, (rs, row) -> new Event(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getLong(5), rs.getLong(6), rs.getBigDecimal(7)), key)
                .stream().findFirst().orElse(null);
    }

    public Long paymentRequestForTransaction(String reference) {
        return jdbc.query("""
                SELECT payment_request_id FROM dbo.Payment WHERE method='MOMO' AND provider_transaction_ref=?
                """, (rs, row) -> rs.getLong(1), reference).stream().findFirst().orElse(null);
    }

    public long insertPayment(Event event) {
        return jdbc.queryForObject("""
                INSERT dbo.Payment(code,invoice_id,payment_request_id,method,amount,currency,status,paid_at,
                    provider_transaction_ref,idempotency_key)
                OUTPUT INSERTED.id
                SELECT ?,?,?,'MOMO',?,'VND','CONFIRMED',received_at,?,?
                FROM dbo.PaymentEvent WHERE id=?
                """, Long.class, code("PAY"), event.invoiceId(), event.requestId(), event.amount(),
                event.reference(), "MOMO:" + event.reference(), event.id());
    }

    public void requestOverpaymentRefund(long paymentId, BigDecimal amount) {
        requestRefund(paymentId, amount, "OVERPAYMENT", "MOMO_OVERPAYMENT_REQUESTED");
    }

    public void requestLatePaymentRefund(long paymentId, BigDecimal amount) {
        requestRefund(paymentId, amount, "LATE_PAYMENT", "MOMO_LATE_PAYMENT_REFUND_REQUESTED");
    }

    private void requestRefund(long paymentId, BigDecimal amount, String reason, String action) {
        long refundId = jdbc.queryForObject("""
                INSERT dbo.RefundRequest(code,payment_id,reason,amount,status,requested_at,idempotency_key)
                OUTPUT INSERTED.id
                VALUES (?,?,?,?,'REQUESTED',SYSUTCDATETIME(),?)
                """, Long.class, code("RFQ"), paymentId, reason, amount, "MOMO_" + reason + ":" + paymentId);
        audit(action, "RefundRequest", refundId);
    }

    public void audit(String action, String entity, long id) {
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES ('SYSTEM',?,?,?,SYSUTCDATETIME(),?)
                """, action, entity, id, UUID.randomUUID().toString());
    }

    public void markSucceeded(long requestId) {
        jdbc.update("""
                UPDATE dbo.PaymentRequest SET status='SUCCEEDED',updated_at=SYSUTCDATETIME()
                WHERE id=? AND status<>'SUCCEEDED'
                """, requestId);
    }

    public void markFailed(long requestId) {
        jdbc.update("""
                UPDATE dbo.PaymentRequest SET status='FAILED',updated_at=SYSUTCDATETIME()
                WHERE id=? AND status IN ('CREATED','PENDING','EXPIRED')
                """, requestId);
    }

    public void finish(long eventId, String status) {
        jdbc.update("""
                UPDATE dbo.PaymentEvent SET processing_status=?,processed_at=SYSUTCDATETIME(),
                    updated_at=SYSUTCDATETIME()
                WHERE id=? AND (processing_status='RECEIVED' OR (processing_status='REVIEW' AND ?='APPLIED'))
                """, status, eventId, status);
    }

    private static String code(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }

    public record Event(long id, String status, String result, String reference,
                        long requestId, long invoiceId, BigDecimal amount) {}
}
