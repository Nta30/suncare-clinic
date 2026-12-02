package com.suncare.clinic.modules.clinical.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CancelClinicalOrderRequest(
        @NotBlank @Size(max=24) String version,
        @NotBlank @Pattern(regexp="PATIENT_REQUEST|CLINICAL_DECISION") String reason,
        @NotBlank @Size(max=1000) String note) { }
