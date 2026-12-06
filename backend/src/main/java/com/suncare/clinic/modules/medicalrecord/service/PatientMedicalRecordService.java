package com.suncare.clinic.modules.medicalrecord.service;

import com.suncare.clinic.modules.medicalrecord.repository.PatientEncounterHistoryRepository;
import com.suncare.clinic.modules.encounter.repository.EncounterClinicalRepository;
import com.suncare.clinic.modules.encounter.repository.EncounterHistoryRepository;
import com.suncare.clinic.modules.medicalrecord.dto.PatientMedicalRecordResponse.Detail;
import com.suncare.clinic.modules.encounter.dto.EncounterClinicalResponse;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.medicalrecord.dto.PatientMedicalRecordResponse.Page;
import com.suncare.clinic.modules.medicalrecord.repository.PatientMedicalRecordRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.suncare.clinic.modules.clinical.repository.ClinicalAttachmentRepository;
import com.suncare.clinic.modules.clinical.dto.ClinicalAttachmentsResponse.Attachment;
import java.util.List;

@Service
public class PatientMedicalRecordService {
    private final PatientMedicalRecordRepository repository;
    private final PatientEncounterHistoryRepository history;
    private final EncounterClinicalRepository clinical;
    private final EncounterHistoryRepository snapshots;
    private final ClinicalAttachmentRepository images;

    public PatientMedicalRecordService(PatientMedicalRecordRepository repository,
            PatientEncounterHistoryRepository history,
            EncounterClinicalRepository clinical,
            EncounterHistoryRepository snapshots, ClinicalAttachmentRepository images) {
        this.repository = repository;
        this.history = history;
        this.clinical = clinical;
        this.snapshots = snapshots;
        this.images = images;
    }

    private void imageScope(CurrentAccountResponse account, long encounterId, long resultId) {
        if (account == null || account.patientId() == null || !account.roles().contains("PATIENT")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PATIENT_ACCESS_DENIED", "Cần tài khoản bệnh nhân.");
        }
        if (!repository.visible(account.patientId(), encounterId) || !repository.publishedResult(encounterId, resultId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MEDICAL_RECORD_NOT_FOUND", "Không tìm thấy hồ sơ được công bố.");
        }
    }

    @Transactional(readOnly = true)
    public List<Attachment> attachments(CurrentAccountResponse account, long encounterId, long resultId) {
        imageScope(account, encounterId, resultId);
        return images.list(resultId);
    }

    @Transactional(readOnly = true)
    public ClinicalAttachmentRepository.Content image(CurrentAccountResponse account, long encounterId, long resultId, long fileId) {
        imageScope(account, encounterId, resultId);
        var image = images.content(resultId, fileId);
        if (image == null || image.bytes() == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MEDICAL_RECORD_NOT_FOUND", "Không tìm thấy ảnh được công bố.");
        }
        return image;
    }

    @Transactional(readOnly = true)
    public Detail detail(CurrentAccountResponse account, long encounterId) {
        if (account == null || account.patientId() == null || !account.roles().contains("PATIENT")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PATIENT_ACCESS_DENIED", "Cần tài khoản bệnh nhân.");
        }
        if (!repository.visible(account.patientId(), encounterId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MEDICAL_RECORD_NOT_FOUND", "Không tìm thấy hồ sơ được công bố.");
        }
        var summary = repository.find(account.patientId(), encounterId);
        var data = clinical.detail(encounterId, false, false);
        // Preliminary diagnoses are not part of the patient's published record.
        var published = new EncounterClinicalResponse(data.notes(), data.vitals(),
                data.diagnoses().stream().filter(d -> "FINAL".equals(d.diagnosisType())).toList(), false, false);
        return new Detail(summary, published,
                snapshots.snapshot(encounterId), repository.prescriptions(encounterId), history.results(encounterId), repository.orders(encounterId));
    }

    @Transactional(readOnly = true)
    public Page list(CurrentAccountResponse account, int page, String search, String filter) {
        if (account == null || account.patientId() == null || !account.roles().contains("PATIENT")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PATIENT_ACCESS_DENIED", "Cần tài khoản bệnh nhân.");
        }
        if (page < 1 || page > 100000) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PAGINATION", "Trang phải từ 1 đến 100000.");
        }
        if (search == null || search.length() > 100 || !List.of("ALL", "WITH_CLS", "WITHOUT_CLS", "WITH_PRESCRIPTION").contains(filter)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_MEDICAL_RECORD_FILTER", "Từ khóa tối đa 100 ký tự; chọn bộ lọc lịch sử khám hợp lệ.");
        }
        return repository.list(account.patientId(), page, search.strip(), filter);
    }
}
