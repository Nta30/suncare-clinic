package com.suncare.clinic.modules.reporting.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.reporting.dto.DoctorDashboardResponse;
import com.suncare.clinic.modules.reporting.service.DoctorDashboardService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DoctorDashboardController {
    private final DoctorDashboardService service;
    public DoctorDashboardController(DoctorDashboardService service) { this.service = service; }
    @GetMapping("/api/doctor/dashboard")
    public ResponseEntity<DoctorDashboardResponse> get(@AuthenticationPrincipal CurrentAccountResponse account) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(account));
    }
}
