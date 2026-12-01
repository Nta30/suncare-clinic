package com.suncare.clinic.modules.clinical.dto;

import java.util.List;

public record DoctorClinicalResultResponse(long encounterId, long orderId, String orderCode,
        String serviceName, String resultType, boolean current, ClinicalResultResponse.Result result,
        ClinicalReviewResponse review, List<ClinicalAttachmentsResponse.Attachment> attachments) { }
