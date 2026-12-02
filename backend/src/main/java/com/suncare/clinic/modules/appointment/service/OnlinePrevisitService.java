package com.suncare.clinic.modules.appointment.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.appointment.dto.OnlinePrevisitRequest;
import com.suncare.clinic.modules.appointment.dto.OnlinePrevisitResponse;
import com.suncare.clinic.modules.appointment.repository.OnlinePrevisitRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OnlinePrevisitService {
    private final OnlinePrevisitRepository declarations;

    public OnlinePrevisitService(OnlinePrevisitRepository declarations) {
        this.declarations = declarations;
    }

    public OnlinePrevisitResponse forPatient(CurrentAccountResponse account, long appointmentId) {
        return read(appointmentId, patientId(account), null);
    }

    public OnlinePrevisitResponse forDoctor(CurrentAccountResponse account, long appointmentId) {
        if (account == null || account.staffId() == null || !account.roles().contains("DOCTOR")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "DOCTOR_REQUIRED", "Chỉ bác sĩ phụ trách được xem bảng khai.");
        }
        return read(appointmentId, null, account.staffId());
    }

    @Transactional
    public OnlinePrevisitResponse submit(CurrentAccountResponse account, long appointmentId, OnlinePrevisitRequest request) {
        String status = declarations.lockPatientAppointment(appointmentId, patientId(account));
        if (status == null) throw appointmentNotFound();
        var normalized = new OnlinePrevisitRequest(request.symptoms().strip(), request.symptomProgression().strip(),
                optional(request.currentMedications()), optional(request.otherNotes()));
        var existing = declarations.find(appointmentId);
        if (existing != null) {
            var saved = new OnlinePrevisitRequest(existing.symptoms(), existing.symptomProgression(),
                    existing.currentMedications(), existing.otherNotes());
            if (saved.equals(normalized)) return existing;
            throw new ApiException(HttpStatus.CONFLICT, "PREVISIT_ALREADY_SUBMITTED", "Bảng khai đã được gửi.");
        }
        if (!"BOOKED".equals(status) || !declarations.lockUnstartedEncounter(appointmentId)) {
            throw new ApiException(HttpStatus.CONFLICT, "PREVISIT_SUBMISSION_CLOSED",
                    "Chỉ gửi bảng khai khi lịch đã xác nhận và lượt khám chưa bắt đầu.");
        }
        declarations.insert(appointmentId, account.accountId(), normalized);
        return declarations.find(appointmentId);
    }

    private OnlinePrevisitResponse read(long appointmentId, Long patientId, Long doctorId) {
        if (!declarations.canRead(appointmentId, patientId, doctorId)) throw appointmentNotFound();
        var result = declarations.find(appointmentId);
        if (result == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PREVISIT_NOT_FOUND", "Chưa có bảng khai trước khám.");
        }
        return result;
    }

    private long patientId(CurrentAccountResponse account) {
        if (account == null || !"PATIENT".equals(account.accountType()) || account.patientId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PATIENT_REQUIRED", "Chỉ bệnh nhân được quản lý bảng khai của mình.");
        }
        return account.patientId();
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static ApiException appointmentNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "APPOINTMENT_NOT_FOUND", "Không tìm thấy lịch khám online.");
    }
}
