package com.suncare.clinic.modules.appointment.controller;

import com.suncare.clinic.modules.account.dto.CurrentAccountResponse;
import com.suncare.clinic.modules.appointment.dto.OnlineBookingHoldRequest;
import com.suncare.clinic.modules.appointment.dto.OnlineBookingHoldResponse;
import com.suncare.clinic.modules.appointment.dto.OnlineBookingStatusResponse;
import com.suncare.clinic.modules.appointment.service.OnlineBookingHoldService;
import com.suncare.clinic.modules.appointment.service.OnlineBookingStatusService;
import com.suncare.clinic.modules.billing.service.MomoHoldCheckoutService;
import com.suncare.clinic.modules.billing.service.MomoInvoiceCheckoutService.CheckoutResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class OnlineBookingHoldController {
    private final OnlineBookingHoldService holds;
    private final MomoHoldCheckoutService checkout;
    private final OnlineBookingStatusService status;

    public OnlineBookingHoldController(OnlineBookingHoldService holds, MomoHoldCheckoutService checkout,
                                       OnlineBookingStatusService status) {
        this.holds = holds;
        this.checkout = checkout;
        this.status = status;
    }

    @PostMapping("/api/appointments/online/holds")
    public OnlineBookingHoldResponse hold(@AuthenticationPrincipal CurrentAccountResponse account,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody OnlineBookingHoldRequest request) {
        return holds.hold(account, key, request);
    }

    @PostMapping("/api/appointments/online/holds/{holdCode}/momo-checkout")
    public CheckoutResponse checkout(@AuthenticationPrincipal CurrentAccountResponse account, @PathVariable String holdCode) {
        return checkout.create(account, holdCode);
    }

    @PostMapping("/api/appointments/online/demo-scan")
    public java.util.Map<String, Boolean> demoScan(@RequestBody DemoScan request) {
        checkout.confirmDemo(request.key() == null ? "" : request.key());
        return java.util.Map.of("confirmed", true);
    }

    public record DemoScan(String key) {}

    @GetMapping("/api/appointments/online/holds/{holdCode}")
    public OnlineBookingStatusResponse status(@AuthenticationPrincipal CurrentAccountResponse account, @PathVariable String holdCode) {
        return status.status(account, holdCode);
    }

    @PostMapping("/api/appointments/online/holds/{holdCode}/momo-reconciliation")
    public OnlineBookingStatusResponse reconcile(@AuthenticationPrincipal CurrentAccountResponse account, @PathVariable String holdCode) {
        return status.reconcile(account, holdCode);
    }
}
