package com.suncare.clinic.modules.appointment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record OnlinePrevisitRequest(@NotBlank @Size(max = 500) String symptoms,
        @NotBlank @Size(max = 500) String symptomProgression,
        @Size(max = 500) String currentMedications, @Size(max = 500) String otherNotes) {}
