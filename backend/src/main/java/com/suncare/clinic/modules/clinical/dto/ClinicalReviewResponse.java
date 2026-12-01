package com.suncare.clinic.modules.clinical.dto;

public record ClinicalReviewResponse(long id, long encounterId, long resultVersionId,
        long reviewedBy, String reviewedAt, String assessment) { }
