package com.suncare.clinic.modules.reporting.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.reporting.dto.LabDashboardResponse;
import com.suncare.clinic.modules.reporting.service.LabDashboardService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LabDashboardController {
    private final LabDashboardService service;
    public LabDashboardController(LabDashboardService service) { this.service=service; }
    @GetMapping("/api/lab/dashboard")
    public ResponseEntity<LabDashboardResponse> get(@AuthenticationPrincipal CurrentAccountResponse account) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(account));
    }
}
