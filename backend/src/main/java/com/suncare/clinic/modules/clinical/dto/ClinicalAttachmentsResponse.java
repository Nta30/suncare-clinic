package com.suncare.clinic.modules.clinical.dto;

import java.util.List;

public record ClinicalAttachmentsResponse(long resultId, String version, boolean available,
        long maxBytes, int maxImages, int pendingCount, List<Attachment> files) {
    public record Attachment(long id, String name, String mediaType, long byteSize) { }
}
