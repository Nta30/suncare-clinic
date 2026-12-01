package com.suncare.clinic.modules.clinical.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ClinicalReviewRequest(@NotBlank @Size(max=24) String version,
        @NotBlank @Size(max=2000) String assessment) { }
