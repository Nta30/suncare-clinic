package com.suncare.clinic.modules.reporting.repository;

import com.suncare.clinic.modules.reporting.dto.DoctorDashboardResponse;
import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DoctorDashboardRepository {
    private final JdbcTemplate jdbc;
    public DoctorDashboardRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    // Ownership matches the doctor's existing encounter worklist, including historical assignments.
    private static final String SCOPE = """
            FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id
            JOIN dbo.WorkAssignment wa ON wa.id=a.onsite_assignment_id
            WHERE a.doctor_id=? AND a.visit_mode='ONSITE'
            """;
    private static final String REVIEWS = """
            SELECT COUNT_BIG(*) FROM dbo.ClinicalOrder co
            CROSS APPLY (SELECT TOP (1) rv.id FROM dbo.ResultVersion rv
                         WHERE rv.order_id=co.id AND rv.status='PUBLISHED'
                         ORDER BY rv.version_no DESC,rv.id DESC) current_result
            WHERE co.encounter_id=e.id AND co.status<>'CANCELLED'
              AND NOT EXISTS (SELECT 1 FROM dbo.ClinicalReview cr
                              WHERE cr.encounter_id=e.id AND cr.result_version_id=current_result.id)
            """;

    public DoctorDashboardResponse read(long doctorId, LocalDate today) {
        long assigned = count(doctorId, "");
        long todayCount = jdbc.queryForObject("SELECT COUNT_BIG(*) " + SCOPE + " AND wa.work_date=?",
                Long.class, doctorId, today);
        long waiting = count(doctorId, " AND a.status='BOOKED' AND e.status='PLANNED'");
        long inProgress = count(doctorId, " AND a.status='BOOKED' AND e.status='IN_PROGRESS'");
        long waitingCls = count(doctorId, " AND a.status='BOOKED' AND e.status='WAITING_CLS'");
        long reviews = jdbc.queryForObject("SELECT COALESCE(SUM((pending.n)),0) FROM dbo.Encounter e "
                + "JOIN dbo.Appointment a ON a.id=e.appointment_id CROSS APPLY (" + REVIEWS + ") pending(n) "
                + "WHERE a.doctor_id=? AND a.visit_mode='ONSITE' AND a.status='BOOKED' "
                + "AND e.status IN ('IN_PROGRESS','WAITING_CLS')", Long.class, doctorId);
        var shifts = jdbc.query("""
                SELECT TOP (5) wa.id,wa.work_date,CONVERT(varchar(23),wa.starts_at,126)+'Z' starts_at,
                       CONVERT(varchar(23),wa.ends_at,126)+'Z' ends_at,sp.name specialty,r.name room
                FROM dbo.WorkAssignment wa JOIN dbo.WorkSchedule ws ON ws.id=wa.schedule_id
                LEFT JOIN dbo.Specialty sp ON sp.id=wa.specialty_id LEFT JOIN dbo.Room r ON r.id=wa.room_id
                WHERE wa.staff_id=? AND wa.mode='ONSITE' AND wa.status='ACTIVE'
                  AND ws.status='PUBLISHED' AND wa.ends_at>SYSUTCDATETIME()
                ORDER BY wa.starts_at,wa.id
                """, (rs,n) -> new DoctorDashboardResponse.Shift(rs.getLong("id"),rs.getDate("work_date").toLocalDate(),
                rs.getString("starts_at"),rs.getString("ends_at"),rs.getString("specialty"),rs.getString("room")),doctorId);
        return new DoctorDashboardResponse(today,assigned,todayCount,waiting,inProgress,waitingCls,reviews,
                inProgress+waitingCls,visits(doctorId,today),visits(doctorId,null),shifts);
    }

    private long count(long doctorId, String condition) {
        return jdbc.queryForObject("SELECT COUNT_BIG(*) " + SCOPE + condition,Long.class,doctorId);
    }

    private List<DoctorDashboardResponse.Visit> visits(long doctorId, LocalDate today) {
        String sql = """
                SELECT TOP (8) e.id,e.code,p.code patient_code,p.full_name patient_name,e.status,wa.work_date,
                       CONVERT(varchar(23),wa.starts_at,126)+'Z' starts_at,r.name room,
                       CASE WHEN a.status='BOOKED' AND e.status IN ('IN_PROGRESS','WAITING_CLS')
                            THEN (%s) ELSE 0 END pending_reviews
                FROM dbo.Encounter e JOIN dbo.Appointment a ON a.id=e.appointment_id
                JOIN dbo.WorkAssignment wa ON wa.id=a.onsite_assignment_id
                JOIN dbo.Patient p ON p.id=a.patient_id LEFT JOIN dbo.Room r ON r.id=wa.room_id
                WHERE a.doctor_id=? AND a.visit_mode='ONSITE'
                """.formatted(REVIEWS);
        sql += today == null ? " AND a.status='BOOKED' AND e.status IN ('IN_PROGRESS','WAITING_CLS') ORDER BY pending_reviews DESC,wa.work_date,e.id"
                : " AND wa.work_date=? ORDER BY wa.starts_at,e.id";
        Object[] args = today == null ? new Object[]{doctorId} : new Object[]{doctorId,today};
        return jdbc.query(sql,(rs,n) -> new DoctorDashboardResponse.Visit(rs.getLong("id"),rs.getString("code"),
                rs.getString("patient_code"),rs.getString("patient_name"),rs.getString("status"),
                rs.getDate("work_date").toLocalDate(),rs.getString("starts_at"),rs.getString("room"),
                rs.getLong("pending_reviews")),args);
    }
}
