package com.suncare.clinic.modules.clinical.dto;

public record DoctorClinicalResultSummary(long orderId, String orderCode, String serviceName,
        String resultType, long resultId, int versionNo, String version, String publishedAt,
        boolean current, ClinicalReviewResponse review) { }
