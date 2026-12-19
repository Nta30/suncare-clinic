package com.suncare.clinic.modules.encounter.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.encounter.dto.EncounterDocumentResponse;
import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import com.suncare.clinic.modules.encounter.repository.EncounterClinicalRepository;
import com.suncare.clinic.modules.prescription.service.PrescriptionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

@Service
public class EncounterDocumentService {
    private final EncounterHistoryService histories;
    private final EncounterClinicalService clinical;
    private final EncounterRepository encounters;
    private final EncounterClinicalRepository repository;
    private final PrescriptionService prescriptions;
    private final String facilityName;
    private final String facilityAddress;

    public EncounterDocumentService(EncounterHistoryService histories, EncounterClinicalService clinical,
            EncounterRepository encounters, EncounterClinicalRepository repository, PrescriptionService prescriptions,
            @Value("${suncare.billing.facility-name:}") String facilityName,
            @Value("${suncare.billing.facility-address:}") String facilityAddress) {
        this.histories = histories;
        this.clinical = clinical;
        this.encounters = encounters;
        this.repository = repository;
        this.prescriptions = prescriptions;
        this.facilityName = facilityName;
        this.facilityAddress = facilityAddress;
    }

    @Transactional
    public EncounterDocumentResponse read(CurrentAccountResponse account, long encounterId, Long prescriptionId) {
        if (account.staffId() == null || !account.roles().contains("DOCTOR")
                || !encounters.activeDoctor(account.accountId(), account.staffId())) {
            throw new org.springframework.security.access.AccessDeniedException("Cần tài khoản bác sĩ đang hoạt động.");
        }
        var context = histories.detail(account, encounterId); // Active doctor and ownership, including completed visits.
        var saved = clinical.detail(account, encounterId); // Appointment -> Encounter locks stabilize document reads.
        var diagnoses = saved.diagnoses().stream().filter(d -> "FINAL".equals(d.diagnosisType())).toList();
        if (diagnoses.isEmpty()) throw new ApiException(HttpStatus.CONFLICT,
                "FINAL_DIAGNOSIS_REQUIRED", "Chỉ in phiếu chẩn đoán hoặc đơn thuốc sau khi đã lưu chẩn đoán FINAL.");
        encounters.requireTreatmentReady(encounterId);
        var prescription = prescriptionId == null ? null : prescriptions.list(account, encounterId).stream()
                .filter(p -> p.id() == prescriptionId && "ISSUED".equals(p.status())).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ISSUED_PRESCRIPTION_NOT_FOUND",
                        "Không tìm thấy đơn thuốc đã phát hành của lượt khám này."));
        if (facilityName.isBlank() || facilityAddress.isBlank()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "FACILITY_NOT_CONFIGURED", "Chưa cấu hình tên và địa chỉ cơ sở để in chứng từ.");
        return new EncounterDocumentResponse(facilityName, facilityAddress, repository.doctorName(encounterId),
                Instant.now().toString(), context.encounter(), saved.notes(), diagnoses, prescription);
    }
}
