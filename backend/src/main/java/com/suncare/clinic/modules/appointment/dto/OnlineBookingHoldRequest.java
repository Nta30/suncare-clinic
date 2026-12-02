package com.suncare.clinic.modules.appointment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.time.LocalDate;

public record OnlineBookingHoldRequest(@NotNull @Positive Long specialtyId, @NotNull LocalDate date,
        @NotNull @Positive Long shiftId, @Positive Long slotId, Instant startsAt) {}
