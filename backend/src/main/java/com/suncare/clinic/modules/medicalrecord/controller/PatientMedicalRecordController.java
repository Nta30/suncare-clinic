package com.suncare.clinic.modules.medicalrecord.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.medicalrecord.dto.PatientMedicalRecordResponse.Page;
import com.suncare.clinic.modules.medicalrecord.dto.PatientMedicalRecordResponse.Detail;
import com.suncare.clinic.modules.medicalrecord.service.PatientMedicalRecordService;
import com.suncare.clinic.modules.clinical.service.ClinicalStoredImageReader;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import com.suncare.clinic.modules.clinical.dto.ClinicalAttachmentsResponse.Attachment;
import java.util.List;

@RestController
@RequestMapping("/api/patient/medical-records")
public class PatientMedicalRecordController {
    private final PatientMedicalRecordService service;
    private final ClinicalStoredImageReader imageReader;

    public PatientMedicalRecordController(PatientMedicalRecordService service,
            ClinicalStoredImageReader imageReader) {
        this.service = service; this.imageReader=imageReader;
    }

    @GetMapping
    public Page list(@AuthenticationPrincipal CurrentAccountResponse account,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "") String search, @RequestParam(defaultValue = "ALL") String filter) {
        return service.list(account, page, search, filter);
    }

    @GetMapping("/{encounterId}")
    public Detail detail(
            @AuthenticationPrincipal CurrentAccountResponse account, @PathVariable long encounterId) {
        return service.detail(account, encounterId);
    }

    @GetMapping("/{encounterId}/results/{resultId}/attachments")
    public ResponseEntity<List<Attachment>> attachments(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long encounterId, @PathVariable long resultId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.attachments(account, encounterId, resultId));
    }

    @GetMapping("/{encounterId}/results/{resultId}/attachments/{fileId}/content")
    public ResponseEntity<byte[]> image(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long encounterId, @PathVariable long resultId, @PathVariable long fileId) {
        var image = imageReader.read(service.image(account, encounterId, resultId, fileId));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.mime())).cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff").header("Content-Disposition", "inline").body(image.bytes());
    }
}
