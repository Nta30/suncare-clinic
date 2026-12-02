package com.suncare.clinic.modules.appointment.repository;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.appointment.dto.OnlineBookingHoldResponse;
import com.suncare.clinic.modules.appointment.repository.OnlineAppointmentSearchRepository.Candidate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OnlineBookingHoldRepository {
    private final JdbcTemplate jdbc;
    private final OnsiteAppointmentBookingRepository bookingLocks;

    public OnlineBookingHoldRepository(JdbcTemplate jdbc, OnsiteAppointmentBookingRepository bookingLocks) {
        this.jdbc = jdbc;
        this.bookingLocks = bookingLocks;
    }

    public void lock(String resource) {
        if (bookingLocks.acquireLock("online-booking:" + resource) < 0) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "ONLINE_BOOKING_BUSY", "Hệ thống đang xử lý giữ chỗ. Hãy thử lại.");
        }
    }

    public void lockSlot(long slotId) {
        jdbc.query("SELECT id FROM dbo.OnlineSlot WITH (UPDLOCK,HOLDLOCK) WHERE id=?",
                (rs, row) -> rs.getLong(1), slotId);
    }

    public Map<Long, Long> bookedByDoctor(LocalDateTime from, LocalDateTime to) {
        return jdbc.query("""
                SELECT ap.doctor_id,COUNT_BIG(*) booked_count FROM dbo.Appointment ap
                JOIN dbo.OnlineSlot slot ON slot.id=ap.online_slot_id
                WHERE ap.visit_mode='ONLINE' AND ap.status<>'CANCELLED' AND slot.starts_at>=? AND slot.starts_at<?
                GROUP BY ap.doctor_id
                """, (rs, row) -> Map.entry(rs.getLong(1), rs.getLong(2)),
                from, to).stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public boolean hasActiveHold(long patientId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.BookingHold
                    WHERE patient_id=? AND status='ACTIVE' AND expires_at>SYSUTCDATETIME())
                    THEN 1 ELSE 0 END
                """, Boolean.class, patientId));
    }

    public void expireReservation(long slotId) {
        jdbc.query("SELECT hold_id FROM dbo.SlotReservation WHERE slot_id=?", (rs, row) -> rs.getLong(1), slotId)
                .stream().findFirst().ifPresent(this::expireHold);
    }

    public boolean expireHold(long holdId) {
        jdbc.update("""
                UPDATE dbo.BookingHold SET status='EXPIRED',updated_at=SYSUTCDATETIME()
                WHERE id=? AND status='ACTIVE' AND expires_at<=SYSUTCDATETIME()
                """, holdId);
        if (!"EXPIRED".equals(jdbc.queryForObject("SELECT status FROM dbo.BookingHold WHERE id=?", String.class, holdId))) {
            return false;
        }
        jdbc.update("""
                UPDATE l SET status='CANCELLED',cancel_reason='BOOKING_EXPIRED',
                    cancelled_at=SYSUTCDATETIME(),updated_at=SYSUTCDATETIME()
                FROM dbo.InvoiceLine l JOIN dbo.Invoice i ON i.id=l.invoice_id
                WHERE i.hold_id=? AND l.line_type='EXAMINATION' AND l.status='ACTIVE'
                """, holdId);
        jdbc.update("DELETE FROM dbo.SlotReservation WHERE hold_id=?", holdId);
        return true;
    }

    public long insertHold(long patientId, Candidate candidate, Long requestedDoctor, String key) {
        return jdbc.queryForObject("""
                DECLARE @now datetime2(3)=SYSUTCDATETIME();
                INSERT dbo.BookingHold(code,patient_id,slot_id,requested_doctor_id,price_id,quoted_amount,
                    status,created_at,updated_at,expires_at,idempotency_key)
                OUTPUT INSERTED.id VALUES (?,?,?,?,?,?,'ACTIVE',@now,@now,DATEADD(minute,5,@now),?)
                """, Long.class, code("HLD"), patientId, candidate.slot().slotId(), requestedDoctor,
                candidate.priceId(), candidate.amount(), key);
    }

    public void reserveAndInvoice(long holdId, Candidate candidate, String facilityName, String facilityAddress) {
        jdbc.update("INSERT dbo.SlotReservation(slot_id,hold_id) VALUES (?,?)", candidate.slot().slotId(), holdId);
        long invoiceId = jdbc.queryForObject("""
                INSERT dbo.Invoice(code,patient_id,hold_id,status,issuer_type,issued_at,
                    patient_name_snapshot,patient_address_snapshot,facility_name_snapshot,facility_address_snapshot,total_amount,currency)
                OUTPUT INSERTED.id
                SELECT ?,p.id,h.id,'ISSUED','SYSTEM',SYSUTCDATETIME(),p.full_name,p.address,?,?,h.quoted_amount,'VND'
                FROM dbo.BookingHold h JOIN dbo.Patient p ON p.id=h.patient_id WHERE h.id=?
                """, Long.class, code("INV"), facilityName, facilityAddress, holdId);
        jdbc.update("""
                INSERT dbo.InvoiceLine(invoice_id,line_no,line_type,service_id,price_id,service_name,
                    unit_name,quantity,unit_price,amount,status)
                VALUES (?,1,'EXAMINATION',?,?,?,N'Lượt',1,?,?,'ACTIVE')
                """, invoiceId, candidate.serviceId(), candidate.priceId(), candidate.serviceName(),
                candidate.amount(), candidate.amount());
    }

    public void audit(long accountId, long holdId) {
        jdbc.update("""
                INSERT dbo.AuditEvent(actor_id,actor_type,action,entity_type,entity_id,occurred_at,correlation_id)
                VALUES (?,'USER','ONLINE_BOOKING_HELD','BookingHold',?,SYSUTCDATETIME(),?)
                """, accountId, holdId, UUID.randomUUID().toString());
    }

    public Existing find(String key) {
        return jdbc.query("""
                SELECT h.patient_id,h.requested_doctor_id,h.code,h.slot_id,h.quoted_amount,h.status,h.expires_at,
                       wa.staff_id,wa.specialty_id,wa.work_date,wa.shift_id,slot.starts_at,i.code invoice_code,
                       CASE WHEN h.status='ACTIVE' AND h.expires_at<=SYSUTCDATETIME() THEN 'EXPIRED' ELSE h.status END display_status
                FROM dbo.BookingHold h JOIN dbo.OnlineSlot slot ON slot.id=h.slot_id
                JOIN dbo.WorkAssignment wa ON wa.id=slot.assignment_id JOIN dbo.Invoice i ON i.hold_id=h.id
                WHERE h.idempotency_key=?
                """, (rs, row) -> new Existing(rs.getLong("patient_id"), rs.getObject("requested_doctor_id", Long.class),
                rs.getLong("specialty_id"), rs.getDate("work_date").toLocalDate(), rs.getLong("shift_id"),
                rs.getObject("starts_at", LocalDateTime.class), new OnlineBookingHoldResponse(rs.getString("code"),
                rs.getLong("slot_id"), rs.getLong("staff_id"), rs.getString("invoice_code"),
                rs.getBigDecimal("quoted_amount").toPlainString(), rs.getString("display_status"),
                rs.getObject("expires_at", LocalDateTime.class).toInstant(ZoneOffset.UTC))), key)
                .stream().findFirst().orElse(null);
    }

    public record Existing(long patientId, Long requestedDoctorId, long specialtyId, java.time.LocalDate date,
                           long shiftId, LocalDateTime startsAt, OnlineBookingHoldResponse response) {}

    private static String code(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }
}
