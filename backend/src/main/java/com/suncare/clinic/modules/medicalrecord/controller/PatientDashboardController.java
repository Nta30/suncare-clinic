package com.suncare.clinic.modules.medicalrecord.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.medicalrecord.dto.PatientDashboardResponse;
import com.suncare.clinic.modules.medicalrecord.service.PatientDashboardService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/patient/dashboard")
public class PatientDashboardController {
    private final PatientDashboardService service;
    public PatientDashboardController(PatientDashboardService service) { this.service = service; }
    @GetMapping
    public ResponseEntity<PatientDashboardResponse> get(@AuthenticationPrincipal CurrentAccountResponse account) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(account));
    }
}
