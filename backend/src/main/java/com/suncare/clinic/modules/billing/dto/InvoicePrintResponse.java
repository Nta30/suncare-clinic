package com.suncare.clinic.modules.billing.dto;

import java.util.List;

/** Financial snapshot and current operational guidance are deliberately separate. */
public record InvoicePrintResponse(InvoiceResponse invoice, String patientCode, String encounterCode,
                                   List<RoomGuidance> rooms, PaymentGuidance payment, SepayGuidance sepay) {
    public InvoicePrintResponse(InvoiceResponse invoice, String patientCode, String encounterCode, List<RoomGuidance> rooms) {
        this(invoice, patientCode, encounterCode, rooms, null, null);
    }
    public InvoicePrintResponse(InvoiceResponse invoice, String patientCode, String encounterCode, List<RoomGuidance> rooms, PaymentGuidance payment) {
        this(invoice, patientCode, encounterCode, rooms, payment, null);
    }
    public record SepayGuidance(String status, String mode, java.math.BigDecimal outstandingAmount,
            String bankCode, String accountNumber, String accountName, String reference, String qrImageUrl, int awaitingLabRoom) {
        public SepayGuidance(String status, String mode, java.math.BigDecimal outstandingAmount,
                String bankCode, String accountNumber, String accountName, String reference, String qrImageUrl) {
            this(status,mode,outstandingAmount,bankCode,accountNumber,accountName,reference,qrImageUrl,0);
        }
    }
    public record PaymentGuidance(java.math.BigDecimal outstandingAmount, String qrStatus, String requestKey,
                                  String qrCodeData, java.time.Instant expiresAt) {}
    public record RoomGuidance(long lineId, String roomCode, String roomName, String source) {}
}
