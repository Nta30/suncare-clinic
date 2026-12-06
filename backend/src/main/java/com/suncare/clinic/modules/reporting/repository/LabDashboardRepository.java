package com.suncare.clinic.modules.reporting.repository;

import com.suncare.clinic.modules.reporting.dto.LabDashboardResponse.Item;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LabDashboardRepository {
    private final JdbcTemplate jdbc;
    public LabDashboardRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    public boolean active(long accountId,long staffId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.Account a JOIN dbo.Staff s ON s.id=a.staff_id
                JOIN dbo.AccountRole ar ON ar.account_id=a.id JOIN dbo.Role r ON r.id=ar.role_id
                WHERE a.id=? AND s.id=? AND a.status='ACTIVE' AND s.is_active=1 AND r.code='LAB_STAFF'
                """,Integer.class,accountId,staffId)>0;
    }

    // Same net allocation rule as the current billing guards, retaining historical refunds.
    private static final String NET = """
            COALESCE((SELECT SUM(pa.amount) FROM dbo.PaymentAllocation pa WHERE pa.invoice_line_id=il.id),0)
            -COALESCE((SELECT SUM(f.amount) FROM dbo.PaymentAllocation pa
                JOIN dbo.RefundRequest rr ON rr.allocation_id=pa.id JOIN dbo.Refund f ON f.request_id=rr.id
                WHERE pa.invoice_line_id=il.id),0)
            """;
    private static final String SETTLED = """
            AND NOT EXISTS (SELECT 1 FROM dbo.Invoice inv WHERE inv.encounter_id=e.id AND inv.status NOT IN ('ISSUED','VOID'))
            AND EXISTS (SELECT 1 FROM dbo.Invoice inv JOIN dbo.InvoiceLine il ON il.invoice_id=inv.id
                WHERE inv.encounter_id=e.id AND inv.status='ISSUED' AND il.status='ACTIVE' AND il.line_type='EXAMINATION')
            AND NOT EXISTS (SELECT 1 FROM dbo.Invoice inv JOIN dbo.InvoiceLine il ON il.invoice_id=inv.id
                WHERE inv.encounter_id=e.id AND inv.status<>'VOID' AND il.status='ACTIVE' AND il.amount<>(%s))
            """.formatted(NET);

    public List<Item> items(long staffId,LocalDateTime start,LocalDateTime end) {
        return jdbc.query("""
                SELECT o.id,o.code,COALESCE(q.room_id,available.room_id) room_id,
                       COALESCE(r.name,available.room_name) room_name,p.code patient_code,p.full_name patient_name,
                       s.name service_name,o.status order_status,rv.status result_status,
                       CONVERT(varchar(23),q.accepted_at,126)+'Z' accepted_at,
                       CONVERT(varchar(23),published.published_at,126)+'Z' published_at
                FROM dbo.ClinicalOrder o JOIN dbo.Service s ON s.id=o.service_id
                JOIN dbo.Encounter e ON e.id=o.encounter_id JOIN dbo.Appointment a ON a.id=e.appointment_id
                JOIN dbo.Patient p ON p.id=a.patient_id
                OUTER APPLY (SELECT TOP (1) x.* FROM dbo.ClinicalQueueEntry x WHERE x.order_id=o.id
                    AND x.accepted_by=? AND x.status IN ('ACCEPTED','STARTED','DONE') ORDER BY x.id DESC) q
                LEFT JOIN dbo.Room r ON r.id=q.room_id
                OUTER APPLY (SELECT TOP (1) v.status,v.published_at FROM dbo.ResultVersion v
                    WHERE v.order_id=o.id ORDER BY v.version_no DESC,v.id DESC) rv
                OUTER APPLY (SELECT TOP (1) v.published_at FROM dbo.ResultVersion v
                    WHERE v.order_id=o.id AND v.status='PUBLISHED' ORDER BY v.version_no DESC,v.id DESC) published
                OUTER APPLY (SELECT TOP (1) wa.room_id,room.name room_name
                    FROM dbo.WorkAssignment wa JOIN dbo.WorkSchedule ws ON ws.id=wa.schedule_id
                    JOIN dbo.Room room ON room.id=wa.room_id JOIN dbo.Department d ON d.id=room.department_id
                    JOIN dbo.RoomService rs ON rs.room_id=room.id AND rs.service_id=o.service_id AND rs.is_active=1
                    WHERE wa.staff_id=? AND wa.mode='LAB' AND wa.status='ACTIVE' AND ws.status='PUBLISHED'
                    AND wa.starts_at<=SYSUTCDATETIME() AND wa.ends_at>SYSUTCDATETIME()
                    AND room.room_type='LAB' AND room.is_active=1 AND d.is_active=1 AND d.department_type='LAB'
                    AND d.id=ws.department_id AND d.id=o.performing_department_id
                    AND EXISTS (SELECT 1 FROM dbo.StaffDepartment sd WHERE sd.staff_id=wa.staff_id
                        AND sd.department_id=d.id AND sd.valid_from<=SYSUTCDATETIME()
                        AND (sd.valid_to IS NULL OR sd.valid_to>SYSUTCDATETIME()))
                    ORDER BY wa.starts_at,wa.id) available
                WHERE a.visit_mode='ONSITE' AND (
                    (q.id IS NOT NULL AND ((q.status='ACCEPTED' AND o.status='ACCEPTED')
                        OR (q.status='STARTED' AND o.status='IN_PROGRESS')
                        OR (q.status='DONE' AND o.status='COMPLETED' AND published.published_at>=? AND published.published_at<?)))
                    OR (available.room_id IS NOT NULL AND o.status IN ('READY','QUEUED') AND o.started_at IS NULL
                        AND e.status IN ('IN_PROGRESS','WAITING_CLS') AND a.status='BOOKED'
                        AND o.fully_paid_at IS NOT NULL AND o.expires_at>SYSUTCDATETIME()
                        AND ((o.status='READY' AND NOT EXISTS (SELECT 1 FROM dbo.ClinicalQueueEntry active_q WHERE active_q.order_id=o.id
                            AND active_q.status IN ('WAITING','ACCEPTED','STARTED')))
                            OR (o.status='QUEUED' AND EXISTS (SELECT 1 FROM dbo.ClinicalQueueEntry waiting_q WHERE waiting_q.order_id=o.id
                                AND waiting_q.status='WAITING' AND waiting_q.room_id=available.room_id)))
                        AND EXISTS (SELECT 1 FROM dbo.InvoiceLine il JOIN dbo.Invoice inv ON inv.id=il.invoice_id
                            WHERE il.order_id=o.id AND il.status='ACTIVE' AND inv.status='ISSUED' AND il.amount<=(%s))
                        %s))
                ORDER BY o.fully_paid_at,o.id
                """.formatted(NET,SETTLED),(rs,n)->new Item(rs.getLong("id"),rs.getString("code"),rs.getLong("room_id"),
                rs.getString("room_name"),rs.getString("patient_code"),rs.getString("patient_name"),rs.getString("service_name"),
                rs.getString("order_status"),rs.getString("result_status"),rs.getString("accepted_at"),rs.getString("published_at")),staffId,staffId,start,end);
    }

    public long acceptedPatients(long staffId,LocalDateTime start,LocalDateTime end) {
        return jdbc.queryForObject("""
                SELECT COUNT_BIG(DISTINCT a.patient_id) FROM dbo.ClinicalQueueEntry q
                JOIN dbo.ClinicalOrder o ON o.id=q.order_id JOIN dbo.Encounter e ON e.id=o.encounter_id
                JOIN dbo.Appointment a ON a.id=e.appointment_id
                WHERE q.accepted_by=? AND q.accepted_at>=? AND q.accepted_at<? AND a.visit_mode='ONSITE'
                """,Long.class,staffId,start,end);
    }
}
