package com.suncare.clinic.modules.clinical.dto;

import java.math.BigDecimal;
import java.util.List;

public record ClinicalOrderCancellationResponse(long orderId, String status, String version,
        String reason, String note, List<RefundRequest> refundRequests, boolean replayed) {
    public record RefundRequest(long id, long allocationId, BigDecimal amount, String status) { }
}
