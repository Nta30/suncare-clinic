package com.suncare.clinic.modules.encounter.dto;

import com.suncare.clinic.modules.prescription.dto.PrescriptionResponse;
import java.util.List;

public record EncounterDocumentResponse(String facilityName, String facilityAddress, String doctorName,
        String generatedAt, EncounterWorkItemResponse encounter, EncounterClinicalResponse.Notes notes,
        List<EncounterClinicalResponse.Diagnosis> diagnoses, PrescriptionResponse prescription) {}
