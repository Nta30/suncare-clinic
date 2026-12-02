package com.suncare.clinic.modules.appointment.repository;

import com.suncare.clinic.modules.appointment.dto.OnlineAppointmentCancellationResponse;
import com.suncare.clinic.modules.appointment.dto.OnlineBookingStatusResponse.Refund;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OnlineAppointmentCancellationRepository {
    private final JdbcTemplate jdbc;

    public OnlineAppointmentCancellationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Source owned(long appointmentId, long patientId) {
        return jdbc.query("""
                SELECT visit_mode,hold_id FROM dbo.Appointment WHERE id=? AND patient_id=?
                """, (rs, row) -> new Source(rs.getString(1), rs.getObject(2, Long.class)), appointmentId, patientId)
                .stream().findFirst().orElse(null);
    }

    public Booking lockBooking(long appointmentId) {
        return jdbc.queryForObject("""
                SELECT a.status,s.starts_at FROM dbo.Appointment a WITH (UPDLOCK,HOLDLOCK)
                JOIN dbo.OnlineSlot s ON s.id=a.online_slot_id WHERE a.id=?
                """, (rs, row) -> new Booking(rs.getString(1), rs.getObject(2, LocalDateTime.class)), appointmentId);
    }

    public Encounter lockEncounter(long appointmentId) {
        return jdbc.query("""
                SELECT id,status,started_at FROM dbo.Encounter WITH (UPDLOCK,HOLDLOCK) WHERE appointment_id=?
                """, (rs, row) -> new Encounter(rs.getLong(1), rs.getString(2), rs.getObject(3) != null), appointmentId)
                .stream().findFirst().orElse(null);
    }

    public LocalDateTime now() {
        return jdbc.queryForObject("SELECT CONVERT(datetime2(3),SYSUTCDATETIME())",
                (rs, row) -> rs.getObject(1, LocalDateTime.class));
    }

    public Long lockExaminationLine(long holdId) {
        var invoices = jdbc.query("""
                SELECT id FROM dbo.Invoice WITH (UPDLOCK,HOLDLOCK) WHERE hold_id=? AND status='ISSUED'
                """, (rs, row) -> rs.getLong(1), holdId);
        if (invoices.isEmpty()) return null;
        var lines = jdbc.query("""
                SELECT id FROM dbo.InvoiceLine WITH (UPDLOCK,HOLDLOCK)
                WHERE invoice_id=? AND line_type='EXAMINATION' AND status='ACTIVE'
                """, (rs, row) -> rs.getLong(1), invoices.getFirst());
        return lines.size() == 1 ? lines.getFirst() : null;
    }

    public void cancel(long appointmentId, long encounterId, long holdId, long lineId, long accountId, LocalDateTime now) {
        jdbc.update("""
                UPDATE dbo.Appointment SET status='CANCELLED',cancelled_at=?,updated_at=?,
                    cancel_reason=N'Bệnh nhân hủy lịch khám online' WHERE id=?
                """, now, now, appointmentId);
        jdbc.update("UPDATE dbo.Encounter SET status='CANCELLED',updated_at=? WHERE id=?", now, encounterId);
        jdbc.update("DELETE FROM dbo.SlotReservation WHERE hold_id=?", holdId);
        jdbc.update("""
                UPDATE dbo.InvoiceLine SET status='CANCELLED',cancelled_at=?,cancelled_by=?,
                    cancel_reason='APPOINTMENT_CANCELLED',updated_at=? WHERE id=?
                """, now, accountId, now, lineId);
        jdbc.update("""
                INSERT dbo.AppointmentEvent(appointment_id,event_type,actor_id,occurred_at) VALUES (?,'CANCELLED',?,?)
                """, appointmentId, accountId, now);
        jdbc.update("""
                INSERT dbo.EncounterEvent(encounter_id,from_status,to_status,actor_id,occurred_at)
                VALUES (?,'PLANNED','CANCELLED',?,?)
                """, encounterId, accountId, now);
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (?,'USER','ONLINE_APPOINTMENT_CANCELLED','Appointment',?,?,?)
                """, accountId, appointmentId, now, UUID.randomUUID().toString());
    }

    public int requestRefunds(long lineId, long accountId, LocalDateTime now) {
        return jdbc.update("""
                INSERT dbo.RefundRequest(code,payment_id,allocation_id,reason,amount,status,requested_at,requested_by,idempotency_key)
                SELECT CONCAT('RFQ',REPLACE(CONVERT(varchar(36),NEWID()),'-','')),p.id,pa.id,'LINE_CANCELLED',
                    pa.amount,'REQUESTED',?,?,CONCAT('ONLINE_CANCEL:',pa.id)
                FROM dbo.PaymentAllocation pa WITH (UPDLOCK,HOLDLOCK)
                JOIN dbo.Payment p WITH (UPDLOCK,HOLDLOCK) ON p.id=pa.payment_id AND p.status='CONFIRMED'
                JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id AND l.invoice_id=p.invoice_id
                WHERE pa.invoice_line_id=?
                """, now, accountId, lineId);
    }

    public OnlineAppointmentCancellationResponse result(long appointmentId, long holdId) {
        var cancelled = jdbc.query("""
                SELECT code,status,cancelled_at FROM dbo.Appointment WHERE id=? AND status='CANCELLED'
                """, (rs, row) -> new OnlineAppointmentCancellationResponse(rs.getString(1), rs.getString(2),
                rs.getObject(3, LocalDateTime.class).toInstant(ZoneOffset.UTC), List.of()), appointmentId)
                .stream().findFirst().orElse(null);
        if (cancelled == null) return null;
        var refunds = jdbc.query("""
                SELECT r.code,r.status,r.amount FROM dbo.RefundRequest r
                JOIN dbo.PaymentAllocation pa ON pa.id=r.allocation_id
                JOIN dbo.InvoiceLine l ON l.id=pa.invoice_line_id
                JOIN dbo.Invoice i ON i.id=l.invoice_id WHERE i.hold_id=?
                    AND r.reason='LINE_CANCELLED' AND l.cancel_reason='APPOINTMENT_CANCELLED'
                ORDER BY r.id
                """, (rs, row) -> new Refund(rs.getString(1), rs.getString(2), rs.getBigDecimal(3).toPlainString()), holdId);
        return new OnlineAppointmentCancellationResponse(cancelled.appointmentCode(), cancelled.status(),
                cancelled.cancelledAt(), refunds);
    }

    public record Source(String mode, Long holdId) {}
    public record Booking(String status, LocalDateTime startsAt) {}
    public record Encounter(long id, String status, boolean started) {}
}
