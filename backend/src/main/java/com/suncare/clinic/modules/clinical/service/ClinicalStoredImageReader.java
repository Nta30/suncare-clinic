package com.suncare.clinic.modules.clinical.service;

import com.suncare.clinic.common.exception.ApiException;
import com.suncare.clinic.modules.clinical.repository.ClinicalAttachmentRepository.Content;
import com.suncare.clinic.modules.media.service.CloudinaryClinicalClient;
import com.suncare.clinic.modules.media.service.ClinicalMediaPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.security.MessageDigest;
import java.util.HexFormat;

@Service
public class ClinicalStoredImageReader {
    private final CloudinaryClinicalClient cloudinary;
    private final ClinicalMediaPolicy policy;

    public ClinicalStoredImageReader(CloudinaryClinicalClient cloudinary, ClinicalMediaPolicy policy) {
        this.cloudinary = cloudinary; this.policy = policy;
    }

    // Call only after the owning service has checked authorization and closed its SQL transaction.
    public Content read(Content content) {
        if (content.bytes() != null) return content;
        String format = switch (content.mime()) {
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            default -> throw failed();
        };
        byte[] bytes = cloudinary.read(content.publicId(), format, policy.maxBytes);
        try {
            if (bytes.length != content.byteSize() || content.hash() == null || !content.hash().equals(
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)))) throw failed();
        } catch (java.security.NoSuchAlgorithmException failure) { throw new IllegalStateException(failure); }
        return new Content(content.mime(), bytes);
    }

    private ApiException failed() {
        return new ApiException(HttpStatus.BAD_GATEWAY,"CLINICAL_IMAGE_CONTENT_INVALID","Chưa xác minh được nội dung ảnh kết quả.");
    }
}
