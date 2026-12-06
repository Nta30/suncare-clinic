package com.suncare.clinic.modules.medicalrecord.repository;

import com.suncare.clinic.modules.medicalrecord.dto.PatientDashboardResponse.*;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PatientDashboardRepository {
    private final JdbcTemplate jdbc;
    private static final String SOURCE = """
            FROM dbo.Appointment a JOIN dbo.WorkAssignment w ON w.id=a.onsite_assignment_id
            JOIN dbo.WorkSchedule ws ON ws.id=w.schedule_id
            JOIN dbo.Staff s ON s.id=a.doctor_id JOIN dbo.Specialty sp ON sp.id=a.specialty_id
            JOIN dbo.Room r ON r.id=w.room_id LEFT JOIN dbo.Encounter e ON e.appointment_id=a.id
            WHERE a.patient_id=? AND a.visit_mode='ONSITE'
            """;
    private static final String UPCOMING = """
             AND a.status='BOOKED' AND (e.id IS NULL OR e.status='PLANNED')
             AND w.status='ACTIVE' AND ws.status='PUBLISHED' AND w.ends_at>SYSUTCDATETIME()
            """;
    private static final String SELECT = """
            SELECT TOP (3) a.id,a.code,a.status,s.full_name doctor,sp.name specialty,r.name room,
                CONVERT(varchar(23),w.starts_at,126)+'Z' starts_at,CONVERT(varchar(23),w.ends_at,126)+'Z' ends_at
            """;
    public PatientDashboardRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public Profile profile(long patientId) {
        return jdbc.queryForObject("SELECT code,full_name,CONVERT(varchar(10),birth_date,23) birth_date,sex FROM dbo.Patient WHERE id=?",
                (rs, row) -> new Profile(rs.getString("code"), rs.getString("full_name"), rs.getString("birth_date"), rs.getString("sex")), patientId);
    }
    public long upcomingCount(long patientId) { return jdbc.queryForObject("SELECT COUNT_BIG(*) " + SOURCE + UPCOMING, Long.class, patientId); }
    private Appointment appointment(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Appointment(rs.getLong("id"), rs.getString("code"), rs.getString("starts_at"), rs.getString("ends_at"),
                rs.getString("status"), rs.getString("doctor"), rs.getString("specialty"), rs.getString("room"));
    }
    public List<Appointment> upcoming(long patientId) {
        return jdbc.query(SELECT + SOURCE + UPCOMING + " ORDER BY w.starts_at,a.id", this::appointment, patientId);
    }
    public Appointment latest(long patientId) {
        return jdbc.query(SELECT.replace("TOP (3)", "TOP (1)") + SOURCE + " ORDER BY a.booked_at DESC,a.id DESC",
                this::appointment, patientId).stream().findFirst().orElse(null);
    }
}
