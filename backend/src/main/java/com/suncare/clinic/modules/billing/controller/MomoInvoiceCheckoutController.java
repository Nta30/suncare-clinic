package com.suncare.clinic.modules.billing.controller;

import com.suncare.clinic.modules.billing.service.InvoiceService;
import com.suncare.clinic.modules.billing.dto.InvoicePrintResponse;
import org.springframework.web.bind.annotation.GetMapping;
import com.suncare.clinic.modules.billing.service.MomoInvoiceCheckoutService;
import com.suncare.clinic.modules.billing.service.MomoInvoiceCheckoutService.CheckoutResponse;
import com.suncare.clinic.modules.billing.service.MomoReconciliationService;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cashier/invoices")
public class MomoInvoiceCheckoutController {
    private final MomoInvoiceCheckoutService checkout;
    private final MomoReconciliationService reconciliation;
    private final InvoiceService invoices;

    public MomoInvoiceCheckoutController(MomoInvoiceCheckoutService checkout, MomoReconciliationService reconciliation,
                                         InvoiceService invoices) {
        this.checkout = checkout;
        this.reconciliation = reconciliation;
        this.invoices = invoices;
    }

    @GetMapping("/{invoiceId}/print-detail")
    public InvoicePrintResponse print(@PathVariable long invoiceId) {
        return invoices.printForCashier(invoiceId);
    }

    @PostMapping("/{invoiceId}/momo-checkout")
    public CheckoutResponse create(@PathVariable long invoiceId) {
        return checkout.create(invoiceId);
    }

    @PostMapping("/{invoiceId}/momo-reconciliation")
    public MomoReconciliationService.Result reconcile(@PathVariable long invoiceId) {
        return reconciliation.reconcile(invoiceId);
    }

}
