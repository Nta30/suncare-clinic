package com.suncare.clinic.modules.medicalrecord.dto;

import com.suncare.clinic.modules.encounter.dto.EncounterClinicalResponse;
import com.suncare.clinic.modules.encounter.dto.EncounterHistoryResponse;
import java.math.BigDecimal;
import java.util.List;

public final class PatientMedicalRecordResponse {
    private PatientMedicalRecordResponse() {}
    public record Summary(long encounterId, String encounterCode, String completedAt, String visitMode,
            String doctorName, String specialtyName, String departmentName, String primaryDiagnosis,
            String visitedAt, int orderCount, int prescriptionCount) {}
    public record Page(List<Summary> items, long totalElements, int page, int pageSize, int totalPages) {}
    public record Detail(Summary encounter, EncounterClinicalResponse clinical, EncounterHistoryResponse.Snapshot snapshot,
            List<Prescription> prescriptions, List<PatientEncounterHistoryResponse.Result> results, List<Order> orders) {}
    // No indication, cancellation note, staff comments, review or unpublished result content.
    public record Order(long id, String code, String serviceName, String resultType, String status,
            String orderedAt, Long publishedResultId) {}
    public record Prescription(long id, String code, String issuedAt, String instruction, List<DrugItem> items) {}
    public record DrugItem(String drugName, String strength, String dose, String doseUnit, String route,
            String frequency, int durationDays, BigDecimal quantity, String unit, String dispensingUnit, String instruction) {}
}
