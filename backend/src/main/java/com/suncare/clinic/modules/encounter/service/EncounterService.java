package com.suncare.clinic.modules.encounter.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.encounter.dto.EncounterStartResponse;
import com.suncare.clinic.modules.encounter.dto.EncounterCompleteResponse;
import com.suncare.clinic.modules.encounter.dto.EncounterNoShowResponse;
import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EncounterService {
    private final EncounterRepository repository;

    public EncounterService(EncounterRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public EncounterStartResponse start(CurrentAccountResponse account, long encounterId) {
        if (account.staffId() == null || !account.roles().contains("DOCTOR")
                || !repository.activeDoctor(account.accountId(), account.staffId()))
            throw new AccessDeniedException("Cần tài khoản bác sĩ đang hoạt động.");
        Long appointmentId = repository.appointmentId(encounterId);
        if (appointmentId == null) throw notFound();
        // Lock Appointment before Encounter, consistently with the booking/clinical command order.
        var appointment = repository.lockAppointment(appointmentId, account.staffId());
        if (appointment == null) throw notFound();
        String status = repository.lockStatus(encounterId);
        if (!"BOOKED".equals(appointment.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "APPOINTMENT_NOT_BOOKED", "Lịch hẹn không còn ở trạng thái đã đặt.");
        }
        if ("IN_PROGRESS".equals(status)) return repository.result(encounterId, true);
        if ("WAITING_CLS".equals(status)) {
            repository.resume(encounterId, account.accountId());
            return repository.result(encounterId, false);
        }
        if (!"PLANNED".equals(status)) {
            throw new ApiException(HttpStatus.CONFLICT, "ENCOUNTER_NOT_PLANNED", "Không thể bắt đầu lượt khám ở trạng thái hiện tại.");
        }
        repository.lockPatient(appointment.patientId());
        repository.insertSnapshot(encounterId, account.accountId(), repository.history(appointment.patientId()),
                repository.allergies(appointment.patientId()));
        repository.start(encounterId, account.accountId());
        return repository.result(encounterId, false);
    }

    private ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ENCOUNTER_NOT_FOUND", "Không tìm thấy lượt khám.");
    }

    @Transactional
    public EncounterCompleteResponse complete(
            CurrentAccountResponse account, long encounterId) {
        if (!account.roles().contains("DOCTOR") || account.staffId() == null
                || !repository.activeDoctor(account.accountId(), account.staffId()))
            throw new AccessDeniedException("Chỉ bác sĩ phụ trách được hoàn tất lượt khám.");
        Long appointmentId = repository.appointmentId(encounterId);
        if (appointmentId == null) throw notFound();
        // Cùng thứ tự khóa với ghi chẩn đoán, đơn thuốc và lập hóa đơn.
        var appointment = repository.lockAppointment(appointmentId, account.staffId());
        if (appointment == null) throw notFound();
        String state = repository.lockStatus(encounterId);
        if ("COMPLETED".equals(state) && "COMPLETED".equals(appointment.status()))
            return repository.completionResult(encounterId, true);
        if (!"IN_PROGRESS".equals(state) || !"BOOKED".equals(appointment.status()))
            throw conflict("ENCOUNTER_NOT_IN_PROGRESS", "Chỉ hoàn tất lượt khám đang diễn ra.");
        if (!repository.clinicalResultsReviewed(encounterId))
            throw conflict("CLINICAL_RESULTS_NOT_REVIEWED", "Cần hoàn tất CLS và review bản kết quả phát hành hiện hành, hoặc hủy chỉ định trước khi hoàn tất khám.");
        if (!repository.hasFinalDiagnosis(encounterId))
            throw conflict("FINAL_DIAGNOSIS_REQUIRED", "Cần chẩn đoán xác định trước khi hoàn tất.");
        if (repository.hasDraftPrescription(encounterId))
            throw conflict("DRAFT_PRESCRIPTION_EXISTS", "Hãy phát hành hoặc bỏ đơn thuốc nháp trước khi hoàn tất.");
        if (!repository.billingSettled(encounterId))
            throw conflict("ENCOUNTER_OUTSTANDING", "Cần phát hành hóa đơn phí khám và thu đủ từng dòng trước khi hoàn tất.");
        repository.complete(encounterId, appointmentId, account.accountId());
        repository.auditCompletion(encounterId, account.accountId());
        return repository.completionResult(encounterId, false);
    }

    @Transactional
    public EncounterNoShowResponse noShow(CurrentAccountResponse account, long encounterId, String reason) {
        if (!account.roles().contains("DOCTOR") || account.staffId() == null)
            throw new AccessDeniedException("Chỉ bác sĩ phụ trách được ghi nhận vắng mặt.");
        Long appointmentId = repository.appointmentId(encounterId);
        if (appointmentId == null) throw notFound();
        var appointment = repository.lockAppointment(appointmentId, account.staffId());
        if (appointment == null) throw notFound();
        if (!"ONLINE".equals(appointment.visitMode()))
            throw conflict("NO_SHOW_ONLINE_ONLY", "Chức năng ghi nhận vắng mặt chỉ áp dụng cho lịch online.");
        String state = repository.lockStatus(encounterId);
        if ("NO_SHOW".equals(state) && "NO_SHOW".equals(appointment.status())) {
            return new EncounterNoShowResponse(encounterId, state, repository.noShowReason(appointmentId), true);
        }
        if (!"BOOKED".equals(appointment.status()) || !"PLANNED".equals(state))
            throw conflict("NO_SHOW_NOT_ELIGIBLE", "Chỉ ghi nhận vắng mặt khi lịch đã đặt và lượt khám chưa bắt đầu.");
        if (!repository.onlineSlotEnded(appointmentId))
            throw conflict("NO_SHOW_TOO_EARLY", "Chỉ ghi nhận vắng mặt sau khi khung giờ khám kết thúc.");
        repository.markNoShow(encounterId, appointmentId, account.accountId(), reason);
        return new EncounterNoShowResponse(encounterId, "NO_SHOW", reason, false);
    }

    private ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
