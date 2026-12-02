package com.suncare.clinic.modules.clinical.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.clinical.dto.CancelClinicalOrderRequest;
import com.suncare.clinic.modules.clinical.dto.ClinicalOrderCancellationResponse;
import com.suncare.clinic.modules.clinical.service.ClinicalOrderCancellationService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/doctor/encounters/{encounterId}/clinical-orders/{orderId}")
public class ClinicalOrderCancellationController {
    private final ClinicalOrderCancellationService service;
    public ClinicalOrderCancellationController(ClinicalOrderCancellationService service) { this.service=service; }

    @GetMapping("/cancellation")
    public ClinicalOrderCancellationResponse detail(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long encounterId,@PathVariable long orderId) {
        return service.detail(account,encounterId,orderId);
    }

    @PostMapping("/cancel")
    public ClinicalOrderCancellationResponse cancel(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long encounterId,@PathVariable long orderId,
            @RequestHeader(value="Idempotency-Key",required=false) String key,
            @Valid @RequestBody CancelClinicalOrderRequest request) {
        return service.cancel(account,encounterId,orderId,key,request);
    }
}
