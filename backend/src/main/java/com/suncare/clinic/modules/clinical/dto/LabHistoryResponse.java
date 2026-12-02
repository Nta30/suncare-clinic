package com.suncare.clinic.modules.clinical.dto;

import java.util.List;

public record LabHistoryResponse(List<LabOrderResponse> orders,long total,int page,int size) { }
