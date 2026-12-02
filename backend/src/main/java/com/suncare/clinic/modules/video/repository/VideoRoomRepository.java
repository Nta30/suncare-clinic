package com.suncare.clinic.modules.video.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class VideoRoomRepository {
    private final JdbcTemplate jdbc;

    public VideoRoomRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String lockAppointment(long id, Long patientId, Long doctorId) {
        return jdbc.query("""
                SELECT status FROM dbo.Appointment WITH (UPDLOCK, HOLDLOCK)
                WHERE id=? AND visit_mode='ONLINE' AND (patient_id=? OR doctor_id=?)
                """, (rs, n) -> rs.getString("status"), id, patientId, doctorId).stream().findFirst().orElse(null);
    }

    public Encounter lockEncounter(long appointmentId) {
        return jdbc.query("""
                SELECT id, status FROM dbo.Encounter WITH (UPDLOCK, HOLDLOCK) WHERE appointment_id=?
                """, (rs, n) -> new Encounter(rs.getLong("id"), rs.getString("status")), appointmentId)
                .stream().findFirst().orElse(null);
    }

    public Session findSession(long encounterId) {
        return jdbc.query("""
                SELECT TOP (1) id, external_session_ref, status FROM dbo.VideoSession
                WHERE encounter_id=? AND provider='LIVEKIT' ORDER BY id DESC
                """, (rs, n) -> new Session(rs.getLong("id"), rs.getString("external_session_ref"), rs.getString("status")), encounterId)
                .stream().findFirst().orElse(null);
    }

    public void createSession(long encounterId, String room) {
        jdbc.update("""
                INSERT dbo.VideoSession(encounter_id, provider, external_session_ref, status)
                VALUES (?, 'LIVEKIT', ?, 'CREATED')
                """, encounterId, room);
    }

    public boolean hasParticipation(long sessionId, long accountId, String connectionId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (SELECT 1 FROM dbo.VideoParticipation
                    WHERE session_id=? AND account_id=? AND connection_id=?) THEN 1 ELSE 0 END
                """, Boolean.class, sessionId, accountId, connectionId));
    }

    public void join(long sessionId, long accountId, String connectionId) {
        jdbc.update("""
                DECLARE @now datetime2(3)=SYSUTCDATETIME();
                UPDATE dbo.VideoParticipation SET left_at=CASE WHEN joined_at>@now THEN joined_at ELSE @now END
                WHERE session_id=? AND account_id=? AND left_at IS NULL;
                INSERT dbo.VideoParticipation(session_id, account_id, connection_id, joined_at)
                VALUES (?, ?, ?, @now);
                UPDATE dbo.VideoSession SET status='OPEN', opened_at=@now, updated_at=@now
                WHERE id=? AND status='CREATED';
                """, sessionId, accountId, sessionId, accountId, connectionId, sessionId);
    }

    public void leave(long sessionId, long accountId, String connectionId) {
        jdbc.update("""
                DECLARE @now datetime2(3)=SYSUTCDATETIME();
                UPDATE dbo.VideoParticipation SET left_at=CASE WHEN joined_at>@now THEN joined_at ELSE @now END
                WHERE session_id=? AND account_id=? AND connection_id=? AND left_at IS NULL
                """, sessionId, accountId, connectionId);
    }

    public record Encounter(long id, String status) {}
    public record Session(long id, String room, String status) {}
}
