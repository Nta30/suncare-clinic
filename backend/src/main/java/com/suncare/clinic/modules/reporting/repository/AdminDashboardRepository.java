package com.suncare.clinic.modules.reporting.repository;

import com.suncare.clinic.modules.reporting.dto.AdminDashboardResponse;
import com.suncare.clinic.modules.reporting.dto.AdminDashboardResponse.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.ArrayList;
import java.util.HashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AdminDashboardRepository {
    private final JdbcTemplate jdbc;
    private static final ZoneId ZONE = ZoneId.of("Asia/Saigon");
    // Each visit is counted once, on its scheduled local day, not on its booking day.
    private static final String VISITS = """
            FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id
            JOIN dbo.WorkAssignment w ON w.id=a.onsite_assignment_id
            WHERE a.visit_mode='ONSITE'
            """;
    private static final String PAYMENTS = """
            FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id
            JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id
            WHERE p.status='CONFIRMED' AND p.currency='VND' AND a.visit_mode='ONSITE'
            """;
    public AdminDashboardRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    // SQL DATETIME2 stores UTC wall time. Do not bind Timestamp via the JVM default timezone.
    private static LocalDateTime midnight(LocalDate date) {
        return LocalDateTime.ofInstant(date.atStartOfDay(ZONE).toInstant(), ZoneOffset.UTC);
    }
    private String money(String sql, Object... args) { return jdbc.queryForObject(sql, BigDecimal.class, args).toPlainString(); }

    public AdminDashboardResponse read(LocalDate from, LocalDate to, LocalDate today) {
        var start = midnight(from);
        var end = midnight(to.plusDays(1));
        long patients = jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.Patient", Long.class);
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*) " + VISITS, Long.class);
        long current = jdbc.queryForObject("SELECT COUNT_BIG(*) " + VISITS + " AND w.work_date=?", Long.class, today);
        var statuses = jdbc.query("SELECT e.status,COUNT_BIG(*) n " + VISITS
                + " AND w.work_date>=? AND w.work_date<=? GROUP BY e.status ORDER BY e.status",
                (rs, row) -> new Count(rs.getString("status"), rs.getLong("n")), from, to);
        long period = statuses.stream().mapToLong(Count::count).sum();
        // Never join Payment to lines or allocations before summing its actual receipt amount.
        String received = money("SELECT COALESCE(SUM(p.amount),0) " + PAYMENTS + " AND p.paid_at>=? AND p.paid_at<?", start, end);
        String allocated = money("""
                SELECT COALESCE(SUM(pa.amount),0) FROM dbo.PaymentAllocation pa
                JOIN dbo.Payment p ON p.id=pa.payment_id JOIN dbo.Invoice i ON i.id=p.invoice_id
                JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id
                WHERE p.status='CONFIRMED' AND p.currency='VND' AND a.visit_mode='ONSITE' AND p.paid_at>=? AND p.paid_at<?
                """, start, end);
        // Current debt for invoices issued in the selected period. Preserve historical net allocation semantics.
        String due = money("""
                SELECT COALESCE(SUM(CASE WHEN l.amount-COALESCE(x.paid,0)+COALESCE(r.refunded,0)>0
                    THEN l.amount-COALESCE(x.paid,0)+COALESCE(r.refunded,0) ELSE 0 END),0)
                FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id
                JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id
                OUTER APPLY (SELECT SUM(pa.amount) paid FROM dbo.PaymentAllocation pa WHERE pa.invoice_line_id=l.id) x
                OUTER APPLY (SELECT SUM(f.amount) refunded FROM dbo.PaymentAllocation pa
                    JOIN dbo.RefundRequest rr ON rr.allocation_id=pa.id JOIN dbo.Refund f ON f.request_id=rr.id
                    WHERE pa.invoice_line_id=l.id) r
                WHERE i.status='ISSUED' AND l.status='ACTIVE' AND a.visit_mode='ONSITE' AND i.issued_at>=? AND i.issued_at<?
                """, start, end);
        var visits = new HashMap<LocalDate, Long>();
        jdbc.query("SELECT w.work_date,COUNT_BIG(*) n " + VISITS
                + " AND w.work_date>=? AND w.work_date<=? GROUP BY w.work_date", rs -> {
            visits.put(rs.getDate(1).toLocalDate(), rs.getLong(2));
        }, from, to);
        var receipts = new HashMap<LocalDate, String>();
        jdbc.query("SELECT CONVERT(date,DATEADD(hour,7,p.paid_at)) d,SUM(p.amount) amount " + PAYMENTS
                + " AND p.paid_at>=? AND p.paid_at<? GROUP BY CONVERT(date,DATEADD(hour,7,p.paid_at))", rs -> {
            receipts.put(rs.getDate(1).toLocalDate(), rs.getBigDecimal(2).toPlainString());
        }, start, end);
        var daily = new ArrayList<Daily>();
        for (var day = from; !day.isAfter(to); day = day.plusDays(1)) {
            daily.add(new Daily(day, visits.getOrDefault(day, 0L), receipts.getOrDefault(day, "0")));
        }
        var departments = jdbc.query("""
                SELECT d.code,d.name,COUNT_BIG(*) n,SUM(CASE WHEN e.status='COMPLETED' THEN CONVERT(bigint,1) ELSE 0 END) completed
                FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id
                JOIN dbo.WorkAssignment w ON w.id=a.onsite_assignment_id JOIN dbo.Department d ON d.id=a.department_id
                WHERE a.visit_mode='ONSITE' AND w.work_date>=? AND w.work_date<=?
                GROUP BY d.code,d.name ORDER BY n DESC,d.code
                """, (rs, row) -> new Department(rs.getString("code"), rs.getString("name"), rs.getLong("n"), rs.getLong("completed")), from, to);
        // Operational metadata only: no patient names, medical notes, raw audit payloads or credentials.
        var activities = jdbc.query("""
                SELECT TOP (8) type,code,at FROM (
                    SELECT 'PAYMENT' type,p.code,p.paid_at at
                    FROM dbo.Payment p JOIN dbo.Invoice i ON i.id=p.invoice_id
                    JOIN dbo.Encounter e ON e.id=i.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id
                    WHERE p.status='CONFIRMED' AND a.visit_mode='ONSITE' AND p.paid_at>=? AND p.paid_at<?
                    UNION ALL
                    SELECT 'ENCOUNTER',e.code,e.created_at FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id
                    WHERE a.visit_mode='ONSITE' AND e.created_at>=? AND e.created_at<?
                    UNION ALL
                    SELECT 'INVOICE',i.code,i.issued_at FROM dbo.Invoice i JOIN dbo.Encounter e ON e.id=i.encounter_id
                    JOIN dbo.Appointment a ON a.id=e.appointment_id
                    WHERE i.status='ISSUED' AND a.visit_mode='ONSITE' AND i.issued_at>=? AND i.issued_at<?
                ) events ORDER BY at DESC,type,code
                """, (rs, row) -> new Activity(rs.getString("type"), rs.getString("code"), rs.getTimestamp("at").toLocalDateTime().toInstant(ZoneOffset.UTC).toString()),
                start, end, start, end, start, end);
        return new AdminDashboardResponse(from, to, today, Instant.now().toString(), patients, total, period, current,
                received, allocated, due, daily, statuses, departments, activities);
    }
}
