package com.suncare.clinic.modules.clinical.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.clinical.dto.*;
import com.suncare.clinic.modules.clinical.service.ClinicalResultService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/lab/orders/{orderId}")
public class ClinicalResultController {
    private final ClinicalResultService results;

    public ClinicalResultController(ClinicalResultService results) { this.results = results; }

    @GetMapping("/result-config")
    public ClinicalResultConfigResponse configuration(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long orderId, @RequestParam long roomId) {
        return results.configuration(account, orderId, roomId);
    }

    @GetMapping("/result")
    public ClinicalResultResponse read(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long orderId, @RequestParam long roomId) {
        return results.read(account, orderId, roomId);
    }

    @PutMapping("/result/draft")
    public ClinicalResultResponse save(@AuthenticationPrincipal CurrentAccountResponse account,
            @PathVariable long orderId,
            @RequestHeader(value="Idempotency-Key", required=false) String key,
            @Valid @RequestBody ClinicalResultSaveRequest request) {
        return results.save(account, orderId, key, request);
    }
}
