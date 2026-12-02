package com.suncare.clinic.modules.appointment.repository;

import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OnlineBookingConfirmationRepository {
    private final JdbcTemplate jdbc;
    private final OnlineBookingHoldRepository holds;
    private final OnsiteAppointmentBookingRepository booking;

    public OnlineBookingConfirmationRepository(JdbcTemplate jdbc, OnlineBookingHoldRepository holds,
                                                OnsiteAppointmentBookingRepository booking) {
        this.jdbc = jdbc;
        this.holds = holds;
        this.booking = booking;
    }

    public void lockHold(long holdId) {
        Long slotId = jdbc.queryForObject("SELECT slot_id FROM dbo.BookingHold WHERE id=?", Long.class, holdId);
        holds.lockSlot(slotId);
        jdbc.query("SELECT id FROM dbo.BookingHold WITH (UPDLOCK,HOLDLOCK) WHERE id=?",
                (rs, row) -> rs.getLong(1), holdId);
    }

    public Long lockPayableLine(long invoiceId, long holdId, BigDecimal amount) {
        jdbc.query("SELECT id FROM dbo.Invoice WITH (UPDLOCK,HOLDLOCK) WHERE id=?",
                (rs, row) -> rs.getLong(1), invoiceId);
        var payable = jdbc.query("""
                SELECT l.id FROM dbo.InvoiceLine l WITH (UPDLOCK,HOLDLOCK)
                JOIN dbo.Invoice i ON i.id=l.invoice_id JOIN dbo.BookingHold h ON h.id=i.hold_id
                WHERE i.id=? AND h.id=? AND i.status='ISSUED' AND i.patient_id=h.patient_id
                    AND i.total_amount=h.quoted_amount AND h.quoted_amount=?
                    AND l.line_type='EXAMINATION' AND l.status='ACTIVE'
                    AND l.price_id=h.price_id AND l.amount=h.quoted_amount
                    AND NOT EXISTS (SELECT 1 FROM dbo.PaymentAllocation WHERE invoice_line_id=l.id)
                """, (rs, row) -> rs.getLong(1), invoiceId, holdId, amount);
        return payable.size() == 1 ? payable.getFirst() : null;
    }

    public boolean confirm(long holdId, long eventId) {
        return jdbc.update("""
                DECLARE @now datetime2(3)=SYSUTCDATETIME();
                UPDATE h SET status='CONFIRMED',confirmed_at=@now,updated_at=@now
                FROM dbo.BookingHold h JOIN dbo.OnlineSlot slot ON slot.id=h.slot_id
                JOIN dbo.PaymentEvent e ON e.id=?
                WHERE h.id=? AND h.status='ACTIVE' AND h.expires_at>@now AND e.received_at<h.expires_at
                    AND slot.is_open=1
                    AND EXISTS (SELECT 1 FROM dbo.SlotReservation WHERE hold_id=h.id AND slot_id=h.slot_id)
                    AND NOT EXISTS (SELECT 1 FROM dbo.Appointment
                        WHERE hold_id=h.id OR (online_slot_id=h.slot_id AND status<>'CANCELLED'))
                """, eventId, holdId) == 1;
    }

    public boolean expire(long holdId) {
        return holds.expireHold(holdId);
    }

    public long book(long holdId) {
        long appointmentId = jdbc.queryForObject("""
                INSERT dbo.Appointment(code,patient_id,doctor_id,department_id,specialty_id,visit_mode,
                    online_slot_id,hold_id,price_id,examination_amount,status,booked_at)
                OUTPUT INSERTED.id
                SELECT ?,h.patient_id,wa.staff_id,ws.department_id,wa.specialty_id,'ONLINE',h.slot_id,h.id,
                    h.price_id,h.quoted_amount,'BOOKED',h.confirmed_at
                FROM dbo.BookingHold h JOIN dbo.OnlineSlot slot ON slot.id=h.slot_id
                JOIN dbo.WorkAssignment wa ON wa.id=slot.assignment_id
                JOIN dbo.WorkSchedule ws ON ws.id=wa.schedule_id WHERE h.id=?
                """, Long.class, code("APT"), holdId);
        booking.insertAppointmentEvent(appointmentId, null);
        booking.insertEncounter(code("ENC"), appointmentId, null);
        return appointmentId;
    }

    private static String code(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "");
    }
}
