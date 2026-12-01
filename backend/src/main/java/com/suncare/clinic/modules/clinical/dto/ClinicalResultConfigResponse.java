package com.suncare.clinic.modules.clinical.dto;

import java.util.List;

public record ClinicalResultConfigResponse(long orderId, long serviceId, String resultType,
        String orderVersion, List<Analyte> analytes) {
    public record Analyte(long id, String code, String name, String valueType,
            String unit, String referenceText, int sortOrder) { }
}
