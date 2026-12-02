package com.suncare.clinic.modules.billing.dto;

public record CashRefundRecordedResponse(CashRefundResponse refund,CashRefundDetailResponse detail,boolean replayed) { }
