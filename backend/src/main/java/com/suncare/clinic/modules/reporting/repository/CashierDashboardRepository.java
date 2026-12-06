package com.suncare.clinic.modules.reporting.repository;

import com.suncare.clinic.modules.reporting.dto.CashierDashboardResponse;
import com.suncare.clinic.modules.reporting.dto.CashierDashboardResponse.*;
import java.math.BigDecimal;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CashierDashboardRepository {
    private final JdbcTemplate jdbc;
    public CashierDashboardRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    private static LocalDateTime midnight(LocalDate date) {
        return date.atStartOfDay(ZoneId.of("Asia/Saigon")).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
    public boolean active(long accountId,long staffId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.Account a JOIN dbo.Staff s ON s.id=a.staff_id
                JOIN dbo.AccountRole ar ON ar.account_id=a.id JOIN dbo.Role r ON r.id=ar.role_id
                WHERE a.id=? AND s.id=? AND a.status='ACTIVE' AND s.is_active=1 AND r.code='CASHIER'
                """,Integer.class,accountId,staffId)>0;
    }
    // One row per invoice: aggregate net payments per line before summing invoice debt.
    private static final String INVOICES = """
            FROM dbo.Invoice i JOIN dbo.Encounter e ON e.id=i.encounter_id
            JOIN dbo.Appointment ap ON ap.id=e.appointment_id
            CROSS APPLY (SELECT COALESCE(SUM(l.amount),0) amount,
                COALESCE(SUM(COALESCE(x.paid,0)-COALESCE(f.refunded,0)),0) paid,
                COALESCE(SUM(CASE WHEN l.amount-COALESCE(x.paid,0)+COALESCE(f.refunded,0)>0
                    THEN l.amount-COALESCE(x.paid,0)+COALESCE(f.refunded,0) ELSE 0 END),0) due
                FROM dbo.InvoiceLine l
                OUTER APPLY (SELECT SUM(pa.amount) paid FROM dbo.PaymentAllocation pa JOIN dbo.Payment p ON p.id=pa.payment_id
                    WHERE pa.invoice_line_id=l.id AND p.status='CONFIRMED' AND p.currency='VND') x
                OUTER APPLY (SELECT SUM(r.amount) refunded FROM dbo.PaymentAllocation pa
                    JOIN dbo.RefundRequest rr ON rr.allocation_id=pa.id JOIN dbo.Refund r ON r.request_id=rr.id
                    WHERE pa.invoice_line_id=l.id) f
                WHERE l.invoice_id=i.id AND l.status='ACTIVE') b
            WHERE i.status='ISSUED' AND i.currency='VND' AND ap.visit_mode='ONSITE'
            """;
    // Allocation totals are reduced to one row per receipt; SUM(p.amount) never sees fan-out.
    private static final String PAYMENTS = """
            FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id
            JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment ap ON ap.id=e.appointment_id
            OUTER APPLY (SELECT COALESCE(SUM(pa.amount),0) amount FROM dbo.PaymentAllocation pa WHERE pa.payment_id=p.id) a
            WHERE p.status='CONFIRMED' AND p.currency='VND' AND ap.visit_mode='ONSITE'
            """;
    private String money(String sql,Object... args) { return jdbc.queryForObject(sql,BigDecimal.class,args).toPlainString(); }
    public CashierDashboardResponse read(LocalDate from,LocalDate to,LocalDate today,int page) {
        var start=midnight(from);var end=midnight(to.plusDays(1));
        var stats=jdbc.queryForObject("SELECT COUNT_BIG(*) pending,COALESCE(SUM(CASE WHEN b.paid>0 THEN CONVERT(bigint,1) ELSE 0 END),0) partial,COALESCE(SUM(b.due),0) due "+INVOICES+" AND b.due>0",
                (rs,n)->new String[]{rs.getString("pending"),rs.getString("partial"),rs.getBigDecimal("due").toPlainString()});
        String todayReceived=money("SELECT COALESCE(SUM(p.amount),0) "+PAYMENTS+" AND p.paid_at>=? AND p.paid_at<?",midnight(today),midnight(today.plusDays(1)));
        String received=money("SELECT COALESCE(SUM(p.amount),0) "+PAYMENTS+" AND p.paid_at>=? AND p.paid_at<?",start,end);
        String allocated=money("SELECT COALESCE(SUM(a.amount),0) "+PAYMENTS+" AND p.paid_at>=? AND p.paid_at<?",start,end);
        var methods=jdbc.query("SELECT p.method,COUNT_BIG(*) n,SUM(p.amount) received,SUM(a.amount) allocated "+PAYMENTS+
                " AND p.paid_at>=? AND p.paid_at<? GROUP BY p.method ORDER BY p.method",
                (rs,n)->new Method(rs.getString("method"),rs.getLong("n"),rs.getBigDecimal("received").toPlainString(),rs.getBigDecimal("allocated").toPlainString()),start,end);
        var invoices=jdbc.query("SELECT TOP (8) i.id,i.code,i.patient_name_snapshot,b.amount,b.paid,b.due "+INVOICES+" AND b.due>0 ORDER BY i.issued_at,i.id",
                (rs,n)->new Invoice(rs.getLong("id"),rs.getString("code"),rs.getString("patient_name_snapshot"),rs.getBigDecimal("amount").toPlainString(),rs.getBigDecimal("paid").toPlainString(),rs.getBigDecimal("due").toPlainString()));
        long count=jdbc.queryForObject("SELECT COUNT_BIG(*) "+PAYMENTS+" AND p.paid_at>=? AND p.paid_at<?",Long.class,start,end);
        int current=(int)Math.min(page,Math.max(1,(count+9)/10));
        var receipts=jdbc.query("SELECT p.id,p.code,p.invoice_id,i.code invoice_code,p.method,p.amount,a.amount allocated,p.paid_at "+PAYMENTS+
                " AND p.paid_at>=? AND p.paid_at<? ORDER BY p.paid_at DESC,p.id DESC OFFSET ? ROWS FETCH NEXT 10 ROWS ONLY",
                (rs,n)->new Receipt(rs.getLong("id"),rs.getString("code"),rs.getLong("invoice_id"),rs.getString("invoice_code"),rs.getString("method"),rs.getBigDecimal("amount").toPlainString(),rs.getBigDecimal("allocated").toPlainString(),rs.getTimestamp("paid_at").toLocalDateTime().toInstant(ZoneOffset.UTC).toString()),start,end,(long)(current-1)*10);
        return new CashierDashboardResponse(from,to,today,Long.parseLong(stats[0]),Long.parseLong(stats[1]),todayReceived,stats[2],received,allocated,methods,invoices,receipts,count,current);
    }
}
