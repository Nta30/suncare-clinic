package com.suncare.clinic.modules.scheduling.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record WorkAssignmentCreateRequest(
        @NotNull Long staffId,
        @NotNull Long roomId,
        @Positive Long specialtyId,
        Long shiftId,
        LocalDate workDate,
        @Positive Integer capacity,
        String mode,
        LocalTime startTime,
        LocalTime endTime,
        @Size(max = 62) List<@NotNull LocalDate> workDates,
        @Size(max = 2) List<@NotNull Long> shiftIds,
        @Size(max = 124) List<@NotNull @Valid SlotSelection> workSlots,
        Boolean confirmNonFuture,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        @Size(max = 1000) String reason
) {
    public record SlotSelection(@NotNull LocalDate workDate, @NotNull @Positive Long shiftId) { }
}
