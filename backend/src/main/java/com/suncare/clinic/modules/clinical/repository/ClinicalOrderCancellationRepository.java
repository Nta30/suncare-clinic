package com.suncare.clinic.modules.clinical.repository;

import com.suncare.clinic.modules.clinical.dto.ClinicalOrderCancellationResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.Base64;
import java.util.UUID;

@Repository
public class ClinicalOrderCancellationRepository {
    private final JdbcTemplate jdbc;
    public ClinicalOrderCancellationRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    public Order lock(long encounterId, long orderId) {
        return jdbc.query("""
                SELECT status,version,started_at FROM dbo.ClinicalOrder WITH (UPDLOCK,HOLDLOCK)
                WHERE encounter_id=? AND id=?
                """, (rs,n)->new Order(rs.getString(1), Base64.getEncoder().encodeToString(rs.getBytes(2)),
                rs.getTimestamp(3)!=null), encounterId,orderId).stream().findFirst().orElse(null);
    }

    public boolean hasWork(long orderId) {
        return jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (SELECT 1 FROM dbo.ResultVersion WITH (UPDLOCK,HOLDLOCK) WHERE order_id=?)
                  OR EXISTS (SELECT 1 FROM dbo.ClinicalQueueEntry WITH (UPDLOCK,HOLDLOCK)
                    WHERE order_id=? AND status IN ('ACCEPTED','STARTED','DONE')) THEN 1 ELSE 0 END
                """, Integer.class,orderId,orderId)==1;
    }

    public Long invoice(long orderId) {
        return jdbc.query("SELECT invoice_id FROM dbo.InvoiceLine WHERE order_id=?",(rs,n)->rs.getLong(1),orderId)
                .stream().findFirst().orElse(null);
    }

    public String lockInvoice(long invoiceId) {
        return jdbc.queryForObject("SELECT status FROM dbo.Invoice WITH (UPDLOCK,HOLDLOCK) WHERE id=?",String.class,invoiceId);
    }

    public void cancel(long orderId,long actor,String previous,String reason,String note) {
        cancel(orderId,actor,previous,reason,note,false);
    }

    public void expire(long orderId,String previous) {
        cancel(orderId,null,previous,"EXPIRED","Chỉ định hết hạn thực hiện khi chưa bắt đầu.",true);
    }

    private void cancel(long orderId,Long actor,String previous,String reason,String note,boolean expired) {
        // Keep snapshots, payment/deadline and original invoice amounts intact, including draft lines.
        jdbc.update("""
                UPDATE dbo.ClinicalOrder SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),
                  cancel_reason=?,cancel_note=?,updated_at=SYSUTCDATETIME() WHERE id=?
                """,reason,note,orderId);
        jdbc.update("""
                UPDATE dbo.ClinicalQueueEntry SET status=?,closed_at=SYSUTCDATETIME(),
                  updated_at=SYSUTCDATETIME() WHERE order_id=? AND (status='WAITING' OR (?=1 AND status='ACCEPTED'))
                """,expired?"EXPIRED":"CANCELLED",orderId,expired?1:0);
        jdbc.update("""
                UPDATE dbo.InvoiceLine SET status='CANCELLED',cancelled_at=SYSUTCDATETIME(),cancelled_by=?,
                  cancel_reason=?,updated_at=SYSUTCDATETIME() WHERE order_id=? AND status='ACTIVE'
                """,actor,expired?"ORDER_EXPIRED":"ORDER_CANCELLED",orderId);
        jdbc.update("""
                UPDATE dbo.Invoice SET updated_at=SYSUTCDATETIME()
                WHERE id=(SELECT invoice_id FROM dbo.InvoiceLine WHERE order_id=?)
                """,orderId);
        var allocations=jdbc.query("""
                SELECT a.id,a.payment_id,a.amount FROM dbo.PaymentAllocation a WITH (UPDLOCK,HOLDLOCK)
                JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id WHERE l.order_id=? ORDER BY a.id
                """,(rs,n)->new Allocation(rs.getLong(1),rs.getLong(2),rs.getBigDecimal(3)),orderId);
        for(var allocation:allocations) {
            // Reserve the entire outstanding request amount; actual refunds are already inside these requests.
            var reserved=jdbc.queryForObject("""
                    SELECT COALESCE(SUM(amount),0) FROM dbo.RefundRequest WITH (UPDLOCK,HOLDLOCK)
                    WHERE allocation_id=?
                    """,java.math.BigDecimal.class,allocation.id());
            var remaining=allocation.amount().subtract(reserved);
            if(remaining.signum()>0) jdbc.update("""
                    INSERT dbo.RefundRequest(code,payment_id,allocation_id,reason,amount,status,requested_at,requested_by,idempotency_key)
                    VALUES (?,?,?,'LINE_CANCELLED',?,'REQUESTED',SYSUTCDATETIME(),?,?)
                    ""","RR"+UUID.randomUUID().toString().replace("-",""),allocation.payment(),allocation.id(),remaining,
                    actor,"CLS_CANCEL_"+orderId+"_"+allocation.id());
        }
        jdbc.update("""
                INSERT dbo.ClinicalOrderEvent(order_id,from_status,to_status,actor_id,reason,occurred_at)
                VALUES (?,?,'CANCELLED',?,?,SYSUTCDATETIME())
                """,orderId,previous,actor,note);
        if(expired) expiryAudit(orderId);
        else audit(actor,orderId);
    }

    public void expiryAudit(long orderId) {
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES ('SYSTEM','CLINICAL_ORDER_EXPIRED','ClinicalOrder',?,SYSUTCDATETIME(),?)
                """,orderId,UUID.randomUUID().toString());
    }

    public void audit(long actor,long orderId) {
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (?,'USER','CLINICAL_ORDER_CANCELLED','ClinicalOrder',?,SYSUTCDATETIME(),?)
                """,actor,orderId,UUID.randomUUID().toString());
    }

    public void receipt(long actor,String key,String hash,long orderId) {
        jdbc.update("""
                INSERT dbo.CommandReceipt(account_id,command_type,idempotency_key,request_hash,resource_type,resource_id)
                VALUES (?,'CLINICAL_ORDER_CANCEL',?,?,'ClinicalOrder',?)
                """,actor,key,hash,orderId);
    }

    public ClinicalOrderCancellationResponse detail(long orderId,boolean replayed) {
        var refunds=jdbc.query("""
                SELECT rr.id,rr.allocation_id,rr.amount,rr.status FROM dbo.RefundRequest rr
                JOIN dbo.PaymentAllocation a ON a.id=rr.allocation_id JOIN dbo.InvoiceLine l ON l.id=a.invoice_line_id
                WHERE l.order_id=? ORDER BY rr.id
                """,(rs,n)->new ClinicalOrderCancellationResponse.RefundRequest(rs.getLong(1),rs.getLong(2),
                rs.getBigDecimal(3),rs.getString(4)),orderId);
        return jdbc.queryForObject("SELECT status,version,cancel_reason,cancel_note FROM dbo.ClinicalOrder WHERE id=?",
                (rs,n)->new ClinicalOrderCancellationResponse(orderId,rs.getString(1),
                Base64.getEncoder().encodeToString(rs.getBytes(2)),rs.getString(3),rs.getString(4),refunds,replayed),orderId);
    }

    public record Order(String status,String version,boolean started) { }
    private record Allocation(long id,long payment,java.math.BigDecimal amount) { }
}
