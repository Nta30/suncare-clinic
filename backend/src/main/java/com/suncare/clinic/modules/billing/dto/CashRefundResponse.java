package com.suncare.clinic.modules.billing.dto;

import java.math.BigDecimal;

public record CashRefundResponse(long id,String code,long requestId,BigDecimal amount,String method,
        String externalReference,String refundedAt,long processedBy,String processedByName) { }
