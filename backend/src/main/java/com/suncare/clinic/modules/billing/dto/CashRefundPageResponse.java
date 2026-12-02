package com.suncare.clinic.modules.billing.dto;

import java.util.List;

public record CashRefundPageResponse(List<CashRefundSummaryResponse> items,int page,int pageSize,long totalElements,long totalPages) { }
