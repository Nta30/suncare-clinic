package com.suncare.clinic.modules.billing.service;

import com.suncare.clinic.modules.billing.repository.CashPaymentRepository;
import com.suncare.clinic.modules.billing.repository.InvoiceRepository;
import com.suncare.clinic.modules.encounter.repository.EncounterRepository;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;

/** Called inside the provider transaction after source/order/invoice locks. */
@Service
public class PaymentAllocationService {
    private final CashPaymentRepository payments;
    private final InvoiceRepository invoices;
    private final EncounterRepository encounters;
    public PaymentAllocationService(CashPaymentRepository payments, InvoiceRepository invoices, EncounterRepository encounters) {
        this.payments=payments; this.invoices=invoices; this.encounters=encounters;
    }
    public BigDecimal allocate(long invoiceId, long encounterId, long paymentId, BigDecimal amount) {
        var invoice=invoices.detail(encounterId,invoiceId,false);
        BigDecimal remaining=amount;
        if(invoice==null || !"ISSUED".equals(invoice.status())) return remaining;
        var lines=payments.balances(invoiceId);
        var orders=payments.orderLines(invoiceId);
        var fullyPaidLines=new HashSet<Long>();
        for(var line:lines) {
            if(line.outstanding().signum()<=0 || !CashPaymentService.payableOrders(encounterId,List.of(line),orders)) continue;
            BigDecimal allocated=remaining.min(line.outstanding());
            payments.allocate(paymentId,line.lineId(),allocated);
            if(allocated.compareTo(line.outstanding())==0) fullyPaidLines.add(line.lineId());
            remaining=remaining.subtract(allocated);
            if(remaining.signum()==0) break;
        }
        for(var order:orders) if(fullyPaidLines.contains(order.lineId())) payments.ready(order.orderId(),paymentId,payments.validityDays());
        encounters.waitForPaidClinicalOrders(encounterId);
        return remaining;
    }
}
