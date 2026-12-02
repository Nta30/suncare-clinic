package com.suncare.clinic.modules.appointment.dto;

import java.time.Instant;
import java.util.List;

public record OnlineBookingStatusResponse(String holdCode, String holdStatus, Instant expiresAt, String invoiceCode,
        String amount, String paymentStatus, boolean demoPayment, Appointment appointment, List<Refund> refunds) {
    public record Appointment(String code, String status) {}
    public record Refund(String code, String status, String amount) {}
}
