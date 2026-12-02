package com.suncare.clinic.modules.clinical.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;

public record ClinicalResultSaveRequest(
        @Positive long roomId,
        @NotBlank @Size(max=24) String orderVersion,
        @Size(max=24) String version,
        @Size(max=20000) String description,
        @Size(max=20000) String conclusion,
        @NotNull @Size(max=200) List<@NotNull @Valid Value> values) {
    public record Value(@NotNull @Positive Long analyteId,
            @Digits(integer=12, fraction=6) BigDecimal numericValue,
            @Size(max=1000) String textValue) { }
}
