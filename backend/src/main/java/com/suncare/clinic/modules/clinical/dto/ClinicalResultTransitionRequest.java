package com.suncare.clinic.modules.clinical.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record ClinicalResultTransitionRequest(@Positive long roomId,
        @NotBlank @Size(max=24) String orderVersion,
        @NotBlank @Size(max=24) String version) { }
