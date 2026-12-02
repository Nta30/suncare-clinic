package com.suncare.clinic.modules.clinical.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.clinical.dto.ClinicalAttachmentsResponse;
import com.suncare.clinic.modules.clinical.service.ClinicalAttachmentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/lab/orders/{orderId}/results/{resultId}/attachments")
public class ClinicalAttachmentController {
    private final ClinicalAttachmentService images;
    public ClinicalAttachmentController(ClinicalAttachmentService images) { this.images=images; }
    @GetMapping
    public ClinicalAttachmentsResponse list(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long orderId,@PathVariable long resultId,@RequestParam long roomId) {
        return images.list(account,orderId,resultId,roomId);
    }
    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ClinicalAttachmentsResponse upload(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long orderId,@PathVariable long resultId,@RequestParam long roomId,
            @RequestParam String version,@RequestHeader("Idempotency-Key") String key,@RequestPart MultipartFile file) {
        return images.upload(account,orderId,resultId,roomId,version,key,file);
    }
    @DeleteMapping("/{fileId}")
    public ClinicalAttachmentsResponse delete(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long orderId,@PathVariable long resultId,@PathVariable long fileId,@Valid @RequestBody DeleteRequest request) {
        return images.delete(account,orderId,resultId,request.roomId(),fileId,request.version());
    }
    @GetMapping("/{fileId}/content")
    public ResponseEntity<byte[]> read(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long orderId,@PathVariable long resultId,@PathVariable long fileId,@RequestParam long roomId) {
        var content=images.read(account,orderId,resultId,roomId,fileId);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(content.mime())).cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options","nosniff").header("Content-Disposition","inline").body(content.bytes());
    }
    public record DeleteRequest(@Positive long roomId,@NotBlank String version) { }
}
