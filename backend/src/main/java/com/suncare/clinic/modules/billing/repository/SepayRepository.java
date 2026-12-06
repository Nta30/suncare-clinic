package com.suncare.clinic.modules.billing.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Repository
public class SepayRepository {
    private final JdbcTemplate db;
    public SepayRepository(JdbcTemplate db) { this.db = db; }
    public boolean matchesDatabase(String mode) {
        String database=db.queryForObject("SELECT DB_NAME()",String.class);
        return "TEST".equals(mode)?"SuncareClinicMigrationTest".equals(database)
                :"LIVE".equals(mode) && "SuncareClinic".equals(database);
    }
    public record Request(long id, long invoiceId, String reference, String snapshot) {}
    public Request forInvoice(long invoiceId, String mode) {
        return db.query("SELECT id,invoice_id,provider_order_ref,checkout_reference FROM dbo.PaymentRequest WHERE provider='SEPAY' AND merchant_request_key=?",
                (rs,n) -> new Request(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4)), "SEPAY:" + mode + ":" + invoiceId).stream().findFirst().orElse(null);
    }
    public Request byReference(String ref, String mode) {
        return db.query("SELECT id,invoice_id,provider_order_ref,checkout_reference FROM dbo.PaymentRequest WHERE provider='SEPAY' AND provider_order_ref=? AND merchant_request_key LIKE ?",
                (rs,n) -> new Request(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4)), ref, "SEPAY:" + mode + ":%").stream().findFirst().orElse(null);
    }
    public Request create(long invoiceId, String mode, String reference, BigDecimal amount, String snapshot) {
        db.update("""
                INSERT dbo.PaymentRequest(invoice_id,provider,merchant_request_key,amount,status,expires_at,provider_order_ref,checkout_reference)
                VALUES (?,'SEPAY',?,?,'PENDING',CONVERT(datetime2,'9999-12-31'),?,?)
                """, invoiceId,"SEPAY:"+mode+":"+invoiceId,amount,reference,snapshot);
        return forInvoice(invoiceId,mode);
    }
    public String eventHash(String key) {
        return db.query("SELECT payload_hash FROM dbo.PaymentEvent WHERE provider='SEPAY' AND provider_event_key=?",(rs,n)->rs.getString(1),key).stream().findFirst().orElse(null);
    }
    public long event(String key, Long request, String reference, String hash, String safePayload) {
        return db.queryForObject("""
                INSERT dbo.PaymentEvent(provider,provider_event_key,payment_request_id,received_at,provider_transaction_ref,
                  verification_status,processing_status,payload_hash,redacted_payload)
                OUTPUT INSERTED.id VALUES ('SEPAY',?,?,SYSUTCDATETIME(),?,'VALID','RECEIVED',?,?)
                """,Long.class,key,request,reference,hash,safePayload);
    }
    public boolean recorded(String reference) {
        return db.queryForObject("SELECT COUNT(*) FROM dbo.Payment WHERE method='SEPAY' AND provider_transaction_ref=?",Integer.class,reference)>0;
    }
    public long payment(Request request, String reference, String key, BigDecimal amount, Instant paidAt) {
        return db.queryForObject("""
                INSERT dbo.Payment(code,invoice_id,payment_request_id,method,amount,currency,status,paid_at,provider_transaction_ref,idempotency_key)
                OUTPUT INSERTED.id VALUES (?,?,?,'SEPAY',?,'VND','CONFIRMED',?,?,?)
                """,Long.class,"PAY"+UUID.randomUUID().toString().replace("-",""),request.invoiceId(),request.id(),amount,
                Timestamp.from(paidAt),reference,key);
    }
    public void succeeded(long requestId) {
        db.update("UPDATE dbo.PaymentRequest SET status='SUCCEEDED',updated_at=SYSUTCDATETIME() WHERE id=? AND provider='SEPAY' AND status<>'SUCCEEDED'",requestId);
    }
}
