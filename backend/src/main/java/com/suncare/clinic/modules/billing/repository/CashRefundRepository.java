package com.suncare.clinic.modules.billing.repository;

import com.suncare.clinic.modules.billing.dto.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

@Repository
public class CashRefundRepository {
    private final JdbcTemplate jdbc;
    public CashRefundRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    public boolean activeCashier(long accountId,long staffId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.Account a WITH (HOLDLOCK) JOIN dbo.Staff s WITH (HOLDLOCK) ON s.id=a.staff_id
                WHERE a.id=? AND s.id=? AND a.status='ACTIVE' AND s.is_active=1
                  AND EXISTS (SELECT 1 FROM dbo.AccountRole ar WITH (HOLDLOCK) JOIN dbo.Role r ON r.id=ar.role_id
                    WHERE ar.account_id=a.id AND r.code='CASHIER')
                  AND EXISTS (SELECT 1 FROM dbo.AccountRole ar WITH (HOLDLOCK)
                    JOIN dbo.RolePermission rp WITH (HOLDLOCK) ON rp.role_id=ar.role_id
                    JOIN dbo.Permission p ON p.id=rp.permission_id WHERE ar.account_id=a.id AND p.code='REFUND_PROCESS')
                """,Integer.class,accountId,staffId)>0;
    }

    public Source source(long requestId) {
        return jdbc.query("""
                SELECT rr.payment_id,p.invoice_id,i.encounter_id,e.appointment_id,a.visit_mode
                FROM dbo.RefundRequest rr JOIN dbo.Payment p ON p.id=rr.payment_id
                JOIN dbo.Invoice i ON i.id=p.invoice_id LEFT JOIN dbo.Encounter e ON e.id=i.encounter_id
                LEFT JOIN dbo.Appointment a ON a.id=e.appointment_id WHERE rr.id=?
                """,(rs,n)->new Source(rs.getLong(1),rs.getLong(2),rs.getObject(3,Long.class),
                rs.getObject(4,Long.class),rs.getString(5)),requestId).stream().findFirst().orElse(null);
    }

    public void lockSource(Source source) {
        jdbc.queryForList("SELECT id FROM dbo.Appointment WITH (UPDLOCK,HOLDLOCK) WHERE id=?",source.appointmentId());
        jdbc.queryForList("SELECT id FROM dbo.Encounter WITH (UPDLOCK,HOLDLOCK) WHERE id=?",source.encounterId());
    }

    public BigDecimal lockPayment(Source source) {
        return jdbc.query("""
                SELECT amount FROM dbo.Payment WITH (UPDLOCK,HOLDLOCK)
                WHERE id=? AND invoice_id=? AND status='CONFIRMED'
                """,(rs,n)->rs.getBigDecimal(1),source.paymentId(),source.invoiceId()).stream().findFirst().orElse(null);
    }

    public boolean lockInvoice(Source source) {
        return jdbc.query("""
                SELECT status FROM dbo.Invoice WITH (UPDLOCK,HOLDLOCK) WHERE id=? AND encounter_id=?
                """,(rs,n)->rs.getString(1),source.invoiceId(),source.encounterId()).stream().anyMatch("ISSUED"::equals);
    }

    public List<Allocation> allocations(long paymentId) {
        return jdbc.query("""
                SELECT a.id,a.amount,l.invoice_id,l.status FROM dbo.PaymentAllocation a WITH (UPDLOCK,HOLDLOCK)
                JOIN dbo.InvoiceLine l WITH (UPDLOCK,HOLDLOCK) ON l.id=a.invoice_line_id
                WHERE a.payment_id=? ORDER BY a.id
                """,(rs,n)->new Allocation(rs.getLong(1),rs.getBigDecimal(2),rs.getLong(3),rs.getString(4)),paymentId);
    }

    public List<Request> requests(long paymentId) {
        return jdbc.query("""
                SELECT rr.id,rr.allocation_id,rr.reason,rr.status,rr.amount,rr.version,
                  COALESCE((SELECT SUM(f.amount) FROM dbo.Refund f WITH (UPDLOCK,HOLDLOCK) WHERE f.request_id=rr.id),0) AS paid
                FROM dbo.RefundRequest rr WITH (UPDLOCK,HOLDLOCK) WHERE rr.payment_id=? ORDER BY rr.id
                """,(rs,n)->new Request(rs.getLong(1),rs.getObject(2,Long.class),rs.getString(3),rs.getString(4),
                rs.getBigDecimal(5),Base64.getEncoder().encodeToString(rs.getBytes(6)),rs.getBigDecimal(7)),paymentId);
    }

    public void processing(long requestId) {
        jdbc.update("UPDATE dbo.RefundRequest SET status='PROCESSING',updated_at=SYSUTCDATETIME() WHERE id=?",requestId);
    }

    public long insert(long requestId,long actor,String key,CashRefundRecordRequest request) {
        return jdbc.queryForObject("""
                INSERT dbo.Refund(code,request_id,amount,refunded_at,processed_by,method,external_reference,idempotency_key)
                OUTPUT INSERTED.id VALUES (?,?,?,SYSUTCDATETIME(),?,'CASH',?,?)
                """,Long.class,"RF"+UUID.randomUUID().toString().replace("-",""),requestId,request.amount(),actor,
                request.externalReference().strip(),key);
    }

    public boolean referenceExists(long requestId,String reference) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.Refund f WITH (UPDLOCK,HOLDLOCK)
                WHERE f.request_id=? AND f.external_reference=?
                """,Integer.class,requestId,reference)>0;
    }

    public void updateStatus(long requestId,boolean completed) {
        jdbc.update("UPDATE dbo.RefundRequest SET status=?,updated_at=SYSUTCDATETIME() WHERE id=?",
                completed?"COMPLETED":"PROCESSING",requestId);
    }

    public void audit(long actor,String action,String entity,long id) {
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (?,'USER',?,?,?,SYSUTCDATETIME(),?)
                """,actor,action,entity,id,UUID.randomUUID().toString());
    }

    public void receipt(long actor,String type,String key,String hash,String entity,long resourceId) {
        jdbc.update("""
                INSERT dbo.CommandReceipt(account_id,command_type,idempotency_key,request_hash,resource_type,resource_id)
                VALUES (?,?,?,?,?,?)
                """,actor,type,key,hash,entity,resourceId);
    }

    private static final String FROM="""
            FROM dbo.RefundRequest rr JOIN dbo.Payment pay ON pay.id=rr.payment_id
            JOIN dbo.Invoice i ON i.id=pay.invoice_id JOIN dbo.Patient p ON p.id=i.patient_id
            JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id
            OUTER APPLY (SELECT COALESCE(SUM(f.amount),0) amount FROM dbo.Refund f WHERE f.request_id=rr.id) paid
            """;
    private static final String SELECT="""
            SELECT rr.id,rr.code,rr.status,rr.version,rr.reason,rr.amount,paid.amount refunded,
              pay.id payment_id,pay.code payment_code,pay.amount payment_amount,i.id invoice_id,i.code invoice_code,
              p.code patient_code,p.full_name patient_name,rr.allocation_id
            """;

    public CashRefundPageResponse search(String search,String status,int page,int size) {
        String pattern="%"+search.replace("[","[[]").replace("%","[%]").replace("_","[_]")+"%";
        String where="""
                WHERE a.visit_mode='ONSITE' AND (?='ALL' OR rr.status=?)
                  AND (rr.code LIKE ? OR i.code LIKE ? OR p.code LIKE ? OR p.full_name LIKE ?)
                """;
        var items=jdbc.query(SELECT+FROM+where+" ORDER BY rr.requested_at DESC,rr.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                this::summary,status,status,pattern,pattern,pattern,pattern,(page-1)*size,size);
        long total=jdbc.queryForObject("SELECT COUNT_BIG(*) "+FROM+where,Long.class,status,status,pattern,pattern,pattern,pattern);
        return new CashRefundPageResponse(items,page,size,total,(total+size-1)/size);
    }

    private CashRefundSummaryResponse summary(ResultSet rs,int row) throws SQLException {
        return new CashRefundSummaryResponse(rs.getLong("id"),rs.getString("code"),rs.getString("status"),
                Base64.getEncoder().encodeToString(rs.getBytes("version")),rs.getString("reason"),rs.getBigDecimal("amount"),
                rs.getBigDecimal("refunded"),rs.getBigDecimal("amount").subtract(rs.getBigDecimal("refunded")),
                rs.getLong("payment_id"),rs.getString("payment_code"),rs.getBigDecimal("payment_amount"),
                rs.getLong("invoice_id"),rs.getString("invoice_code"),rs.getString("patient_code"),rs.getString("patient_name"),
                rs.getObject("allocation_id",Long.class));
    }

    public CashRefundDetailResponse detail(long requestId,boolean replayed) {
        var summary=jdbc.query(SELECT+FROM+" WHERE rr.id=? AND a.visit_mode='ONSITE'",this::summary,requestId)
                .stream().findFirst().orElse(null);
        return summary==null?null:new CashRefundDetailResponse(summary,refunds(requestId),replayed);
    }

    public List<CashRefundResponse> refunds(long requestId) {
        return jdbc.query("""
                SELECT f.id,f.code,f.request_id,f.amount,f.method,f.external_reference,
                  CONVERT(varchar(23),f.refunded_at,126)+'Z',f.processed_by,s.full_name
                FROM dbo.Refund f JOIN dbo.Account a ON a.id=f.processed_by LEFT JOIN dbo.Staff s ON s.id=a.staff_id
                WHERE f.request_id=? ORDER BY f.id
                """,(rs,n)->new CashRefundResponse(rs.getLong(1),rs.getString(2),rs.getLong(3),rs.getBigDecimal(4),
                rs.getString(5),rs.getString(6),rs.getString(7),rs.getLong(8),rs.getString(9)),requestId);
    }

    public record Source(long paymentId,long invoiceId,Long encounterId,Long appointmentId,String visitMode) { }
    public record Allocation(long id,BigDecimal amount,long invoiceId,String status) { }
    public record Request(long id,Long allocationId,String reason,String status,BigDecimal amount,String version,BigDecimal paid) {
        public BigDecimal remaining() { return amount.subtract(paid); }
    }
}
