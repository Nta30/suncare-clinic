package com.suncare.clinic.modules.appointment.dto;

import java.time.Instant;
import java.util.List;

public record OnlineAppointmentCancellationResponse(String appointmentCode, String status, Instant cancelledAt,
        List<OnlineBookingStatusResponse.Refund> refunds) {}
