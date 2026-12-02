package com.suncare.clinic.modules.encounter.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EncounterNoShowRequest(@NotBlank @Size(max = 500) String reason) {}
