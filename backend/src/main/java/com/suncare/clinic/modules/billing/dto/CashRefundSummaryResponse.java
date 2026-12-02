package com.suncare.clinic.modules.billing.dto;

import java.math.BigDecimal;

public record CashRefundSummaryResponse(long id,String code,String status,String version,String reason,
        BigDecimal amount,BigDecimal refundedAmount,BigDecimal remainingAmount,
        long paymentId,String paymentCode,BigDecimal paymentAmount,long invoiceId,String invoiceCode,
        String patientCode,String patientName,Long allocationId) { }
