package com.suncare.clinic.modules.appointment.dto;

import java.time.Instant;

public record OnlineBookingHoldResponse(String code, long slotId, long doctorId, String invoiceCode,
        String amount, String status, Instant expiresAt) {}
