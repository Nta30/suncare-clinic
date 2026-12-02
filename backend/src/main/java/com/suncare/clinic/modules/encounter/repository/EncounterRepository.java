package com.suncare.clinic.modules.encounter.repository;

import com.suncare.clinic.modules.encounter.dto.EncounterStartResponse;
import com.suncare.clinic.modules.encounter.dto.EncounterCompleteResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class EncounterRepository {
    private final JdbcTemplate jdbc;

    public EncounterRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Long appointmentId(long encounterId) {
        return jdbc.query("SELECT appointment_id FROM dbo.Encounter WHERE id = ?",
                (rs, n) -> rs.getLong(1), encounterId).stream().findFirst().orElse(null);
    }

    public boolean activeDoctor(long accountId, long staffId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.Account a JOIN dbo.Staff s ON s.id=a.staff_id
                JOIN dbo.AccountRole ar ON ar.account_id=a.id JOIN dbo.Role r ON r.id=ar.role_id
                WHERE a.id=? AND s.id=? AND a.status='ACTIVE' AND s.is_active=1 AND r.code='DOCTOR'
                """, Integer.class, accountId, staffId) > 0;
    }

    public long patientId(long appointmentId) {
        return jdbc.queryForObject("SELECT patient_id FROM dbo.Appointment WHERE id = ?", Long.class, appointmentId);
    }

    public void lockPatient(long patientId) {
        jdbc.queryForObject("SELECT id FROM dbo.Patient WITH (UPDLOCK, HOLDLOCK) WHERE id = ?", Long.class, patientId);
    }

    public Appointment lockAppointment(long appointmentId, long doctorId) {
        return jdbc.query("""
                SELECT patient_id, status, visit_mode FROM dbo.Appointment WITH (UPDLOCK, HOLDLOCK)
                WHERE id = ? AND doctor_id = ?
                """, (rs, n) -> new Appointment(rs.getLong("patient_id"), rs.getString("status"),
                rs.getString("visit_mode")), appointmentId, doctorId).stream().findFirst().orElse(null);
    }

    public String lockStatus(long encounterId) {
        return jdbc.query("SELECT status FROM dbo.Encounter WITH (UPDLOCK, HOLDLOCK) WHERE id = ?",
                (rs, n) -> rs.getString(1), encounterId).stream().findFirst().orElse(null);
    }

    public String history(long patientId) {
        List<String> items = jdbc.query("""
                SELECT history_type, description FROM dbo.PatientHistory WITH (HOLDLOCK)
                WHERE patient_id = ? AND is_active = 1 ORDER BY id
                """, (rs, n) -> rs.getString("history_type") + ": " + rs.getString("description"), patientId);
        return String.join("\n", items);
    }

    public String allergies(long patientId) {
        List<String> items = jdbc.query("""
                SELECT pa.substance, pa.other_note, pa.allergen_id, al.code, pa.reaction, pa.severity
                FROM dbo.PatientAllergy pa WITH (HOLDLOCK)
                LEFT JOIN dbo.Allergen al ON al.id = pa.allergen_id
                WHERE pa.patient_id = ? AND pa.is_active = 1 ORDER BY pa.id
                """, (rs, n) -> (rs.getObject("allergen_id") == null ? rs.getString("other_note")
                : rs.getString("code") + " - " + rs.getString("substance")) + " [" + rs.getString("severity") + "]"
                + (rs.getString("reaction") == null ? "" : ": " + rs.getString("reaction")), patientId);
        return String.join("\n", items);
    }

    public void insertSnapshot(long encounterId, long actorId, String history, String allergies) {
        jdbc.update("""
                INSERT INTO dbo.EncounterHistorySnapshot (encounter_id, history_text, allergy_text, recorded_by, recorded_at)
                VALUES (?, ?, ?, ?, SYSUTCDATETIME())
                """, encounterId, history, allergies, actorId);
    }

    public void start(long encounterId, long actorId) {
        jdbc.update("""
                UPDATE dbo.Encounter SET status = 'IN_PROGRESS', started_at = SYSUTCDATETIME(),
                    updated_at = SYSUTCDATETIME() WHERE id = ? AND status = 'PLANNED'
                """, encounterId);
        jdbc.update("""
                INSERT INTO dbo.EncounterEvent (encounter_id, from_status, to_status, actor_id, occurred_at)
                VALUES (?, 'PLANNED', 'IN_PROGRESS', ?, SYSUTCDATETIME())
                """, encounterId, actorId);
        jdbc.update("""
                INSERT INTO dbo.AuditEvent (actor_id, actor_type, action, entity_type, entity_id, occurred_at, correlation_id)
                VALUES (?, 'USER', 'ENCOUNTER_STARTED', 'Encounter', ?, SYSUTCDATETIME(), ?)
                """, actorId, encounterId, UUID.randomUUID().toString());
    }

    public EncounterStartResponse result(long encounterId, boolean replayed) {
        return jdbc.queryForObject("""
                SELECT e.id, e.code, e.status, CONVERT(varchar(23), e.started_at, 126) + 'Z' AS started_at,
                       s.history_text, s.allergy_text
                FROM dbo.Encounter e JOIN dbo.EncounterHistorySnapshot s ON s.encounter_id = e.id WHERE e.id = ?
                """, (rs, n) -> new EncounterStartResponse(rs.getLong("id"), rs.getString("code"),
                rs.getString("status"), rs.getString("started_at"), rs.getString("history_text"),
                rs.getString("allergy_text"), replayed), encounterId);
    }

    public record Appointment(long patientId, String status, String visitMode) {}

    public boolean clinicalResultsReviewed(long encounterId) {
        var orders = jdbc.query("""
                SELECT id,status FROM dbo.ClinicalOrder WITH (UPDLOCK,HOLDLOCK)
                WHERE encounter_id=? ORDER BY id
                """, (rs, n) -> new ClinicalOrder(rs.getLong("id"), rs.getString("status")), encounterId);
        for (var order : orders) {
            if ("CANCELLED".equals(order.status())) continue;
            if (!"COMPLETED".equals(order.status())) return false;
            // A draft successor does not hide the latest published version.
            var results = jdbc.query("""
                    SELECT TOP (1) id FROM dbo.ResultVersion WITH (UPDLOCK,HOLDLOCK)
                    WHERE order_id=? AND status='PUBLISHED' ORDER BY version_no DESC
                    """, (rs, n) -> rs.getLong(1), order.id());
            if (results.isEmpty()) return false;
            if (jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.ClinicalReview WITH (UPDLOCK,HOLDLOCK)
                    WHERE encounter_id=? AND result_version_id=?
                    """, Integer.class, encounterId, results.getFirst()) == 0) return false;
        }
        return true;
    }

    public void resume(long encounterId, long actorId) {
        jdbc.update("""
                UPDATE dbo.Encounter SET status='IN_PROGRESS',updated_at=SYSUTCDATETIME()
                WHERE id=? AND status='WAITING_CLS'
                """, encounterId);
        jdbc.update("""
                INSERT dbo.EncounterEvent(encounter_id,from_status,to_status,actor_id,occurred_at)
                VALUES (?,'WAITING_CLS','IN_PROGRESS',?,SYSUTCDATETIME())
                """, encounterId, actorId);
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (?,'USER','ENCOUNTER_RESUMED','Encounter',?,SYSUTCDATETIME(),?)
                """, actorId, encounterId, UUID.randomUUID().toString());
    }

    public boolean hasFinalDiagnosis(long encounterId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Diagnosis WITH (UPDLOCK,HOLDLOCK) WHERE encounter_id=? AND diagnosis_type='FINAL'",
                Integer.class, encounterId) > 0;
    }

    public boolean hasDraftPrescription(long encounterId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.Prescription WITH (UPDLOCK,HOLDLOCK) WHERE encounter_id=? AND status='DRAFT'",
                Integer.class, encounterId) > 0;
    }

    public boolean billingSettled(long encounterId) {
        var invoices = jdbc.query("""
                SELECT id,status FROM dbo.Invoice WITH (UPDLOCK,HOLDLOCK)
                WHERE encounter_id=? OR hold_id=(SELECT a.hold_id FROM dbo.Appointment a
                    JOIN dbo.Encounter e ON e.appointment_id=a.id WHERE e.id=?) ORDER BY id
                """,
                (rs, n) -> new Invoice(rs.getLong("id"), rs.getString("status")), encounterId, encounterId);
        boolean examination = false;
        for (var invoice : invoices) {
            if ("VOID".equals(invoice.status())) continue;
            if (!"ISSUED".equals(invoice.status())) return false;
            var lines = jdbc.query("""
                    SELECT l.id,l.line_type,l.amount,
                        COALESCE((SELECT SUM(pa.amount) FROM dbo.PaymentAllocation pa WITH (UPDLOCK,HOLDLOCK)
                                  WHERE pa.invoice_line_id=l.id),0)
                        - COALESCE((SELECT SUM(f.amount) FROM dbo.PaymentAllocation pa WITH (UPDLOCK,HOLDLOCK)
                                    JOIN dbo.RefundRequest rr WITH (UPDLOCK,HOLDLOCK) ON rr.allocation_id=pa.id
                                    JOIN dbo.Refund f WITH (UPDLOCK,HOLDLOCK) ON f.request_id=rr.id
                                    WHERE pa.invoice_line_id=l.id),0) AS allocated
                    FROM dbo.InvoiceLine l WITH (UPDLOCK,HOLDLOCK)
                    WHERE l.invoice_id=? AND l.status='ACTIVE' ORDER BY l.id
                    """, (rs, n) -> new PaidLine(rs.getString("line_type"),
                    rs.getBigDecimal("amount"), rs.getBigDecimal("allocated")), invoice.id());
            for (var line : lines) {
                if (line.amount().compareTo(line.allocated()) != 0) return false;
                if ("EXAMINATION".equals(line.type())) examination = true;
            }
        }
        return examination;
    }

    public void complete(long encounterId, long appointmentId, long actorId) {
        jdbc.update("""
                UPDATE dbo.Encounter SET status='COMPLETED',completed_at=SYSUTCDATETIME(),updated_at=SYSUTCDATETIME()
                WHERE id=? AND status='IN_PROGRESS'
                """, encounterId);
        jdbc.update("UPDATE dbo.Appointment SET status='COMPLETED',updated_at=SYSUTCDATETIME() WHERE id=? AND status='BOOKED'", appointmentId);
        jdbc.update("""
                INSERT dbo.EncounterEvent(encounter_id,from_status,to_status,actor_id,occurred_at)
                VALUES (?,'IN_PROGRESS','COMPLETED',?,SYSUTCDATETIME())
                """, encounterId, actorId);
        jdbc.update("""
                INSERT dbo.AppointmentEvent(appointment_id,event_type,actor_id,occurred_at)
                VALUES (?,'COMPLETED',?,SYSUTCDATETIME())
                """, appointmentId, actorId);
    }

    public void auditCompletion(long encounterId, long actorId) {
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (?,'USER','ENCOUNTER_COMPLETED','Encounter',?,SYSUTCDATETIME(),?)
                """, actorId, encounterId, UUID.randomUUID().toString());
    }

    public EncounterCompleteResponse completionResult(long encounterId, boolean replayed) {
        return jdbc.queryForObject("""
                SELECT status,CONVERT(varchar(23),completed_at,126)+'Z' AS completed_at FROM dbo.Encounter WHERE id=?
                """, (rs, n) -> new EncounterCompleteResponse(
                encounterId, rs.getString("status"), rs.getString("completed_at"), replayed), encounterId);
    }

    public boolean onlineSlotEnded(long appointmentId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN s.ends_at<SYSUTCDATETIME() THEN 1 ELSE 0 END
                FROM dbo.Appointment a JOIN dbo.OnlineSlot s ON s.id=a.online_slot_id WHERE a.id=?
                """, Boolean.class, appointmentId));
    }

    public String noShowReason(long appointmentId) {
        return jdbc.queryForObject("""
                SELECT TOP (1) reason FROM dbo.AppointmentEvent
                WHERE appointment_id=? AND event_type='NO_SHOW' ORDER BY id DESC
                """, String.class, appointmentId);
    }

    public void markNoShow(long encounterId, long appointmentId, long actorId, String reason) {
        jdbc.update("""
                DECLARE @now datetime2(3)=SYSUTCDATETIME();
                UPDATE dbo.Encounter SET status='NO_SHOW',updated_at=@now WHERE id=?;
                UPDATE dbo.Appointment SET status='NO_SHOW',updated_at=@now WHERE id=?;
                INSERT dbo.EncounterEvent(encounter_id,from_status,to_status,actor_id,reason,occurred_at)
                VALUES (?,'PLANNED','NO_SHOW',?,?,@now);
                INSERT dbo.AppointmentEvent(appointment_id,event_type,actor_id,reason,occurred_at)
                VALUES (?,'NO_SHOW',?,?,@now);
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (?,'USER','ENCOUNTER_NO_SHOW','Encounter',?,@now,?);
                """, encounterId, appointmentId, encounterId, actorId, reason, appointmentId, actorId, reason,
                actorId, encounterId, UUID.randomUUID().toString());
    }

    private record Invoice(long id, String status) {}
    private record ClinicalOrder(long id, String status) {}
    private record PaidLine(String type, java.math.BigDecimal amount, java.math.BigDecimal allocated) {}
}
