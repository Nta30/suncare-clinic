package com.suncare.clinic.modules.appointment.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.appointment.dto.OnlineAppointmentCancellationResponse;
import com.suncare.clinic.modules.appointment.repository.OnlineAppointmentCancellationRepository;
import com.suncare.clinic.modules.appointment.repository.OnlineBookingConfirmationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OnlineAppointmentCancellationService {
    private final OnlineAppointmentCancellationRepository cancellations;
    private final OnlineBookingConfirmationRepository online;

    public OnlineAppointmentCancellationService(OnlineAppointmentCancellationRepository cancellations,
                                                OnlineBookingConfirmationRepository online) {
        this.cancellations = cancellations;
        this.online = online;
    }

    @Transactional
    public OnlineAppointmentCancellationResponse cancel(CurrentAccountResponse account, long appointmentId) {
        var source = owned(account, appointmentId);
        if (!"ONLINE".equals(source.mode()) || source.holdId() == null) {
            throw conflict("ONSITE_CANCELLATION_NOT_ALLOWED", "Chỉ lịch khám online được hủy.");
        }
        long holdId = source.holdId();
        online.lockHold(holdId);
        var booking = cancellations.lockBooking(appointmentId);
        if ("CANCELLED".equals(booking.status())) {
            return cancellations.result(appointmentId, holdId);
        }
        var encounter = cancellations.lockEncounter(appointmentId);
        if (!"BOOKED".equals(booking.status()) || encounter == null
                || !"PLANNED".equals(encounter.status()) || encounter.started()) {
            throw conflict("APPOINTMENT_NOT_CANCELLABLE", "Lịch hẹn đã bắt đầu hoặc không còn đủ điều kiện hủy.");
        }
        Long lineId = cancellations.lockExaminationLine(holdId);
        if (lineId == null) {
            throw conflict("ONLINE_EXAMINATION_FEE_UNAVAILABLE", "Không tìm thấy dòng phí khám hợp lệ.");
        }
        var now = cancellations.now();
        if (now.isAfter(booking.startsAt().minusHours(24))) {
            throw conflict("ONLINE_CANCELLATION_DEADLINE", "Chỉ được hủy lịch trước giờ khám ít nhất 24 giờ.");
        }
        cancellations.cancel(appointmentId, encounter.id(), holdId, lineId, account.accountId(), now);
        if (cancellations.requestRefunds(lineId, account.accountId(), now) == 0) {
            throw conflict("ONLINE_EXAMINATION_FEE_UNAVAILABLE", "Không tìm thấy khoản phí khám đã thanh toán.");
        }
        return cancellations.result(appointmentId, holdId);
    }

    public OnlineAppointmentCancellationResponse status(CurrentAccountResponse account, long appointmentId) {
        var source = owned(account, appointmentId);
        var result = "ONLINE".equals(source.mode()) && source.holdId() != null
                ? cancellations.result(appointmentId, source.holdId()) : null;
        if (result == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CANCELLATION_NOT_FOUND", "Chưa có thông tin hủy lịch online.");
        }
        return result;
    }

    private OnlineAppointmentCancellationRepository.Source owned(CurrentAccountResponse account, long appointmentId) {
        if (account == null || account.patientId() == null || !"PATIENT".equals(account.accountType())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PATIENT_REQUIRED", "Chỉ bệnh nhân được quản lý lịch hẹn của mình.");
        }
        var source = cancellations.owned(appointmentId, account.patientId());
        if (source == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "APPOINTMENT_NOT_FOUND", "Không tìm thấy lịch hẹn.");
        }
        return source;
    }

    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
