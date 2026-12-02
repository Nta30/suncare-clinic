package com.suncare.clinic.modules.appointment.repository;

import com.suncare.clinic.modules.appointment.dto.OnlineAppointmentSlotResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OnlineAppointmentSearchRepository {
    private final JdbcTemplate jdbc;

    public OnlineAppointmentSearchRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<OnlineAppointmentSlotResponse> availability(long specialtyId, LocalDate date, long shiftId, Long doctorId) {
        return candidates(specialtyId, date, shiftId, doctorId).stream().map(Candidate::slot).toList();
    }

    public List<Candidate> candidates(long specialtyId, LocalDate date, long shiftId, Long doctorId) {
        return jdbc.query("""
                DECLARE @now datetime2(3)=SYSUTCDATETIME();
                SELECT slot.id slot_id, slot.starts_at, slot.ends_at, staff.id doctor_id, staff.full_name,
                       department.name department_name, specialty.name specialty_name,
                       room.code room_code, room.name room_name, fee.amount, fee.price_id, fee.service_id,
                       fee.service_name, staff.code doctor_code
                FROM dbo.OnlineSlot slot
                JOIN dbo.WorkAssignment wa ON wa.id=slot.assignment_id AND wa.mode='ONLINE'
                JOIN dbo.WorkSchedule ws ON ws.id=wa.schedule_id AND ws.status='PUBLISHED'
                JOIN dbo.Department department ON department.id=ws.department_id
                    AND department.is_active=1 AND department.department_type='CLINICAL'
                JOIN dbo.Specialty specialty ON specialty.id=wa.specialty_id AND specialty.is_active=1
                JOIN dbo.DepartmentSpecialty ds ON ds.department_id=department.id
                    AND ds.specialty_id=specialty.id AND ds.is_active=1
                JOIN dbo.Room room ON room.id=wa.room_id AND room.department_id=department.id
                    AND room.is_active=1 AND room.room_type='ONLINE'
                JOIN dbo.Staff staff ON staff.id=wa.staff_id AND staff.is_active=1
                JOIN dbo.ShiftDefinition shift ON shift.id=wa.shift_id AND shift.is_active=1
                CROSS APPLY (
                    SELECT TOP (1) price.amount, price.id price_id, service.id service_id, service.name service_name
                    FROM dbo.ServicePrice price JOIN dbo.[Service] service ON service.id=price.service_id
                    WHERE price.doctor_id=staff.id AND price.visit_mode='ONLINE'
                      AND price.valid_from<=slot.starts_at AND (price.valid_to IS NULL OR price.valid_to>=slot.ends_at)
                      AND service.service_type='EXAMINATION' AND service.is_active=1
                      AND (service.specialty_id=specialty.id OR service.specialty_id IS NULL)
                    ORDER BY CASE WHEN service.specialty_id=specialty.id THEN 0 ELSE 1 END,
                             price.valid_from DESC, price.id DESC
                ) fee
                WHERE wa.specialty_id=? AND wa.work_date=? AND wa.shift_id=?
                  AND (? IS NULL OR staff.id=?)
                  AND wa.work_date BETWEEN ws.period_start AND ws.period_end
                  AND slot.is_open=1 AND slot.starts_at>@now
                  AND slot.starts_at>=wa.starts_at AND slot.ends_at<=wa.ends_at
                  AND EXISTS (
                      SELECT 1 FROM dbo.StaffDepartment sd WHERE sd.staff_id=staff.id
                      AND sd.department_id=department.id AND sd.valid_from<=wa.starts_at
                      AND (sd.valid_to IS NULL OR sd.valid_to>=wa.ends_at)
                  )
                  AND EXISTS (
                      SELECT 1 FROM dbo.StaffSpecialty ss WHERE ss.staff_id=staff.id
                      AND ss.specialty_id=specialty.id AND ss.is_active=1
                  )
                  AND EXISTS (
                      SELECT 1 FROM dbo.Account a JOIN dbo.AccountRole ar ON ar.account_id=a.id
                      JOIN dbo.Role r ON r.id=ar.role_id AND r.code='DOCTOR'
                      WHERE a.staff_id=staff.id AND a.account_type='STAFF' AND a.status='ACTIVE'
                  )
                  AND NOT EXISTS (
                      SELECT 1 FROM dbo.SlotReservation sr JOIN dbo.BookingHold h ON h.id=sr.hold_id
                      WHERE sr.slot_id=slot.id AND (h.status='CONFIRMED' OR (h.status='ACTIVE' AND h.expires_at>@now))
                  )
                  AND NOT EXISTS (
                      SELECT 1 FROM dbo.Appointment ap WHERE ap.online_slot_id=slot.id AND ap.status<>'CANCELLED'
                  )
                ORDER BY staff.full_name, staff.id, slot.starts_at, slot.id
                """, (rs, row) -> new Candidate(new OnlineAppointmentSlotResponse(
                rs.getLong("slot_id"), rs.getLong("doctor_id"), rs.getString("full_name"),
                rs.getString("department_name"), rs.getString("specialty_name"), rs.getString("room_code"),
                rs.getString("room_name"), rs.getObject("starts_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                rs.getObject("ends_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                rs.getBigDecimal("amount").toPlainString()), rs.getLong("price_id"), rs.getLong("service_id"),
                rs.getString("service_name"), rs.getString("doctor_code"), rs.getBigDecimal("amount")),
                specialtyId, date, shiftId, doctorId, doctorId);
    }

    public record Candidate(OnlineAppointmentSlotResponse slot, long priceId, long serviceId,
                            String serviceName, String doctorCode, BigDecimal amount) {}
}
