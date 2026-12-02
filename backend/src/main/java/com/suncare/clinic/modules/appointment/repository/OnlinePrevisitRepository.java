package com.suncare.clinic.modules.appointment.repository;

import com.suncare.clinic.modules.appointment.dto.OnlinePrevisitRequest;
import com.suncare.clinic.modules.appointment.dto.OnlinePrevisitResponse;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OnlinePrevisitRepository {
    private final JdbcTemplate jdbc;

    public OnlinePrevisitRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean canRead(long appointmentId, Long patientId, Long doctorId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (
                    SELECT 1 FROM dbo.Appointment
                    WHERE id=? AND visit_mode='ONLINE' AND (patient_id=? OR doctor_id=?)
                ) THEN 1 ELSE 0 END
                """, Boolean.class, appointmentId, patientId, doctorId));
    }

    public String lockPatientAppointment(long appointmentId, long patientId) {
        return jdbc.query("""
                SELECT status FROM dbo.Appointment WITH (UPDLOCK,HOLDLOCK)
                WHERE id=? AND patient_id=? AND visit_mode='ONLINE'
                """, (rs, row) -> rs.getString(1), appointmentId, patientId).stream().findFirst().orElse(null);
    }

    public boolean lockUnstartedEncounter(long appointmentId) {
        return jdbc.query("""
                SELECT id FROM dbo.Encounter WITH (UPDLOCK,HOLDLOCK)
                WHERE appointment_id=? AND status='PLANNED' AND started_at IS NULL
                """, (rs, row) -> rs.getLong(1), appointmentId).size() == 1;
    }

    public OnlinePrevisitResponse find(long appointmentId) {
        return jdbc.query("""
                SELECT symptoms,symptom_progression,current_medications,other_notes,submitted_at
                FROM dbo.PrevisitResponse WHERE appointment_id=?
                """, (rs, row) -> new OnlinePrevisitResponse(rs.getString(1), rs.getString(2),
                rs.getString(3), rs.getString(4),
                rs.getObject(5, LocalDateTime.class).toInstant(ZoneOffset.UTC)), appointmentId)
                .stream().findFirst().orElse(null);
    }

    public void insert(long appointmentId, long accountId, OnlinePrevisitRequest request) {
        long declarationId = jdbc.queryForObject("""
                INSERT dbo.PrevisitResponse(appointment_id,symptoms,symptom_progression,current_medications,
                    other_notes,submitted_at,submitted_by)
                OUTPUT INSERTED.id VALUES (?,?,?,?,?,SYSUTCDATETIME(),?)
                """, Long.class, appointmentId, request.symptoms(), request.symptomProgression(),
                request.currentMedications(), request.otherNotes(), accountId);
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (?,'USER','ONLINE_PREVISIT_SUBMITTED','PrevisitResponse',?,SYSUTCDATETIME(),?)
                """, accountId, declarationId, UUID.randomUUID().toString());
    }
}
