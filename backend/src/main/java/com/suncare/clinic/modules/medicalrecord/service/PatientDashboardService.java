package com.suncare.clinic.modules.medicalrecord.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.medicalrecord.dto.PatientDashboardResponse;
import com.suncare.clinic.modules.medicalrecord.repository.PatientDashboardRepository;
import com.suncare.clinic.modules.medicalrecord.repository.PatientMedicalRecordRepository;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatientDashboardService {
    private final PatientDashboardRepository dashboard;
    private final PatientMedicalRecordRepository records;
    private final PatientMedicalRecordService medicalRecords;
    public PatientDashboardService(PatientDashboardRepository dashboard, PatientMedicalRecordRepository records,
            PatientMedicalRecordService medicalRecords) {
        this.dashboard = dashboard; this.records = records; this.medicalRecords = medicalRecords;
    }
    @Transactional(readOnly = true)
    public PatientDashboardResponse get(CurrentAccountResponse account) {
        if (account == null || account.patientId() == null || !account.roles().contains("PATIENT")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PATIENT_DASHBOARD_FORBIDDEN", "Cần tài khoản bệnh nhân để xem trang chủ.");
        }
        long patientId = account.patientId();
        var history = medicalRecords.list(account, 1, "", "ALL");
        return new PatientDashboardResponse(dashboard.profile(patientId), Instant.now().toString(), dashboard.upcomingCount(patientId),
                history.totalElements(), records.publishedResultCount(patientId), records.issuedPrescriptionCount(patientId),
                dashboard.upcoming(patientId), dashboard.latest(patientId), history.items().stream().limit(3).toList(), records.latestUpdates(patientId));
    }
}
