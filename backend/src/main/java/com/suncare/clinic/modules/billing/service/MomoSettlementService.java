package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.modules.billing.repository.MomoPaymentRequestRepository;
import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.billing.repository.MomoSettlementRepository;
import com.suncare.clinic.modules.billing.repository.MomoSettlementRepository.Event;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MomoSettlementService {
    private static final Set<String> TERMINAL_QUERY_FAILURES = Set.of(
            "1001", "1002", "1003", "1004", "1005", "1006", "1007", "1017", "1026", "4001", "4002", "4100");
    private final CashPaymentRepository payments;
    private final InvoiceRepository invoices;
    private final MomoSettlementRepository settlement;
    private final MomoPaymentRequestRepository requests;
    private final PaymentAllocationService allocation;

    public MomoSettlementService(CashPaymentRepository payments, InvoiceRepository invoices,
                                 MomoSettlementRepository settlement, MomoPaymentRequestRepository requests,
                                 PaymentAllocationService allocation) {
        this.allocation = allocation;
        this.payments = payments;
        this.invoices = invoices;
        this.settlement = settlement;
        this.requests = requests;
    }

    @Transactional
    public void apply(String eventKey) {
        Event event = settlement.event(eventKey);
        if (event == null || !Set.of("RECEIVED", "REVIEW").contains(event.status())) {
            return;
        }
        if (!"0".equals(event.result())) {
            if (event.requestId() != null && event.matchesRequest() && eventKey.startsWith("MOMO:QUERY:") && TERMINAL_QUERY_FAILURES.contains(event.result())) {
                settlement.markFailed(event.requestId());
            }
            settlement.finish(event.id(), "APPLIED");
            return;
        }
        if (event.requestId() == null || event.invoiceId() == null || event.reference() == null
                || event.amount() == null || event.amount().signum() <= 0) {
            settlement.finish(event.id(), "REVIEW");
            return;
        }
        var source = payments.source(event.invoiceId());
        boolean onsite = source != null && source.encounterId() != null && source.appointmentId() != null
                && requests.isOnsiteInvoice(event.invoiceId());
        if (onsite) {
            payments.lockSource(source);
            invoices.lockClinicalOrders(event.invoiceId());
            invoices.lockInvoice(source.encounterId(), event.invoiceId());
        } else {
            // Keep verified legacy receipts without touching any booking/hold/slot state.
            settlement.lockInvoice(event.invoiceId());
        }
        invoices.lockCommand("MOMO_PAYMENT", event.reference());
        var previous = settlement.recorded(event.reference());
        boolean allocatable = onsite && event.matchesRequest() && requests.isPayableInvoice(event.invoiceId());
        if (previous != null) {
            boolean same = java.util.Objects.equals(previous.requestId(), event.requestId())
                    && previous.amount().compareTo(event.amount()) == 0;
            settlement.finish(event.id(), same && allocatable ? "APPLIED" : "REVIEW");
            return;
        }
        long paymentId = settlement.insertPayment(event);
        if (allocatable) allocation.allocate(event.invoiceId(), source.encounterId(), paymentId, event.amount());
        // Payment.amount is actual receipt; the remainder stays unallocated for external reconciliation.
        settlement.audit("MOMO_PAYMENT_CONFIRMED", "Payment", paymentId);
        if (event.matchesRequest()) settlement.markSucceeded(event.requestId());
        settlement.finish(event.id(), allocatable ? "APPLIED" : "REVIEW");
    }

}
