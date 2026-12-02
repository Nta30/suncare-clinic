package com.suncare.clinic.modules.clinical.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.clinical.dto.ClinicalResultResponse;
import com.suncare.clinic.modules.clinical.dto.ClinicalResultTransitionRequest;
import com.suncare.clinic.modules.clinical.service.ClinicalResultLifecycleService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/lab/orders/{orderId}/results/{resultId}")
public class ClinicalResultLifecycleController {
    private final ClinicalResultLifecycleService results;
    public ClinicalResultLifecycleController(ClinicalResultLifecycleService results) { this.results=results; }

    @PostMapping("/confirm")
    public ClinicalResultResponse confirm(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long orderId,@PathVariable long resultId,
            @RequestHeader(value="Idempotency-Key",required=false) String key,
            @Valid @RequestBody ClinicalResultTransitionRequest request) {
        return results.confirm(account,orderId,resultId,key,request);
    }

    @PostMapping("/publish")
    public ClinicalResultResponse publish(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long orderId,@PathVariable long resultId,
            @RequestHeader(value="Idempotency-Key",required=false) String key,
            @Valid @RequestBody ClinicalResultTransitionRequest request) {
        return results.publish(account,orderId,resultId,key,request);
    }
}
