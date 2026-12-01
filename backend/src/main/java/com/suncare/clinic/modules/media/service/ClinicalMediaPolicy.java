package com.suncare.clinic.modules.media.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ClinicalMediaPolicy {
    public final long maxBytes;
    public final int maxImages;
    public ClinicalMediaPolicy(@Value("${suncare.media.max-image-bytes:5242880}") long maxBytes,
            @Value("${suncare.media.max-result-images:5}") int maxImages) {
        if (maxBytes<1 || maxBytes>5242880 || maxImages<1 || maxImages>5) throw new IllegalArgumentException("Invalid image policy");
        this.maxBytes=maxBytes; this.maxImages=maxImages;
    }
    public boolean available() { return true; }
}
