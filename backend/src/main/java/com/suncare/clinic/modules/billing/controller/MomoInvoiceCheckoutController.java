package com.suncare.clinic.modules.billing.controller;

import com.suncare.clinic.modules.billing.service.MomoInvoiceCheckoutService;
import com.suncare.clinic.modules.billing.service.MomoInvoiceCheckoutService.CheckoutResponse;
import com.suncare.clinic.modules.billing.service.MomoReconciliationService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cashier/invoices")
public class MomoInvoiceCheckoutController {
    private final MomoInvoiceCheckoutService checkout;
    private final MomoReconciliationService reconciliation;

    public MomoInvoiceCheckoutController(MomoInvoiceCheckoutService checkout, MomoReconciliationService reconciliation) {
        this.checkout = checkout;
        this.reconciliation = reconciliation;
    }

    @PostMapping("/{invoiceId}/momo-checkout")
    public CheckoutResponse create(@PathVariable long invoiceId) {
        return checkout.create(invoiceId);
    }

    @PostMapping("/{invoiceId}/momo-reconciliation")
    public MomoReconciliationService.Result reconcile(@PathVariable long invoiceId,
                                                       @RequestBody(required = false) DemoScan request) {
        if (request != null && request.key() != null) return checkout.demoStatus(invoiceId, request.key());
        return reconciliation.reconcile(invoiceId);
    }

    @PostMapping("/demo-scan")
    public java.util.Map<String, Boolean> demoScan(@RequestBody DemoScan request) {
        checkout.confirmDemo(request.key());
        return java.util.Map.of("confirmed", true);
    }

    public record DemoScan(String key) {}
}
