package com.suncare.clinic.modules.clinical.dto;

import java.math.BigDecimal;
import java.util.List;

public record ClinicalResultResponse(long orderId, long serviceId, String resultType,
        String orderVersion, Result result) {
    public record Result(long id, int versionNo, String status, String version,
            String description, String conclusion, long authoredBy, String createdAt,
            String updatedAt, List<Value> values, Long confirmedBy, String confirmedAt,
            Long publishedBy, String publishedAt) { }
    public record Value(long id, int lineNo, Long analyteId, String code, String analyteName,
            BigDecimal numericValue, String textValue, String unit, String referenceText,
            String abnormalFlag, int sortOrder) { }
}
