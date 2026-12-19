package com.suncare.clinic.modules.reporting.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.reporting.dto.HeadDashboardResponse;
import com.suncare.clinic.modules.reporting.service.HeadDashboardService;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class HeadDashboardController {
    private final HeadDashboardService service;
    public HeadDashboardController(HeadDashboardService service) { this.service=service; }
    @GetMapping("/api/head/dashboard")
    public ResponseEntity<HeadDashboardResponse> get(@AuthenticationPrincipal CurrentAccountResponse account,@RequestParam(required=false) Long departmentId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(account,departmentId));
    }
}
