package com.suncare.clinic.modules.reporting.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.reporting.dto.CashierDashboardResponse;
import com.suncare.clinic.modules.reporting.service.CashierDashboardService;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class CashierDashboardController {
    private final CashierDashboardService service;
    public CashierDashboardController(CashierDashboardService service) { this.service=service; }
    @GetMapping("/api/cashier/dashboard")
    public ResponseEntity<CashierDashboardResponse> get(@AuthenticationPrincipal CurrentAccountResponse account,
            @RequestParam(required=false) String from,@RequestParam(required=false) String to,@RequestParam(defaultValue="1") int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(account,from,to,page));
    }
}
