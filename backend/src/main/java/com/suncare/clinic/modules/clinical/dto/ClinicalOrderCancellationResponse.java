package com.suncare.clinic.modules.clinical.dto;

public record ClinicalOrderCancellationResponse(long orderId, String status, String version,
        String reason, String note, boolean replayed) { }
