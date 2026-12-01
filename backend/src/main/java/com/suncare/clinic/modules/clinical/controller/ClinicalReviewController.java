package com.suncare.clinic.modules.clinical.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.clinical.dto.*;
import com.suncare.clinic.modules.clinical.service.ClinicalReviewService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/doctor/encounters/{encounterId}/clinical-results")
public class ClinicalReviewController {
    private final ClinicalReviewService reviews;

    public ClinicalReviewController(ClinicalReviewService reviews) { this.reviews=reviews; }

    @GetMapping
    public List<DoctorClinicalResultSummary> list(@AuthenticationPrincipal CurrentAccountResponse actor,@PathVariable long encounterId) {
        return reviews.list(actor,encounterId);
    }

    @GetMapping("/{resultId}")
    public DoctorClinicalResultResponse detail(@AuthenticationPrincipal CurrentAccountResponse actor,
            @PathVariable long encounterId,@PathVariable long resultId) {
        return reviews.detail(actor,encounterId,resultId);
    }

    @PostMapping("/{resultId}/review")
    public ClinicalReviewResponse review(@AuthenticationPrincipal CurrentAccountResponse actor,
            @PathVariable long encounterId,@PathVariable long resultId,@RequestHeader(value="Idempotency-Key",required=false) String key,
            @Valid @RequestBody ClinicalReviewRequest request) {
        return reviews.review(actor,encounterId,resultId,key,request);
    }

    @GetMapping("/{resultId}/attachments/{fileId}/content")
    public ResponseEntity<byte[]> image(@AuthenticationPrincipal CurrentAccountResponse actor,
            @PathVariable long encounterId,@PathVariable long resultId,@PathVariable long fileId) {
        var image=reviews.image(actor,encounterId,resultId,fileId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.mime())).cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options","nosniff").header("Content-Disposition","inline").body(image.bytes());
    }
}
