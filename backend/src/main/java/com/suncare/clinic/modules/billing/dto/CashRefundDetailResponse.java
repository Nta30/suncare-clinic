package com.suncare.clinic.modules.billing.dto;

import java.util.List;

public record CashRefundDetailResponse(CashRefundSummaryResponse request,List<CashRefundResponse> refunds,boolean replayed) { }
